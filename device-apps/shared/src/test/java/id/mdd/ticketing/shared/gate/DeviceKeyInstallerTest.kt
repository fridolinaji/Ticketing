package id.mdd.ticketing.shared.gate

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.ApiResponse
import id.mdd.ticketing.shared.device.DeviceSettings
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 *  TEST ORKESTRATOR KEY CEREMONY DI DEVICE.
 *
 *  Yang diuji:
 * 1. Key ceremony benar-benar **dipanggil** (gap P0-2: sebelumnya client ada
 *    tapi tidak pernah dipakai app mana pun).
 * 2. Runtime key **dipasang** ke engine.
 * 3. **Fail-closed**  server menolak / dekripsi gagal / kunci korup 
 *    `isInstalled = false`, engine **tidak** dipanggil.
 */
class DeviceKeyInstallerTest {

    /** Shared key UJI (bukan produksi) - hex dari "0123456789AB0123456789AB". */
    private val testSharedKeyHex = "303132333435363738394142303132333435363738394142"

    /** Golden vector dari backend (payload sintetis, aman). */
    private val goldenDebugResponse =
        "898635AB1D155050D805E867B5B506E62594A7F52E76F54D321B94E1E626A18DE6EBCB17C7267794"

    private val settings = DeviceSettings(
        baseUrl = "http://127.0.0.1:8137/",
        tid = "TID-01",
        mid = "MID-01",
        deviceToken = "TOKEN-DEV",
        sn = "TN03201E40006",
        sharedKeyHex = testSharedKeyHex,
    )

    private class FakeGateApi(
        private val data: KeyCeremonyData,
        private val code: Int = 200,
    ) : GateApi {
        var calls = 0
        var lastRequest: KeyCeremonyRequest? = null

        override suspend fun keyCeremony(body: KeyCeremonyRequest): ApiEnvelope<KeyCeremonyData> {
            calls++
            lastRequest = body
            return ApiEnvelope(
                data = data,
                response = ApiResponse(code = code, message = if (code == 200) "OK" else "GAGAL"),
            )
        }

        override suspend fun inquiry(body: TicketRequest) = throw UnsupportedOperationException()
        override suspend fun redeem(body: TicketRequest) = throw UnsupportedOperationException()
        override suspend fun exit(body: TicketRequest) = throw UnsupportedOperationException()
        override suspend fun sync(body: GateSyncRequest) = throw UnsupportedOperationException()
        override suspend fun transaction(body: GateTransactionRequest) =
            throw UnsupportedOperationException()
        // ⭐ Endpoint audit palang (P3.4) — tidak dipakai test ini,
        //   tapi wajib diimplementasikan supaya interface lengkap.
        override suspend fun barrierEvent(
            body: id.mdd.ticketing.shared.gate.GateBarrierEventRequest,
        ): ApiEnvelope<id.mdd.ticketing.shared.gate.GateBarrierEventData> =
            throw UnsupportedOperationException()
        override suspend fun diagnostics(
            body: id.mdd.ticketing.shared.gate.GateDiagnosticsRequest,
        ): ApiEnvelope<id.mdd.ticketing.shared.gate.GateDiagnosticsData> =
            throw UnsupportedOperationException()
    }

    private fun okData(debugResponse: String) = KeyCeremonyData(
        createdAt = "2026-12-02 10:00:19",
        debugResponse = debugResponse,
        expiredAt = "2026-12-03 10:00:19",
        imei = "000000000000000",
        state = "SUCCESS",
    )

    /** Installer + pencatat pemanggilan engine. */
    private class Recorder {
        var installCalls = 0
        var installedKey: ByteArray? = null
        var returnValue = true

        fun install(key: ByteArray): Boolean {
            installCalls++
            installedKey = key
            return returnValue
        }
    }

    /**
     *  Pencatat **verifikasi parity** (pembacaan kunci native).
     *
     * Meniru `MddNativeEngine.verifyRuntimeKeyParity()`.
     */
    private class ParityRecorder {
        var parityCalls = 0
        var checkedKey: ByteArray? = null
        var parityResult = true

