package id.mdd.ticketing.gate.hardware

import java.io.File

/**
 * ⭐⭐⭐ DISCOVERY PORT SERIAL — kandidat palang tanpa asumsi path.
 *
 * 28 Des 2026 (Aji): palang harus **sustain di segala kondisi** ⇒ jangan
 * bergantung pada satu path hardcode (`/dev/ttyS2`).
 *
 * ⭐ Facts dari tablet uji T2mini (28 Des 2026):
 * ```
 * /dev/tty        (rw)
 * /dev/ttyHSL0    (r)   ← read-only
 * /dev/ttyHSL1    (rw)
 * /dev/ttyHSL2    (rw)
 * /dev/ttyHSL3    (rw)
 * /dev/ttyS2      ✗ tidak ada di tablet ini
 * ```
 * ⇒ device yang **bisa** read+write = kandidat ⇒ urutan berdasarkan
 * "ketika vendor" (`ttyS*` > `ttyHSL*` > `tty*` lain > `ttyUSB/ttyACM`).
 */
object SerialPortDiscovery {

    /** ⭐ Port yang **tidak boleh** dipakai palang (dipakai reader board). */
    private val READER_PATTERNS = listOf("/dev/dc_", "/dev/spidev", "/dev/dcspi")

    /**
     * ⭐⭐⭐ Awalan nama port **hantu kernel** — BUKAN perangkat nyata.
     *
     * 30 Des 2026 — tablet klien reported 30 port begini (`ttyC*`, `ttyGS*`,
     * `ttyP*`, `ttyPD/PE/Pf`). Membuka port hantu = `write` menggantung ⇒
     * palang tidak pernah terbuka (timeout) dan teknisi mengira relay rusak.
     *
     * ⇒ Port hantu dibuang dari kandidat. `ttyS*` (UART onboard) tetap
     *   dipertahankan karena itu default relay palang (`/dev/ttyS2`).
     */
    private val PHANTOM_SERIAL_PATTERNS = listOf("ttyC", "ttyGS", "ttyP")

    /**
     * ⭐ Kandidat port serial, urut dari yang paling mungkin.
     *
     * @param root folder device (default `/dev`) — bisa diarahkan ke temp dir saat test.
     * @param exclude path yang sedang dipakai (mis. node reader).
     */
    fun candidates(
        root: File = File("/dev"),
        exclude: Set<String> = emptySet(),
    ): List<String> {
        val files = runCatching { root.listFiles() }.getOrNull() ?: return emptyList()
        val paths = files
            .filter { it.name.startsWith("tty") }
            // ⭐⭐⭐ Buang port hantu kernel (lihat `PHANTOM_SERIAL_PATTERNS`).
            //    `fileName` diambil eksplisit supaya tidak tertukar dengan
            //    objek `File` (filter sebelumnya diam-diam tidak memfilter).
            .filterNot { file ->
                val fileName = file.name
                // ⭐⭐⭐ 30 Des 2026 — **case-insensitive**. Logcat device asli:
                //   avc: denied { getattr } for path="/dev/ttyp1"
                // ⇒ `ttyp1` TIDAK tertangkap pola "ttyP" (huruf 'p' kecil) ⇒
                //   app wasting ~10 detik untuk probe port hantu tiap percobaan.
                //   Pola dibandingkan lowercase agar "ttyP"/"ttyp"/"ttyC" dsb kena.
                val lower = fileName.lowercase()
                PHANTOM_SERIAL_PATTERNS.any { pattern -> lower.startsWith(pattern.lowercase()) }
            }
            .filter { it.isFile || it.exists() }
            .filter { path ->
                val p = path.absolutePath
                exclude.none { p == it } && READER_PATTERNS.none { p.startsWith(it) }
            }
            .map { it.absolutePath }

        val writable = paths.filter { runCatching { File(it).canWrite() }.getOrDefault(false) }
        val readable = paths.filter { runCatching { File(it).canRead() }.getOrDefault(false) }

        return (writable + readable)
            .distinct()
            .sortedWith(
                compareBy(
                    { if (it.contains("ttyS")) 0 else 1 },   // UART onboard (umumnya palang)
                    { if (it.contains("ttyUSB") || it.contains("ttyACM")) 3 else 2 },
                    { it },
                ),
            )
    }

