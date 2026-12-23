package id.mdd.ticketing.gate.hardware

/**
 * ⭐ FASE 1 — **Transport** ke hardware gerbang (controller serial).
 *
 * Dipisah ke modul `:shared` (bukan `:bridge`) karena dipakai **dua** pihak:
 * · `:gate`  → `GateBarrierController` (pembuka palang saat tap kartu)
 * · `:bridge` → route `POST /barrier/open` (dipakai PWA web)
 *
 * Previously interface ini hidup sebagai `fun interface` **nested** di dalam
 * `BarrierService` (modul `:bridge`). Dipindah ke sini ⇒:
 * · satu tipe untuk gate & bridge (tidak ada kelas dobel),
 * · `:gate` tidak perlu tahu soal `:bridge` untuk hal ini,
 * · implementasi transport (Fase 3) bisa hidup di `:shared` juga.
 *
 * ⭐ Kontrak: `send()` mengembalikan **respons mentah** dari perangkat, atau
 * `null` kalau tidak ada respons (timeout / port gagal). Penilaian
 * sukses/tidak tetap milik [GateBarrierProtocol] — bukan interface ini.
 */
fun interface BarrierTransport {

    /**
     * Kirim perintah ke perangkat gerbang, kembalikan respons mentah.
     *
     * @param command perintah mis. `*OUT1ON#` (tanpa spasi)
     * @return respons mis. `OUTPUT ON OK`, atau `null` kalau tidak ada respons
     */
    fun send(command: String): String?
}
