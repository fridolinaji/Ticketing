package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE v2 — SESI KARTU VENDOR (menggantikan probe lama yang crash).
 *
 * ⭐⭐⭐ APA YANG BERUBAH VS PROBE LAMA (Sesi C Tahap 2C, 4 Des 2026)
 * -----------------------------------------------------------
 * Probe lama (`VendorKeyProbe` versi sebelumnya) **crash** dengan:
 * ```
 * JNI GetIntArrayElements called with pending exception
 * java.lang.ArrayIndexOutOfBoundsException: length=16; index=268435455
 *   at utilsLib.ByteArrayToHexString(byte[]) (utilsLib.java:24)
 *   at dcard_d8_nDriver$1.m1Auth(byte, byte, byte[], byte[], int[]) (dcard_d8_nDriver.java:230)
 * ```
 *
 * **Akar cause (bukan speculate — sudah dibuktikan):**
 *
 * 1. Probe lama membuat **stack native kedua** (`nativeLib` + `mddMoneyLib`
 *    baru) sementara engine app sudah punya stack sendiri ⇒ dua konteks
 *    HAL & kunci native berebut state.
 * 2. Probe lama memanggil **`mddTicketingSetKey`** — method ini **tidak
 *    dipakai** pada alur ticketing vendor (corpus vendor tidak pernah
 *    memanggilnya). Memanggilnya dengan isi yang salah **merusak** state
 *    kunci native.
 * 3. Probe lama memanggil `mddTicketingIsMyCardJNI` / `mddTicketingActivate`
 *    **tanpa** `findCardJNI` ⇒ native tidak punya sesi kartu ⇒ kunci yang
 *    diteruskan ke Java kosong ⇒ `byte[]` dengan panjang sampah
 *    (`0x08000008`) ⇒ AIOOBE ⇒ karena exception masih pending, ART
 *    membatalkan proses.
 *
 * Bukti bahwa itu bukan "kartu tidak ada": direct poller membaca UID
 * `2BD2FA9E` dengan status `0000` berulang **pada saat crash terjadi**.
 *
 * ⭐⭐⭐ YANG DILAKUKAN PROBE v2
 * -----------------------------
 * 1. Pakai **engine app** (`MddNativeEngine`) ⇒ satu stack native per proses.
 * 2. Baca payload venue dari `files/vendor_dr.hex` (mode 600).
 * 3. Deteksi kartu lebih dulu (read-only) ⇒ kalau tidak ada, berhenti.
 * 4. Jalankan urutan vendor **persis** (lihat [VendorCardSession]):
 *    `setRandom` → `activateDebug` → `mddTicketingLoadKey` → `findCardJNI`
 *    → `mddTicketingActivate` → `mddTicketingValidateKeyJNI`.
 * 5. Kalau kunci kartu didapat ⇒ coba autentikasi sektor 3 (value block)
 *    dan baca blok 12 (**read-only**).
 *
 * ⭐⭐⭐ KEAMANAN
 * ------------
 * - Tidak ada nilai kunci yang dicetak — hanya panjang + sidik jari
 *   SHA-256 6 hex.
 * - **Tidak menulis** ke kartu: `mddTicketingActivate` di sini dipakai
 *   untuk *membaca* kunci kartu pada alur vendor resmi; tidak ada
 *   `dc_write_hex` di probe ini.
 * - Secret input dibaca dari storage privat app, tidak pernah dicetak.
 */
object VendorSessionProbe {

    private const val TAG = "VendorSessionProbe"

    /**
     * Panjang kunci kerja (working key) vendor — **16 byte**.
     *
     * Dibuktikan dari bytecode native `libmdd-lib.so`: `mddTicketingValidateKey`
     * mem-parse key ke buffer `mov w1, #0x10` dan membandingkannya dengan
     * `getWk()` (MDD_WK). Lihat `VendorCardSession.WORKING_KEY_LEN`.
     */
    private const val WORKING_KEY_LEN = 16

