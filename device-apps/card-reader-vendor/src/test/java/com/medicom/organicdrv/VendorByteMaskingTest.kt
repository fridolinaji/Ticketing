package com.medicom.organicdrv;

import org.junit.Assert.assertEquals;
import org.junit.Test;

import java.lang.reflect.Method;

/**
 * ⭐⭐⭐ TEST — Masking byte unsigned di lapisan driver vendor (Sesi C Tahap 2C).
 *
 * ⭐⭐⭐ MENGAPA TEST INI PENTING
 * ------------------------------
 * Root cause crash `ArrayIndexOutOfBoundsException` pada jalur auth native:
 *
 * ```java
 * int i2 = bArr[i] & UByte.MAX_VALUE;   // utilsLib.ByteArrayToHexString
 * ```
 *
 * Di Kotlin, `kotlin.UByte.MAX_VALUE` bertipe **`Byte` = -1** (konstanta unsigned
 * 255 disimpan sebagai byte -1). Jadi `bArr[i] & -1` = identitas => byte `0xFF`
 * tetap bernilai -1 => `i2 >>> 4` = `0x0FFFFFFF` = **268435455** =>
 * `ArrayIndexOutOfBoundsException: length=16; index=268435455`.
 * Byte `0xFD` => `(-3) >>> 4` = `0x0FFFFFFD` = **268435453** (index kedua di log).
 *
 * Bukti bytecode APK vendor asli (`dexdump` pada `classes2.dex`):
 * ```
 * 3540fc: d533 ff00  | and-int/lit16 v3, v3, #int 255 // #00ff   <-- VENDOR (benar)
 * 002f78: dd03 03ff  | and-int/lit8  v3, v3, #int -1  // #ff     <-- APK KITA (rusak)
 * ```
 *
 * Konsekuensi: setiap kunci/respons yang mengandung byte `>= 0x80` (termasuk
 * factory key `FF x6`) menghasilkan hex salah atau AIOOBE yang mematikan proses.
 *
 * ⭐ Test ini mengunci masking **unsigned byte** (= 0..255) di semua titik
 * yangaffected, tanpa perangkat dan tanpa native.
 */
class VendorByteMaskingTest {

    // ── utilsLib.ByteArrayToHexString(byte[]) ────────────────────────────────

    @Test
    fun `ByteArrayToHexString menghasilkan hex uppercase 2 digit per byte`() {
        val input = byteArrayOf(0x01, 0x23, 0x45, 0x67, 0x89.toByte(), 0xAB.toByte())
        assertEquals("0123456789AB", utilsLib.ByteArrayToHexString(input))
    }

    @Test
    fun `ByteArrayToHexString masking byte high-bit sebagai unsigned`() {
        // Byte >= 0x80 harus jadi 2 digit hex, BUKAN negatif.
        val input = byteArrayOf(0xFF.toByte(), 0xFD.toByte(), 0x80.toByte(), 0x00)
        assertEquals("FFFD8000", utilsLib.ByteArrayToHexString(input))
    }

    @Test
    fun `ByteArrayToHexString tidak melempar AIOOBE untuk byte 0xFF`() {
        // Index 268435455 = (-1) >>> 4 — Gejala crash native yang diamati.
        // ByteArrayToHexString([]) dulu melempar AIOOBE di sini.
        val hasil = utilsLib.ByteArrayToHexString(byteArrayOf(0xFF.toByte()))
        assertEquals("FF", hasil)
    }

    @Test
    fun `ByteArrayToHexString dengan offset dan panjang`() {
        val input = byteArrayOf(0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(), 0xDD.toByte())
        // overload (bArr, i, i2): mulai index 1, panjang 2
        assertEquals("BBCC", utilsLib.ByteArrayToHexString(input, 1, 2))
    }

    @Test
    fun `HexStringToByteArray membalik ByteArrayToHexString dengan benar`() {
        val asli = byteArrayOf(0x00, 0x7F, 0x80.toByte(), 0xFF.toByte())
        val hex = utilsLib.ByteArrayToHexString(asli)
        assertEquals("007F80FF", hex)
        val kembali = utilsLib.HexStringToByteArray(hex)
        assertEquals(4, kembali.size)
        for (i in asli.indices) {
            assertEquals(asli[i].toInt() and 0xFF, kembali[i].toInt() and 0xFF)
        }
    }

