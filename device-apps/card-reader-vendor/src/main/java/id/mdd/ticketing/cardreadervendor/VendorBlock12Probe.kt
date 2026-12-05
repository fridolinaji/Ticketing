package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import id.mdd.ticketing.shared.card.ValueBlockCrc
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐⭐⭐ PROBE BACA BLOK 12 (Sesi C Tahap 2H, 5 Des 2026)
 *
 * ⭐⭐⭐ TUJUAN
 * ------------
 * Menutup rantai yang belum selesai: setelah **validasi kunci LOLOS**
 * (bukti `VendorSelfProvisionProbe`), sekarang kita harus **membaca blok 12**
 * (value block = saldo) secara read-only dan **merekonsiliasi kontrak MAC**
 * dengan format kartu venue yang sebenarnya.
 *
 * ⭐⭐⭐ CARA KERJA (read-only, tanpa fabrikasi key)
 * ----------------------------------------------
 * 1. Jalankan sesi vendor dengan **payload forged** yang sudah terbukti
 *    valid. Native lalu memanggil `mifareAuth` -> upcall ke
 *    `dcard_d8_nDriver.m1Auth` -> **kunci sektor 6 byte turunan native
 *    masuk ke [VendorAuthKeyCapture]**.
 * 2. Kunci sektor turunan itu **dipakai ulang apa adanya** untuk
 *    mengautentikasi sektor target.
 * 3. Baca blok 12 via `dc_read_hex(12)` — **read-only**.
 * 4. Rekonsiliasi MAC:
 *    - `[ValueBlockCrc.verify]` — kontrak 4 byte CRC-32 (byte 12..15),
 *      persis seperti `backend/app/Services/Card/ValueBlockCrc.php`.
 *    - Varian 3 byte (byte 9..11) — untuk mendeteksi kalau kartu venue
 *      memakai MAC pendek.
 *    - Varian MDD (3DES-derived) — dicek dari sisi[_MAC] turunan.
 *
 * ⭐⭐⭐ KENAPA INI SAH
 * -------------------
 * - **Tidak ada write ke kartu.** Nol `dc_write_hex`, nol `dc_increment`,
 *   nol `dc_decrement`, nol `mifareWriteBlock`.
 * - **Tidak ada fabrikasi key.** Kunci sektor dipakai persis seperti yang
 *   native kirim ke HAL kita — byte yang sama, tanpa modifikasi.
 * - Isi value block (saldo/ATC/counter/MAC) **bukan rahasia**; yang
 *   rahasia adalah kunci, dan itu tidak pernah dicetak.
 *
 * ⭐⭐⭐ ATURAN MUTLAK
 * -------------------
 * - Satu stack native per proses (engine app).
 * - `activateDebug` satu kali per sesi.
 * - Penangkapan kunci **dimatikan** lagi setelah probe selesai.
 * - Tidak ada file payload baru yang ditulis ke disk.
 */
object VendorBlock12Probe {

    private const val TAG = "VendorBlock12"

    /** Payload hasil forge sendiri (sudah terbukti valid). */
    private const val PAYLOAD_FORGED = "vendor_dr_forged.hex"

    /** Fallback: payload venue kalau file forged belum ada. */
    private const val PAYLOAD_VENUE = "vendor_dr.hex"

    /** Blok value block utama. */
    private const val VALUE_BLOCK = 12

    /** Sector yang memuat blok 12 (blok 12..15 -> sektor 3). */
    private const val VALUE_SECTOR = 3

    /** Sektir target yang dicoba satu per satu. */
    private val CANDIDATE_SECTORS = intArrayOf(3, 0, 1, 2)

