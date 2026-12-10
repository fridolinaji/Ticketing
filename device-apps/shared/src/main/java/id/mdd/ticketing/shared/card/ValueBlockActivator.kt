package id.mdd.ticketing.shared.card

import android.util.Log

/**
 * ⭐⭐⭐ AKTIVASI KARTU — JALUR INTERNAL (kode KITA, bukan vendor JNI).
 *
 * ⭐⭐⭐ MENGAPA JALUR INI ADA
 * ---------------------------
 * Jalur aktivasi vendor (`mddTicketingActivate` + `mddTicketingValidateKeyJNI`)
 * membutuhkan **hierarki kunci vendor** (MK/MC/WK) yang tidak tersedia di
 * server ⇒ jalur itu tidak bisa dipakai.
 *
 * Yang kita lakukan: **tulis value block awal yang valid** ke kartu — dengan
 * format value block yang **persis sama** dengan format circulating
 * (lihat `docs/card-engine/Format-Kartu-ValueBlock.md`, terverifikasi
 * byte-per-byte terhadap native vendor `libmdd-lib.so`).
 *
 * ⭐⭐⭐ YANG TIDAK BERUBAH
 * -----------------------
 * - **Format value block 16 byte** — tidak diubah (saldo/ATC/counter/MAC prev/MAC).
 * - **MAC CRC-32 4 byte di byte `[12..15]`**, seed = counter (blok 12) — tidak diubah.
 * - **Blok 13** (redundansi vendor) & **blok 14** (audit trail vendor:
 *   MID + TID + timestamp + saldo lama→baru) — **TIDAK PERNAH ditulis** oleh
 *   kelas ini. Keduanya butuh state native vendor yang tidak kita punya.
 * - **Trailer** (blok 15/31/47/63) — tidak pernah ditulis.
 *
 * ⭐⭐⭐ ATURAN KESELAMATAN — "JANGAN TIMPA KARTU CIRCULATING"
 * -------------------------------------------------------
 * Aktivasi **membaca dulu** blok value block utama, lalu:
 *
 * | Keadaan blok 12            | Tindakan                                   |
 * |:---------------------------|:-------------------------------------------|
 * | MAC **sudah valid**        | **JANGAN tulis** — kartu sudah aktif. Sukses (idempoten). |
 * | Isi **0xFF semua** (kosong)| **TULIS** value block awal.                |
 * | MAC rusak, isi ≠ `0xFF`    | **JANGAN tulis** — kartu misterius. **GAGAL** (fail-closed). |
 *
 * ⇒ Hanya kartu yang benar-benar kosong boleh diaktifkan. Kartu circulating
 * yang sudah punya saldo **tidak akan pernah** tertimpa.
 *
 * ⭐⭐⭐ URUTAN (satu rangkaian atomik)
 * -----------------------------------
 * 1. `findCard()` — cari kartu yang ditap
 * 2. `authenticate()` — sektor tempat value block utama berada
 * 3. `readBlock()` — baca value block utama
 * 4. klasifikasi (lihat tabel di atas)
 * 5. tulis value block awal (hanya kalau kartu kosong)
 * 6. **read-after-write** — MAC harus valid & saldo harus 0
 *
 * Seluruh rangkaian berjalan di dalam **satu** [CardReader.withExclusiveAccess]
 * ⇒ poller reader (±400 ms) tidak bisa menyela di tengah dan melepas kartu
 * (`dc_reset`) — penyebab klasik "notif gagal" + reader macet.
 */
