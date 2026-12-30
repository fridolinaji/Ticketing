package id.mdd.ticketing.bridge

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.MessageDigest

/**
 * ⭐ F6.10 — **GUARDRAIL**: kode yang sudah terverifikasi tidak boleh berubah
 * tanpa SADARIAN eksplisit.
 *
 * Berkas berikut **sudah diverifikasi** (teruji & dipakai logika kartu asli):
 *  - `shared/card/…` — logika kartu (value block, MAC/CRC, counter, read-after-write)
 *  - `shared/crypto/TripleDes.kt` — 3DES (kontrak wire ke device)
 *  - `gate/hardware/GateBarrierProtocol.kt` — protokol gerbang
 *
 * ⭐ Bridge **memakai ulang** berkas-berkas itu (tidak menulis ulang). Kalau
 *   salah satunya berubah, test ini gagal → perubahan harus ditinjau &
 *   di consciously diperbarui (checksum ikut diperbarui saat itu).
 */
class SharedCodeIntegrityTest {

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun deviceAppsRoot(): File {
        // Working directory test Gradle = folder modul `bridge`.
        val candidates = listOf(File("../"), File("../../"), File("."))

        return candidates.firstOrNull { File(it, "shared/src/main/java").isDirectory }
            ?: error("Tidak menemukan root device-apps dari ${File(".").absolutePath}")
    }

