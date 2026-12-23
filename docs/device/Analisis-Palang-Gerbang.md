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
| 7 | ⚠️ **Aturan klien ≠ aturan implementasi kita** — klien bilang *"potong kartu dulu, baru gerbang berputar"*; implementasi kita **server dulu** lalu rollback. Perlu **keputusan Aji** (lihat §6) | ❗ PERLU KEPUTUSAN |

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
| Layanan | `bridge/.../gate/BarrierService.kt` | `Transport` = `fun interface { send(String): String? }`; `open`/`close`/`trigger` | ✅ ada |
| Adapter | `gate/.../domain/GateBarrierController.kt` | `var transport: BarrierService.Transport? = null` (baris 43) | ⚠️ **null** |
| Orkestrator | `gate/.../domain/GateCardCoordinator.kt` | `processTap` → deduct server → `openBarrier()` → bila `false` ⇒ `gateApi.cardRollback()` | ✅ fail-closed |
| Wiring | `gate/.../MainActivity.kt:220` | `openBarrier = { GateBarrierController.open(ctx) }` | ✅ ada |
| Bridge | `bridge/.../http/BridgeRoutes.kt` | `POST /barrier/open` (dipakai PWA) | ⚠️ `barrier` di `BridgeRuntime` = `null` ⇒ route balas "tidak didukung" |
| Bridge runtime | `bridge/.../BridgeRuntime.kt` | `start(card, barrier, printer)` — **sudah menerima** barrier ✅ | ✅ |

⭐ **Guardrail:** `SharedCodeIntegrityTest` mengunci SHA-256 **8 berkas** termasuk `GateBarrierProtocol.kt` ⇒ **file itu tidak boleh diubah** (rencana kita sudah comply).

---

## 4. Yang tidak ada — akar masalah

```
GateBarrierController.transport : BarrierService.Transport? = null
```
Satu-satunya implementasi `Transport` di seluruh `device-apps/` = `FakeTransport` **di unit test**.
**Tidak ada** implementasi serial, USB, atau apa pun di kode produksi.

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

## 6. ⚠️ Konflik aturan: "kartu dulu" (klien) vs "server dulu" (kita)

**Aturan klien (tertulis, Diskusi-Trial-Kartu 24 Nov 2026 §3):**
> "ketika kartu di tap di gate dan saldo sudah berhasil terpotong dari kartu, maka dia akan menggerakkan/memutar motor/dinamo di palang gate agar terbuka."

**Implementasi kita (server-authoritative, fail-closed):**
```
tap → deduct di SERVER (deduct dulu di server, kartu BELUM tersentuh) → may_open_barrier?
        → palang dibuka → saldo server terpotong permanen
        → palang gagal → cardRollback (saldo server kembali)
```

| | Klien | Kita | Akibat |
|:--|:--|:--|:--|
| Sumber kebenaran saldo | **kartu** | **server** | |
| Urutan | potong kartu → palang | deduct server → palang | |
| Palang gagal | kartu sudah terpotong (butuh refund) | **rollback server** (aman) |
| Server mati | ⭐ "palang TIDAK boleh menunggu server" → **tetap boleh masuk** (kartu jadi bukti) | **tolak tap** (fail-closed) |

⭐ Perbedaan ini **sengaja** ada di desain kita (server-authoritative + fail-closed, hard rule "palang hanya boleh buka setelah server bilang boleh"), dan itu **lebih aman** untuk skipping payment. Tapi **berlawanan dengan expectation klien** ⇒ **perlu keputusan Aji**:

| Opsi | Isi | Konsekuensi |
|:-:|:--|:--|
| **1 (rekomendasi)** | **Tetap server-authoritative** seperti sekarang; cliente diberi tahu bahwa palang **tidak** bisa terbuka kalau server mati (fail-closed) | aman; harus dikomunikasikan ke operasional lokasi |
| 2 | **Server-authoritative, TAPI server mati ⇒ izinkan palang buka** dengan audit & antrean rollback | Risiko: tiket terjual tanpa server; perlu kompensasi/audit |

---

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
| Aturan klien "potong kartu dulu" | **PROVEN** (tertulis) | `Diskusi-Trial-Kartu-2026-11-24.md` §3 |
| Library palang vendor tidak ada di repo | **PROVEN** | `find`/`nm`/`grep` pada `.corpus` + `jniLibs` |

### Koreksi terhadap analisis sebelumnya
- "Port `/dev/ttyS2` berisiko bentrok dengan reader kartu" ⇒ **tidak berlaku di tablet Gate**: reader-nya **SPI on-board**, bukan UART. (String `/dev/ttyS1|ttyS2` di `libSmartPosJni.so` berasal dari **lib EDC/SmartPos** yang dipakai di tablet **LOKET**, bukan Gate.)
- "Butuh root untuk buka serial" ⇒ **tidak**: tablet Gate tanpa root, dan app gate vendor (non-root) tetap berhasil buka port palang di lokasi.
- "Tiga opsi A/B/C" ⇒ **tambah Opsi E** (platform API `android.serialport.SerialPort`) yang justru dipakai vendor.

---

*23 Des 2026 · disusun dari rekam analisis Nov 2026 + audit kode Gate hari ini · tanpa akses tablet*
