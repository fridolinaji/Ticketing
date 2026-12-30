package id.mdd.ticketing.gate.domain

import id.mdd.ticketing.shared.api.TicketingCode
import id.mdd.ticketing.shared.card.CardException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * ⭐⭐⭐ ORKESTRATOR TAP KARTU — GATE (server-authoritative).
 *
 * ⭐⭐⭐ URUTAN WAJIB (arsitektur kartu token UID — K-C, 17 Des 2026):
 *
 * ```
 * 1. kartu ditap
 * 2. device BACA UID saja            ← TIDAK ada write ke kartu
 * 3. device deduct di SERVER         ← server yang memotong saldo
 * 4. device buka palang              ← HANYA kalau server bilang boleh
 * ```
 *
 * ⭐ **Perubahan fundamental vs. versi lama:**
 *
 * | | Versi lama | Versi sekarang |
 * |:--|:--|:--|
 * | Sumber saldo | value block kartu | **server** (`card_gate_balances`) |
 * | Potong | `cardService.deduct()` → WRITE kartu | `gateApi.cardDeduct()` → HTTP |
 * | Sync | async, boleh offline | **sync, wajib online** (fail-closed K-A1) |
 * | Anti tap ganda | counter MIFARE di kartu | **server** (idempotency + session + jendela 5 detik) |
 * | Rollback | refund ke KARTU | **rollback ke SERVER** |
 *
 * ⭐ **Tiga aturan turunan yang WAJIB dijaga:**
 *
 * | # | Aturan | Diterapkan di |
 * |:-:|:--|:--|
 * | A | ⭐ Palang **TIDAK BOLEH** terbuka kalau server menolak / tidak terjangkau | [processTap] — `openBarrier()` dipanggil HANYA setelah `may_open_barrier == true` |
 * | B | ⭐ Potong berhasil tapi palang gagal ⇒ **rollback ke server** | [processTap] — `gateApi.cardRollback()` |
 * | C | ⭐ Kunci perangkat belum terverifikasi ⇒ tolak **sebelum kartu disentuh** | [processTap] — penjaga `deviceReady()` |
 *
 * ⚠️ Class ini **tidak menulis kartu** — tidak ada `writeBlock`, tidak ada
 * `dc_write_hex`, tidak ada aktivasi. Kartu dibaca UID-nya saja.
 */
