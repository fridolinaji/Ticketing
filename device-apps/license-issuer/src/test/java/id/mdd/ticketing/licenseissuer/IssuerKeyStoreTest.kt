package id.mdd.ticketing.licenseissuer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.security.KeyPairGenerator
import java.util.Base64

/**
 * Penyimpanan kunci penerbit.
 *
 * ⭐ ATURAN KESELAMATAN: private key TIDAK BOLEH tersimpan polos.
 * Enkripsi AES-256-GCM + PBKDF2 (200.000 iterasi), file di storage privat app.
 */
class IssuerKeyStoreTest {

    @get:Rule
    val tmp = TemporaryFolder()

    private fun pemPalsu(): String {
        val gen = KeyPairGenerator.getInstance("RSA")
        gen.initialize(2048)
        val kp = gen.generateKeyPair()
        return "-----BEGIN PRIVATE KEY-----\n" +
            Base64.getMimeEncoder(64, "\n".toByteArray()).encodeToString(kp.private.encoded) +
            "\n-----END PRIVATE KEY-----\n"
    }

    @Test
    fun `pasang lalu baca kembali menghasilkan pem yang identik`() {
        val store = IssuerKeyStore(tmp.newFolder("files"))
        val pem = pemPalsu()
        store.install(pem, "rahasia-kuat".toCharArray(), "k202601")
        assertEquals(pem, store.loadPem("rahasia-kuat".toCharArray()))
    }

    @Test
    fun `passphrase salah ditolak dengan exception sendiri`() {
        val store = IssuerKeyStore(tmp.newFolder("files"))
        store.install(pemPalsu(), "rahasia-kuat".toCharArray(), "k202601")
        assertThrows(InvalidPassphraseException::class.java) {
            store.loadPem("salah".toCharArray())
        }
    }

    @Test
    fun `berkas bukan pem private key ditolak`() {
        val store = IssuerKeyStore(tmp.newFolder("files"))
        assertThrows(InvalidKeyFileException::class.java) {
            store.install("ini bukan pem", "rahasia".toCharArray(), "k202601")
        }
    }

    @Test
    fun `file terenkripsi tidak memuat private key polos`() {
        val folder = tmp.newFolder("files")
        val store = IssuerKeyStore(folder)
        store.install(pemPalsu(), "rahasia-kuat".toCharArray(), "k202601")
        val isi = folder.listFiles()!!.first { it.name.contains("issuer-key") }.readText()
        assertFalse("private key polos bocor di file", isi.contains("BEGIN PRIVATE KEY"))
    }

    @Test
    fun `hapus kunci menghapus file dan status jadi belum terpasang`() {
        val folder = tmp.newFolder("files")
        val store = IssuerKeyStore(folder)
        store.install(pemPalsu(), "rahasia-kuat".toCharArray(), "k202601")
        assertTrue(store.isInstalled())
        assertNotNull(store.installedKeyId())
        store.remove()
        assertFalse(store.isInstalled())
        assertNull(store.installedKeyId())
    }

    @Test
    fun `belum terpasang berarti loadPem gagal dengan pesan jelas`() {
        val store = IssuerKeyStore(tmp.newFolder("files"))
        assertFalse(store.isInstalled())
        assertThrows(InvalidPassphraseException::class.java) {
            store.loadPem("apa saja".toCharArray())
        }
    }
}
