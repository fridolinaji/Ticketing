# Analisis — Palang Gerbang (Gate Barrier)

> **Tanggal:** 23 Des 2026 · **Status:** 📋 **ANALISIS LENGKAP — 1 keputusan masih perlu Aji**
> **Sumber:** hasil analisis & rekam rekonsiliasi yang sudah ada (Nov 2026) + audit kode Gate APK hari ini.
> **Tujuan:** merangkum semua yang sudah diketahui tentang palang gerbang **tanpa** tablet, sehingga
> tinggal 1 perintah penentu yang perlu dijalankan begitu tablet bisa dijangkau.

---

## 1. Ringkas eksekutif

| # | Kesimpulan | Status |
|:-:|:--|:--|
| 1 | **Logika buka-palang sudah lengkap** di Gate APK: `GateCardCoordinator` → `GateBarrierController` → `BarrierService` → `GateBarrierProtocol`, sudah di-wire di `MainActivity.kt:220` | ✅ PROVEN |
| 2 | **Yang hilang hanya kaki I/O ke hardware**: `GateBarrierController.transport = null`, tak pernah diisi kode produksi ⇒ `open()` selalu `false` | ✅ PROVEN |
| 3 | Konsekuensinya saat ini: **deduct server sukses → palang gagal → rollback saldo** (fail-closed) ⇒ **pelanggan tidak bisa masuk** | ✅ PROVEN |
| 4 | ⭐ **Reader kartu di tablet Gate bukan USB, tapi SPI on-board** (`/dev/dc_spi32765.0`, 115200) ⇒ **UART `/dev/ttyS2` memang bebas dipakai palang** — kekhawatiran "port bentrok" **tidak berlaku** di tablet Gate | ✅ PROVEN (Rekon 11 Nov) |
| 5 | ⭐⭐ **Tablet Gate = DECARD `p18q_dual_extend`, Android 9, TIDAK ada root, SELinux permissive.** App gate vendor (`co.id.mdd.gatep18q`, app biasa di `/data/app`) **berhasil membuka port serial palang di lokasi** ⇒ **app non-root pun bisa** membuka port itu | ✅ PROVEN (Rekon 11 Nov + observasi lapangan) |
| 6 | ⭐⭐⭐ **Ada jalur serial NON-NDK** yang dipakai vendor: `p18qlib.serial.SerialDevice` + `com.decard.driver.utils.SerialPortFinder` ⇒ API platform tersembunyi **`android.serialport.SerialPort`** (MediaTek). ⇒ **Opsi E** (lihat §5) | 🟡 QUASI-PROVEN — perlu 1 cek di tablet |
| 7 | ✅ **Arsitektur yang berlaku sudah terkunci** — server-authoritative + **fail-closed total (K-A1, 17 Des 2026)**: server mati ⇒ tap **ditolak**, palang **tidak** buka. Spec 24 Nov (model kartu-dulu) **sudah digantikan**; acuan sekarang `specs/2026-12-17-kartu-token-uid-server-authoritative.md` | ✅ PROVEN (kode + spec, implementasi selesai 18 Des) |

---

## 2. Fakta perangkat keras — tablet Gate di lokasi Ecopark

Semua dari `Recon-Tablet-Gate-Existing.md` (11 Nov 2026, terverifikasi lewat output tool nyata).

| Properti | Nilai | Arti untuk palang |
|:--|:--|:--|
| Model | `p18q_dual_extend` | tablet DECARD |
| Manufacturer | `decard` | |
| Android | **9 (API 28)** | ⚠️ lebih tua dari Android 9? tidak — **API 28 = Android 9**; API minimum kita 24 ⇒ aman |
| Root | ❌ **tidak ada** (`uid=2000(shell)`, `/data/data` denied) | ⇒ solusi **wajib tanpa root** |
| SELinux | `permissive=1` | ⇒ hanya **DAC** (izin file) yang menghalangi, bukan MAC |
| IP statis | `192.168.2.165/24`, gateway `192.168.2.1`, server lokal `192.168.2.50` | jaringan gate |
| `eth0` | `NO-CARRIER` saat rekon | adaptor Ethernet USB `0bda:8152` belum tersambung |
| ⭐ **Reader kartu** | **SPI on-board**: `BasicOper.dc_open("COM", null, "/dev/dc_spi32765.0", 115200)` | ⭐ **bukan USB** ⇒ UART `/dev/ttyS*` **tidak dipakai reader** |
| App gate vendor | `co.id.mdd.gatep18q` v1.56, di `/data/app` (**app biasa, bukan system**) | ⇒ app non-root bisa buka port serial palang |
| SDK DECARD | `com.decard.libpos` di `/system/app/DecardProd/` | |
| ⭐ API serial vendor | `p18qlib.serial.SerialDevice` + `com.decard.driver.utils.SerialPortFinder` | ⇒ **platform API `android.serialport.SerialPort`** |
| USB terpasang | `0bda:8152` (USB LAN), `046d:c534` (Logitech), `0424:2514` (hub), **tidak ada reader USB** | |
| Device komposit | `0e8d:201c` (MediaTek) | ⇒ **`android.serialport.SerialPort` kemungkinan besar ada** di firmware ini |
| ⭐ Akses adb | **harus dari Windows** (`C:\Program Files (x86)\Minimal ADB and Fastboot\adb.exe`), WSL **tidak** melihat bus USB | ⇒ probe script harus dijalankan di sisi Windows |