    // ── OrganicDriver: parsing status APDU / DESFire ────────────────────────
    // Kedua method ini `private`, jadi dipanggil via reflection.

    @Test
    fun `apduResultCode menghitung status 2 byte sesuai kontrak vendor`() {
        val driver = newOrganicDriver()
        val m = OrganicDriver::class.java.getDeclaredMethod("apduResultCode", ByteArray::class.java)
        m.isAccessible = true

        // SW1=0x90 SW2=0x00 => 0x9000 = 36864
        assertEquals(0x9000, m.invoke(driver, byteArrayOf(0x00, 0x90.toByte(), 0x00)))
        // SW1=0x91 SW2=0x63 => 0x9163 = 37219
        assertEquals(0x9163, m.invoke(driver, byteArrayOf(0x00, 0x91.toByte(), 0x63)))

        // ⭐ Byte SW1 di-mask jadi unsigned (0x80..0xFF harus positif):
        //   SW1=0x91 => 0x9100 = 37184 (bukan negative).
        //   Bytecode vendor: and-int/lit16 v0, v0, #255 -> shl 8.
        assertEquals(0x9100, m.invoke(driver, byteArrayOf(0x00, 0x91.toByte(), 0x00)))

        // ⭐ Kontrak vendor: byte SW2 SENGAJA tidak di-mask (bytecode vendor:
        //   `add-int/2addr v0, v3` polos, tanpa and-int 255 sebelum additions).
        //   Jadi SW2=0xFF dihitung signed => 0x9100 + (-1) = 0x90FF = 37119.
        //   Port harus PERSIS sama dengan vendor, jadi angka ini dikunci di sini.
        assertEquals(0x90FF, m.invoke(driver, byteArrayOf(0x00, 0x91.toByte(), 0xFF.toByte())))
    }

    @Test
    fun `desfireApduResultCode menghitung status 1 byte sebagai unsigned`() {
        val driver = newOrganicDriver()
        val m = OrganicDriver::class.java.getDeclaredMethod("desfireApduResultCode", ByteArray::class.java)
        m.isAccessible = true

        // 0x00 => 0 ; 0xFF => 255 (bukan -1)
        assertEquals(0, m.invoke(driver, byteArrayOf(0x00, 0x00)))
        assertEquals(255, m.invoke(driver, byteArrayOf(0x00, 0xFF.toByte())))
    }

    // ── Guardrail: pola bug tidak boleh kembali ──────────────────────────────

    @Test
    fun `tidak ada masking UByte MAX_VALUE yang tersisa di driver vendor`() {
        // `UByte.MAX_VALUE` = -1 => mask identitas. Kalau muncul lagi di
        // konversi byte->hex / parsing status, bug yang sama akan kembali.
        // PENTING: hanya periksa baris KODE, bukan komentar/Javadoc.
        val sumber = listOf(
            "src/main/java/com/medicom/organicdrv/utilsLib.java",
            "src/main/java/com/medicom/organicdrv/OrganicDriver.java"
        )
        val pola = Regex("""[&(]\s*UByte\.MAX_VALUE""")
        for (rel in sumber) {
            val f = java.io.File(rel)
            val teks = if (f.exists()) f.readText() else ""
            val kode = teks.lines()
                .filterNot { it.trim().startsWith("*") || it.trim().startsWith("//") || it.trim().startsWith("/*") }
                .joinToString("\n")
            val salah = pola.findAll(kode).count()
            assertEquals(
                " masking '& UByte.MAX_VALUE' (mask -1) masih ada di $rel — " +
                    "harus '& 0xFF' supaya byte high-bit jadi unsigned",
                0, salah
            )
        }
    }

    private fun newOrganicDriver(): OrganicDriver {
        val ctor = OrganicDriver::class.java.getDeclaredConstructor()
        ctor.isAccessible = true
        return ctor.newInstance()
    }
}
