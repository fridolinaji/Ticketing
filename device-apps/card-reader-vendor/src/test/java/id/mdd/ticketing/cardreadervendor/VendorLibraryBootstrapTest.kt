package id.mdd.ticketing.cardreadervendor

import com.medicom.dudikov.mybanklibrary.nativeLib
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ Regression guard untuk **crash proses** (JNI abort) yang ditemukan
 * di device asli pada 3 Des 2026.
 *
 * ## Bug
 *
 * `nativeLib(context, 12)` memuat `libnative-lib.so`, lalu menginisialisasi
 * driver DECARD. Inisialisasi itu memanggil
 * `BasicOper.dc_setLanguageEnv(1)` — simbol JNI-nya ada di
 * **`libdc_mobile_mate.so`**, yang belum ter-load ⇒
 * `UnsatisfiedLinkError` ⇒ **ART membatalkan seluruh proses**
 * (bukan exception biasa yang bisa ditangkap).
 *
 * Dampak: aplikasi **crash saat start** begitu provisioning lengkap, karena
 * jalur key ceremony memanggil `verifyRuntimeKeyParity` → `activateLibrary`.
 *
 * ## Kontrak yang dijaga test ini
 *
 * 1. Pemuat `libdc_mobile_mate.so` **harus sukses** sebelum `nativeLib(...)`
 *    dipanggil.
 * 2. Kalau pemuat DECARD gagal ⇒ `nativeLib(...)` **TIDAK BOLEH** dipanggil
 *    sama sekali (memanggilnya = crash proses, bukan error yang bisa
 *    ditangani).
 */
class VendorLibraryBootstrapTest {

    private val originalLoader = VendorLibraryBootstrap.decardLoader

    @After
    fun restore() {
        VendorLibraryBootstrap.decardLoader = originalLoader
    }

    @Test
    fun `pemuat DECARD gagal - nativeLib TIDAK BOLEH dipanggil`() {
        VendorLibraryBootstrap.decardLoader = { false }
        var nativeCalled = false

        val result = VendorLibraryBootstrap.openNativeWith {
            nativeCalled = true
            null
        }

        assertNull("harus null kalau pustaka DECARD tidak termuat", result)
        assertFalse(
            "nativeLib() tidak boleh dipanggil — itu yang menyebabkan crash proses",
            nativeCalled,
        )
    }

    @Test
    fun `pemuat DECARD sukses - nativeLib dipanggil tepat sekali`() {
        VendorLibraryBootstrap.decardLoader = { true }
        var calls = 0

        VendorLibraryBootstrap.openNativeWith {
            calls++
            null
        }

        assertEquals("nativeLib harus dipanggil tepat 1x", 1, calls)
    }

    @Test
    fun `urutan harus benar - DECARD dimuat sebelum nativeLib`() {
        val urutan = mutableListOf<String>()
        VendorLibraryBootstrap.decardLoader = {
            urutan += "decard"
            true
        }

        VendorLibraryBootstrap.openNativeWith {
            urutan += "native"
            null
        }

        assertEquals(listOf("decard", "native"), urutan)
        assertTrue("DECARD wajib lebih dulu", urutan.first() == "decard")
    }

    @Test
    fun `nilai library DECARD yang benar adalah dc_mobile_mate`() {
        // ⭐ Simbol JNI BasicOper (termasuk dc_setLanguageEnv) hanya ada di
        // libdc_mobile_mate.so — kalau nama library berubah, crash ini kembali.
        assertEquals("dc_mobile_mate", com.decard.NDKMethod.BasicOper.LIBRARY)
    }

    @Suppress("UNUSED_VARIABLE")
    private fun typeCheck(nativeLib: nativeLib?) = Unit
}