**Protokol palang** (`docs/device/Kontrak-Device.md` §5, dari decompile APK gate):

| Perintah | Format | Respons |
|:--|:--|:--|
| Output ON | `*OUT{channel}ON#` | `OUTPUT ON OK` |
| Output OFF | `*OUT{channel}OFF#` | `OUTPUT OFF OK` |
| Trigger | `*TRIG{channel}#` | `TRIGGER OK` |
| Sensor | — | `INPUT ON` / `INPUT OFF` |

**9600 baud · 4 channel (1..4) · TIDAK ADA spasi · respons TIDAK memuat nomor channel.**

Setting device (kontrak §6): `GATE_INTERFACE_PORT=/dev/ttyS2` · `GATE_INTERFACE_IN=1` · `GATE_INTERFACE_OUT=1` · `GATE_INTERFACE_WAIT_INPUT=0` · `MODE_GATE_OUT=false`.

---

## 3. Peta kode — di mana logika palang kita

| Lapisan | File | Isi | Status |
|:--|:--|:--|:--|
| Protokol (murni) | `shared/.../gate/hardware/GateBarrierProtocol.kt` | bangun `*OUT1ON#`, parse `OUTPUT ON OK`, `isSuccess` | ✅ ada · **terkunci guardrail checksum** |
| Layanan | `bridge/.../gate/BarrierService.kt` | `open`/`close`/`trigger`; `Transport` ⇒ **typealias** ke `BarrierTransport` (`:shared`) | ✅ ada (Fase 1 ✅) |
| ⭐ Abstraksi transport | `shared/.../gate/hardware/BarrierTransport.kt` | `fun interface BarrierTransport { fun send(String): String? }` — **satu tipe** untuk `:gate` + `:bridge` | ✅ baru (Fase 1, 23 Des 2026) |
| ⭐ Lapisan percakapan (murni) | `shared/.../gate/hardware/SerialBarrierChannel.kt` | `commandFor` / `takeResponse` / `normalize` / `isSuccess` — **tanpa I/O**, diuji penuh di JVM | ✅ baru (Fase 2, 23 Des 2026) |
| Adapter | `gate/.../domain/GateBarrierController.kt` | `var transport: BarrierService.Transport? = null` (baris 43) | ⚠️ **null** |
| Orkestrator | `gate/.../domain/GateCardCoordinator.kt` | `processTap` → deduct server → `openBarrier()` → bila `false` ⇒ `gateApi.cardRollback()` | ✅ fail-closed |
| Wiring | `gate/.../MainActivity.kt:220` | `openBarrier = { GateBarrierController.open(ctx) }` | ✅ ada |
| Bridge | `bridge/.../http/BridgeRoutes.kt` | `POST /barrier/open` (dipakai PWA) | ⚠️ `barrier` di `BridgeRuntime` = `null` ⇒ route balas "tidak didukung" |
| Bridge runtime | `bridge/.../BridgeRuntime.kt` | `start(card, barrier, printer)` — **sudah menerima** barrier ✅ | ✅ |

⭐ **Guardrail:** `SharedCodeIntegrityTest` mengunci SHA-256 **8 berkas** termasuk `GateBarrierProtocol.kt` ⇒ **file itu tidak boleh diubah** (rencana kita sudah comply).

---

## 4. Yang tidak ada — akar masalah

