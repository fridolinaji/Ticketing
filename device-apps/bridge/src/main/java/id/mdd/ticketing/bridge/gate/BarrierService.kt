package id.mdd.ticketing.bridge.gate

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
 */
class BarrierService(private val transport: Transport) {

    /** Transport ke hardware gerbang (implementasi nyata memakai SDK/port serial). */
    fun interface Transport {
        /** Kirim perintah, kembalikan respons mentah (null = tidak ada respons). */
        fun send(command: String): String?
    }

    /** Buka gerbang. */
    fun open(channel: Int = 1): Boolean {
        val response = transport.send(GateBarrierProtocol.openCommand(channel))
        return GateBarrierProtocol.isSuccess(response)
    }

    /** Tutup gerbang. */
    fun close(channel: Int = 1): Boolean {
        val response = transport.send(GateBarrierProtocol.closeCommand(channel))
        return GateBarrierProtocol.isSuccess(response)
    }

    /** Trigger (mis. buka sesaat lalu tutup otomatis). */
    fun trigger(channel: Int = 1): Boolean {
        val response = transport.send(GateBarrierProtocol.triggerCommand(channel))
        return GateBarrierProtocol.isSuccess(response)
    }
}