    /**
     * ⭐⭐⭐ Kandidat UART **nyata** untuk reader — **bukan** relay palang.
     *
     * 30 Des 2026 — rekon device Gate asli **Decard P18Q**:
     * `/dev/dc_spi32765.0` **BUKAN tty** (`stty` → `tcgetattr: Invalid
     * argument` = ENOTTY) ⇒ adapter COM/termios di lib DECARD mustahil
     * (`open()` sukses fd=91 → `tcgetattr() failed` → `g_handle = -1`).
     * P18Q punya UART sungguhan: `/dev/ttyS1` (reader?) & `/dev/ttyS2`
     * (**relay palang**, default vendor) ⇒ ttyS2 dikecualikan supaya reader
     * dan palang tidak berebut port.
     *
     * @param root folder device (default `/dev`).
     * @param exclude path yang bukan reader (default: port relay vendor).
     */
    fun readerUartPaths(
        root: File = File("/dev"),
        exclude: Set<String> = setOf("/dev/ttyS2", "/dev/ttyHSL0"),
    ): List<String> {
        val files = runCatching { root.listFiles() }.getOrNull() ?: return emptyList()
        return files
            .map { it.absolutePath }
            .filter { p -> p.startsWith("/dev/ttyS") || p.startsWith("/dev/ttyHSL") }
            .filterNot { p -> p in exclude }
            .filter { p -> runCatching { File(p).canRead() }.getOrDefault(false) }
            .sorted()
    }

    /**
     * ⭐ Kandidat **node reader board** (SPI/UART DECARD) untuk mode `COM`.
     *
     * Di Gate asli node reader ≈ `/dev/dc_spi32765.0` ⇒ pola `dc_` / `dcspi`.
     * Node reader **tidak** boleh dipakai palang (dan sebaliknya).
     */
    fun boardReaderPaths(
        root: File = File("/dev"),
    ): List<String> {
        val files = runCatching { root.listFiles() }.getOrNull() ?: return emptyList()
        return files
            .map { it.absolutePath }
            .filter { p ->
                READER_PATTERNS.any { p.startsWith(it) } ||
                    (p.contains("dc") && p.contains("spi"))
            }
            .sorted()
    }
}

/**
 * ⭐⭐⭐ PABRIK KANDIDAT TRANSPORT PALANG — dari **profil** + **discovery**.
 *
 * ⭐ Kenapa banyak kandidat? Karena perangkat bisa berbeda (port berbeda,
 * USB-serial vs UART onboard, palang di jaringan). `AutoBarrierTransport`
 * sudah menangani: coba berurutan · cooldown per kandidat · fallback.
 */
object BarrierTransportFactory {

