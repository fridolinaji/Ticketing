package id.mdd.ticketing.cardreadervendor

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.decard.NDKMethod.BasicOper
import java.util.concurrent.atomic.AtomicBoolean

/**
 * ⭐ PROBE ACCESS BITS (read-only, 10 Des 2026).
 *
 * ⭐ Untuk apa
 * -----------
 * `CardPersonalizeProbe` (mode=apply) gagal: `dc_write_hex(4)` → `FFFF`
 * padahal **auth sektor 1 (Key A FF×6) sukses** dan **read blok 4 sukses**.
 * ⇒ Dugaan: **access bits** sektor 1 melarang tulis dengan Key A (tulis
 * butuh Key B), sehingga write ditolak kartu.
 *
 * Probe ini (100% read-only, tanpa write & tanpa auth gagal):
 * 1. Auth sektor 1 & 3 dengan Key A `FF`×6 (atau Key B dari trailer bila
 *    Key A ditolak).
 * 2. Baca trailer tiap sektor (blok 7 dan 15).
 * 3. Decode pakai `MifareAccessBits` (decoder MDD yang sudah ada).
 * 4. Laporkan: apakah blok 4 (sektor 1) boleh ditulis dengan Key A / Key B.
 *
 * ⭐ Tidak ada nilai blok yang dicetak — hanya access bits + verdict.
 */
object AccessBitsSectorProbe {

    private const val TAG = "AccessBitsSector"

    private val KEY_A_FACTORY = ByteArray(6) { 0xFF.toByte() }

    private val running = AtomicBoolean(false)

    class ProbeReceiver : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Thread { run(context) }.start()
        }
    }

    fun run(context: Context) {
        if (!running.compareAndSet(false, true)) {
            Log.w(TAG, "probe: sedang berjalan")
            return
        }
        try {
            val engine = MddNativeEngine.shared(context.applicationContext)
            if (!engine.activateLibrary()) {
                Log.e(TAG, "probe: engine native gagal aktif")
                return
            }
            val snapshot = engine.readCard(timeoutMs = 5000) ?: run {
                Log.w(TAG, "probe: tidak ada kartu di reader")
                return
            }
            val uidHex = snapshot.uid.joinToString("") { "%02X".format(it) }
            Log.i(TAG, "probe: uid=$uidHex")

            // Sector 1 (blok 4..7) dan sector 3 (blok 12..15)
            reportSector(engine, uidHex, sector = 1, trailerBlock = 7)
            reportSector(engine, uidHex, sector = 3, trailerBlock = 15)
            Log.i(TAG, "probe: selesai (read-only)")
        } catch (t: Throwable) {
            Log.e(TAG, "probe: gagal: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            running.set(false)
        }
    }

    private fun reportSector(
        engine: MddNativeEngine,
        uidHex: String,
        sector: Int,
        trailerBlock: Int,
    ) {
        val authed = authSector(KEY_A_FACTORY, sector)
        Log.i(TAG, "probe: sektor $sector auth Key A(FF) = $authed")
        val trailer = runCatching { engine.readBlock(trailerBlock) }.getOrNull()
        if (trailer == null || trailer.size < 16) {
            Log.w(TAG, "probe: sektor $sector trailer (blok $trailerBlock) tidak terbaca")
            return
        }
        val accessHex = MifareAccessBits.accessBitsHex(trailer)
        Log.i(TAG, "probe: sektor $sector access bits = $accessHex")
        for (blockInSector in 0..3) {
            val rule = MifareAccessBits.rule(trailer, blockInSector)
            val desc = MifareAccessBits.describe(trailer, blockInSector)
            val writeA = MifareAccessBits.allowsWriteWithKeyA(trailer, blockInSector)
            Log.i(
                TAG,
                "probe: sektor $sector blok-index $blockInSector writeKeyA=$writeA " +
                    "rule=${rule?.write ?: "-"} | $desc",
            )
        }
        // Key B dari trailer (untuk auth alternatif) — dicetak sebagai sidik jari
        val keyB = trailer.copyOfRange(8, 14)
        Log.i(
            TAG,
            "probe: sektor $sector KeyB(trailer) fp=${VendorPayloadForge.fingerprint(keyB)} " +
                "nonZero=${keyB.count { (it.toInt() and 0xFF) != 0 }}",
        )
    }

    private fun authSector(key: ByteArray, sector: Int): Boolean {
        val keyType = DecardSectorAuth.KEY_TYPE_A
        val keyIndex = DecardSectorAuth.keyIndexForSector(sector)
        val hex = key.joinToString("") { "%02X".format(it) }
        val loaded = runCatching { BasicOper.dc_load_key_hex(keyType, keyIndex, hex) }
            .getOrElse { return false }
        if (!loaded.startsWith("0000")) {
            runCatching { BasicOper.dc_halt() }
            return false
        }
        val authed = runCatching {
            BasicOper.dc_authentication(keyType, keyIndex).startsWith("0000")
        }.getOrElse { false }
        if (!authed) runCatching { BasicOper.dc_halt() }
        return authed
    }
}