class ValueBlockActivator(
    private val reader: CardReader,
    private val keys: CardKeys,
    /** Timeout pencarian kartu (ms). */
    private val timeoutMs: Int = 5000,
) : CardActivator {

    private companion object {
        const val TAG = "ValueBlockActivator"
    }

    /**
     * Aktifkan kartu.
     *
     * @return true kalau kartu sudah aktif atau berhasil diaktifkan.
     *   false kalau gagal (auth gagal, kartu misterius, atau write gagal).
     */
    override fun activate(): Boolean = reader.withExclusiveAccess { activateLocked() }

    private fun activateLocked(): Boolean {
        val handle = reader.findCard(timeoutMs)
        if (handle == null) {
            Log.w(TAG, "aktivasi GAGAL: kartu tidak ditemukan (findCard null)")
            return false
        }

        // ⭐⭐⭐ LEPASKAN KARTU BILA GAGAL.
        //
        // Gejala lapangan (4 Des 2026): "klik daftarkan → notif gagal",
        // lalu "reader tidak mau membaca kartu lagi". Penyebabnya: kartu
        // tertinggal dalam state *selected* ⇒ anti-collision berikutnya
        // selalu `1003` ⇒ reader tidak pernah pulih.
        //
        // `release()` = `dc_halt()` + `dc_reset()` (vendor `clDisconnect` +
        // `clDetect`) — supaya reader langsung bisa dipakai lagi.
        var sukses = false
        try {
            sukses = activateCard(handle)
        } finally {
            if (!sukses) {
                Log.w(TAG, "aktivasi GAGAL — melepas kartu dari reader (dc_halt + dc_reset)")
                runCatching { reader.release(handle) }
                    .onFailure { Log.w(TAG, "release gagal: ${it.message}") }
            }
        }
        return sukses
    }

    /** Aktuasi untuk kartu yang sudah ditemukan. */
    private fun activateCard(handle: CardHandle): Boolean {
        val block = MifareLayout.MAIN_VALUE_BLOCK
        val sector = MifareLayout.sectorOf(block)

        // 1) Autentikasi sektor value block utama.
        val authOk = reader.authenticate(handle, sector, keys.keyFor(sector))
        Log.i(TAG, "aktivasi: autentikasi sektor $sector (blok $block) = $authOk")
        if (!authOk) {
            Log.w(TAG, "aktivasi GAGAL: autentikasi sektor $sector ditolak reader")
            return false
        }

        // 2) Baca value block utama — untuk klasifikasi (JANGAN TIMPA).
        val current = runCatching { reader.readBlock(handle, block) }.getOrNull()
        if (current == null) {
            Log.w(TAG, "aktivasi GAGAL: pembacaan blok $block gagal")
            return false
        }
        if (current.size != ValueBlockCrc.BLOCK_SIZE) {
            Log.w(TAG, "aktivasi GAGAL: panjang blok $block = ${current.size}")
            return false
        }

        // 3) Klasifikasi.
        val macValid = ValueBlockCrc.verify(current, block)
        val unused = isUnusedValueBlock(current)
        Log.i(
            TAG,
            "aktivasi: blok $block macValid=$macValid belumDipakai=$unused " +
                "isi=$(kelasIsi(current))",
        )
        when {
            // ⭐⭐⭐ "BELUM PERNAH DIPAKAI" DIUTAMAKAN LEBIH DAHULU.
            //
            // Alasannya: kartu ber-persona vendor (mis. `2BD2FA9E`) punya
            // value block `00 x8 + FF x4` dengan MAC **big-endian** yang
            // VALID ⇒ kalau MAC dicek dulu, kartu ini dianggap "sudah aktif"
            // dan value block kita TIDAK PERNAH ditulis ⇒ format kartu
            // tetap/vendor ⇒ top-up berikutnya bisa salah hitung.
            //
            // Aman karena `unused` ⇒ saldo 0 & counter belum di-set ⇒ tidak
            // ada uang pelanggan & tidak ada riwayat transaksi yang hilang.
            // Yang ditulis hanya value block (blok 12/13); persona & expiry
            // (blok 0/1/2/6/8/9) TIDAK disentuh.
            unused -> Log.i(
                TAG,
                "aktivasi: value block belum pernah dipakai — menulis value block awal",
            )

            // Kartu sudah aktif → jangan sentuh apa pun, tetap sukses (idempoten).
            macValid -> {
                Log.i(TAG, "aktivasi: kartu SUDAH AKTIF (MAC valid) — tidak ditulis")
                return true
            }

            // Value block pernah dipakai & MAC tidak valid → fail-closed
            // (jangan timpa kartu circulating: saldo/riwayat pelanggan
            // bisa hilang).
            else -> {
                Log.w(
                    TAG,
                    "aktivasi GAGAL: kartu misterius (MAC tidak valid, " +
                        "value block pernah dipakai)",
                )
                return false
            }
        }

        // 4) Tulis value block awal: saldo 0, ATC 0, counter 0, MAC valid.
        val initial = ValueBlock(
            balance = 0,
            atc = 0,
            counter = 0,
            previousMac = ByteArray(3),
            mac = ByteArray(4),
        ).signed(block)

        val written = runCatching { reader.writeBlock(handle, block, initial.toRaw()) }
            .getOrElse {
                Log.w(TAG, "aktivasi GAGAL: penulisan blok $block error: ${it.message}")
                return false
            }
        if (!written) {
            Log.w(TAG, "aktivasi GAGAL: penulisan blok $block ditolak reader")
            return false
        }
        Log.i(TAG, "aktivasi: blok $block ditulis (saldo 0, ATC 0, counter 0)")

        // 5) READ-AFTER-WRITE — pastikan value block benar-benar tersimpan.
        val back = runCatching { reader.readBlock(handle, block) }.getOrNull()
        if (back == null) {
            Log.w(TAG, "aktivasi GAGAL: verifikasi baca-balik blok $block gagal")
            return false
        }
        if (back.size != ValueBlockCrc.BLOCK_SIZE) {
            Log.w(TAG, "aktivasi GAGAL: panjang blok balik = ${back.size}")
            return false
        }
        if (!ValueBlockCrc.verify(back, block)) {
            Log.w(TAG, "aktivasi GAGAL: MAC hasil tulis tidak valid (verifikasi baca-balik)")
            return false
        }
        val saldo = ValueBlock().parse(back).balance
        Log.i(TAG, "aktivasi: VERIFIKASI OK — MAC valid, saldo=$saldo")
        return saldo == 0
    }

    /**
     * ⭐ Klasifikasi isi blok untuk log — **tanpa** membocorkan isi kartu.
     *
     * Hanya jumlah byte `0xFF` (kosong) dan apakah seluruhnya nol.
     */
    private fun kelasIsi(raw: ByteArray): String {
        val ff = raw.count { it == 0xFF.toByte() }
        val nol = raw.count { it == 0.toByte() }
        return "ff=$ff/${raw.size} nol=$nol"
    }

    /**
     * ⭐ True kalau blok masih kosong (semua byte `0xFF`).
     *
     * ⭐ Kartu MIFARE yang belum pernah ditulis terbaca `0xFF` di semua byte.
     */
    private fun isBlank(raw: ByteArray): Boolean = raw.all { it == 0xFF.toByte() }

    /**
     * ⭐⭐⭐ True kalau value block **belum pernah dipakai** ⇒ aman ditulis.
     *
     * ⭐⭐⭐ Kenapa "semua 0xFF" SAJA tidak cukup (regresi 10 Des 2026):
     * kartu ber-persona vendor (mis. `2BD2FA9E`) sudah diformat vendor —
     * value block-nya berisi `00 x8 + FF x4` (saldo 0, ATC 0, counter belum
     * di-set) ⇒ bukan `0xFF` semua ⇒ aktivasi menolaknya sebagai
     * "kartu misterius" ⇒ **registrasi kartu via UI gagal total**.
     *
     * ⭐ Aturan yang dipakai (fail-closed, 3 syarat):
     * | Keadaan value block            | Arti                        | Tindakan |
     * |:-------------------------------|:----------------------------|:---------|
     * | semua byte `0xFF`              | kartu benar-benar kosong    | TULIS    |
     * | counter `0xFF` **dan** saldo 0 | belum pernah dipakai        | TULIS    |
     * | counter ≠ `0xFF`               | sudah pernah dipakai        | TOLAK    |
     * | counter `0xFF` **dan** saldo ≠ 0 | anomali (uang di kartu)   | TOLAK    |
     *
     * `counter == 0xFF` = belum ada transaksi sama sekali; `saldo == 0` =
     * tidak ada uang pelanggan yang bisa hilang. Dua-duanya wajib benar.
     */
    private fun isUnusedValueBlock(raw: ByteArray): Boolean {
        if (raw.size != ValueBlockCrc.BLOCK_SIZE) return false

        // Kartu benar-benar kosong (semua 0xFF).
        if (isBlank(raw)) return true

        val parsed = ValueBlock().parse(raw)

        // Saldo harus 0 — kalau ada uang di kartu, jangan disentuh.
        if (parsed.balance != 0) return false

        // ⭐⭐⭐ `counter == 0xFF` **BUKAN** penanda "belum pernah dipakai"!
        //
        // Bukti keras (dump asli dua kartu, 5 & 10 Des 2026):
        // ```
        // venue CB77F59F pristine : 000000001F000000FFAFDFEF7DDF7AE4
        //   saldo=0  ATC=0x1F(31)  counter=0xFF  macPrev=AFDFEF  MAC=LE valid
        // kartu  2BD2FA9E pristine : 0000000000000000FFFFFFFFA56EE68C
        //   saldo=0  ATC=0         counter=0xFF  macPrev=FFFFFF  MAC=BE valid
        // ```
        // ⇒ KEDUA kartu punya `counter == 0xFF` & `saldo == 0`, padahal kartu
        // venue **sudah pernah dipakai** (ATC=31, macPrev ≠ FFFFFF).
        //
        // Penanda yang benar = ATC == 0 (tidak ada transaksi) DAN MAC-prev
        // masih FFFFFF (tidak ada riwayat MAC sebelumnya).

        // ATC = 0 ⇒ belum ada transaksi sama sekali.
        if (parsed.atc != 0) return false

        // MAC-prev masih FFFFFF ⇒ belum ada riwayat MAC sebelumnya.
        val macPrev = parsed.previousMac
        return macPrev[0] == 0xFF.toByte() &&
            macPrev[1] == 0xFF.toByte() &&
            macPrev[2] == 0xFF.toByte()
    }
}