    /**
     * ⭐ Kandidat transport untuk sebuah profil palang.
     *
     * @param config profil dari server (null ⇒ default aman: `/dev/ttyS2`).
     * @param discoveryRoot folder `/dev` untuk discovery (default `/dev`).
     * @param exclude port yang dipakai reader.
     */
    fun candidates(
        config: BarrierConfig?,
        discoveryRoot: File = File("/dev"),
        exclude: Set<String> = emptySet(),
    ): List<BarrierTransport> {
        val cfg = config ?: defaultSerialConfig()
        return when (cfg.media) {
            BarrierMedia.TCP -> buildList {
                val endpoint = cfg.tcpEndpoint ?: return@buildList
                val host = endpoint.substringBeforeLast(':')
                val port = endpoint.substringAfterLast(':').toIntOrNull() ?: return@buildList
                add(TcpBarrierTransport(host, port, cfg.timeoutMs))
            }

            BarrierMedia.SERIAL -> buildList {
                val seen = linkedSetOf<String>()
                val primary = cfg.serialPort
                if (primary != null) seen += primary
                // ⭐ Hint vendor (device Gate asli) — kalau belum ada di daftar.
                seen += DEFAULT_VENDOR_PORTS
                // ⭐ Hasil discovery — hanya yang bisa read+write.
                //    ⭐ `ttyHSL*` DICUCUKI: di DEX vendor path itu dipakai
                //    `FirmwareUpgrade.StartUpgrade` ⇒ port firmware, bukan
                //    palang. Menulis ke sana berisiko merusak perangkat.
                seen += SerialPortDiscovery.candidates(discoveryRoot, exclude)
                    .filterNot { it.contains("ttyHSL") }

                // ⭐⭐⭐ MATRIKS KANDIDAT: port × baud × channel.
                //
                // Alasan (30 Des 2026, bukti DEX vendor `co.id.mdd.gatep18q`):
                //  · port palang  = preference `GATE_INTERFACE_PORT`
                //  · channel palang = preference `GATE_INTERFACE_OUT`
                //    (di-bind ke Spinner ⇒ teknisi bisa mengubahnya)
                //  · keduanya bisa berbeda dari default vendor ⇒ palang
                //    **mustahil** terbuka kalau app cuma menebak satu.
                //
                // Urutan = paling mungkin dulu: port vendor + baud vendor +
                // channel 1, lalu channel 2/3, lalu baud lain, lalu port lain.
                val ports = seen.toList()
                // ⭐ Baud dari profil selalu dicoba PERTAMA (kalau diisi server).
                val bauds = (listOf(cfg.baud) + BAUD_CANDIDATES).distinct()
                for (port in ports) {
                    for (baud in bauds) {
                        for (ch in CHANNEL_CANDIDATES) {
                            add(
                                ChannelBoundTransport(
                                    SerialBarrierTransport(
                                        portPath = port,
                                        baud = baud,
                                        timeoutMs = cfg.timeoutMs,
                                    ),
                                    channel = ch,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * ⭐ Bentuk transport palang **aktif** dari profil (+ discovery).
     *
     * Mengembalikan `AutoBarrierTransport` ⇒:
     *  · kandidat dihitung **saat runtime** (perangkat yang dicabut/dicolak-colak
     *    langsung ketemu tanpa restart app),
     *  · ada **cooldown** per kandidat yang gagal,
     *  · **probe = perintah TUTUP relay** (fail-safe) memakai perintah & ekspektasi
     *    dari profil kalau ada.
     *
     * @return null kalau tidak ada kandidat sama sekali ⇒ palang tidak aktif
     *         (fail-closed ⇒ `503 barrier_unavailable`).
     */
    fun buildAuto(
        config: BarrierConfig?,
        probeChannel: Int = 1,
        exclude: Set<String> = emptySet(),
        discoveryRoot: File = File("/dev"),
    ): BarrierTransport? {
        val initial = candidates(config, discoveryRoot, exclude)
        if (initial.isEmpty()) return null
        return AutoBarrierTransport(
            candidates = { candidates(config, discoveryRoot, exclude) },
            probeChannel = probeChannel,
            probe = { transport -> probeWith(transport, config, probeChannel) },
        )
    }

    /**
     * ⭐ Probe kandidat: kirim perintah **tutup** & cocokkan respons.
     *
     * Memakai `expect_close` dari profil kalau ada; kalau tidak ⇒ aturan
     * standar `GateBarrierProtocol` (`OUTPUT OFF OK`).
     */
    fun probeWith(transport: BarrierTransport, config: BarrierConfig?, channel: Int): Boolean {
        // ⭐⭐⭐ Channel yang diuji = channel milik kandidat itu sendiri.
        // Kalau kandidat terikat channel (port × baud × channel), perintah
        // probe otomatis ditulis ulang ke channel kandidat ⇒ board yang
        // disetel operator ke channel 2/3 tetap terbaca.
        val effectiveChannel = (transport as? ChannelBoundTransport)?.channel ?: channel
        val command = config?.closeCommand ?: GateBarrierProtocol.closeCommand(effectiveChannel)
        // ⭐ Probe = timeout pendek supaya pemindaian kandidat cepat.
        val response = if (transport is ProbeableBarrierTransport) {
            transport.probe(command)
        } else {
            transport.send(command)
        }
        val expect = config?.expectClose
        return if (!expect.isNullOrBlank()) {
            response?.trim()?.uppercase()?.contains(expect.trim().uppercase()) == true
        } else {
            // ⭐⭐⭐ 30 Des 2026 — cocokkan respons board ASLI dengan perintah
            // (verifikasi channel), bukan "sukses apa pun".
            GateBarrierProtocol.matchesCommand(response, command)
        }
    }

    /** ⭐ Port default vendor (`GATE_INTERFACE_PORT` di tablet Gate asli). */
    val DEFAULT_VENDOR_PORTS: List<String> = listOf("/dev/ttyS2")

    /**
     * ⭐⭐⭐ Kandidat **baud rate** palang (30 Des 2026).
     *
     * Vendor memakai 9600 (default), tapi baud bisa berbeda di board lain
     * ⇒ dicoba berurutan dari yang paling mungkin.
     */
    val BAUD_CANDIDATES: List<Int> = listOf(9_600, 115_200, 19_200)

    /**
     * ⭐⭐⭐ Kandidat **channel relay** palang (30 Des 2026).
     *
     * Bukti: preference vendor `GATE_INTERFACE_OUT` (default `1`) di-bind
     * ke Spinner `spGateOutputChannel` ⇒ operator bisa menyetel 1/2/3.
     */
    /**
     * ⭐⭐⭐ Kandidat **channel relay** palang.
     *
     * 30 Des 2026 — board ASLI (terverifikasi via ADB) menjawab pada
     * channel 1, 2 **dan** 3 (`*out1offok#`, `*out2offok#`, `*out3offok#`).
     * DEX vendor memuat `OUT 1`..`OUT 4` ⇒ board mendukung **4 channel**
     * ⇒ channel 4 ikut dicoba (v0.3.9 masih 1..3 ⇒ channel 4 terlewat).
     */
    val CHANNEL_CANDIDATES: List<Int> = listOf(1, 2, 3, 4)

    /**
     * ⭐ Profil default aman (dipakai kalau server tidak mengirim profil).
     *
     * Mengikuti setting vendor: `/dev/ttyS2` · 9600 · channel 1 · 5 detik.
     */
    fun defaultSerialConfig(): BarrierConfig = BarrierConfig(
        media = BarrierMedia.SERIAL,
        port = DEFAULT_VENDOR_PORTS.first(),
        host = null,
        baud = 9_600,
        channel = 1,
        openHoldMs = 5_000,
        openCommand = null,
        closeCommand = null,
        expectOpen = null,
        expectClose = null,
        // ⭐⭐⭐ 30 Des 2026 — tetap 1200 ms, SAMA dengan
        // `GateBarrierController.IO_TIMEOUT_MS`.
        //
        // ⚠️ Timeout DALAM (ini) harus SAMA dengan timeout LUAR (controller),
        //    kalau tidak, timeout dalam memotong lebih dulu.
        //
        // Ruang untuk "board lambat" TIDAK lewat memperpanjang timeout,
        // tapi lewat **reader thread + buffer persisten** di
        // `SerialBarrierTransport`: jawaban yang datang telat tetap
        // tersimpan ⇒ percobaan berikutnya langsung menemukannya.
        timeoutMs = 1_200,
        )
}
