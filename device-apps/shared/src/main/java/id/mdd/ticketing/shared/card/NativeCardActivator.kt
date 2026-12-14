package id.mdd.ticketing.shared.card

import android.util.Log

/**
 * ⭐⭐⭐ PORT AKTIVASI NATIVE VENDOR.
 *
 * ⭐⭐⭐ MENGAPA ADA (Task 8, 10 Des 2026)
 * -----------------------------------------
 * Penulisan value block blok 12 lewat `dc_write_hex` **terbukti GAGAL
 * `FFFF` di SEMUA kartu** — termasuk kartu venue `CB77F59F` yang top-up
 * native-nya **berhasil**. Bukti keras:
 * ```
 * auth key A (FF×6) sektor 3        = LOLOS
 * access bits 000070 → write A|B      = DIIZINKAN (key A sah)
 * write no-op byte-identik            = GAGAL (FFFF)
 * kandidat key B #0/#1/#2              = GAGAL
 * dc_increment(12, 0) / decrement     = FFFF|Unknown
 * ```
 * ⇒ `ValueBlockActivator` (jalur internal) **tidak pernah bisa**
 * mengaktifkan kartu mana pun ⇒ aktivasi WAJIB lewat **native vendor**.
 *
 * ⭐⭐⭐ KONTRAK
 * ------------
 * 1. [activateNative] harus **menulis kartu lewat native** dan mengembalikan
 *    `true` **hanya kalau** native melaporkan sukses.
 * 2. [readValueBlock] mengembalikan value block 16 byte **setelah** tulis,
 *    atau `null` kalau tidak terbaca.
 * 3. Implementasi **tidak boleh melempar exception** melewati batas JNI —
 *    kegagalan harus表现为 `false` (fail-closed), bukan crash.
 * 4. ⭐ **Tidak boleh forge `MDD_WK`/payload** di jalur tulis (skill §A.2:
 *    forge ⇒ `0x5001 ERROR_MIFARE_AUTH`).
 */
interface NativeActivationPort {

    /**
     * Aktifkan kartu lewat native vendor.
     *
     * @param cardNumber nomor kartu yang diaktivasi (dipakai sebagai persona).
     * @return `true` kalau native benar-benar menulis & melaporkan sukses.
     */
    fun activateNative(cardNumber: String): Boolean

    /**
     * Baca balik value block utama setelah penulisan native.
     *
     * @return 16 byte value block, atau `null` kalau tidak terbaca.
     */
    fun readValueBlock(): ByteArray?

    /**
     * ⭐⭐⭐ Baca profil persona kartu (read-back dari kartu, bukan dari memori app).
     *
     * ⭐ Kenapa perlu: server butuh `reg_db` / `card_type` / `card_expirity`
     * supaya `TopupService::assertUsable()` bisa **memproteksi expiry**.
     * Kalau kolomnya kosong, proteksi itu **tidak aktif** ⇒ kartu kedaluwarsa
     * masih bisa di-top-up.
     *
     * ⭐ Sumber nilai = **kartu fisik** (read-back native), bukan nilai yang
     * dikirim saat write. Kalau write dan baca tidak sama, yang benar adalah
     * yang dibaca ⇒ profil yang dikirim ke server selalu mencerminkan kartu.
     *
     * @return profil persona, atau `null` kalau tidak terbaca.
     *
     * ⭐ Default `null` supaya implementor yang tidak bisa read persona
     * (mis. adapter non-vendor) **tidak** harus diubah — dan pemanggil
     * memperlakukan `null` sebagai "profil tidak diketahui", bukan mengarang.
     */
    fun readPersonaProfile(): PersonaProfile? = null
}

/**
 * ⭐⭐⭐ PROFIL PERSONA KARTU — hasil read-back dari kartu fisik.
 *
 * @param regDb 16 digit (epoch issued + 6 nol), mis. `1797235178000000`.
 * @param cardType tipe persona vendor — `3` = persona card (top-up boleh).
 * @param cardExpiry epoch detik (uint) masa berlaku kartu.
 */
data class PersonaProfile(
    val regDb: String,
    /**
     * Tipe persona vendor — `3` = persona card (top-up boleh).
     *
     * ⭐ `null` = **tidak diketahui** (native `GetCardType` gagal). Nilai ini TIDAK
     * boleh dikirim ke server ⇒ backend tidak akan mengarang tipe kartu.
     */
    val cardType: Int?,
    val cardExpiry: Long,
)

