package id.mdd.ticketing.shared.card

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * ⭐⭐⭐ LOOP PEMBACA KARTU dari reader hardware (DECARD USB / vendor).
 *
 * ⭐⭐⭐ MENGAPA KELAS INI (temuan 3 Des 2026, tablet SUNMI T2mini LOKET)
 * ------------------------------------------------------------------------
 * Gejala: kasir menempelkan kartu ke reader DECARD → **app LOKET tidak merespons**.
 *
 * Bukti (tablet `TN03201E40006`):
 *  - reader **ter-enumerate** ✅ (`UsbHostManager: Added device ... VID=9595 PID=40961`)
 *  - app **berhasil membuka** reader ✅ (`UsbReaderProvider: OPEN_WITHOUT_ASKING`)
 *  - `POST /api/v1/card-validation` **tidak pernah** muncul saat kartu ditap
 *  - `LoketViewModel.onCardRead()` ada, tapi **tidak ada pemanggil**
 *  - **tidak ada loop `findCard()`** di modul loket maupun gate
 *
 * ⇒ Adapter `CardReader` sudah ada (satu-satunya modul terikat vendor ✅), tapi
 *   tidak pernah dipanggil. UI LOKET sudah menulis "tap reader atau ketik" ⇒
 *   **designed, belum diimplementasikan**.
 *
 * ⭐⭐⭐ KONSEKUENSI UNTUK OPERATOR: kabel Micro-USB **harus dicabut** saat
 * reader dipakai (gadget mode ⇒ port USB-A tidak mensuplai VBUS ⇒ reader mati
 * power). Lihat `Desain-Loop-Pembaca-Kartu-Reader.md`.
 *
 * ⚠️ **Tidak ada nilai kartu, saldo, atau UID yang dicetak** ke log.
 */
class CardReaderPoller(
    /** Adapter reader (satu-satunya titik yang boleh memanggil JNI vendor). */
    private val reader: CardReader,
    /**
     * ⭐⭐⭐ Gerbang fail-closed. `false` ⇒ poller **tidak boleh** menyentuh
     * kartu (mis. parity kunci perangkat belum terverifikasi).
     */
    private val isReady: () -> Boolean,
    /** Dipanggil saat kartu terbaca: (nomor kartu, uid hex). */
    private val onCard: (number: String, uid: String) -> Unit,
    /** Status reader untuk UI: `true` = reader terdeteksi & siap. */
    private val onReaderState: (ready: Boolean) -> Unit = {},
    /** Jeda antar polling (ms). */
    private val pollIntervalMs: Long = 400L,
    /** Timeout baca per percobaan (ms). */
    private val readTimeoutMs: Int = 1500,
    /**
     * ⭐⭐⭐ Batas waktu menunggu kartu **dicabut** (ms).
     *
     * ⛔ Tanpa batas ⇒ poller MACET di loop "tunggu dicabut" ⇒ kartu
     *   berikutnya tidak pernah terbaca ⇒ operator harus restart APK
     *   (laporan field 3 Des 2026).
     */
    private val cardRemovalTimeoutMs: Long = 2500L,
    /**
     * ⭐ Dispatcher loop. Default [Dispatchers.IO] karena `findCard()`
     * memanggil JNI blocking. Di-inject supaya unit test bisa memakai
     * `StandardTestDispatcher` (virtual time).
     */
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
) {

    private var job: Job? = null

    /** UID terakhir yang sudah diproses — mencegah 1 tap memicu banyak aksi. */
    private var lastUid: String? = null

    /**
     * ⭐ Mulai polling. Idempotent — calling dua kali tidak membuat dua loop.
     *
     * ⭐ Loop dijalankan di [Dispatchers.IO] karena `findCard()` memanggil
     * JNI blocking ⇒ tidak boleh memblokir thread UI.
     */
    fun start(scope: CoroutineScope) {
        if (job?.isActive == true) return
        lastUid = null
        job = scope.launch(dispatcher) {
            android.util.Log.i("CardReaderPoller", "poller START (interval=${pollIntervalMs}ms)")
            var skipLogged = false
            while (isActive) {
                // ⭐ FAIL-CLOSED: tanpa kesiapan ⇒ jangan sentuh kartu.
                if (!isReady()) {
                    if (!skipLogged) {
                        android.util.Log.w("CardReaderPoller", "poller MENUNGGU: kunci perangkat belum terverifikasi (fail-closed)")
                        skipLogged = true
                    }
                    onReaderState(false)
                    delay(pollIntervalMs)
                    continue
                }
                if (skipLogged) {
                    android.util.Log.i("CardReaderPoller", "poller LANJUT: kunci perangkat terverifikasi")
                    skipLogged = false
                }

                val handle = runCatching { reader.findCard(readTimeoutMs) }.getOrNull()
                if (handle == null) {
                    onReaderState(true)
                    delay(pollIntervalMs)
                    continue
                }

                // ⭐⭐⭐ Status reader = SIAP juga saat kartu SEDANG terbaca.
                //
                // ⭐ Bukti (19 Des 2026, tablet T2mini): `onReaderState(true)`
                // HANYA dipanggil saat `findCard()` mengembalikan `null`
                // (reader kosong). Justru saat kartu ditap — kondisi paling
                // penting — status tak pernah di-update ⇒ UI buntet di
                // "Reader: belum terdeteksi" padahal reader jelas hidup
                // (`dc_open = 180`, `readCard OK`).
                onReaderState(true)

                val uid = handle.uidHex()
                if (uid != lastUid) {
                    lastUid = uid
                    // ⭐ Nomor kartu = uid hex; server mencari by `card_number`
                    //   ATAU `card_uid` ⇒ uid hex suffice sebagai identitas.
                    onCard(uid, uid)
                }

                // ⭐⭐⭐ Tunggu kartu dicabut ⇒ 1 tap = 1 aksi — DENGAN BATAS WAKTU.
                //   ⛔ Tanpa batas ⇒ poller macet ⇒ kartu berikutnya tak pernah
                //   terbaca ⇒ harus restart APK (bukti field 3 Des 2026).
                val deadline = System.currentTimeMillis() + cardRemovalTimeoutMs
                var removed = false
                while (isActive && System.currentTimeMillis() < deadline) {
                    if (!runCatching { reader.isPresent(handle) }.getOrDefault(false)) {
                        removed = true
                        break
                    }
                    delay(150)
                }
                // ⭐ Kartu dicabut ⇒ siap untuk tap berikutnya (1 tap = 1 aksi).
                //   Timeout tanpa dicabut ⇒ JANGAN reset `lastUid`, supaya kartu
                //   yang sama tidak memicu event berulang.
                if (removed) lastUid = null
            }
        }
    }

    /**
     * ⭐⭐⭐ Reset "kartu terakhir" ⇒ kartu yang **sama** boleh ditap lagi.
     *
     * Dipanggil saat kasir **menghapus** nomor kartu di field: operator ingin
     * tap kartu lain (bisa juga kartu yang sama) tanpa restart app.
     */
    fun resetLastUid() {
        lastUid = null
    }

    /** ⭐ Hentikan polling (lifecycle activity / ViewModel). */
    fun stop() {
        job?.cancel()
        job = null
        lastUid = null
    }
}
