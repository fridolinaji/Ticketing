package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ F8.2d — Guardrail anti-dialog-berulang saat reader DECARD re-enumerate.
 *
 * ## Masalah yang dipancing (D2 Mini, 30 Nov 2026)
 *
 * Reader DECARD melakukan **USB re-enumerate** tiap ±74 detik:
 * ```
 * 11:39:20  /dev/bus/usb/001/006   re-attach → minta izin
 * 11:40:34  /dev/bus/usb/001/007   re-attach → minta izin
 * 11:41:48  /dev/bus/usb/001/008   re-attach → granted=true
 * 11:43:02  /dev/bus/usb/001/009   re-attach → minta izin
 * 11:43:21  /dev/bus/usb/001/009                    granted=true
 * 11:44:16  /dev/bus/usb/001/010   re-attach → minta izin
 * ```
 *
 * Setiap re-enumerate = **device path baru**. Permission Android terikat ke path,
 * jadi grant lama jadi basi ⇒ tanpa penanganan khusus, app meminta izin lagi
 * ⇒ **dialog "Allow" muncul terus-menerus** ⇒ operator tidak bisa pakai app.
 *
 * ## Kenapa "Always allow" TIDAK menyelesaikan
 *
 * `Device preferences` (auto-grant) **hanya berlaku pada saat attach pertama**.
 * Path baru = instance baru ⇒ grant lama tidak ikut ⇒ tetap perlu request.
 * Tapi **request tidak harus menghasilkan dialog** — asalkan app还记得 bahwa
 * operator **sudah pernah menyetujui** reader ini.
 *
 * ## Aturan yang diuji di sini (SEMUA tanpa Android — pure function)
 *
 * 1. **Sudah ada permission** untuk device ⇒ jangan minta lagi (dialog = tidak perlu).
 * 2. **Sudah pernah disetujui operator** untuk reader ini (device yang sama
 *    secara fisik) ⇒ **jangan minta lagi** — otomatis buka, jangan ganggu operator.
 * 3. **Belum pernah disetujui** ⇒ memang harus minta (dialog pertama = wajar).
 * 4. Device **bukan** reader kita ⇒ jangan sentuh sama sekali.
 * 5. Kalau user **menolak** ⇒ boleh minta lagi di attach berikutnya
 *    (operator mungkin salah ketuk / berubah pikiran).
 */
class UsbPermissionPolicyTest {

    // ── Helper: policy yang diuji ─────────────────────────────────────────────

    private fun decide(
        hasPermissionNow: Boolean,
        isOurReader: Boolean,
        operatorApprovedBefore: Boolean,
        lastRequestWasDenied: Boolean,
    ): UsbPermissionPolicy.Decision = UsbPermissionPolicy.decide(
        hasPermissionNow = hasPermissionNow,
        isOurReader = isOurReader,
        operatorApprovedBefore = operatorApprovedBefore,
        lastRequestWasDenied = lastRequestWasDenied,
    )

    // ── 1. Permission sudah ada → jangan minta ───────────────────────────────

    @Test
    fun `permission sudah ada tidak boleh minta lagi`() {
        val d = decide(
            hasPermissionNow = true,
            isOurReader = true,
            operatorApprovedBefore = false,
            lastRequestWasDenied = false,
        )
        assertEquals(UsbPermissionPolicy.Decision.USE_EXISTING_PERMISSION, d)
    }

    // ── 2. Sudah pernah disetujui (path baru) → JANGAN minta lagi ────────────

    @Test
    fun `operator pernah menyetujui reader sebelumnya tidak boleh diminta lagi saat path berubah`() {
        val d = decide(
            hasPermissionNow = false,          // path baru ⇒ grant lama basi
            isOurReader = true,
            operatorApprovedBefore = true,    // ⭐ operator sudah pernah Allow
            lastRequestWasDenied = false,
        )
        assertEquals(UsbPermissionPolicy.Decision.OPEN_WITHOUT_ASKING, d)
    }

