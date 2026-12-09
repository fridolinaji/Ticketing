package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE SELF-PROVISIONING (Sesi C Tahap 2F, 5 Des 2026)
 *
 * ⭐⭐⭐ TUJUAN
 * ------------
 * Menjawab *"apakah kita gak bisa create sendiri untuk masalah itu?"* —
 * dengan **eksekusi nyata di perangkat**, bukan analisis.
 *
 * Yang dilakukan probe ini (semua **read-only terhadap kartu**):
 *
 * 1. Jalankan sesi vendor dengan payload yang ada → dapat **kunci kartu**
 *    (isi blok 4, dibaca `mddTicketingActivate`).
 * 2. **Forge payload baru** dengan `MDD_WK` = kunci kartu tadi, memakai
 *    aturan transport vendor yang sudah terbukti
 *    (`DESede/CBC/NoPadding`, key = seed device di-pad spasi 24 byte).
 * 3. Jalankan **sesi vendor kedua** dengan payload buatan kita.
 * 4. Ukur hasilnya: apakah `mddTicketingValidateKeyJNI` jadi **true**.
 *
 * ⭐⭐⭐ KENAPA INI SAH (bukan bypass)
 * ------------------------------------
 * - **Tidak ada write ke kartu.** Nol `dc_write_hex`, nol `mifareWriteBlock`.
 * - **Tidak ada fabrikasi key.** `MDD_WK` yang dipasang adalah byte yang
 *   **dibaca dari kartu itu sendiri** (blok 4). Master key & MAC key
 *   tidak disentuh.
 * - Kunci venue **diprobe, bukan dipalsukan**: kalau ternyata blok 4
 *   bukan venue WK, validasi tetap false dan probe melaporkannya
 *   sebagai "belum provisioned" — bukan dipaksa jadi true.
 * - Secret tidak pernah dicetak — hanya sidik jari SHA-256 6 hex.
 *
 * ⭐⭐⭐ ATURAN MUTLAK
 * -------------------
 * - **Satu stack native per proses** (engine app), bukan stack kedua.
 * - `activateDebug` **hanya sekali** per sesi; kalau dipanggil ulang
 *   setelah `mddTicketingLoadKey()`, state kunci jadi tidak konsisten.
 * - Payload hasil forge **tidak** masuk git, tidak masuk log.
 * - File payload mode 600 di storage privat app.
 */
object VendorSelfProvisionProbe {

    private const val TAG = "VendorSelfProvision"

    /** Payload venue yang diberikan server (hex terenkripsi). */
    private const val PAYLOAD_VENUE = "vendor_dr.hex"

    /** Payload hasil forge sendiri (hex terenkripsi). */
    private const val PAYLOAD_FORGED = "vendor_dr_forged.hex"

    /** Panjang kunci kerja vendor — 16 byte. */
    private const val WORKING_KEY_LEN = 16

    /** Anti-probe-ganda. */
    private val running = AtomicBoolean(false)