    @Test
    fun `berkas terverifikasi tidak berubah`() {
        val root = deviceAppsRoot()

        val expected = mapOf(
            "shared/src/main/java/id/mdd/ticketing/shared/card/CardKeys.kt" to
                "522056ac656f6f91c2ccb1e6c49fc77d15be065ac6865e61bc5913297325a59e",
            // ⭐ Diperbarui 25 Nov 2026 — T-7: `INSUFFICIENT_FUND` 4106 → 4099
            //   (kode vendor + PHP), supaya server mengenali "saldo tidak cukup".
            //   ⭐⭐⭐ Diperbarui 4 Des 2026 — Sesi C Tahap 2B (lanjutan).
            //   Ditambah satu method baru: `release(handle)` — melepas kartu
            //   dari reader (`dc_halt` + `dc_reset`) setelah operasi kartu
            //   GAGAL. Tanpa itu kartu tertinggal *selected* ⇒ anti-collision
            //   selalu `1003` ⇒ reader macet (gejala lapangan 4 Des 2026).
            //   Default = no-op ⇒ test double tidak berubah.
            "shared/src/main/java/id/mdd/ticketing/shared/card/CardReader.kt" to
                // ⭐⭐⭐ Diperbarui 28 Des 2026 — fix pembacaan kartu Gate.
                //   Ditambah **satu blok factory** saja:
                //   `CardException.readerNotReady()` / `readTimeout()` /
                //   `readerBusy()` ⇒ 3 penyebab kegagalan reader punya
                //   kode & pesan sendiri (65485 / 65486 / 65487) —
                //   sebelumnya semua dipaksa jadi "kartu tidak ditemukan".
                //   TIDAK ada logika baca/tulis kartu yang berubah.
                "4d5910aea08945f323e67643c3d83c94e10705075ded3ec7cd81bbbd0d698cac",
            // ⭐ Diperbarui 25 Nov 2026 — T-4: `block` diteruskan ke
            //   `signedWithCounter()` + parameter `block` di readBalance/topUp/deduct.
            //
            // ⭐⭐⭐ Diperbarui 4 Des 2026 — Sesi C Tahap 2B (BUG-1 "notif gagal").
            //   Perubahan **ADITIF SAJA**: satu method baru
            //   `detectCard(timeoutMs)` — mencari UID SAJA, tanpa autentikasi
            //   dan tanpa verifikasi MAC value block.
            //   TIDAK ada logika `readBalance`/`topUp`/`deduct` yang berubah.
            //
            // ⭐⭐⭐ Diperbarui 4 Des 2026 — Sesi C Tahap 2B (lanjutan).
            //   Kontrak `withExclusiveAccess()` (rangkaian kartu atomik)
            //   ditambahkan ke interface `CardReader` — dipakai engine
            //   produksi supaya poller tidak menyela di tengah
            //   `detect → activate → read`.
            //
            //   ⚠️ Kenapa perlu: alur registrasi kartu tadinya memanggil
            //   `read()` DULU ⇒ verifikasi MAC pada kartu yang BELUM
            //   diaktivasi gagal ⇒ "notif gagal" ⇒ aktivasi tidak pernah
            //   dijalankan. Vendor (`MifareTicketing.activateLibrary`) juga
            //   begini: `findCard` → `mddTicketingActivate` → baca value block.
            //   Cover oleh `LoketCardCoordinatorTest` ("kartu belum
            //   diaktivasi MAC rusak, aktivasi tetap dijalankan").
            //
            // ⭐⭐⭐ Diperbarui 4 Des 2026 — Sesi C Tahap 2B (lanjutan).
            //   `withExclusiveAccess()` kini dipakai juga oleh
            //   `detectCard()` dan `topUp()`/`deduct()` sudah atomik.
            //   Rantai `detect → activate → read` dijalankan sebagai SATU
            //   rangkaian ⇒ poller (±400 ms) tidak bisa menyela dan
            //   melepas kartu (`dc_reset`) di tengah aktivasi.
            //   Logika MAC/counter/read-after-write TIDAK berubah.
            "shared/src/main/java/id/mdd/ticketing/shared/card/MifareCardSession.kt" to
                "fd93c2e6f7bb8bb617ab1514848a53b1dcdee0e3244a3322075e21c201f5e672",
            "shared/src/main/java/id/mdd/ticketing/shared/card/MifareLayout.kt" to
                "a5a1b31e6e22307531ef1b007382653f4a4fd3c16fc79c3df952bd115db4d27b",
            "shared/src/main/java/id/mdd/ticketing/shared/card/ValueBlock.kt" to
                "e931f38c68272ee2886e3c7afc328aea9691a071873e11ad26c9a0376a317e16",
            // ⭐ Diperbarui 25 Nov 2026 — T-5 (crc32Seeded unsigned/Long) +
            //   T-6 (verify constant-time).
            //
            // ⭐⭐⭐ Diperbarui 10 Des 2026 — Task 4 "registrasi kartu via UI".
            //   `verify()` kini MENERIMA MAC big-endian (selain little-endian).
            //
            //   ⚠️ Kenapa: kartu ber-persona vendor (uid `2BD2FA9E`) menyimpan
            //   MAC **big-endian**:
            //   ```
            //   S03 B12   0000000000000000FFFFFFFFA56EE68C
            //   ```
            //   blk[0..11] = 00 x8 + FF x4, counter = 0xFF ⇒ seed = 0 ⇒
            //   crc32(seed=0, blk[0..11]) = 0xA56EE68C, disimpan big-endian
            //   (A5 6E E6 8C). Dulu hanya little-endian yang diterima ⇒
            //   kartu vendor terbaca "MAC tidak valid" ⇒ `ValueBlockActivator`
            //   menolaknya ⇒ **registrasi kartu via UI gagal total**.
            //
            //   ⭐ Yang TIDAK berubah: ALGORITMA CRC-32 (zlib/ISO-HDLC, poly
            //   0xEDB88320), seed = counter blok 12, area tercakup 12 byte
            //   [0..11], `mac()`/`withMac()` (TULISAN) tetap little-endian,
            //   dan `crc32Seeded()` tetap sama. Hanya **penerimaan** saat
            //   baca yang jadi dua konvensi. Perbandingan tetap
            //   constant-time.
            //   Cover oleh `ValueBlockCrcTest` ("verify menerima MAC
            //   big-endian" + "verify tetap menolak MAC ngawur").
            "shared/src/main/java/id/mdd/ticketing/shared/card/ValueBlockCrc.kt" to
                "9aff30966a5390411f5bd448e75ff056e884fa4670643419309b6268f9f8cd95",
            "shared/src/main/java/id/mdd/ticketing/shared/crypto/TripleDes.kt" to
                "bd763f570c5bdf1d19e391c2ef42639c8e81a2920b3e85e56a2efe3059277bc1",
            // ⭐⭐⭐ Diperbarui 30 Des 2026 — **ROOT CAUSE PALANG GATE P18Q**.
            //
            //   Bukti (device asli, Decard P18Q, via ADB over TCP):
            //     printf '*OUT1ON#'  >&3 ; cat <&3  ->  *out1onok#
            //     printf '*OUT1OFF#' >&3 ; cat <&3  ->  *out1offok#
            //     printf '*TRIG1#'  >&3 ; cat <&3  ->  *trig1ok#
            //
            //   Parser lama mengira responsnya `OUTPUT ON OK` / `OUTPUT OFF OK`
            //   / `TRIGGER OK` ⇒ **TIDAK PERNAH COCOK** ⇒ probe selalu gagal ⇒
            //   tak ada kandidat transport ⇒ palang tak pernah dibuka ⇒
            //   saldo rollback (audit `176`–`180` semua FAILED).
            //
            //   Yang BERUBAH:
            //   1. `successToken()` / `tokens()` / `matchesCommand()` —
            //      pencocokan respons **mengikuti format board ASLI**
            //      (lowercase, `#`-terminated, **memuat nomor channel**).
            //   2. `matchesCommand()` **memverifikasi channel** ⇒ jawaban
            //      channel lain dihitung GAGAL (fail-closed).
            //   3. `isSuccess()` tetap menerima format lama (kompatibilitas).
            //   4. `channelFromResponse()` kini bisa membaca channel dari
            //      format board.
            //
            //   Yang TIDAK berubah: kontrak **perintah** (`*OUT{n}ON#`,
            //   `*OUT{n}OFF#`, `*TRIG{n}#`), baud **9600**, port **/dev/ttyS2**,
            //   `CHANNEL_COUNT`, dan sifat fail-closed.
            //
            //   Cover oleh `GateBarrierProtocolTest` (7 test baru yang
            //   mengunci respons terukur dari device asli).
            "shared/src/main/java/id/mdd/ticketing/gate/hardware/GateBarrierProtocol.kt" to
                "dea8ae8623715b60bbca59d402646f506247326cf90b62694c011b018b160639",
            // ⭐ Ditambahkan 25 Nov 2026 — F8.1. `CardService` memuat cek
            //   UID (`assertUidMatches`) yang mencegah top-up/potong kartu
            //   orang lain saat antrean ⇒ wajib tamper-proof.
            //
            // ⭐ Diperbarui 1 Des 2026 — F8.2e: **BUG FIX top-up kartu salah**.
            //   `topUp()` tadinya menulis value block DULU, baru memeriksa
            //   UID SETELAH-nya ⇒ kalau kartu yang tertukar ter-tap, saldo
            //   sudah masuk ke kartu yang salah DAN hilang dari kartu yang
            //   benar. Dokumentasi method sudah promise "DITOLAK sebelum
            //   menulis", tapi kodenya tidak sesuai.
            //   Perbaikan: baca + cocokkan UID **sebelum** tulis (cek ulang
            //   sesudahnya tetap dijaga). Cover oleh
            //   `LoketCardCoordinatorTest` ("UID tidak cocok ditolak sebelum
            //   menulis").
            //
            // ⭐⭐⭐ Diperbarui 4 Des 2026 — Sesi C Tahap 2B (BUG-1 "notif gagal").
            //   Perubahan **ADITIF SAJA**: satu method baru
            //   `detectCard(timeoutMs)` — pass-through ke
            //   `MifareCardSession.detectCard()`. TIDAK ada logika
            //   `read`/`topUp`/`deduct`/`assertUidMatches` yang berubah.
            //   Alasan & cover: lihat entri `MifareCardSession.kt` di atas.
            //
            // ⭐⭐⭐ Diperbarui 4 Des 2026 — Sesi C Tahap 2B (lanjutan).
            //   Perubahan **ADITIF SAJA**: satu property baru
            //   `activator: CardActivator` (= `ValueBlockActivator`) —
            //   aktivasi kartu lewat jalur internal (tulis value block awal
            //   yang valid), bukan vendor JNI `mddTicketingActivate` yang
            //   butuh hierarki kunci vendor (MK/MC/WK) yang tidak tersedia.
            //   TIDAK ada logika `read`/`topUp`/`deduct`/`assertUidMatches`
            //   yang berubah. Cover oleh `ValueBlockActivatorTest`.
            //
            // ⭐⭐⭐ Diperbarui 9 Des 2026 — Sesi C Tahap 8 (top-up native).
            //   Perubahan **SEMANTIK GATE**, bukan logika nilai:
            //   validasi kunci (`mddTicketingValidateKeyJNI`) TIDAK lagi
            //   menjadi syarat sebelum menulis kartu.
            //   Bukti lapangan (kartu venue `CB77F59F`, 9 Des 2026):
            //     `mddTicketingValidateKeyJNI -> false` tetapi native top-up
            //     `ok=true status=0x0000` — jadi `validateKey` memang bukan
            //     gate top-up (kontrak vendor `topupBalanceCardTask` tidak
            //     pernah memanggilnya).
            //   Yang TIDAK berubah: fail-closed. Sesi native wajib `ok=true`,
            //   `topUpWithOutcome().ok` wajib true, mismatch saldo tetap
            //   dilempar ⇒ tidak ada credit server tanpa write fisik sukses.
            //   Cover oleh `CardServiceNativeTopUpTest`.
            // ⭐⭐⭐ Diperbarui 10 Des 2026 — Task 8 (aktivasi kartu native).
            //   Perubahan **ADITIF + 1 PERILAKU**:
            //   1. `CardService` kini menerima `nativeActivationPort` (opsional).
            //   2. `activator` memakai **NativeCardActivator** kalau port
            //      native tersedia; kalau tidak ⇒ fallback
            //      `ValueBlockActivator` (internal). TIDAK ada logika
            //      value block / MAC / top-up / deduct yang berubah.
            //   Alasan: penulisan value block blok 12 lewat `dc_write_hex`
            //   **terbukti GAGAL `FFFF` di SEMUA kartu** (termasuk kartu venue
            //   `CB77F59F` yang top-up native-nya berhasil) ⇒ aktivasi WAJIB
            //   lewat native vendor (`mddTicketingSetPerso`).
            //   Fail-closed TIDAK berubah: aktivasi gagal ⇒ registrasi
            //   tidak lanjut ke server.
            //   Cover oleh `NativeCardActivatorTest` + `LoketNativeActivationTest`.
            // ⭐⭐⭐ Diperbarui 16 Des 2026 — Fase 2 "fungsi deduct gate".
            //   `CardService.deduct()` sekarang **dual-path**, parity dengan
            //   `topUp()`:
            //   - **native** (`mddTicketingDeductJNI`) ⇒ jalur utama;
            //   - **DECARD** (lama) ⇒ fallback kalau engine/payload absen.
            //
            //   ⭐ Kenapa wajib: penulisan value block lewat `dc_write_hex`
            //     **terbukti GAGAL `FFFF` di SEMUA kartu** — termasuk kartu
            //     venue yang top-up native-nya **berhasil** (`0x9000`).
            //     Jadi jalur DECARD untuk deduct **tidak pernah benar-benar
            //     memotong saldo** ⇒ gerbang membuka palang tanpa potong.
            //
            //   ⭐ Fail-closed: vendor TIDAK memverifikasi saldo potong
            //     (`MifareTicketingV2.deductBalanceCardTask` cuma menulis
            //     `lastCard.setBalance(iArr2[0])`). Jadi kita cek sendiri:
            //     `saldo_sebelum - amount == saldo_sesudah` ⇒ kalau tidak
            //     sama, `CardException` (palang TIDAK boleh terbuka).
            //
            //   ⭐ Perbaikan parity (bug F8.2e): `deductDecard` kini cek UID
            //     **SEBELUM** memotong — sebelumnya cek AFTER, jadi kartu
            //     tertukar sempat kehilangan saldo.
            //
            //   ⭐ TIDAK ada perubahan pada: `read()`, `topUp()`,
            //     `topUpDecard()`, `topUpNative()`, `activator`, `detectCard()`,
            //     dan seluruh logika value block/MAC/counter.
            //     Cover oleh `CardServiceNativeDeductTest` (11 test).
            "bridge/src/main/java/id/mdd/ticketing/bridge/card/CardService.kt" to
                "97e6d3b9d27bc65190a9d3802d396977aaeaf41bcca151a49ee51a1ef219e6f5",
            // ⭐ Ditambahkan 25 Nov 2026 — F8.1. `CardGateFlow` memuat aturan
            //   "palang hanya boleh dibuka setelah deduct sukses" ⇒ wajib
            //   tamper-proof.
            // ⭐⭐⭐ Diperbarui 2 Des 2026 — Sesi B (fail-closed kunci perangkat).
//   Perubahan **ADITIF SAJA**: satu konstanta enum baru
//   `CardStage.DEVICE_KEY` (+ KDoc-nya). TIDAK ada logika yang
//   berubah — `canOpenBarrier`, `onCardRead`, `onDeductSuccess`,
//   `onBarrierFailed`, `onRollbackSuccess` semuanya utuh.
//   Dipakai `GateCardCoordinator` untuk menolak tap saat parity
//   device<->server belum terbukti. Cover oleh
//   `GateCardCoordinatorTest` ("kunci perangkat belum terverifikasi -
//   tap ditolak, kartu TIDAK disentuh").
            "gate/src/main/java/id/mdd/ticketing/gate/domain/CardGateFlow.kt" to
                "103d860f452312f6196ed31ca0dedf5a30b5f3d7b835f692d30630180483da2a",
        )

        val problems = mutableListOf<String>()

        expected.forEach { (relative, checksum) ->
            val file = File(root, relative)

            if (!file.isFile) {
                problems.add("$relative — berkas hilang")
                return@forEach
            }

            val actual = sha256(file)
            if (actual != checksum) {
                problems.add("$relative — checksum berubah (dulu $checksum, sekarang $actual)")
            }
        }

        assertTrue(
            "Berkas terverifikasi berubah:\n" + problems.joinToString("\n"),
            problems.isEmpty(),
        )
    }
}