    /** Nama file payload terenkripsi di storage privat app. */
    private const val PAYLOAD_FILE = "vendor_dr.hex"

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
        // ── 1) Payload venue ──────────────────────────────────────────
        val f = File(app.filesDir, PAYLOAD_FILE)
        if (!f.exists()) {
            Log.e(TAG, "probe: file payload tidak ada: ${f.absolutePath}")
            return
        }
        val token = f.readText().trim()
        Log.i(TAG, "probe: payload terbaca, panjang hex=${token.length}")

        // ── 2) Engine app (SATU stack native) ─────────────────────────
        val engine = MddNativeEngine(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "probe: engine native gagal aktif")
            return
        }
        Log.i(TAG, "probe: engine aktif (satu stack native per proses)")

        // ── 3) Deteksi kartu (read-only) ──────────────────────────────
        //
        // ⚠️ `mddTicketingActivate` butuh kartu **yang terdeteksi native**.
        //    Kalau kartu tidak ada, jangan sentuh jalur native sama sekali.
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

        // ── 4) Sesi vendor (urutan vendor persis) ─────────────────────
        val result = engine.openVendorSession(token)
        if (!result.ok) {
            Log.e(TAG, "probe: sesi vendor GAGAL — ${result.error}")
            return
        }
        val key = result.cardKey
        if (key == null || key.size != WORKING_KEY_LEN) {
            Log.e(TAG, "probe: kunci kartu tidak valid (panjang=${key?.size})")
            return
        }
        Log.i(
            TAG,
            "probe: kunci kerja dari kartu: panjang=${key.size} fingerprint=${fingerprint(key)}",
        )

        // ── 5) Auth sektor + baca blok 12 (read-only) ────────────────
        //
        // Sektor 3 = blok 12..15 = value block ticketing (lihat
        // `Recon-Kartu-MIFARE-Format.md`).
        for (sector in intArrayOf(3, 0)) {
            val ok = engine.authenticateWithVendorKey(sector, key)
            Log.i(TAG, "probe: auth sektor $sector dengan kunci vendor -> $ok")
            if (!ok) continue

            val raw = runCatching { BasicOper.dc_read_hex(12) }.getOrNull()
            if (raw == null || !raw.startsWith("0000") || raw.length < 37) {
                Log.w(TAG, "probe: baca blok 12 gagal (respons tidak lengkap)")
                continue
            }
            val body = raw.substring(5)
            Log.i(TAG, "probe: blok 12 terbaca, panjang hex=${body.length}")
            classifyBlock12(body)
            break
        }

        // ⭐ Lepas kartu supaya reader normal untuk scan berikutnya.
        engine.releaseCard()
        Log.i(TAG, "probe: selesai, kartu dilepas")
    }

    /**
     * ⭐ Klasifikasi isi blok 12 **tanpa** mencetak isi/MAC kartu.
     *
     * Yang dicetak hanya bentuknya: kosong (`FF`) / berisi / byte non-FF.
     */
    private fun classifyBlock12(bodyHex: String) {
        val bytes = bodyHex.chunked(2)
            .filter { it.length == 2 }
            .mapNotNull { it.toIntOrNull(16) }
        if (bytes.isEmpty()) {
            Log.w(TAG, "probe: isi blok 12 tidak bisa diurai")
            return
        }
        val allFf = bytes.all { it == 0xFF }
        val nonFf = bytes.count { it != 0xFF }
        Log.i(
            TAG,
            "probe: klasifikasi blok 12 -> kosong=${allFf} byteNonFF=$nonFf " +
                "nilaiByte0=${bytes[0]} nilaiByte1=${bytes[1]}",
        )
        if (allFf) {
            Log.i(TAG, "probe: blok 12 KOSONG (semua FF) — kartu belum diaktivasi")
        } else {
            Log.i(TAG, "probe: blok 12 berisi data — kartu SUDAH punya value block")
        }
    }

    /**
     * Sidik jari non-reversible 6 hex (SHA-256).
     *
     * Nilai kunci tidak pernah dicetak — hanya sidik jarinya.
     */
    private fun fingerprint(data: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(data)
        return digest.take(3).joinToString("") { "%02X".format(it) }
    }
}