        fun verify(key: ByteArray): Boolean {
            parityCalls++
            checkedKey = key
            return parityResult
        }
    }

    private fun installer(api: GateApi, recorder: Recorder) = DeviceKeyInstaller(
        ceremony = DeviceKeyCeremony(KeyCeremonyClient(api)),
        installer = recorder::install,
    )

    /** Installer dengan verifikasi parity (untuk kunci binary). */
    private fun installerWithParity(
        api: GateApi,
        recorder: Recorder,
        parity: ParityRecorder,
    ) = DeviceKeyInstaller(
        ceremony = DeviceKeyCeremony(KeyCeremonyClient(api)),
        installer = recorder::install,
        parityVerifier = parity::verify,
    )

    //  happy path 

    @Test
    fun `key ceremony dijalankan dan runtime key dipasang`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val recorder = Recorder()

        val result = installer(api, recorder).install(settings)

        assertTrue("harus sukses: ${result.errorMessage}", result.isInstalled)
        assertEquals(1, api.calls)
        assertEquals(1, recorder.installCalls)
        assertEquals(24, recorder.installedKey?.size)
        assertEquals(24, result.runtimeKeyLength)
    }

    @Test
    fun `runtime key yang dipasang sama dengan golden vector backend`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val recorder = Recorder()

        installer(api, recorder).install(settings)

        assertEquals(
            "52554E54494D454B45595445535430313233343536373839",
            Hex.encode(recorder.installedKey!!),
        )
    }

    @Test
    fun `request membawa device token dan sn`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val recorder = Recorder()

        installer(api, recorder).install(settings)

        assertEquals("TOKEN-DEV", api.lastRequest?.debugToken)
        assertEquals("TN03201E40006", api.lastRequest?.sn)
    }

    @Test
    fun `status server diteruskan ke hasil`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val recorder = Recorder()

        val result = installer(api, recorder).install(settings)

        assertEquals("SUCCESS", result.state)
        assertEquals("2026-12-03 10:00:19", result.expiredAt)
    }

    //  fail-closed 

    @Test
    fun `shared key belum terpasang - engine tidak dipanggil`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val recorder = Recorder()
        val tanpaKey = settings.copy(sharedKeyHex = "")

        val result = installer(api, recorder).install(tanpaKey)

        assertFalse(result.isInstalled)
        assertEquals("server tidak boleh dipanggil", 0, api.calls)
        assertEquals("engine tidak boleh dipanggil", 0, recorder.installCalls)
    }

    @Test
    fun `device token kosong - engine tidak dipanggil`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val recorder = Recorder()

        val result = installer(api, recorder).install(settings.copy(deviceToken = ""))

        assertFalse(result.isInstalled)
        assertEquals(0, api.calls)
        assertEquals(0, recorder.installCalls)
    }

    @Test
    fun `server menolak - engine tidak dipanggil`() = runTest {
        val api = FakeGateApi(data = okData(""), code = 401)
        val recorder = Recorder()

        val result = installer(api, recorder).install(settings)

        assertFalse(result.isInstalled)
        assertEquals("engine tidak boleh dipanggil", 0, recorder.installCalls)
        assertEquals("server tetap dipanggil 1x", 1, api.calls)
        assertTrue(
            "pesan harus menyebut code 401",
            result.errorMessage.contains("401"),
        )
    }

    @Test
    fun `dekripsi gagal - engine tidak dipanggil`() = runTest {
        val api = FakeGateApi(okData("AABBCC"))
        val recorder = Recorder()

        val result = installer(api, recorder).install(settings)

        assertFalse(result.isInstalled)
        assertEquals(0, recorder.installCalls)
    }

    @Test
    fun `engine menolak runtime key - hasil gagal`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val recorder = Recorder().apply { returnValue = false }

        val result = installer(api, recorder).install(settings)

        assertFalse("engine menolak  harus gagal", result.isInstalled)
        assertEquals(1, recorder.installCalls)
    }

    @Test
    fun `exception dari engine ditangkap - tidak crash`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val installer = DeviceKeyInstaller(
            ceremony = DeviceKeyCeremony(KeyCeremonyClient(api)),
            installer = { throw IllegalStateException("native error") },
        )

        val result = installer.install(settings)

        assertFalse(result.isInstalled)
        assertTrue(
            "pesan harus menyebut gagal",
            result.errorMessage.contains("Gagal", ignoreCase = true),
        )
    }

    //   regresi off-by-2 keyring backend 

    @Test
    fun `payload dengan kunci bergeser off-by-2 - engine tidak dipanggil`() = runTest {
        //  BUG NYATA (terverifikasi 2 Des 2026):
        // keyring backend = b"\xe3\xa3" + canonical[0:22] (2 byte_non-ASCII di depan).
        // Key itu tidak ASCII-safe  TIDAK BOLEH dipasang lewat setRandom.
        //
        // Disimulasikan dengan payload yang memuat byte non-ASCII di 24 byte pertama.
        val payload = ByteArray(40)
        payload[0] = 0xC3.toByte()
        payload[1] = 0xA9.toByte()
        for (i in 2 until 24) payload[i] = '1'.code.toByte()

        val corruptHex = Hex.encode(payload)
        val api = FakeGateApi(okData(corruptHex))
        val recorder = Recorder()

        //  Shared key di sini TIDAK cocok dengan payload  dekripsi gagal dulu.
        // Yang kita buktikan: engine tidak pernah dipanggil dengan key korup.
        val result = installer(api, recorder).install(settings)

        assertFalse(result.isInstalled)
        assertEquals("engine tidak boleh dipanggil", 0, recorder.installCalls)
    }

    @Test
    fun `policy menolak runtime key non-ASCII sebelum menyentuh engine`() = runTest {
        //  Uji langsung policy-nya (tanpa jaringan).
        val corrupt = ByteArray(24) { '1'.code.toByte() }
        corrupt[0] = 0xC3.toByte()
        corrupt[1] = 0xA9.toByte()

        val verdict = RuntimeKeyPolicy.verify(corrupt)
        assertFalse("key korup harus ditolak", verdict.isValid)
    }

    //   jalur PARITY (2 Des 2026) 
    //
    // Kunci canonical produksi itu **binary** (2 byte non-ASCII di depan),
    // jadi `setRandom(String)` tidak bisa mengangkutnya 1:1  `RuntimeKeyPolicy`
    // menolaknya. TAPI `getKeyJNI()` membaca konstanta `.rodata` yang **sama**
    // dengan material server  parity **sudah ada bawaan**.
    //
    //  Untuk kunci binary, jalur yang benar adalah **verifikasi parity**,
    //   bukan memaksa install.

    /**
     *  Golden vector dengan runtime key **binary** (meniru kondisi produksi).
     *
     * Dihasilkan backend (`TripleDes::cbcEncrypt`, shared key uji):
     * - payload 40 byte = runtime key 24 byte || extra 16 byte
     * - runtime key hasil dekripsi = `C3A9` + 22 byte ASCII
     *    **tidak ASCII-printable**  `RuntimeKeyPolicy` menolaknya
     *      jalur yang benar adalah verifikasi parity.
     */
    private val binaryGoldenDebugResponse =
        "FD8B77B070F31ADBE7667516C66D7E836D3E537187EF122071A4C70A9D6F7680CD345EBF43C7F34C"

    @Test
    fun `kunci binary tidak di-install tapi parity diverifikasi`() = runTest {
        val api = FakeGateApi(okData(binaryGoldenDebugResponse))
        val recorder = Recorder()
        val parity = ParityRecorder()

        val result = installerWithParity(api, recorder, parity).install(settings)

        assertEquals("engine tidak boleh di-install untuk kunci binary", 0, recorder.installCalls)
        assertEquals("parity harus diverifikasi", 1, parity.parityCalls)
        assertTrue("hasil harus sukses", result.isInstalled)
        assertTrue("harus ditandai parity terverifikasi", result.isParityVerified)
        assertEquals("", result.errorMessage)
    }

    @Test
    fun `kunci binary tanpa parity verifier ditolak fail-closed`() = runTest {
        val api = FakeGateApi(okData(binaryGoldenDebugResponse))
        val recorder = Recorder()

        val result = installer(api, recorder).install(settings)

        assertEquals("engine tidak boleh dipanggil", 0, recorder.installCalls)
        assertFalse("harus gagal", result.isInstalled)
        assertFalse("bukan parity", result.isParityVerified)
        assertTrue("pesan harus menyebut ASCII", result.errorMessage.contains("ASCII"))
    }

    @Test
    fun `parity gagal - hasilnya gagal fail-closed`() = runTest {
        val api = FakeGateApi(okData(binaryGoldenDebugResponse))
        val recorder = Recorder()
        val parity = ParityRecorder().apply { parityResult = false }

        val result = installerWithParity(api, recorder, parity).install(settings)

        assertEquals("engine tidak boleh dipanggil", 0, recorder.installCalls)
        assertFalse("harus gagal", result.isInstalled)
        assertFalse("bukan parity", result.isParityVerified)
        assertTrue("pesan harus menyebut parity", result.errorMessage.contains("Parity"))
    }

    @Test
    fun `parity adalah jalur otoritatif - kunci ASCII pun tidak di-install ulang`() = runTest {
        //  Kontrak baru (2 Des 2026): kalau verifier parity tersedia,
        // parity SELALU dipakai  dia sekaligus membuktikan authenticity
        // payload (kunci sampah gagal cocok) dan parity device<->server.
        // Tidak ada penulisan ke native.
        val api = FakeGateApi(okData(goldenDebugResponse))
        val recorder = Recorder()
        val parity = ParityRecorder()

        val result = installerWithParity(api, recorder, parity).install(settings)

        assertEquals("tidak boleh menulis ke native", 0, recorder.installCalls)
        assertEquals("parity harus dipakai", 1, parity.parityCalls)
        assertTrue("harus ditandai parity terverifikasi", result.isParityVerified)
        assertTrue("hasil harus sukses", result.isInstalled)
    }

    @Test
    fun `tanpa verifier parity - kunci ASCII tetap di-install`() = runTest {
        val api = FakeGateApi(okData(goldenDebugResponse))
        val recorder = Recorder()

        val result = installer(api, recorder).install(settings)

        assertEquals("kunci ASCII harus di-install", 1, recorder.installCalls)
        assertTrue("hasil harus sukses", result.isInstalled)
    }

    @Test
    fun `payload sampah dari shared key salah - parity gagal dan fail-closed`() = runTest {
        //  REGRESI KEAMANAN (2 Des 2026).
        //
        // 3DES-CBC tanpa MAC & tanpa padding  dekripsi dengan shared key
        // yang SALAH **tidak melempar exception**, tapi menghasilkan 40 byte
        // sampah dengan panjang yang benar.
        //
        // Deteksi "sampah" lama "runtime key wajib ASCII-printable" 
        // TAPI kunci canonical produksi memang binary, jadi deteksi itu
        // tidak bisa dipakai sebagai pagar. Pagar yang benar = **parity**:
        // kunci sampah tidak akan cocok dengan kunci native.
        val api = FakeGateApi(okData(goldenDebugResponse))
        val recorder = Recorder()
        val parity = ParityRecorder().apply { parityResult = false }

        //  Shared key salah  payload terdekripsi jadi sampah.
        val salahKey = settings.copy(sharedKeyHex = "3031323334353637383941423031323334353637383941FF")

        val result = installerWithParity(api, recorder, parity).install(salahKey)

        assertFalse("payload sampah harus gagal", result.isInstalled)
        assertFalse("bukan parity", result.isParityVerified)
        assertEquals("engine tidak boleh dipanggil", 0, recorder.installCalls)
        assertTrue(
            "pesan harus menyebut parity",
            result.errorMessage.contains("Parity"),
        )
    }
}
