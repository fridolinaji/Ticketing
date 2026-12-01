package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.gate.data.GateResult
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ⭐⭐⭐ TEST SYNC DEDUCT KE SERVER — gate wajib melaporkan potong saldo.
 *
 * ⭐⭐⭐ GAP YANG DIUJI:
 * `GateCardCoordinator.processTap()` hanya memotong di **kartu fisik**
 * (`cardService.deduct`). Tidak ada satu pun panggilan HTTP di kelas itu —
 * dan `GateRepository` hanya punya `inquiry/redeem/exit/sync`. Akibatnya
 * `cards.balance_cached` di server **tidak pernah sinkron** setelah tap
 * kartu di gerbang ⇒ laporan pendapatan kartu selalu salah.
 *
 * Bukti gap (hasil grep di repo):
 * - `grep 'deduct(' device-apps/gate/src/main/java/` → 1 hit, itu
 *   `cardService.deduct` (kartu), bukan HTTP.
 * - `GateApi` tidak punya endpoint deduct prepaid.
 * - Backend `GateController::transaction` hanya insert ke
 *   `card_transactions` — **tidak** update `cards.balance_cached`.
 *
 * ⭐ Kontrak yang diuji:
 * 1. Setelah potong di kartu sukses ⇒ server **harus** menerima deduct.
 * 2. Amount yang dikirim = biaya gate yang benar-benar dipotong.
 * 3. Identitas kartu yang dikirim = UID hex (server lookup by `card_uid`).
 * 4. Kegagalan sync server **tidak** boleh membatalkan palang — kartu sudah
 *    terpotong, jadi hasilnya harus masuk antrean (bukan error fatal).
 * 5. `reff_no` harus diteruskan ⇒ server idempoten, tidak double potong.
 */
class GateDeductSyncTest {

    /** Sinkronizer palsu yang MENGHITUNG request deduct. */
    private class RecordingDeductSync(
        private val result: GateResult<String> = GateResult.Success("OK"),
    ) : GateDeductSync {
        var calls = 0
        var lastAmount: Int? = null
        var lastCardRef: String? = null
        var lastReffNo: String? = null

        override suspend fun syncDeduct(
            cardRef: String,
            amount: Int,
            reffNo: String,
        ): GateResult<String> {
            calls++
            lastAmount = amount
            lastCardRef = cardRef
            lastReffNo = reffNo
            return result
        }
    }

    // ── helper ──────────────────────────────────────────────────────────────

    private fun outcomeDeducted(
        uidHex: String = "4B0502B9112233",
        balanceBefore: Int = 50_000,
        balanceAfter: Int = 25_000,
        fee: Int = 25_000,
    ) = GateCardCoordinator.TapOutcome(
        state = CardGateState.Deducted(
            uidHex = uidHex,
            balanceBefore = balanceBefore,
            balanceAfter = balanceAfter,
            fee = fee,
            counter = 1,
        ),
        balanceBefore = balanceBefore,
        balanceAfter = balanceAfter,
        fee = fee,
        uidHex = uidHex,
    )

    // ── test ────────────────────────────────────────────────────────────────

    @Test
    fun `setelah potong kartu sukses - server harus menerima deduct`() = runTest {
        val sync = RecordingDeductSync()
        val outcome = outcomeDeducted()

        GateDeductSyncPolicy.reportDeduct(sync, outcome, reffNo = "REFF-1")

        assertEquals("server harus menerima 1 request deduct", 1, sync.calls)
    }

    @Test
    fun `amount yang dikirim sama dengan biaya gate yang dipotong`() = runTest {
        val sync = RecordingDeductSync()
        val outcome = outcomeDeducted(fee = 25_000, balanceBefore = 50_000, balanceAfter = 25_000)

        GateDeductSyncPolicy.reportDeduct(sync, outcome, reffNo = "REFF-1")

        assertEquals(25_000, sync.lastAmount)
    }

    @Test
    fun `identitas kartu yang dikirim adalah UID hex kartu`() = runTest {
        val sync = RecordingDeductSync()
        val outcome = outcomeDeducted(uidHex = "4B0502B9112233")

        GateDeductSyncPolicy.reportDeduct(sync, outcome, reffNo = "REFF-1")

        assertEquals("4B0502B9112233", sync.lastCardRef)
    }

    @Test
    fun `reff_no diteruskan apa adanya untuk idempotensi server`() = runTest {
        val sync = RecordingDeductSync()
        val outcome = outcomeDeducted()

        GateDeductSyncPolicy.reportDeduct(sync, outcome, reffNo = "REFF-UNIK-1")

        assertEquals("REFF-UNIK-1", sync.lastReffNo)
    }

    @Test
    fun `kartu tidak terbaca - tidak ada request deduct ke server`() = runTest {
        val sync = RecordingDeductSync()

        GateDeductSyncPolicy.reportDeduct(
            sync,
            GateCardCoordinator.TapOutcome(
                state = CardGateState.Error(
                    code = -1,
                    message = "Gagal membaca kartu",
                    stage = CardStage.READ,
                ),
            ),
            reffNo = "REFF-1",
        )

        assertEquals("tidak boleh kirim deduct kalau kartu tidak terbaca", 0, sync.calls)
    }

    @Test
    fun `saldo tidak cukup - tidak ada request deduct ke server`() = runTest {
        val sync = RecordingDeductSync()

        GateDeductSyncPolicy.reportDeduct(
            sync,
            GateCardCoordinator.TapOutcome(
                state = CardGateState.InsufficientFund(
                    uidHex = "4B0502B9112233",
                    balance = 1_000,
                    fee = 25_000,
                ),
            ),
            reffNo = "REFF-1",
        )

        assertEquals("tidak boleh kirim deduct kalau saldo kurang", 0, sync.calls)
    }

    @Test
    fun `rollback palang gagal - tidak ada request deduct ke server`() = runTest {
        val sync = RecordingDeductSync()

        GateDeductSyncPolicy.reportDeduct(
            sync,
            GateCardCoordinator.TapOutcome(
                state = CardGateState.RolledBack(
                    uidHex = "4B0502B9112233",
                    restoredBalance = 50_000,
                ),
                balanceBefore = 50_000,
                balanceAfter = 50_000,
                fee = 25_000,
                uidHex = "4B0502B9112233",
            ),
            reffNo = "REFF-1",
        )

        assertEquals("saldo dikembalikan ke kartu, jangan laporkan deduct", 0, sync.calls)
    }

    @Test
    fun `gagal sync server tidak melempar exception - hasilnya diantrekan`() = runTest {
        val sync = RecordingDeductSync(result = GateResult.Failure(600, "offline"))
        val outcome = outcomeDeducted()

        val queued = GateDeductSyncPolicy.reportDeduct(sync, outcome, reffNo = "REFF-1")

        assertTrue("gagal sync harus diantrekan, bukan error fatal", queued)
    }

    @Test
    fun `sync server sukses tidak diantrekan`() = runTest {
        val sync = RecordingDeductSync(result = GateResult.Success("OK"))
        val outcome = outcomeDeducted()

        val queued = GateDeductSyncPolicy.reportDeduct(sync, outcome, reffNo = "REFF-1")

        assertFalse("sukses tidak perlu antrean", queued)
    }
}
