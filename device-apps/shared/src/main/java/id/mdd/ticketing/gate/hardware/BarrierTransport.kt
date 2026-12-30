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

/**
 * ⭐⭐⭐ TRANSPORT YANG BISA DI-PROBE DENGAN TIMEOUT LEBIH SINGKAT.
 *
 * 30 Des 2026 — temuan dari DEX app vendor DECARD (`co.id.mdd.gatep18q`):
 * palang di Gate P18Q dikendalikan lewat **preference operator**:
 *
 * | key SharedPreferences vendor      | arti                                   |
 * |:----------------------------------|:---------------------------------------|
 * | `GATE_INTERFACE_PORT`             | device node palang (default `/dev/ttyS2`) |
 * | `GATE_INTERFACE_IN`               | channel **masuk** (default `1`)        |
 * | `GATE_INTERFACE_OUT`              | channel **keluar** (default `1`)       |
 * | `GATE_INTERFACE_WAIT_INPUT`       | timeout tunggu balasan (default `0`)   |
 *
 * ⭐ `GATE_INTERFACE_OUT` di-bind ke **Spinner** (`spGateOutputChannel`)
 * ⇒ teknisi di lapangan bisa mengubah channel palang ke 2 / 3.
 * ⇒ App yang **hardcode** channel 1 tidak akan pernah membuka palang
 *   di perangkat yang disetel operator ke channel lain.
 *
 * ⇒ Karena itu: (1) channel diprobe di semua kandidat, dan (2) probe memakai
 *   timeout **pendek** supaya pemindaian (port × baud × channel) tetap cepat.
 */
interface ProbeableBarrierTransport {

    /**
     * Kirim perintah dengan deadline **pendek** (untuk pemindaian kandidat).
     *
     * @param command perintah mis. `*OUT1OFF#`
     * @return respons mentah, atau `null` kalau tidak ada respons
     */
    fun probe(command: String): String?
}
