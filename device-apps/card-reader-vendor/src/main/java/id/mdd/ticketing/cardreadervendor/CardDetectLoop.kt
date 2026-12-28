package id.mdd.ticketing.cardreadervendor

/**
 * Hasil satu percobaan deteksi kartu.
 *
 * ⭐ Murni (tanpa JNI) supaya bisa diuji penuh di JVM.
 */
sealed interface DetectAttempt {
    /** Kartu terdeteksi (UID terbaca). */
    data class Found(val uid: ByteArray) : DetectAttempt

    /** Reader ada, tapi kartu belum terdeteksi (balasan `1003`). */
    object NoCard : DetectAttempt

    /** Reader belum siap: tidak ter-enumerate atau izin USB belum ada. */
    data class ReaderUnavailable(val reason: String) : DetectAttempt

    /** Driver error (exception / balasan tak terduga). */
    data class DriverError(val message: String) : DetectAttempt
}

/**
 * Hasil akhir satu siklus deteksi kartu.
 */
sealed interface DetectOutcome {
    data class Found(val uid: ByteArray) : DetectOutcome
    data class NotFound(val attempts: Int, val elapsedMs: Long) : DetectOutcome
    data class ReaderUnavailable(val reason: String) : DetectOutcome
    data class DriverError(val message: String) : DetectOutcome
}

/**
 * ⭐⭐⭐ POLICY deteksi kartu — mengulang anti-collision sampai deadline.
 *
 * ⭐ LATAR (lapangan 28 Des 2026, Gate APK "Kode 5 / Kartu tidak ditemukan"):
 * jalur native (`MddNativeEngine`) hanya melakukan **satu** percobaan
 * anti-collision ⇒ kartu yang diletakkan sedikit telat tidak pernah
 * terdeteksi ⇒ langsung "tidak ditemukan".
 *
 * Jalur DECARD bridge (`DecardBasicOperReaderBridge.findCard`) sudah
 * mengulang sampai timeout — dengan komentar eksplisit *"reader bisa butuh
 * beberapa percobaan sebelum kartu terdeteksi (kartu baru di-tap)"*.
 * Policy ini menyamakan perilaku itu, tanpa JNI.
 *
 * ⭐ Sifat:
 *  - [DetectAttempt.NoCard] ⇒ **diulang** sampai deadline (interval 200 ms).
 *  - [DetectAttempt.ReaderUnavailable] ⇒ gagal **cepat** (menunggu tidak
 *    membantu; operator harus memberi izin USB / menyalakan reader).
 *  - [DetectAttempt.DriverError] ⇒ gagal **cepat** (menyerang driver tidak
 *    akan memperbaikinya).
 */
class CardDetectLoop(
    private val now: () -> Long = { System.currentTimeMillis() },
    private val sleep: (Long) -> Unit = { Thread.sleep(it) },
    private val retryIntervalMs: Long = 200L,
) {

    fun run(timeoutMs: Int, attempt: () -> DetectAttempt): DetectOutcome {
        val startedAt = now()
        val deadline = startedAt + timeoutMs
        var attempts = 0
        while (true) {
            attempts++
            when (val result = attempt()) {
                is DetectAttempt.Found -> return DetectOutcome.Found(result.uid)
                is DetectAttempt.ReaderUnavailable ->
                    return DetectOutcome.ReaderUnavailable(result.reason)
                is DetectAttempt.DriverError ->
                    return DetectOutcome.DriverError(result.message)
                DetectAttempt.NoCard -> {
                    val remaining = deadline - now()
                    if (remaining <= 0L) {
                        return DetectOutcome.NotFound(attempts, now() - startedAt)
                    }
                    sleep(minOf(retryIntervalMs, remaining))
                }
            }
        }
    }
}
