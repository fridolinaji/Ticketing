package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.shared.api.ApiEnvelope
import id.mdd.ticketing.shared.api.GateCardData
import id.mdd.ticketing.shared.api.GateCardDeductRequest
import id.mdd.ticketing.shared.api.GateCardInquiryRequest
import id.mdd.ticketing.shared.api.GateCardRollbackRequest
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

/**
 * ⭐⭐⭐ TEST — BACA KARTU DI KOORDINATOR TIDAK BOLEH MENCEKAM THREAD PEMANGGIL.
 *
 * ⭐ BUKTI LAPANGAN 28 Des 2026 (tablet T2mini, Gate DEBUG 0.3.3):
 * ```
 * 13:47:13.822 I/MddNativeEngine: ensureReaderOpen: dc_open = 180
 * 13:47:13.860 I/MddNativeEngine: readCard: dc_card_n_hex status=1003
 * 13:47:21.739 I/InputDispatcher: Window '...gate.MainActivity' spent 8052.8ms
 *                      processing the last input event
 * ```
 *
 * ⇒ `dc_card_n_hex` (SDK DECARD) **tidak punya parameter timeout** dan
 * `detectLoop` mengulang anti-collision sampai deadline ⇒ pekerjaan blocking
 * itu jalan di thread yang memanggil (di app = main thread) ⇒ layar beku
 * ~8 detik, persis seperti laporan klien ("error muncul lama").
 *
 * Aturan yang dikunci: **[GateCardCoordinator.processTap] wajib memindahkan
 * pembacaan kartu ke thread background** ⇒ UI tetap responsif & error yang
 * muncul cepat.
 */
class GateCardCoordinatorCardReadThreadTest {

    private class RecordingUidReader : UidReader {
        val threadName = AtomicReference<String>("(belum dijalankan)")
        var detectCalls = 0

        override fun detectUid(timeoutMs: Int): String {
            detectCalls++
            threadName.set(Thread.currentThread().name)
            return "CB77F59F"
        }
    }

    private class FakeGateCardApi : GateCardApi {
        private val data = GateCardData(
            cardId = 1,
            cardUid = "CB77F59F",
            kodeGate = 2,
            balanceBefore = 50_000,
            balanceAfter = 25_000,
            fee = 25_000,
            mayOpenBarrier = true,
        )

        override suspend fun cardInquiry(body: GateCardInquiryRequest): ApiEnvelope<GateCardData> =
            ApiEnvelope(data = data)

        override suspend fun cardDeduct(body: GateCardDeductRequest): ApiEnvelope<GateCardData> =
            ApiEnvelope(data = data)

        override suspend fun cardRollback(body: GateCardRollbackRequest): ApiEnvelope<GateCardData> =
            ApiEnvelope(data = data)
    }

    @Test
    fun `pembacaan kartu dijalankan di thread background bukan thread pemanggil`() {
        val reader = RecordingUidReader()
        val coordinator = GateCardCoordinator(
            uidReader = reader,
            gateApi = FakeGateCardApi(),
            openBarrier = { true },
            deviceReady = { true },
        )

        val callerThread = Thread.currentThread().name
        runBlocking {
            coordinator.processTap(timeoutMs = 8000)
        }

        assertTrue("pembacaan kartu harus dijalankan", reader.detectCalls == 1)
        assertNotEquals(
            "baca kartu tidak boleh jalan di thread pemanggil (UI beku ~8 detik)",
            callerThread,
            reader.threadName.get(),
        )
        assertTrue(
            "pembacaan kartu harus di thread background (bukan test worker)",
            reader.threadName.get().startsWith("DefaultDispatcher") ||
                reader.threadName.get().startsWith("OkHttp") ||
                reader.threadName.get().contains("pool"),
        )
    }
}