class GateCardCoordinator(
    /** ⭐ Reader HANYA untuk baca UID — tidak pernah menulis kartu. */
    private val uidReader: UidReader,
    /** ⭐ Server = sumber kebenaran saldo. */
    private val gateApi: GateCardApi,
    /**
     * ⭐ Aksi buka palang. Return true kalau berhasil.
     *
     * ⭐ FASE 4 — **suspending**: implementasi I/O serial (tulis + baca
     * respons) bersifat blocking. Kalau dipanggil dari thread UI ⇒ ANR saat
     * tap kartu. Karena itu kontrak ini suspending, dan implementasinya
     * memindahkan kerja blocking ke `Dispatchers.IO` + timeout keras
     * (lihat `GateBarrierController`).
     */
    private val openBarrier: suspend () -> Boolean,
    /**
     * ⭐⭐⭐ Kode terminal/gerbang device (mis. `GATE-01`).
     *
     * 30 Des 2026 — audit Gate asli (Decard P18Q): request `card/inquiry`,
     * `card/deduct`, `card/rollback` TIDAK mengirim identitas terminal ⇒
     * backend `AuthenticateDevice` harus brute-force bcrypt semua
     * kredensial (±11 kandidat ⇒ ±17 detik) dan bisa resolve ke device lain.
     * Endpoint QR (`ticket/inquiry`) sudah aman karena kirim `terminal`.
     */
    private val terminalCode: String = "",
    /** ⭐⭐⭐ SN device (penyempit kedua untuk resolve credential). */
    private val deviceSn: String = "",
    /**
     * ⭐⭐⭐ **FAIL-CLOSED** — apakah kunci perangkat sudah terverifikasi?
     *
     * ⭐ **Default = `{ false }` (menolak)** — disengaja:
     * kalau ada pemanggil baru yang lupa meng-wire penjaga ini, gerbang
     * akan **menolak** tap (aman), bukan membuka palang tanpa bukti kunci
     * (bahaya). Production **wajib** mengoper callback yang benar.
     *
     * Implementasi produksi: `DeviceKeyReadiness.isVerified` — true hanya
     * kalau parity device↔server terbukti.
     */
    private val deviceReady: () -> Boolean = { false },
) {

    /** Hasil satu tap kartu di gate. */
    data class TapOutcome(
        val state: CardGateState,
        /** Saldo sebelum potong (null kalau kartu tidak terbaca). */
        val balanceBefore: Int? = null,
        /** Saldo setelah potong / rollback. */
        val balanceAfter: Int? = null,
        /** Biaya gate yang dipakai (dari server). */
        val fee: Int = 0,
        /** UID kartu (hex). */
        val uidHex: String? = null,
    )

    /**
     * ⭐⭐⭐ Proses satu tap kartu — inti alur gate (server-authoritative).
     *
     * @param timeoutMs timeout pencarian & operasi kartu.
     * @return hasil tap, termasuk state final untuk UI.
     */
    suspend fun processTap(timeoutMs: Int = 5000): TapOutcome {
        // ── ⭐⭐⭐ LANGKAH 0: PENJAGA KUNCI PERANGKAT (fail-closed) ────
        //
        // Dicek **SEBELUM kartu disentuh sama sekali**: tidak ada baca
        // UID, tidak ada deduct, tidak ada buka palang.
        //
        // Alasan: kalau kunci perangkat tidak terverifikasi, kita tidak
        // tahu apakah reader bisa membaca UID dengan benar. Membaca UID
        // dengan kunci yang salah = deduct ke kartu yang salah.
        if (!deviceReady()) {
            return TapOutcome(
                state = CardGateState.Error(
                    code = TicketingCode.DEVICE_KEY_NOT_READY,
                    message = "Kunci perangkat belum terverifikasi — gerbang menolak " +
                        "tap. Jalankan provisioning / periksa key ceremony.",
                    stage = CardStage.DEVICE_KEY,
                ),
            )
        }

        // ── LANGKAH 1: BACA UID SAJA (TIDAK menulis kartu) ───────────
        //
        // ⭐⭐⭐ 28 Des 2026 — PEMBACAAN KARTU WAJIB DI THREAD BACKGROUND.
        //
        // ⭐ BUKTI LAPANGAN (tablet T2mini, Gate DEBUG 0.3.3):
        //   `dc_card_n_hex` (SDK DECARD) TIDAK punya parameter timeout ⇒
        //   `detectLoop` mengulang anti-collision sampai deadline ⇒ antara
        //   8 detik. Kalau itu jalan di thread pemanggil (= main thread di
        //   app), layar gerbang BEKU 8 detik persis seperti laporan klien
        //   ("error muncul lama"):
        //   `I/InputDispatcher: Window '...MainActivity' spent 8052.8ms`
        //
        // ⇒ `withContext(Dispatchers.IO)` memindahkan seluruh operasi
        //   blocking (native DECARD) ke thread worker ⇒ UI tetap responsif
        //   dan operator bisa melihat status "membaca kartu...".
        val uid = try {
            withContext(Dispatchers.IO) {
                uidReader.detectUid(timeoutMs).uppercase()
            }
        } catch (e: CardException) {
            // ⭐⭐⭐ 31 Des 2026 — kode ASLI lapisan reader HARUS ikut naik.
            //
            // BUG: `catch (e: Exception)` memetakan SEMUA kegagalan baca ke 5
            // (ERROR_INVALID_CARD "kartu tidak valid") ⇒ operator mengira
            // kartunya salah, padahal penyebab sebenarnya "reader belum siap"
            // (65485) / timeout (65486) / busy (65487) / kartu tak ada (65488).
            //
            // ⇒ `CardException.ticketingCode` dipakai apa adanya.
            return TapOutcome(
                state = CardGateState.Error(
                    code = e.ticketingCode,
                    message = e.message ?: "Kartu tidak terbaca — tap ulang.",
                    stage = CardStage.READ,
                ),
            )
        } catch (e: Exception) {
            // ⭐⭐⭐ Error yang TIDAK dikenal ⇒ kode "unknown" (65535), bukan 5.
            // 5 = "kartu tidak valid" ⇒ menyesatkan untuk exception tak dikenal.
            return TapOutcome(
                state = CardGateState.Error(
                    code = TicketingCode.ERROR_UNKNOWN,
                    message = e.message ?: "Kartu tidak terbaca — tap ulang.",
                    stage = CardStage.READ,
                ),
            )
        }

        // ── LANGKAH 2: DEDUCT DI SERVER (otoritatif) ──────────────────
        //
        // ⭐ `reff_no` dihitung SEBELUM request dan dipakai ulang saat
        //   retry ⇒ idempotency server mencegah potong ganda.
        // ⭐ `session_id` likewise — retry memakai sesi yang sama ⇒ server
        //   memperlakukannya sebagai replay, bukan tap baru.
        val reffNo = "GATE-${System.currentTimeMillis()}-$uid"
        val sessionId = "SES-$reffNo"

        val envelope = try {
            gateApi.cardDeduct(
                id.mdd.ticketing.shared.api.GateCardDeductRequest(
                    cardUid = uid,
                    reffNo = reffNo,
                    sessionId = sessionId,
                    terminal = terminalCode,
                    sn = deviceSn,
                )
            )
        } catch (e: Exception) {
            // ⭐ K-A1 fail-closed total: server tak terjangkau ⇒ tap DITOLAK,
            //   palang TIDAK boleh dibuka. Ini yang berbeda dari versi lama
            //   (yang boleh offline & potong di kartu).
            return TapOutcome(
                state = CardGateState.Error(
                    code = TicketingCode.ERROR_HOST_VALIDATION_FAILED,
                    message = "Server tidak terjangkau — gerbang menolak tap. " +
                        "Coba lagi atau hubungi operator.",
                    stage = CardStage.SYNC,
                ),
                uidHex = uid,
            )
        }

        val data = envelope.data

        if (data == null || !data.mayOpenBarrier) {
            // ⭐ Server menolak ⇒ palang TIDAK boleh dibuka (aturan A).
            //   Kode bisnis server (mis. 4099 saldo kurang, 4116 tap ganda,
            //   65488 kartu tak terdaftar) diteruskan ke operator.
            return TapOutcome(
                state = CardGateState.Error(
                    code = envelope.response?.code ?: TicketingCode.ERROR_UNKNOWN,
                    message = envelope.response?.message
                        ?: "Deduct ditolak server — gerbang menolak tap.",
                    stage = CardStage.DEDUCT,
                ),
                balanceAfter = data?.balanceAfter,
                fee = data?.fee ?: 0,
                uidHex = uid,
            )
        }

        // ── LANGKAH 3: BUKA PALANG ────────────────────────────────────
        val barrierOk = try {
            openBarrier()
        } catch (t: Throwable) {
            false
        }

        if (!barrierOk) {
            // ⭐⭐ Aturan B: potong berhasil tapi palang gagal ⇒ ROLLBACK
            //   ke SERVER (bukan refund ke kartu — kartu tidak pernah
            //   disentuh). `cardRollback` idempoten per `reff_no`.
            try {
                gateApi.cardRollback(
                    id.mdd.ticketing.shared.api.GateCardRollbackRequest(
                        cardUid = uid,
                        reffNo = reffNo,
                        sessionId = sessionId,
                        terminal = terminalCode,
                        sn = deviceSn,
                    )
                )
            } catch (e: Exception) {
                // ⛔ Rollback gagal — kondisi SERIUS: saldo terpotong di
                //   server tapi palang juga tidak terbuka. Harus dilaporkan
                //   operator (tidak boleh diswallpaper diam-diam).
                return TapOutcome(
                    state = CardGateState.Error(
                        code = TicketingCode.ERROR_UNKNOWN,
                        message = "PALANG GAGAL DAN ROLLBACK KE SERVER GAGAL — " +
                            "minta bantuan teknisi (saldo kartu berkurang " +
                            "${data.fee})",
                        stage = CardStage.ROLLBACK,
                    ),
                    balanceBefore = data.balanceBefore,
                    balanceAfter = data.balanceAfter,
                    fee = data.fee,
                    uidHex = uid,
                )
            }

            return TapOutcome(
                state = CardGateState.RolledBack(
                    uidHex = uid,
                    restoredBalance = data.balanceBefore,
                ),
                balanceBefore = data.balanceBefore,
                balanceAfter = data.balanceBefore,
                fee = data.fee,
                uidHex = uid,
            )
        }

        // ── Berhasil: palang terbuka, saldo terpotong di server ──────
        return TapOutcome(
            state = CardGateState.Deducted(
                uidHex = uid,
                balanceBefore = data.balanceBefore,
                balanceAfter = data.balanceAfter,
                fee = data.fee,
                counter = 0,
            ),
            balanceBefore = data.balanceBefore,
            balanceAfter = data.balanceAfter,
            fee = data.fee,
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
     * ⭐ Apakah perlu rollback ke server?
     *
     * Delegasikan ke [CardGateFlow.needsRollback].
     */
    fun needsRollback(outcome: TapOutcome): Boolean =
        CardGateFlow.needsRollback(outcome.state)
}
