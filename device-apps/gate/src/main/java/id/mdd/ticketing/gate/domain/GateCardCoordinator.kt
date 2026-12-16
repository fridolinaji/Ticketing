package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.bridge.card.CardService
import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.card.CardException

/**
 * ⭐⭐⭐ ORKESTRATOR TAP KARTU — GATE.
 *
 * ⭐⭐⭐ URUTAN WAJIB (terverifikasi dari decompile vendor `2.0.54-D8-TKL`,
 * `Design-Trial-Kartu-End-to-End.md` §1 + §2.8):
 *
 * ```
 * 1. kartu ditap
 * 2. device baca kartu (UID, saldo, counter)
 * 3. device cek: saldo >= biaya gate?
 * 4. ⭐ device POTONG di kartu        ← value block ditulis, counter++
 * 5. device buka palang
 * 6. device catat LOKAL (antrean)
 * 7. device sync ke server            ← ASYNC, boleh offline
 * ```
 *
 * ⭐ **Tiga aturan turunan yang WAJIB dijaga di sini:**
 *
 * | # | Aturan | Diterapkan di |
 * |:-:|:--|:--|
 * | A | ⭐ Palang **TIDAK BOLEH** terbuka kalau potong saldo gagal | [processTap] — palang dipanggil HANYA setelah potong sukses |
 * | B | ⭐ Potong berhasil tapi palang gagal ⇒ **refund LANGSUNG KE KARTU** | [processTap] — catch palang → restore ke kartu |
 * | C | ⭐ Potong harus idempoten (anti tap ganda) | `MifareCardSession` punya counter anti-replay + `CardService` cek UID |
 *
 * ⭐⭐ **Palang TIDAK boleh menunggu server.** Server sync boleh offline.
 * Pembukaan palang ditentukan oleh sukses di **KARTU**.
 *
 * ⚠️ Class ini **tidak menyentuh HTTP** — pemanggil yang menangani sync
 * ke server (async, boleh offline).
 */