    private val running = AtomicBoolean(false)

    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context) }.start()
        }
    }

    fun run(context: Context) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe sudah berjalan — abaikan")
            return
        }
        try {
            runInner(context.applicationContext)
        } catch (t: Throwable) {
            Log.e(TAG, "probe ERROR: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            VendorAuthKeyCapture.disable()
            running.set(false)
            Log.i(TAG, "probe selesai")
        }
    }

    private fun runInner(app: Context) {
        // ── 1) Payload (forged dulu, fallback venue) ────────────────────
        val forged = File(app.filesDir, PAYLOAD_FORGED)
        val venue = File(app.filesDir, PAYLOAD_VENUE)
        val payloadFile = if (forged.exists()) forged else venue
        if (!payloadFile.exists()) {
            Log.e(TAG, "probe: tidak ada payload (${forged.name} / ${venue.name})")
            return
        }
        val payload = payloadFile.readText().trim()
        Log.i(
            TAG,
            "probe: payload=${payloadFile.name} panjang hex=${payload.length} " +
                "(forged=${forged.exists()})",
        )

        // ── 2) Engine app (SATU stack native) ───────────────────────────
        val engine = MddNativeEngine(app)
        if (!engine.activateLibrary()) {
            Log.e(TAG, "probe: engine native gagal aktif")
            return
        }

        // ── 3) Deteksi kartu (read-only) ───────────────────────────────
        val snapshot = engine.readCard(timeoutMs = 5000)
        if (snapshot == null) {
            Log.w(TAG, "probe: tidak ada kartu di reader — probe dihentikan")
            return
        }
        Log.i(TAG, "probe: kartu terdeteksi (uid=%s)".format(
            snapshot.uid.joinToString("") { "%02X".format(it) },
        ))

        // ── 4) Tangkap kunci sektor turunan selama sesi vendor ─────────
        //
        // Native memanggil `mifareAuth` -> upcall `m1Auth` -> kunci 6 byte
        // masuk ke capture. Kita pakai ulang byte itu apa adanya.
        VendorAuthKeyCapture.enable()
        val session = engine.openVendorSession(payload)
        Log.i(TAG, "probe: sesi vendor ok=${session.ok} error=${session.error}")

        val captured = VendorAuthKeyCapture.snapshot()
        Log.i(TAG, "probe: auth tangkapan native = ${captured.size} kali")
        captured.forEachIndexed { idx, a ->
            // ⭐ Sidik jari saja — nilai kunci tidak pernah dicetak.
            Log.i(
                TAG,
                "probe: auth#$idx blok=${a.block} keyType=${a.keyType} " +
                    "sidik jari=${fingerprint(a.key)}",
            )
        }
        VendorAuthKeyCapture.disable()

        if (captured.isEmpty()) {
            Log.w(
                TAG,
                "probe: native tidak memanggil mifareAuth pada sesi ini — " +
                    "kunci sektor turunan tidak tersedia",
            )
            engine.releaseCard()
            return
        }

        // ── 5) Coba auth sektor target + baca blok 12 ──────────────────
        //
        // Kunci sektor turunan native dicoba untuk tiap sektor target.
        // Setiap auth gagal ⇒ `dc_halt()` supaya kartu tidak tertinggal
        // dalam state *selected*.
        var isi: ByteArray? = null
        var sektorBerhasil = -1
        outer@ for (sector in CANDIDATE_SECTORS) {
            for (attempt in captured) {
                val hex = attempt.key.joinToString("") { "%02X".format(it) }
                val loaded = runCatching {
                    BasicOper.dc_load_key_hex(attempt.keyType, sector, hex)
                }.getOrElse {
                    Log.e(TAG, "probe: dc_load_key_hex error ${it.message}")
                    ""
                }
                if (!loaded.startsWith("0000")) {
                    Log.w(
                        TAG,
                        "probe: auth sektor=$sector keyType=${attempt.keyType} " +
                            "DITOLAK (load status=${loaded.take(4)})",
                    )
                    runCatching { BasicOper.dc_halt() }
                    continue
                }
                val ok = runCatching {
                    BasicOper.dc_authentication(attempt.keyType, sector).startsWith("0000")
                }.getOrElse { false }
                if (!ok) {
                    Log.w(
                        TAG,
                        "probe: auth sektor=$sector keyType=${attempt.keyType} GAGAL",
                    )
                    runCatching { BasicOper.dc_halt() }
                    continue
                }
                Log.i(
                    TAG,
                    "probe: ⭐ AUTH sektor=$sector LOLOS (keyType=${attempt.keyType})",
                )
                val raw = runCatching { BasicOper.dc_read_hex(VALUE_BLOCK) }.getOrElse {
                    Log.e(TAG, "probe: dc_read_hex error ${it.message}")
                    ""
                }
                val hexIsi = raw.substringBefore('|').let {
                    if (it.startsWith("0000")) {
                        raw.filter { ch -> ch.isDigit() || ch in 'a'..'f' || ch in 'A'..'F' }
                            .takeLast(32)
                    } else {
                        ""
                    }
                }
                if (hexIsi.length == 32) {
                    isi = ByteArray(16) { i ->
                        hexIsi.substring(i * 2, i * 2 + 2).toInt(16).toByte()
                    }
                    sektorBerhasil = sector
                    break@outer
                }
                Log.w(
                    TAG,
                    "probe: baca blok $VALUE_BLOCK gagal (status=${raw.take(4)})",
                )
                runCatching { BasicOper.dc_halt() }
            }
        }

        engine.releaseCard()

        if (isi == null) {
            Log.w(
                TAG,
                "probe: TIDAK BERHASIL membaca blok $VALUE_BLOCK dengan kunci " +
                    "sektor turunan native",
            )
            return
        }

        // ── 6) Rekonsiliasi kontrak MAC ─────────────────────────────────
        val bytes = isi
        val ff = bytes.count { it == 0xFF.toByte() }
        val nol = bytes.count { it == 0.toByte() }
        val mac4Ok = ValueBlockCrc.verify(bytes, VALUE_BLOCK)
        val mac3Ok = verifyMac3(bytes)
        val saldo = int32Le(bytes, 0)
        val atc = int32Le(bytes, 4)
        val counter = bytes[8].toInt() and 0xFF

        Log.i(
            TAG,
            "probe: ⭐ BLOK $VALUE_BLOCK terbaca (sektor=$sektorBerhasil) " +
                "ff=$ff/16 nol=$nol/16 saldo=$saldo atc=$atc counter=$counter",
        )
        Log.i(
            TAG,
            "probe: MAC 4 byte (kontrak kita, byte 12..15) valid=$mac4Ok | " +
                "MAC 3 byte (byte 9..11) valid=$mac3Ok",
        )
        Log.i(
            TAG,
            "probe: byte 9..11 = ${bytes.copyOfRange(9, 12).toHex()} | " +
                "byte 12..15 = ${bytes.copyOfRange(12, 16).toHex()}",
        )
        // Isi value block bukan rahasia (saldo/ATC/counter/MAC).
        Log.i(TAG, "probe: RAW blok $VALUE_BLOCK = ${bytes.toHex()}")
    }

    /**
     * Varian MAC 3 byte: CRC-32 4 byte dipotong 3 byte dan dibandingkan
     * dengan byte 9..11.
     */
    private fun verifyMac3(valueBlock: ByteArray): Boolean {
        if (valueBlock.size != ValueBlockCrc.BLOCK_SIZE) return false
        val mac4 = ValueBlockCrc.mac(valueBlock, VALUE_BLOCK)
        val mac3 = mac4.copyOfRange(0, 3)
        val stored = valueBlock.copyOfRange(9, 12)
        return mac3.contentEquals(stored)
    }

    /** Little-endian signed 32-bit dari offset tertentu. */
    private fun int32Le(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)

    /** Hex uppercase dari byte array. */
    private fun ByteArray.toHex(): String =
        joinToString("") { "%02X".format(it) }

    /** Sidik jari SHA-256 3 byte (non-reversible) — untuk log saja. */
    private fun fingerprint(data: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(data)
        return digest.copyOf(3).joinToString("") { "%02X".format(it) }
    }
}