```
GateBarrierController.transport : BarrierTransport? = null
```
Satu-satunya implementasi `BarrierTransport` di seluruh `device-apps/` = `FakeTransport` **di unit test**
(`bridge/src/test/.../BarrierServiceTest.kt`).
**Tidak ada** implementasi serial, USB, atau apa pun di kode produksi.

⭐ **Fase 1–2 sudah selesai (23 Des 2026):** abstraksi transport dipindah ke `:shared` + lapisan percakapan
murni (`SerialBarrierChannel`) dibuat & diuji — **tetap tanpa I/O**, jadi `open()` masih selalu `false`.
Yang tersisa: **kaki I/O** (Fase 3) — itu yang butuh keputusan A/B/E dari tablet.

⭐ Dan: **library palang vendor (`co.id.mdd.p18qlib`) tidak ada di repo** — korpus decompile yang kita punya (`.corpus/loket_apk`, 8.493 file `.java`) adalah APK **LOKET**, dan **tidak** memuat `GateInterface` maupun string protokol (`OUTPUT ON` / `*OUT` nol hasil). APK **gate** vendor (`co.id.mdd.gatep18q`, 22 MB) ada di tablet, **tidak** di disk ⇒ **transport wajib ditulis sendiri**.

---

## 5. Opsi transport — penilaian

| # | Opsi | Mekanisme | Root? | Risiko | Verdict |
|:-:|:--|:--|:--|:--|:--|
| **A** | **NDK/JNI + termios** | `open("/dev/ttyS2")` + `tcsetattr` 9600 8N1 + `poll()` + `read()` | tidak | perlu CMake baru (repo belum punya); DAC tetap berlaku | ✅ andal, **rekomendasi utama** |
| **B** | **felHR85 UsbSerial** | pure Kotlin, CDC/CH340/FTDI | tidak | **HANYA** untuk USB-serial adapter — bukan UART | ⭕ fallback kalau kabel palang diganti jadi USB adapter |
| **C** | Pakai `.so` vendor | `GateInterface` | — | ❌ lib tak ada di repo, JNI tak ter-export | ❌ gugur |
| ⭐ **E** | **Platform API `android.serialport.SerialPort`** | **refleksi** ke API MediaTek: `open(port, baud)` / `read` / `write` / `close` | tidak | **tidak terdokumentasi publik**; harus dicek availability-nya di firmware | ⭐ **kandidat kuat** — **persis mekanismenya yang dipakai vendor** (`p18qlib.serial.SerialDevice`) |

⭐ **Tentang "tanpa root":** tablet Gate **tidak ada root**nya, tapi app gate vendor (app biasa, non-system) **tetap berhasil** membuka port serial palang di lokasi. Jadi hambatannya **bukan** "butuh root" — melainkan **izin file `/dev/ttyS2`** (DAC), dan itu **terbukti bisa ditembus** oleh app biasa di perangkat ini.

---

## 6. ✅ Arsitektur yang berlaku — server-authoritative, fail-closed (K-A1)

⭐ **Spec 24 Nov 2026 (model kartu-dulu) sudah DIGANTIKAN.** Acuan sekarang =
`docs/superpowers/specs/2026-12-17-kartu-token-uid-server-authoritative.md`
(**"Arsitektur Kartu Token UID — Server-Authoritative, Nol Write Kartu"**, status ✅ implementasi selesai 18 Des 2026).

### Keputusan Aji 17 Des 2026 yang sudah terkunci

| Kode | Keputusan | Isi |
|:-:|:--|:--|
| **K-A1** | ⭐ **fail-closed total** | Gerbang **wajib online** ke server lokal. Server mati ⇒ **tap ditolak, palang TIDAK buka**, pesan jujur *"server tidak terjangkau"*. **Tidak ada** buffer/jatah offline, **tidak ada** jalur offline |
| **K-B3** | kartu lama hangus | kartu lama yang saldonya masih di value block ⇒ hangus, top-up ulang |
| **K-C** | tanpa aktivasi kartu | **nol write** ke kartu sepenuhnya — kartu hanya membawa identitas UID |

**Konsekuensi operasional yang disengaja** (tertulis di spec §6): *"gerbang macet saat server mati. Ini konsekuensi yang disengaja demi keamanan uang — saldo tak pernah keluar tanpa ledger server yang sah."* ⇒ 99 terminal gerbang butuh **LAN tersambung** ke server lokal `192.168.2.50`, plus **runbook fail-closed**, **supervisor** (restart server otomatis), dan **restore drill**.