class GateCardCoordinator(
    private val cardService: CardService,
    /** Biaya gate (integer rupiah) — dari `product_price` hasil `gate/sync`. */
    private val feeProvider: () -> Int,
    /** Aksi buka palang. Return true kalau berhasil. */
    private val openBarrier: () -> Boolean,
    /**
     * ⭐⭐⭐ **FAIL-CLOSED** — apakah kunci perangkat sudah terverifikasi?
     *
     * ⭐ **Default = `{ false }` (menolak)** — disengaja:
     * kalau ada pemanggil baru yang lupa meng-wire penjaga ini, gerbang
     * akan **menolak** tap (aman), bukan membuka palang tanpa bukti kunci
     * (bahaya). Production **wajib** mengoper callback yang benar.
     *
     * Implementasi produksi: `DeviceKeyReadiness.isVerified` — true hanya
     * kalau parity device↔server terbukti (lihat `DeviceKeyReadiness`).
     */
    private val deviceReady: () -> Boolean = { false },
) {

    /** Hasil satu tap kartu di gate. */
    data class TapOutcome(
        val state: CardGateState,
        /** Saldo sebelum potong (null kalau kartu tidak terbaca). */
        val balanceBefore: Int? = null,
        /** Saldo setelah potong / refund. */
        val balanceAfter: Int? = null,
        /** Biaya gate yang dipakai. */
        val fee: Int = 0,
        /** UID kartu (hex). */
        val uidHex: String? = null,
    )

    /**
     * ⭐⭐⭐ Proses satu tap kartu — inti alur gate.
     *
     * @param timeoutMs timeout pencarian & operasi kartu.
     * @param expectedUidHex UID yang diharapkan (dari server). Kalau diberikan
     *   dan kartu yang ditap berbeda ⇒ **ditolak sebelum potong**.
     * @return hasil tap, termasuk state final untuk UI.
     */
    fun processTap(
        timeoutMs: Int = 5000,
        expectedUidHex: String? = null,
    ): TapOutcome {
        val fee = feeProvider()

        // ── ⭐⭐⭐ LANGKAH 0: PENJAGA KUNCI PERANGKAT (fail-closed) ────
        //
        // Dicek **SEBELUM kartu disentuh sama sekali**: tidak ada baca
        // saldo, tidak ada potong saldo, tidak ada buka palang.
        //
        // Alasan: kalau kunci perangkat tidak terverifikasi, kita tidak
        // tahu apakah value block kartu bisa ditafsirkan & ditulis dengan
        // benar. Menyetor/motong dengan kunci yang salah = saldo rusak
        // tanpa jejak.
        if (!deviceReady()) {
            return TapOutcome(
                state = CardGateState.Error(
                    code = TicketingCode.DEVICE_KEY_NOT_READY,
                    message = "Kunci perangkat belum terverifikasi — gerbang menolak " +
                        "tap. Jalankan provisioning / periksa key ceremony.",
                    stage = CardStage.DEVICE_KEY,
                ),
                fee = fee,
            )
        }

        // ── ⭐⭐⭐ LANGKAH 0b: HARGA GATE BELUM DIKETAHUI ─────────────
        //
        // `feeProvider()` mengembalikan `GateFeeCache.fee`. Nilai 0 berarti
        // **"harga belum diketahui"** — BUKAN "gratis" (lihat `GateFeeCache`).
        //
        // Kenapa wajib fail-closed:
        // - Kalau diteruskan, `require(amount > 0)` di `MifareCardSession`
        //   melempar exception generik ("Nominal potong harus > 0") —
        //   tidak informatif untuk operator.
        // - Kalau filter itu dihapus, saldo TIDAK berkurang tapi palang
        //   tetap terbuka ⇒ pelanggan masuk gratis & pendapatan hilang.
        //
        // Dicek **SEBELUM kartu disentuh** — sama seperti penjaga kunci
        // perangkat di atas. Harga tidak diketahui ⇒ tidak ada transaksi.
        if (fee <= 0) {
            return TapOutcome(
                state = CardGateState.Error(
                    code = TicketingCode.GATE_FEE_NOT_READY,
                    message = "Harga gerbang belum diketahui — gerbang menolak tap. " +
                        "Sync master gagal atau belum pernah dijalankan.",
                    stage = CardStage.READ,
                ),
                fee = fee,
            )
        }

        // ── Langkah 2: baca kartu ──────────────────────────────────
        val read = try {
            cardService.read(expectedUidHex = expectedUidHex, timeoutMs = timeoutMs)
        } catch (e: CardException) {
            return TapOutcome(
                state = CardGateState.Error(
                    code = e.ticketingCode,
                    message = e.message ?: "Gagal membaca kartu",
                    stage = CardStage.READ,
                ),
                fee = fee,
            )
        }

        val uid = read.uidHex

        // ── Langkah 3: cek saldo cukup ─────────────────────────────
        val readState = CardGateFlow.onCardRead(
            uidHex = uid,
            balance = read.balance,
            fee = fee,
            counter = read.counter,
        )

        if (readState is CardGateState.InsufficientFund) {
            // ⭐ Aturan A: palang TIDAK dibuka. Fungsi `openBarrier` tidak
            //   dipanggil sama sekali di jalur ini.
            return TapOutcome(
                state = readState,
                balanceBefore = read.balance,
                fee = fee,
                uidHex = uid,
            )
        }

        val cardRead = readState as CardGateState.CardRead

        // ── Langkah 4: POTONG di kartu ─────────────────────────────
        val deducted = try {
            cardService.deduct(
                amount = fee,
                timeoutMs = timeoutMs,
                expectedUidHex = expectedUidHex,
            )
        } catch (e: CardException) {
            return TapOutcome(
                state = CardGateState.Error(
                    code = e.ticketingCode,
                    message = e.message ?: "Gagal memotong saldo",
                    stage = CardStage.DEDUCT,
                ),
                balanceBefore = read.balance,
                fee = fee,
                uidHex = uid,
            )
        }

        val afterDeduct = CardGateFlow.onDeductSuccess(cardRead) as CardGateState.Deducted

        // ── Langkah 5: buka palang ─────────────────────────────────
        val barrierOk = try {
            openBarrier()
        } catch (t: Throwable) {
            false
        }

        if (!barrierOk) {
            // ⭐⭐ Aturan B: potong berhasil tapi palang gagal ⇒
            //   refund LANGSUNG KE KARTU (bukan ke server).
            val restored = try {
                cardService.topUp(
                    amount = fee,
                    timeoutMs = timeoutMs,
                    expectedUidHex = expectedUidHex,
                )
                true
            } catch (e: CardException) {
                // ⛔ Gagal refund — ini kondisi SERIUS: saldo hilang di kartu
                //   tapi palang juga tidak terbuka. Harus dilaporkan operator
                //   (tidak boleh diswallpaper diam-diam).
                return TapOutcome(
                    state = CardGateState.Error(
                        code = e.ticketingCode,
                        message = "PALANG GAGAL DAN REFUND KE KARTU GAGAL — " +
                            "minta bantuan teknisi (saldo kartu berkurang ${fee})",
                        stage = CardStage.ROLLBACK,
                    ),
                    balanceBefore = read.balance,
                    balanceAfter = deducted.balance,
                    fee = fee,
                    uidHex = uid,
                )
            }

            val barrierFailed = CardGateFlow.onBarrierFailed(afterDeduct) as CardGateState.BarrierFailed
            return TapOutcome(
                state = CardGateFlow.onRollbackSuccess(barrierFailed),
                balanceBefore = read.balance,
                balanceAfter = read.balance,
                fee = fee,
                uidHex = uid,
            )
        }

        // ── Berhasil: palang terbuka, saldo terpotong ──────────────
        return TapOutcome(
            state = afterDeduct,
            balanceBefore = read.balance,
            balanceAfter = deducted.balance,
            fee = fee,
            uidHex = uid,
        )
    }

    /**
     * ⭐ Apakah hasil tap ini boleh membuka palang?
     *
     * ⭐ Delegasikan ke [CardGateFlow.canOpenBarrier] — **satu sumber
     * kebenaran** untuk aturan A, supaya tidak ada dua implementasi
     * aturan yang bisa berbeda.
     */
    fun canOpenBarrier(outcome: TapOutcome): Boolean =
        CardGateFlow.canOpenBarrier(outcome.state)

    /**
     * ⭐ Apakah perlu refund ke kartu?
     *
     * Delegasikan ke [CardGateFlow.needsRollback].
     */
    fun needsRollback(outcome: TapOutcome): Boolean =
        CardGateFlow.needsRollback(outcome.state)
}