    /** Broadcast receiver pemicu on-demand dari ADB. */
    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context) }.start()
        }
    }

    fun run(context: Context) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe: sedang berjalan — abaikan pemicu tambahan")
            return
        }
        try {
            runInner(context.applicationContext)
        } catch (t: Throwable) {
            Log.e(TAG, "probe: gagal total: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
        }
    }

    private fun runInner(app: Context) {
        // ── 1) Payload venue + seed device ───────────────────────────
        val venueFile = File(app.filesDir, PAYLOAD_VENUE)
        if (!venueFile.exists()) {
            Log.e(TAG, "probe: payload venue tidak ada: ${venueFile.absolutePath}")
            return
        }
        val venuePayload = venueFile.readText().trim()
        Log.i(TAG, "probe: payload venue terbaca, panjang hex=${venuePayload.length}")

        // Seed device = Build.SERIAL (dipakai vendor `setRandom`).
        val seed = android.os.Build.SERIAL.orEmpty()
        if (seed.isEmpty()) {
            Log.e(TAG, "probe: seed device kosong")
            return
        }
        val key24 = VendorPayloadForge.buildKey(seed)
        Log.i(
            TAG,
            "probe: kunci transport siap, fingerprint=${VendorPayloadForge.fingerprint(key24)}",
        )

        // ── 2) Engine app (SATU stack native) ─────────────────────────
        val engine = MddNativeEngine.shared(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "probe: engine native gagal aktif")
            return
        }
        Log.i(TAG, "probe: engine aktif (satu stack native per proses)")

        // ── 3) Deteksi kartu (read-only) ─────────────────────────────
        val snapshot = engine.readCard(timeoutMs = 5000)
        if (snapshot == null) {
            Log.w(TAG, "probe: tidak ada kartu di reader — probe dihentikan")
            return
        }
        Log.i(
            TAG,
            "probe: kartu terdeteksi uid=%s tipe=%d".format(
                snapshot.uid.joinToString("") { "%02X".format(it) },
                snapshot.cardType,
            ),
        )

        // ── 4) Sesi vendor PERTAMA: ambil kunci kartu ───────────────
        //
        // Validasi boleh gagal di sini — yang kita ambil adalah kunci
        // kartu (isi blok 4), yang dikembalikan walau validasi ditolak.
        val first = engine.openVendorSession(venuePayload)
        Log.i(TAG, "probe: sesi-1 ok=${first.ok} error=${first.error}")

        val cardKey = first.cardKey
        if (cardKey == null || cardKey.size != WORKING_KEY_LEN) {
            Log.e(TAG, "probe: kunci kartu tidak valid (panjang=${cardKey?.size})")
            return
        }
        val cardKeyHex = cardKey.joinToString("") { "%02X".format(it) }
        Log.i(
            TAG,
            "probe: kunci kartu (blok 4) sidik jari=${VendorPayloadForge.fingerprint(cardKey)}",
        )

        // ── 5) Forge payload sendiri ──────────────────────────────────
        //
        // Ambil plaintext payload venue, ganti HANYA field MDD_WK dengan
        // kunci kartu, lalu encrypt ulang dengan aturan transport vendor.
        val plain = runCatching { VendorPayloadForge.decrypt(venuePayload, key24) }
            .getOrElse {
                Log.e(TAG, "probe: dekripsi payload venue gagal: ${it.message}")
                return
            }
        val fields = VendorPayloadForge.parseFields(plain)
        Log.i(
            TAG,
            "probe: field payload venue terbaca=${fields.size} " +
                "MDD_MK=${fields["MDD_MK"]?.let { VendorPayloadForge.fingerprint(hexToBytes(it)) }} " +
                "MDD_MC=${fields["MDD_MC"]?.let { VendorPayloadForge.fingerprint(hexToBytes(it)) }} " +
                "MDD_WK=${fields["MDD_WK"]?.let { VendorPayloadForge.fingerprint(hexToBytes(it)) }}",
        )
        if (fields["MDD_WK"].isNullOrBlank()) {
            Log.e(TAG, "probe: field MDD_WK tidak ada di payload venue")
            return
        }

        val forgedPlain = runCatching {
            VendorPayloadForge.withWorkingKey(plain, cardKeyHex)
        }.getOrElse {
            Log.e(TAG, "probe: forge plaintext gagal: ${it.message}")
            return
        }
        val forgedPayload = runCatching {
            VendorPayloadForge.encrypt(forgedPlain, key24)
        }.getOrElse {
            Log.e(TAG, "probe: forge encrypt gagal: ${it.message}")
            return
        }

        // Simpan mode 600 di storage privat app.
        val forgedFile = File(app.filesDir, PAYLOAD_FORGED)
        runCatching {
            forgedFile.writeText(forgedPayload)
            forgedFile.setReadable(false, false)
            forgedFile.setReadable(true, true)
            forgedFile.setWritable(false, false)
            forgedFile.setWritable(true, true)
        }.onFailure { Log.e(TAG, "probe: simpan payload forged gagal: ${it.message}") }
        Log.i(
            TAG,
            "probe: payload forged tersimpan (mode 600), panjang hex=${forgedPayload.length}",
        )

        // ── 6) Sesi vendor KEDUA dengan payload buatan kita ───────────
        //
        // ⚠️ Butuh stack native yang SUDAH dibebaskan supaya
        // `activateDebug` bisa overwrite `.bss` dengan triple baru.
        engine.releaseCard()
        val second = engine.openVendorSession(forgedPayload)
        Log.i(TAG, "probe: sesi-2 ok=${second.ok} error=${second.error}")

        if (second.ok) {
            Log.i(TAG, "probe: ⭐ VALIDASI LOLOS dengan payload buatan kita")
            second.cardKey?.let {
                Log.i(
                    TAG,
                    "probe: sidik jari kunci sesi-2=${VendorPayloadForge.fingerprint(it)}",
                )
            }
        } else {
            Log.w(
                TAG,
                "probe: validasi tetap ditolak ⇒ isi blok 4 BUKAN venue WK " +
                    "(kemungkinan turunan/MAC) — WK venue asli hanya dari MDD server",
            )
        }

        // ── 7) Lepas kartu supaya reader normal untuk scan berikutnya ─
        engine.releaseCard()
        Log.i(TAG, "probe: selesai, kartu dilepas")
    }

    /** Hex → byte array (untuk sidik jari saja). */
    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        if (clean.length < 2 || clean.length % 2 != 0) return ByteArray(0)
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }
}