### Alur gerbang yang berlaku sekarang

```
① kartu ditap → ② device BACA UID SAJA (TIDAK menulis kartu)
③ POST /dolan/v1/card/deduct ke SERVER (otoritatif; reff_no dihitung SEBELUM
  request ⇒ idempotency; session_id sama ⇒ replay, bukan tap baru)
④ server balas may_open_barrier = true  → ⑤ device BUKA PALANG
                    may_open_barrier = false → tap DITOLAK (kode bisnis diteruskan)
⑥ palang gagal → cardRollback ke SERVER (bukan refund ke kartu — kartu tak pernah disentuh)
⑦ palang gagal DAN rollback gagal → PALANG GAGAL DAN ROLLBACK KE SERVER GAGAL
   ⇒ tampil ke operator, minta bantuan teknisi (tidak boleh diswallpaper)
```

### Tiga aturan turunan yang WAJIB dijaga

| # | Aturan | Diterapkan di |
|:-:|:--|:--|
| **A** | Palang **TIDAK BOLEH** terbuka kalau server menolak / tidak terjangkau | `processTap()` — `openBarrier()` dipanggil **HANYA** setelah `may_open_barrier == true` |
| **B** | Potong berhasil tapi palang gagal ⇒ **rollback ke server** | `processTap()` → `gateApi.cardRollback()` (idempoten per `reff_no`) |
| **C** | Kunci perangkat belum terverifikasi ⇒ tolak **sebelum kartu disentuh** | `processTap()` — penjaga `deviceReady()` (default `{ false }` = menolak) |

**Invarian arsitektur relevan:** **I4** gerbang fail-closed · **I5** `kode_gate` selalu dari mapping server (`gate_sectors`), tak pernah dari payload device · **I6** anti-double-tap = server (idempotency + session + gate window), bukan counter kartu.

### Perbedaan model lama vs model yang berlaku

| | Model lama (24 Nov, kartu-dulu) | **Model sekarang (K-A1, 17 Des)** |
|:--|:--|:--|
| Sumber kebenaran saldo | value block kartu | **server** (`card_gate_balances`) |
| Potong | tulis value block di kartu | `POST /dolan/v1/card/deduct` → HTTP |
| Sync | async, boleh offline | **sync, wajib online** (fail-closed) |
| Anti tap ganda | counter MIFARE di kartu | **server** (idempotency + session + jendela 5 detik) |
| Rollback | refund ke **kartu** | **rollback ke SERVER** |
| Gerbang offline | bisa 100% offline | **wajib online** — macet, disengaja |

⭐ **Implikasi untuk pekerjaan palang:** transport palang **tidak mengubah** arsitektur ini. Yang kita kerjakan hanya **kaki I/O** agar `openBarrier()` benar-benar membuka palang — **di dalam** payung aturan A/B/C yang sudah terkunci.

## 6b. ⭐ Koneksi palang **sustain tanpa perlu menjalankan script**

Permintaan Aji (23 Des 2026): palang harus **bertahan dalam segala jenis kondisi**
tanpa teknisi menjalankan `probe-gate-serial.ps1`.

**Prinsip:** detect + pilih + pulih **otomatis di dalam app**.

| Kondisi lapangan | institutionalized di app |
|:--|:--|
| Beberapa UART (`/dev/ttyS0..2`) | **auto-select**: kandidat di-probe satu per satu; yang merespons dipakai |
| Kabel dicabut / dicolak | kandidat gagal ⇒ dicoret + **cooldown 30 detik** ⇒ dicoba lagi ⇒ **pulih sendiri** |
| Controller relay reboot | idem — kandidat dicoret, dicoba ulang setelah cooldown |
| Tablet sleep / app restart | daftar kandidat diambil **saat runtime** (supplier), bukan saat app start |
| USB-serial dicolak-colak | supplier mengembalikan daftar baru tiap kali kandidat dipilih |
| Semua kandidat mati | **fail-closed** ⇒ `send()` = `null` ⇒ palang tak dibuka ⇒ rollback ke server |

**Sudah diimplementasikan (Fase 4b, TDD):** `AutoBarrierTransport` di `:shared`
— auto-select · cache winner · auto-reconnect · cooldown 30 dtk · `status()` untuk UI & log.