/**
 * ⭐⭐⭐ AKTIVASI KARTU VIA NATIVE VENDOR.
 *
 * ⭐⭐⭐ ALUR (satu rangkaian atomik)
 * ----------------------------------
 * 1. `findCard()` — cari kartu yang ditap
 * 2. `authenticate()` — sektor value block utama
 * 3. `readBlock()` — baca value block utama & **klasifikasi**
 * 4. **kartu sudah aktif** ⇒ sukses **tanpa menulis** (idempoten)
 * 5. **kartu belum aktif** ⇒ `activateNative()` (tulis via native vendor)
 * 6. **read-after-write** — value block hasil native harus **MAC-valid**
 *    ⇒ kalau tidak ⇒ GAGAL (fail-closed)
 *
 * ⭐⭐⭐ ATURAN KESELAMATAN
 * ------------------------
 * | Keadaan kartu                          | Tindakan                        |
 * |:---------------------------------------|:--------------------------------|
 * | MAC valid & counter ≠ `0xFF` (dipakai) | **TIDAK tulis** — sudah aktif    |
 * | MAC valid & counter `0xFF` (belum)     | tulis via **native**            |
 * | MAC valid (venue LE / persona BE)      | `verify()` menerima dua endian  |
 * | MAC rusak, isi ≠ `0xFF`                | **TIDAK tulis** — GAGAL          |
 * | Isi `0xFF` semua (kosong)              | tulis via **native**            |
 *
 * ⇒ Kartu **circulating** yang sudah punya saldo **tidak akan pernah**
 * tertimpa: jalur internal `writeBlock` **tidak pernah** dipanggil kelas ini.
 *
 * ⭐⭐⭐ FAIL-CLOSED
 * -----------------
 * [activate] **tidak pernah melempar exception** — semua kegagalan
 * (kartu tidak ada, auth gagal, native gagal, read-back tidak cocok)
 * menjadi `false`. Server **tidak boleh** meregistrasi kartu kalau aktivasi
 * fisik `false` (fail-closed "kartu dulu, server susul").
 */