    @Test
    fun `jika reader baru saja disetujui operator tidak perlu dialog kedua`() {
        // Skenario persis di tablet: 11:41:48 granted=true → 11:43:02 path baru
        // → request lagi → 11:43:21 granted=true (dialog kedua tidak perlu).
        val d = decide(
            hasPermissionNow = false,
            isOurReader = true,
            operatorApprovedBefore = true,
            lastRequestWasDenied = false,
        )
        assertFalse("tidak boleh ada dialog untuk reader yang sudah disetujui", d.needsUserDialog)
    }

    // ── 3. Belum pernah disetujui → memang harus minta ────────────────────────

    @Test
    fun `reader yang belum pernah disetujui harus meminta izin`() {
        val d = decide(
            hasPermissionNow = false,
            isOurReader = true,
            operatorApprovedBefore = false,
            lastRequestWasDenied = false,
        )
        assertEquals(UsbPermissionPolicy.Decision.REQUEST_PERMISSION, d)
        assertTrue("dialog pertama memang wajar", d.needsUserDialog)
    }

    // ── 4. Device bukan reader kita → jangan sentuh ──────────────────────────

    @Test
    fun `device lain harus diabaikan sepenuhnya`() {
        val d = decide(
            hasPermissionNow = false,
            isOurReader = false,
            operatorApprovedBefore = false,
            lastRequestWasDenied = false,
        )
        assertEquals(UsbPermissionPolicy.Decision.IGNORE, d)
        assertFalse(d.needsUserDialog)
    }

    @Test
    fun `device lain tidak boleh minta izin walau permission belum ada`() {
        val d = decide(
            hasPermissionNow = false,
            isOurReader = false,
            operatorApprovedBefore = true,
            lastRequestWasDenied = false,
        )
        assertEquals(UsbPermissionPolicy.Decision.IGNORE, d)
    }

    // ── 5. User menolak → boleh minta lagi di attach berikutnya ─────────────

    @Test
    fun `setelah penolakan operator boleh diminta lagi di attach berikutnya`() {
        val d = decide(
            hasPermissionNow = false,
            isOurReader = true,
            operatorApprovedBefore = true,   // pernah disetujui sebelumnya
            lastRequestWasDenied = true,     // ⭐ tapi terakhir DITOLAK
        )
        assertEquals(UsbPermissionPolicy.Decision.REQUEST_PERMISSION, d)
        assertTrue("operator menolak ⇒ jangan auto-buka diam-diam", d.needsUserDialog)
    }

    @Test
    fun `penolakan tidak berlaku untuk device yang bukan reader kita`() {
        val d = decide(
            hasPermissionNow = false,
            isOurReader = false,
            operatorApprovedBefore = true,
            lastRequestWasDenied = true,
        )
        assertEquals(UsbPermissionPolicy.Decision.IGNORE, d)
    }

    // ── Invarian umum ─────────────────────────────────────────────────────────

    @Test
    fun `hanya keputusan REQUEST_PERMISSION yang boleh memunculkan dialog`() {
        val semua = listOf(
            decide(true, true, false, false),
            decide(true, true, true, false),
            decide(false, true, true, false),
            decide(false, true, false, false),
            decide(false, true, true, true),
            decide(false, false, false, false),
        )
        for (d in semua) {
            if (d == UsbPermissionPolicy.Decision.REQUEST_PERMISSION) {
                assertTrue(d.needsUserDialog)
            } else {
                assertFalse(
                    "keputusan $d tidak boleh memunculkan dialog",
                    d.needsUserDialog,
                )
            }
        }
    }

    @Test
    fun `IGNORE tidak pernah meminta apa pun`() {
        val d = decide(false, false, false, true)
        assertFalse(d.needsUserDialog)
        assertFalse(d.shouldOpenReader)
    }
}
