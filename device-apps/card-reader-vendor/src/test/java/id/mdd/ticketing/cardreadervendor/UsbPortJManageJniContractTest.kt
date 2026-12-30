package id.mdd.ticketing.cardreadervendor

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * TEST - kontrak ABI JNI untuk [com.decard.driver.usb.UsbPortJManage].
 *
 * ⭐ KENAPA TEST INI ADA (regresi nyata, 30 Des 2026 di Gate P18Q):
 *
 * libnative `libdc_mobile_mate.so` memanggil class & method ini lewat JNI
 * (`FindClass` + `GetMethodID`). JNI mencocokkan signature **LENGKAP,
 * termasuk return type**. Kalau return type beda, `GetMethodID` mengembalikan
 * NULL → JNI melempar pending exception → native code melangkah terus →
 * SIGSEGV → app crash.
 *
 * Gejala yang pernah terjadi di device:
 * ```
 * Pending exception java.lang.NoSuchMethodError: no non-static method
 *   "Lcom/decard/driver/usb/UsbPortJManage;.getUsbPermission(Ljava/lang/Object;)I"
 *   at int com.decard.NDKMethod.BasicOper.dc_open(...)
 * ```
 * `UsbPortJManage.getUsbPermission` ADA, tapi return type-nya `void` (V)
 * sedangkan native Requires `int` (I).
 *
 * Reference pembanding: `com.decard.libpos` (`/system/app/DecardProd/DecardProd.apk`,
 * versionName 20220919151032) ⇒ `public int getUsbPermission(Object)`.
 *
 * Test ini TIDAK instantiate class-nya (hanya reflection pada metadata),
 * jadi tidak butuh Android runtime.
 */
class UsbPortJManageJniContractTest {

    private val clazz: Class<*> = Class.forName("com.decard.driver.usb.UsbPortJManage")

    private fun method(name: String, vararg params: Class<*>): Method =
        clazz.getMethod(name, *params)

    private fun assertSignature(
        name: String,
        params: Array<Class<*>>,
        expectedReturn: Class<*>,
    ) {
        val m = method(name, *params)
        assertEquals(
            "return type $name harus ${expectedReturn.simpleName}",
            expectedReturn,
            m.returnType,
        )
        assertTrue("$name harus public", Modifier.isPublic(m.modifiers))
        assertTrue("$name harus instance method (bukan static)", !Modifier.isStatic(m.modifiers))
    }

    @Test
    fun `class harus public dan punya constructor public`() {
        assertTrue(
            "UsbPortJManage harus public agar JNI FindClass bisa resolve",
            Modifier.isPublic(clazz.modifiers),
        )
        assertTrue(
            "UsbPortJManage butuh constructor public (JNI new instance)",
            Modifier.isPublic(clazz.getConstructor().modifiers),
        )
    }

    /**
     * ⭐ REGRESI INTI: return type `getUsbPermission` HARUS `int`.
     * Kalau jadi `void` → NoSuchMethodError → native crash → crash-loop.
     */
    @Test
    fun `getUsbPermission harus return int bukan void`() {
        val m = method("getUsbPermission", Any::class.java)
        assertEquals(
            "getUsbPermission harus return int (I) — native memanggil dengan " +
                "signature (Ljava/lang/Object;)I. Void akan memicu NoSuchMethodError + native crash.",
            Int::class.javaPrimitiveType,
            m.returnType,
        )
        assertTrue("getUsbPermission harus public", Modifier.isPublic(m.modifiers))
        assertTrue("getUsbPermission harus instance method", !Modifier.isStatic(m.modifiers))
    }

    @Test
    fun `signature method lain yang dipanggil native harus tetap sesuai`() {
        assertSignature("init", arrayOf(Any::class.java, String::class.java), Int::class.javaPrimitiveType!!)
        assertSignature("available", emptyArray(), Int::class.javaPrimitiveType!!)
        assertSignature("read", arrayOf(Int::class.javaPrimitiveType!!, Int::class.javaPrimitiveType!!), ByteArray::class.java)
        assertSignature("write", arrayOf(ByteArray::class.java, Int::class.javaPrimitiveType!!), Int::class.javaPrimitiveType!!)
        assertSignature("close", emptyArray(), Int::class.javaPrimitiveType!!)
        assertSignature("release", emptyArray(), Int::class.javaPrimitiveType!!)
        assertSignature("clear", emptyArray(), Void::class.javaPrimitiveType!!)
    }

    /**
     * Guard tambahan: kalau suatu saat class ini di-refactor dan method
     * `getUsbPermission` dihapus/renamed, test ini harus gagal cepat —
     * bukan diam-diam crash di device.
     */
    @Test
    fun `tidak boleh ada overload getUsbPermission dengan signature lain`() {
        val overloads = clazz.methods.filter { it.name == "getUsbPermission" }
        assertEquals(
            "getUsbPermission harus punya tepat 1 overload (JNI GetMethodID tidak boleh ambigu)",
            1,
            overloads.size,
        )
    }
}