class NativeCardActivator(
    private val reader: CardReader,
    private val nativePort: NativeActivationPort,
    private val keys: CardKeys,
    /** Timeout pencarian kartu (ms). */
    private val timeoutMs: Int = 5000,
) : CardActivator {

    override fun activate(): Boolean = reader.withExclusiveAccess { activateLocked() }

    /**
     * ⭐⭐⭐ Profil persona kartu (read-back dari kartu fisik).
     *
     * Dipakai registrasi supaya server menyimpan `reg_db` / `card_type` /
     * `card_expirity` ⇒ proteksi expiry di server **aktif**.
     *
     * @return profil, atau `null` kalau tidak terbaca.
     */
    override fun readPersonaProfile(): PersonaProfile? = nativePort.readPersonaProfile()

    private fun activateLocked(): Boolean {
        val handle = reader.findCard(timeoutMs)
        if (handle == null) {
            Log.w(TAG, "aktivasi GAGAL: kartu tidak ditemukan (findCard null)")
            return false
        }

        var sukses = false
        try {
            sukses = activateCard(handle)
        } catch (t: Throwable) {
            // Fail-closed: exception apa pun ⇒ GAGAL, jangan sampai crash LOKET.
            Log.e(TAG, "aktivasi GAGAL: exception ${t.javaClass.simpleName}: ${t.message}")
            sukses = false
        } finally {
            if (!sukses) {
                // ⭐ Lepaskan kartu supaya reader bisa dipakai lagi (gejala 4 Des:
                // "klik daftarkan → notif gagal → reader mati").
                Log.w(TAG, "aktivasi GAGAL — melepas kartu dari reader (dc_halt + dc_reset)")
                runCatching { reader.release(handle) }
                    .onFailure { Log.w(TAG, "release gagal: ${it.message}") }
            }
        }
        return sukses
    }

    private fun activateCard(handle: CardHandle): Boolean {
        val sector = MifareLayout.sectorOf(MifareLayout.MAIN_VALUE_BLOCK)
        val key = keys.keyFor(sector)
        if (!reader.authenticate(handle, sector, key)) {
            Log.w(TAG, "aktivasi GAGAL: autentikasi sektor $sector ditolak")
            return false
        }

        val current = reader.readBlock(handle, MifareLayout.MAIN_VALUE_BLOCK)
        val macValid = ValueBlockCrc.verify(current, MifareLayout.MAIN_VALUE_BLOCK)
        val parsed = ValueBlock().parse(current)
        val belumDipakai = isUnusedValueBlock(current, parsed)
        val kosong = current.all { b -> b == 0xFF.toByte() }

        Log.i(
            TAG,
            "aktivasi: macValid=$macValid belumDipakai=$belumDipakai " +
                "kKosong=$kosong saldo=${parsed.balance} counter=${parsed.counter}",
        )

        // ⭐⭐⭐ Kartu SUDAH AKTIF ⇒ JANGAN tulis apa pun (idempoten).
        if (macValid && !belumDipakai) {
            Log.i(TAG, "aktivasi: kartu SUDAH AKTIF (MAC valid) — tidak ditulis")
            return true
        }

        // ⭐⭐⭐ Kartu MISTERIUS (MAC rusak, isi ≠ kosong) ⇒ GAGAL, jangan tulis.
        if (!macValid && !kosong) {
            Log.w(TAG, "aktivasi GAGAL: kartu misterius (MAC tidak valid, isi bukan kosong)")
            return false
        }

        // ⭐ Kartu belum aktif ⇒ tulis via NATIVE VENDOR (bukan `dc_write_hex`).
        val okNative = runCatching { nativePort.activateNative(handle.uidHex()) }
            .getOrElse {
                Log.e(TAG, "aktivasi GAGAL: native exception ${it.javaClass.simpleName}: ${it.message}")
                false
            }
        if (!okNative) {
            Log.w(TAG, "aktivasi GAGAL: native vendor menolak / gagal menulis")
            return false
        }

        // ⭐⭐⭐ READ-AFTER-WRITE — nilai yang ditulis native WAJIB diverifikasi.
        val after = nativePort.readValueBlock()
        if (after == null) {
            Log.w(TAG, "aktivasi GAGAL: value block tidak terbaca setelah native write")
            return false
        }
        if (!ValueBlockCrc.verify(after, MifareLayout.MAIN_VALUE_BLOCK)) {
            Log.w(TAG, "aktivasi GAGAL: MAC value block hasil native tidak valid")
            return false
        }
        Log.i(
            TAG,
            "aktivasi OK: native write terverifikasi, saldo=${ValueBlock().parse(after).balance}",
        )
        return true
    }

    /**
     * ⭐⭐⭐ KLASIFIKASI "BELUM PERNAH DIPAKAI".
     *
     * ⭐⭐⭐ BUKAN CUKUP LIHAT `counter == 0xFF`!
     *
     * Bukti keras (dump asli dua kartu, 5 & 10 Des 2026):
     * ```
     * venue CB77F59F pristine : 000000001F000000FFAFDFEF7DDF7AE4
     *   saldo=0  ATC=0x1F(31)  counter=0xFF  macPrev=AFDFEF  MAC=LE valid
     * kartu  2BD2FA9E pristine : 0000000000000000FFFFFFFFA56EE68C
     *   saldo=0  ATC=0         counter=0xFF  macPrev=FFFFFF  MAC=BE valid
     * ```
     * ⇒ **KEDUA** kartu punya `counter == 0xFF` dan `saldo == 0`, padahal
     * kartu venue **sudah pernah dipakai** (ATC=31, macPrev ≠ `FFFFFF`).
     * Jadi `counter == 0xFF` **BUKAN** penanda "belum pernah dipakai".
     *
     * ⭐ Penanda yang benar = **ATC == 0** (tidak ada transaksi sama sekali)
     * **DAN** MAC-prev masih `FFFFFF` (tidak ada riwayat MAC sebelumnya).
     * Plus `saldo == 0` (tidak ada uang pelanggan yang bisa hilang).
     */
    private fun isUnusedValueBlock(raw: ByteArray, parsed: ValueBlock): Boolean {
        if (raw.size != ValueBlockCrc.BLOCK_SIZE) return false

        // Kartu benar-benar kosong (semua 0xFF).
        if (raw.all { b -> b == 0xFF.toByte() }) return true

        // Saldo harus 0 — kalau ada uang di kartu, jangan disentuh.
        if (parsed.balance != 0) return false

        // ATC = 0 ⇒ belum ada transaksi sama sekali.
        if (parsed.atc != 0) return false

        // MAC-prev masih FFFFFF ⇒ belum ada riwayat MAC sebelumnya.
        val macPrev = parsed.previousMac
        if (!(macPrev[0] == 0xFF.toByte() && macPrev[1] == 0xFF.toByte() && macPrev[2] == 0xFF.toByte())) {
            return false
        }

        return true
    }

    private companion object {
        const val TAG = "NativeCardActivator"
    }
}
