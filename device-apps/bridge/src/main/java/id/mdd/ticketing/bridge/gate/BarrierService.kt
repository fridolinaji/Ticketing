package id.mdd.ticketing.bridge.gate

import id.mdd.ticketing.gate.hardware.BarrierTransport
import id.mdd.ticketing.gate.hardware.GateBarrierProtocol

/**
 * ⭐ F6.10 — Operasi gerbang pada bridge.
 *
 * ⭐ **Protokol gerbang dipakai ulang byte-per-byte**
 * (`gate/hardware/GateBarrierProtocol.kt`) — bridge TIDAK menulis ulang
 * format perintah/respons. Modul `gate` adalah *application* module, jadi
 * filenya dimuat lewat `sourceSets` (bukan dipindah / diubah).
 *
 * Bridge hanya menambah 1 hal: transport (port serial/SDK) + pelaporan
 * berhasil/gagal.
 *
 * ⭐ FASE 1 — `Transport` **dipindah** ke modul `:shared`
 * ([BarrierTransport]) supaya `:gate` (pembuka palang) dan `:bridge`
 * (route `/barrier/open`) memakai **satu tipe yang sama** tanpa kelas dobel,
 * dan supaya implementasi transport (Fase 3) bisa hidup di `:shared` juga.
 *
 * ⭐ Catatan: Kotlin **tidak mendukung nested type alias**, jadi
 * `BarrierService.Transport` (yang dulu `fun interface` nested di kelas ini)
 * **dihapus** dan semua pemakaiannya diarahkan ke `BarrierTransport`.
 *
 * ⭐ Fail-closed (arsitektur K-A1, 17 Des 2026): palang **hanya** boleh
 * dibuka kalau server sudah mengizinkan (`may_open_barrier`). Kalau palang
 * gagal ⇒ coordinator melakukan **rollback ke SERVER** (bukan refund ke
 * kartu — kartu tidak pernah disentuh).
 */
class BarrierService(private val transport: BarrierTransport) {

    /** Buka gerbang. */
    fun open(channel: Int = 1): Boolean {
        val command = GateBarrierProtocol.openCommand(channel)
        val response = transport.send(command)
        // ⭐⭐⭐ 30 Des 2026 — respons board ASLI = `*out1onok#`
        // (bukan `OUTPUT ON OK`) ⇒ cocokkan dengan PERINTAH, channel diverifikasi.
        return GateBarrierProtocol.matchesCommand(response, command)
    }

    /** Tutup gerbang. */
    fun close(channel: Int = 1): Boolean {
        val command = GateBarrierProtocol.closeCommand(channel)
        val response = transport.send(command)
        return GateBarrierProtocol.matchesCommand(response, command)
    }

    /** Trigger (mis. buka sesaat lalu tutup otomatis). */
    fun trigger(channel: Int = 1): Boolean {
        val command = GateBarrierProtocol.triggerCommand(channel)
        val response = transport.send(command)
        return GateBarrierProtocol.matchesCommand(response, command)
    }
}