⭐ **Fase 5 (23 Des 2026) — pengaturan & tombol Tes Palang:**
· `DeviceSettings` + `gateSerialPort` (default `/dev/ttyS2`) · `gateChannel` (1) · `gateOpenHoldMs` (5000) — tersimpan di DataStore.
· `GateBarrierInstaller` (apply / test / status) — `apply()` dipanggil **tiap kali pengaturan berubah**, bukan hanya saat app start ⇒ perangkat baru langsung terdeteksi.
· Slot `barrierSection` di layar Setup (khusus APK Gate) → `GateBarrierSetupSection`: field port/channel/durasi + **status palang** + tombol **Tes Palang** (dialog konfirmasi "palang terbuka 3 detik").
· ⭐ **Pabrik transport masih kosong** (`GateBarrierInstaller.transportFactory`) ⇒ sampai Fase 3 rampung, palang **tidak aktif** & status di layar mengatakannya terus terang — bukan diam-diam.
**Sisa (Fase 3, butuh tablet):** transport konkret per kandidat — NDK/JNI · platform API · UsbSerial.
Setelah itu: `AutoBarrierTransport { listOfNotNull(jni, platformApi, usbSerial) }` ⇒ **palang hidup tanpa setting manual**.

⭐ Además ada dua lapis keamanan di atasnya:
· **timeout keras 1200 ms** di thread I/O (Fase 4) ⇒ kabel mati tidak menggantung,
· **auto-close 5 detik** ⇒ relay tidak nyangkut terbuka.

## 7. Yang masih belum diketahui — & cara mendapatkannya dalam 1 perintah

| # | Tidak diketahui | Kenapa belum tahu | Cara mendapatkannya |
|:-:|:--|:--|:--|
| U1 | Mode/izin `/dev/ttyS2` (`ls -l`) | butuh shell di tablet | probe script |
| U2 | Apakah `android.serialport.SerialPort` **ada** di firmware ini | butuh shell di tablet | probe script |
| U3 | UART mana yang benar-benar aktif (`/proc/tty/driver/serial`) | butuh shell di tablet | probe script |
| U4 | Makna listrik `*TRIG{n}#` (sesaat atau toggle) | tidak ada di kontrak vendor | uji di lokasi (Fase 7) |
| U5 | Model papan relay & kabel ke tablet | rekonsiliasi visual | inspeksi fisik |
| U6 | Channel relay yang dipakai (1..4) | default setting vendor = 1 | uji `*OUT1ON#` s/d ada yang bereaksi |
| U7 | ⭐ **Keputusan §6** (server-mati ⇒ boleh buka atau tidak) | butuh Aji | **keputusan Aji** |

**U1–U3 & U6 bisa dijawab satu perintah** ⇒ sudah disiapkan:
`deploy/scripts/probe-gate-serial.ps1` (dijalankan **di Windows**, karena adb USB tidak terlihat dari WSL).
Selesai ⇒ keluaran memuat keputusan **A / B / E** + mode port + daftar UART.

---

## 8. Rekomendasi

1. **Jalankan probe script** begitu tablet tersambung (1 perintah, keluar keputusan A/B/E + mode port).
2. **Implementasi**: **Opsi A (NDK/JNI)** sebagai baseline — deterministik, tanpa bergantung API tersembunyi.
   **Opsi E** dipakai **jika** `android.serialport.SerialPort` terbukti ada (lebih sedikit kode, persis seperti vendor).
   Sifatnya: **A = guaranteed**, **E = bonus bila tersedia** ⇒ dua-duanya bisa hidup berdampingan (fallback berjenjang).
3. **Anti-ANR wajib**: `openBarrier` saat ini `() -> Boolean` (blocking) dipanggil dari `viewModelScope.launch` ⇒ **UI thread** ⇒ serial read = ANR. Wajib jadi `suspend` + `Dispatchers.IO` + timeout keras.
4. **Fail-closed jangan diubah**: palang hanya boleh buka kalau server bilang `may_open_barrier`; palang gagal ⇒ rollback.
5. **Butuh keputusan Aji** ⇒ §6 (opsi 1 atau 2).

---

## 9. Batas bukti (evidence boundary)

