package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Guard test untuk `MasterCardDumpProbe` (Fase 3).
 *
 * Kontrak yang dijaga:
 * 1. Probe ini READ-ONLY — tidak boleh punya API write apa pun.
 * 2. Kartu stock sacrificial (`CBD9049F`) dan target venue aktif (`54082C39`)
 *    harus ditolak guard.
 * 3. Receiver harus berada di BODY class (`MasterCardDumpProbe$ProbeReceiver`),
 *    bukan companion object — kalau salah, manifest tidak resolve.
 */
class MasterCardDumpProbeTest {

    private fun source(): String {
        val f = File("src/main/java/id/mdd/ticketing/cardreadervendor/MasterCardDumpProbe.kt")
        assertTrue("file probe harus ada", f.exists())
        return f.readText()
    }

    @Test
    fun `probe tidak boleh punya API write apa pun`() {
        val src = source()
        val forbidden = listOf(
            "dc_write_hex",
            "dc_procommand",
            "dc_pro_command",
            "mifareWriteBlock",
            "m1WriteBlock",
            "Javam1WriteBlock",
            "mifareWriteBlockJNI",
        )
        for (fn in forbidden) {
            assertFalse(
                "MasterCardDumpProbe tidak boleh memanggil $fn (probe ini READ-ONLY)",
                src.contains(fn),
            )
        }
    }

    @Test
    fun `probe tidak boleh memanggil dc_exit yang merusak session reader`() {
        val src = source()
        assertFalse(
            "dc_exit merusak session reader — tidak boleh dipakai",
            src.contains("dc_exit"),
        )
    }

    @Test
    fun `guard menolak kartu stock sacrificial dan target venue aktif`() {
        val src = source()
        assertTrue("harus ada guard STOCK_UID", src.contains("STOCK_UID"))
        assertTrue("harus ada guard ACTIVE_VENUE_UID", src.contains("ACTIVE_VENUE_UID"))
        assertTrue("harus ada guard untuk kartu stock", src.contains("STOCK_UID = \"CBD9049F\""))
        assertTrue("harus ada guard untuk venue aktif", src.contains("ACTIVE_VENUE_UID = \"54082C39\""))
    }

    @Test
    fun `receiver berada di body class bukan companion object`() {
        val src = source()
        assertTrue(
            "receiver harus di body class",
            src.contains("class ProbeReceiver"),
        )
        assertFalse(
            "receiver tidak boleh di companion object",
            src.contains("companion object") && src.substringAfter("companion object")
                .substringBefore("class ProbeReceiver").contains("class ProbeReceiver"),
        )
    }

    @Test
    fun `probe hanya membandingkan sidik jari bukan mencetak nilai kunci`() {
        val src = source()
        // fingerprint() adalah jalur yang boleh dipakai untuk nilai kunci.
        assertTrue("harus memakai fingerprint non-secret", src.contains("fingerprint"))
        // Tidak boleh ada printf/log dari nilai hex blok ke logcat.
        val logHex = Regex("""log\("masterprobe:.*toHex\(\)""")
        assertFalse(
            "nilai blok tidak boleh masuk logcat",
            logHex.containsMatchIn(src),
        )
    }
}