| Klaim | Status | Sumber |
|:--|:--|:--|
| `GateBarrierController.transport = null`, tak pernah diisi produksi | **PROVEN** | `gate/.../GateBarrierController.kt:43` + grep seluruh `device-apps/` |
| `BarrierService.Transport` = `fun interface { send(String): String? }` | **PROVEN** | `bridge/.../gate/BarrierService.kt` |
| Protokol: `*OUT{n}ON#` → `OUTPUT ON OK`, 9600 baud, 4 channel, tanpa spasi, respons tanpa nomor channel | **PROVEN** | `GateBarrierProtocol.kt` + `Kontrak-Device.md` §5 (decompile APK gate vendor) |
| `openBarrier: () -> Boolean` blocking, dipanggil dari `viewModelScope.launch` | **PROVEN** | `GateCardCoordinator.kt` + `GateViewModel.kt` |
| Rollback ke server kalau palang gagal | **PROVEN** | `GateCardCoordinator.processTap` → `gateApi.cardRollback` |
| `BridgeRuntime.start(card, barrier, printer)` menerima barrier | **PROVEN** | `bridge/.../BridgeRuntime.kt` |
| `BridgeLauncher.start()` tidak mengirim barrier | **PROVEN** | `bridge/.../android/BridgeLauncher.kt` |
| `GateBarrierProtocol.kt` terkunci guardrail checksum | **PROVEN** | `bridge/.../SharedCodeIntegrityTest.kt` |
| Tablet Gate = DECARD `p18q_dual_extend`, Android 9, tanpa root, SELinux permissive, IP `192.168.2.165` | **PROVEN** | `Recon-Tablet-Gate-Existing.md` (11 Nov 2026) |
| Reader kartu = **SPI on-board** `/dev/dc_spi32765.0` 115200 (bukan USB) | **PROVEN** | `Recon-Tablet-Gate-Existing.md` — `BasicOper.dc_open(...)` |
| App gate vendor = `co.id.mdd.gatep18q` v1.56, app biasa di `/data/app` | **PROVEN** | `Recon-Tablet-Gate-Existing.md` |
| `p18qlib.serial.SerialDevice` + `SerialPortFinder` ada di APK gate | **PROVEN** | `Recon-Tablet-Gate-Existing.md` §9 |
| adb harus dari Windows (WSL tak lihat bus USB) | **PROVEN** | `Recon-Tablet-Gate-Existing.md` §1 |
| **`android.serialport.SerialPort` benar-benar ada di firmware ini** | ⚠️ **QUASI-PROVEN** | disimpulkan dari `p18qlib.serial.SerialDevice` + device MediaTek ⇒ wajib dicek |
| Izin `/dev/ttyS2` untuk app non-root | ⚠️ **QUASI-PROVEN** | app gate vendor (non-root) berhasil ⇒ kemungkinan besar |
| `/dev/ttyS2` = port palang di tablet ini | ⚠️ **QUASI-PROVEN** | default vendor `GATE_INTERFACE_PORT`; belum dicek di tablet |
| Arti `*TRIG{n}#` | ❌ **TIDAK DIKETAHUI** | tidak ada di kontrak ⇒ tidak dipakai di v1 |
| Aturan model lama "potong kartu dulu" (spec 24 Nov) | **PROVEN** (tertulis) — **telah digantikan** oleh K-A1 | `Diskusi-Trial-Kartu-2026-11-24.md` §3 |
| Aturan yang berlaku: **fail-closed total** (server mati ⇒ tolak tap, palang tak buka) | **PROVEN** | `specs/2026-12-17-kartu-token-uid-server-authoritative.md` §6 (K-A1) + `GateCardCoordinator` (aturan A/B/C) |
| Aturan A/B/C terimplementasi di `GateCardCoordinator` + `deviceReady()` default menolak | **PROVEN** | `gate/.../domain/GateCardCoordinator.kt` |
| Library palang vendor tidak ada di repo | **PROVEN** | `find`/`nm`/`grep` pada `.corpus` + `jniLibs` |

### Koreksi terhadap analisis sebelumnya
- "Port `/dev/ttyS2` berisiko bentrok dengan reader kartu" ⇒ **tidak berlaku di tablet Gate**: reader-nya **SPI on-board**, bukan UART. (String `/dev/ttyS1|ttyS2` di `libSmartPosJni.so` berasal dari **lib EDC/SmartPos** yang dipakai di tablet **LOKET**, bukan Gate.)
- "Butuh root untuk buka serial" ⇒ **tidak**: tablet Gate tanpa root, dan app gate vendor (non-root) tetap berhasil buka port palang di lokasi.
- "Tiga opsi A/B/C" ⇒ **tambah Opsi E** (platform API `android.serialport.SerialPort`) yang justru dipakai vendor.

---

*23 Des 2026 · disusun dari rekam analisis Nov 2026 + audit kode Gate hari ini · tanpa akses tablet*
