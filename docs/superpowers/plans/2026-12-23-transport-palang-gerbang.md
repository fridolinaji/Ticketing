# Transport Palang Gerbang — Implementation Plan

> **For Hermes:** use `subagent-driven-development` skill to execute this plan task-by-task.
> Pain Aji: jangan pakai sub-agent — eksekusi inline di sesi ini, satu commit per fase.

**Goal:** Membuat palang gerbang **benar-benar terbuka** di Gate APK. Saat ini logika & protokolnya sudah ada, tapi **tidak ada transport ke hardware** ⇒ `open()` selalu `false` ⇒ setiap tap kartu berakhir **rollback saldo** (fail-closed), jadi tidak ada pelanggan yang bisa masuk.

**Architecture:** Tambah **transport serial** yang mengimplementasikan `BarrierService.Transport` (yang saat ini `null`). Alur yang sudah ada tidak diubah bentuknya: `GateCardCoordinator.processTap()` → deduct **di server** → `openBarrier()` → kalau `false` ⇒ `cardRollback()` ke server. Transport baru: `open()` kirim `*OUT1ON#` ke controller gerbang (9600 baud, 4 channel), baca `OUTPUT ON OK`, lalu tutup otomatis setelah `gateOpenHoldMs`. Semua I/O serial berjalan di `Dispatchers.IO` dengan **timeout keras** supaya tidak memblokir UI thread (saat ini `openBarrier` = lambda blocking ⇒ akan ANR).

**Tech Stack:** Kotlin 2.0.21 · AGP 8.7.3 · NDK 28.2 (CMake) · `java.io` + JNI/termios · minSdk 24 / targetSdk 35 · JDK 17 · Gradle 8.13.

**Arsitektur acuan (WAJIB ikut):** `docs/superpowers/specs/2026-12-17-kartu-token-uid-server-authoritative.md` — **server-authoritative, nol write kartu, fail-closed total (K-A1)** ✅ implementasi selesai 18 Des 2026. Spec 24 Nov (model kartu-dulu) **sudah digantikan** untuk aturan gerbang.

---

## 💡 Konsep

### 1. Yang sudah ada (tidak perlu dirombak)

| Komponen | Status | Lokasi |
|:--|:--|:--|
| Protokol perintah/respons | ✅ lengkap & pure | `shared/.../gate/hardware/GateBarrierProtocol.kt` |
| Layanan buka/tutup palang | ✅ ada | `bridge/.../gate/BarrierService.kt` |
| Adapter aplikasi | ✅ ada, tapi `transport = null` | `gate/.../domain/GateBarrierController.kt:43` |
| Orkestrator (deduct → buka → rollback) | ✅ sudah benar | `gate/.../domain/GateCardCoordinator.kt` |
| Wiring ke ViewModel | ✅ sudah ada | `gate/.../MainActivity.kt:220` |

**Protokol (dari `docs/device/Kontrak-Device.md` §5, hasil decompile APK vendor):**

| Perintah | Format | Respons | Catatan |
|:--|:--|:--|:--|
| Output ON | `*OUT{channel}ON#` | `OUTPUT ON OK` | **tanpa spasi** |
| Output OFF | `*OUT{channel}OFF#` | `OUTPUT OFF OK` | |
| Trigger | `*TRIG{channel}#` | `TRIGGER OK` | ⭐ makna listriknya **tidak terdokumentasi** |
| Input sensor | — | `INPUT ON` / `INPUT OFF` | |

Baud **9600**, 4 channel (OUT1..OUT4). ⚠️ Respons **tidak memuat nomor channel** ⇒ nomor channel tak bisa dibaca balik dari respons.

### 2. Yang belum ada — akar masalahnya

```
GateBarrierController.transport : BarrierService.Transport? = null
```
Satu-satunya implementasi `Transport` di seluruh repo = `FakeTransport` **di unit test**. Tidak ada kode produksi yang mengisinya ⇒ `open()` selalu `false` ⇒ **rollback otomatis** ⇒ gerbang tak pernah terbuka.

**Dua sebab:**
1. **Belum ada implementasi I/O** ke controller gerbang (butuh akses serial).
2. **Library palang vendor tidak ada di repo.** `GateInterface` ada di paket `co.id.mdd.p18qlib` (APK vendor `GP18Q_1.56`). Repo kita cuma punya `libmdd-lib.so` (fungsi kartu/uang: `mddTicketingDeductJNI`, `mddMoneyDeductJNI`, …) — **tidak ada** fungsi gate/barrier yang ter-export. Jadi transport **wajib ditulis sendiri**.

### 3. Keputusan desain (1 rekomendasi + alternatif ber-trigger)

#### D1 — Cara bicara ke controller: **NDK/JNI (termios)** ⭐

| Opsi | Cara kerja | Kapan dipakai |
|:--|:--|:--|
| **A. NDK/JNI + termios** ⭐ | `open("/dev/ttyS2")` + `tcsetattr` 9600 8N1 + `poll()` + `read()` | **default** — kontrak resmi menyebut `GATE_INTERFACE_PORT=/dev/ttyS2` (UART built-in tablet) |
| **B. felHR85 UsbSerial** | pure Kotlin, CDC/CH340/FTDI | **fallback** kalau Fase 0 proves controller lewat **USB-serial adapter** (bukan UART) |
| **C. Pakai `.so` vendor** | panggil `GateInterface` | ❌ **tidak mungkin** — lib-nya tidak ada di repo, JNI-nya tak ter-export |
| ⭐ **E. Platform API `android.serialport.SerialPort`** | refleksi ke API platform MediaTek: `open(port, baud)` / `read` / `write` / `close` | **kandidat kuat** — **persis mekanisme yang dipakai vendor** (`p18qlib.serial.SerialDevice`); tanpa NDK, tanpa root |

> Rekomendasi: **A sebagai baseline** (deterministik, tidak bergantung API tersembunyi).
> **E sebagai bonus** kalau `android.serialport.SerialPort` terbukti ada di firmware — implementasinya sedikit dan identik dengan vendor.
> **B** hanya kalau ternyata palang lewat USB-serial adapter.
> ⭐ **Fase 0 wajib menentukan A / B / E lebih dulu** di perangkat nyata — jangan implementasi sebelum tahu port, izin, dan media fisiknya.

#### D2 — Penempatan modul

| Item | Keputusan | Alasan |
|:--|:--|:--|
| Interface `BarrierTransport` | dipindah ke `:shared` (`id.mdd.ticketing.shared.gate.hardware`) | dipakai `:gate` **dan** `:bridge` (route `/barrier/open`) ⇒ `:shared` satu-satunya tempat yang tidak bikin circular |
| `BarrierService.Transport` | jadi **typealias** ke `BarrierTransport` | kompatibilitas penuh, tanpa mengubah perilaku |
| Implementasi serial + JNI | modul **`:shared`** (library, NDK + CMake) | satu implementasi untuk gate & bridge |
| Penyimpanan konfigurasi | `DeviceSettings` (DataStore) | sudah jadi tempat semua setting device |

#### D3 — ⭐ Perbaikan threading (WAJIB, risiko ANR)

Kondisi sekarang:
```kotlin
// GateCardCoordinator
private val openBarrier: () -> Boolean     // ← BLOCKING
// dipanggil dari: processTap() (suspend) ← viewModelScope.launch { }  → Dispatchers.Main
```
Implementasi serial yang **membaca respons** akan memblokir **UI thread** ⇒ ANR + UI beku saat tap kartu.

**Perbaikan:** ubah jadi `suspend () -> Boolean`, dan seluruh I/O di dalam `withContext(Dispatchers.IO)` + **timeout keras** (default 1200 ms). Timeout ⇒ `false` ⇒ rollback ⇒ **saldo tetap aman**.

#### D4 — Siklus buka/tutup: **ON/OFF + hold timer** (bukan TRIGGER)

`open()` ⇒ kirim `*OUT1ON#`, tunggu `OUTPUT ON OK`, lalu **jadwalkan** `*OUT1OFF#` setelah `gateOpenHoldMs` (default 5000 ms).

Alasan tidak pakai `*TRIG1#` dulu: **makna listrik TRIGGER tidak terdokumentasi** di kontrak. memakai ON/OFF lebih pasti karena maknanya jelas.
Mitigasi palang nyangkut terbuka: (a) `open()` berikutnya mengirim OFF dulu, (b) `close()` dipanggil saat app/bridge berhenti.

#### D5 — Tombol "Tes Palang"

Ada di **layar Setup** (bukan di layar operator), dengan konfirmasi eksplisit *"Palang akan terbuka 3 detik"*. Fungsinya: installer bisa memastikan kabel & channel benar **tanpa** perlu transaksi sungguhan. Semua eksekusi di-log.

#### D6 — ⭐ Arsitektur yang berlaku: **server-authoritative, fail-closed total (K-A1)**

⭐ **Spec 24 Nov 2026 (model kartu-dulu) SUDAH DIGANTIKAN.** Acuan sekarang =
`docs/superpowers/specs/2026-12-17-kartu-token-uid-server-authoritative.md`
(✅ implementasi selesai 18 Des 2026). **Keputusan Aji 17 Des 2026 §6:**

| Kode | Keputusan | Isi |
|:-:|:--|:--|
| **K-A1** | ⭐ **fail-closed total** | Gerbang **wajib online**. Server mati ⇒ **tap ditolak, palang TIDAK buka**, pesan jujur "server tidak terjangkau". Tidak ada buffer/jatah offline |
| **K-B3** | kartu lama hangus | saldo lama di value block ⇒ hangus, top-up ulang |
| **K-C** | tanpa aktivasi kartu | **nol write** ke kartu — kartu hanya membawa identitas UID |

**Tiga aturan turunan yang WAJIB dijaga dan TIDAK diubah oleh plan ini:**

| # | Aturan | Diterapkan di |
|:-:|:--|:--|
| **A** | Palang **TIDAK BOLEH** terbuka kalau server menolak / tidak terjangkau | `openBarrier()` dipanggil **HANYA** setelah `may_open_barrier == true` |
| **B** | Potong berhasil tapi palang gagal ⇒ **rollback ke server** | `gateApi.cardRollback()` (idempoten per `reff_no`) |
| **C** | Kunci perangkat belum terverifikasi ⇒ tolak **sebelum kartu disentuh** | penjaga `deviceReady()` (default `{ false }` = menolak) |

**Konsekuensi yang disengaja** (tertulis di spec §6): *"gerbang macet saat server mati. Ini konsekuensi yang disengaja demi keamanan uang."* ⇒ butuh LAN tersambung ke server lokal `192.168.2.50` untuk 99 terminal gerbang, plus **runbook fail-closed**, **supervisor** (restart server otomatis), dan **restore drill**.

⭐ **Implikasi untuk plan ini:** pekerjaan palang **tidak mengubah** arsitektur tersebut. Yang kita kerjakan hanya **kaki I/O** agar `openBarrier()` benar-benar membuka palang — di dalam payung aturan A/B/C yang sudah terkunci.
⚠️ **Tidak ada keputusan terbuka lagi di sini** — berbeda dengan spec 24 Nov yang masih menyebut model kartu-dulu.

#### D6b — Sensor orang lewat (`INPUT ON/OFF`)

**Di luar scope v1.** Kontrak menyebut `GATE_INTERFACE_WAIT_INPUT` + lapor `gate/activity`, tapi `gate/activity` termasuk endpoint GBK yang **tidak dipakai** di arsitektur server-authoritative kita (§2 kontrak). Kalau nanti dibutuhkan ⇒ fase terpisah.

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
| Tap kartu di Gate | deduct server sukses → palang **gagal** → **rollback saldo** → pelanggan tak bisa masuk | deduct server sukses → palang **terbuka 5 detik** → pelanggan masuk |
| `GateBarrierController.transport` | `null` | terpasang, hasil auto-detect saat app start |
| I/O serial | belum ada | NDK/JNI termios 9600 8N1 (atau UsbSerial, sesuai Fase 0) |
| Thread | `openBarrier` blocking di **UI thread** | `suspend` + `Dispatchers.IO` + timeout 1200 ms |
| Pemallam | tak ada | ada (3 detik, dengan konfirmasi) |
| Route bridge `/barrier/open` | `barrier = null` ⇒ selalu "tidak didukung" | memakai transport yang sama |
| Perilaku fail-closed | ✅ sudah benar | ✅ tetap sama (timeout/port gagal ⇒ rollback) |
| Arsitektur gerbang | server-authoritative + fail-closed (K-A1) | ✅ **tidak berubah** — plan ini hanya menambah kaki I/O |

---

## 🗃️ Database

**NOL perubahan.** Tidak ada migrasi, tidak ada tabel/kolom baru.

Alasannya: status palang bukan data bisnis — ini murni peripheral. Yang dibutuhkan device (nomor port, channel, durasi tahan) disimpan di **DataStore perangkat** (`DeviceSettings`), bukan di server.

Yang **dibaca** dari server (bukan diubah): `may_open_barrier` (dari `POST /dolan/v1/card/deduct`) & endpoint rollback `cardRollback` — keduanya sudah ada.

---

## 🖥️ Tampilan

### Layar Setup — bagian "Gerbang" (BARU)

```
┌────────────────────────────────────────────┐
│  ⚙️  Setup Perangkat                       │
├────────────────────────────────────────────┤
│  ...                                       │
│  ── GERBANG ────────────────────────────    │
│  Port serial palang  [ /dev/ttyS2       ]  │
│  Channel relay          [ 1              ]  │
│  Durasi palang terbuka [ 5 ] detik         │
│                                            │
│  Status palang:  ⚠️ BELUM TERHUBUNG         │
│  (periksa: port tidak bisa dibuka atau      │
│   perangkat tidak merespons)                │
│                                            │
│  [  🔌 Tes Palang  ]                        │
│  ┌──────────────────────────────────────┐  │
│  │ ⚠️ Palang akan terbuka 3 detik.      │  │
│  │ Lanjutkan?              [ Batal ] [OK]│  │
│  └──────────────────────────────────────┘  │
│                                            │
│  Hasil tes: "*OUT1ON#" → "OUTPUT ON OK" ✅  │
└────────────────────────────────────────────┘
```

### Pesan error (bahasa operator)

| Situasi | Pesan |
|:--|:--|
| Port tak bisa dibuka | "Port serial gerbang tidak bisa dibuka. Periksa kabel dan pengaturan port." |
| Timeout | "Gerbang tidak merespons. Palang tetap tertutup, saldo dikembalikan." |
| Respons salah | "Respons gerbang tidak dikenali: `<respons>`" |
| Palang siap | "Palang siap. Perintah `*OUT1ON#` → `OUTPUT ON OK`" |

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:--|:--|
| 1 | `device-apps/shared/build.gradle.kts` | + blok `externalNativeBuild` (CMake) + `ndkVersion` + `abiFilters` (arm64-v8a, armeabi-v7a) |
| 2 | `device-apps/shared/src/main/cpp/CMakeLists.txt` | **BARU** — target `gate_serial` |
| 3 | `device-apps/shared/src/main/cpp/gate_serial.cpp` | **BARU** — JNI: `open`, `write`, `readWithTimeout`, `close` (termios 9600 8N1) |
| 4 | `device-apps/shared/src/main/java/id/mdd/ticketing/gate/hardware/BarrierTransport.kt` | **BARU** — `fun interface BarrierTransport { fun send(command: String): String? }` (dipindah dari `:bridge`). ⭐ package **`id.mdd.ticketing.gate.hardware`** — satu paket dengan `GateBarrierProtocol` |
| 5 | `device-apps/shared/src/main/java/id/mdd/ticketing/gate/hardware/SerialBarrierChannel.kt` | **BARU** — **murni** (tanpa I/O): `commandFor(action, channel)`, `takeResponse(buffer)`, `normalize(raw)`, `isSuccess(response)` |
| 6 | `device-apps/shared/src/main/java/…/shared/gate/hardware/SerialBarrierTransport.kt` | **BARU** — implementasi `BarrierTransport` via JNI (butuh Fase 0 = opsi A) |
| 7 | `device-apps/shared/src/main/java/…/shared/gate/hardware/UsbSerialBarrierTransport.kt` | **BARU** — alternatif opsi B (hanya kalau Fase 0 = USB adapter) |
| 8 | `device-apps/bridge/src/main/java/id/mdd/ticketing/bridge/gate/BarrierService.kt` | `Transport` jadi **typealias** ke `BarrierTransport` (perilaku tak berubah) + docblock fail-closed K-A1 |
| 9 | `device-apps/gate/src/main/java/id/mdd/ticketing/gate/domain/GateBarrierController.kt` | `open()`/`close()` jadi **suspend** + timeout + `lastError` + auto-close setelah hold; `installTransport()`. ⭐ FASE 1: tipe `transport` ⇒ `BarrierTransport` + docblock diselaraskan ke K-A1 |
| 10 | `device-apps/gate/src/main/java/…/gate/domain/GateCardCoordinator.kt` | `openBarrier: () -> Boolean` → **`suspend () -> Boolean`** |
| 11 | `device-apps/gate/src/main/java/…/gate/MainActivity.kt` | pasang transport saat start (dari `DeviceSettings`); wiring `openBarrier` ke controller suspend |
| 12 | `device-apps/shared/src/main/java/…/shared/device/DeviceConfig.kt` | `DeviceSettings` + `gateSerialPort` (default `/dev/ttyS2`), `gateChannel` (default 1), `gateOpenHoldMs` (default 5000) |
| 13 | `device-apps/shared/src/main/java/…/shared/device/DeviceSetupScreen.kt` | field port/channel/durasi + status palang + tombol "Tes Palang" + dialog konfirmasi |
| 14 | `device-apps/bridge/src/main/java/…/bridge/android/BridgeLauncher.kt` + `BridgeForegroundService` | teruskan barrier (dengan transport yang sama) ke `BridgeRuntime.start(barrier = …)` |

⭐ **Penyimpangan dari plan (diserahkan):** plan menyebut "teruskan barrier ke `BridgeRuntime.start(barrier = …)`" — itu **tidak cukup**, karena transport bisa dipasang/dicabut **setelah** bridge hidup.
⇒ implementasinya: `BarrierTransportHolder` (`:shared`) jadi **satu sumber kebenaran**; `BridgeRoutes` menerima `barrierProvider: () -> BarrierService?` yang **di-resolve saat request** ⇒:
· transport belum ada ⇒ `503 barrier_unavailable` (perilaku lama, fail-closed) ✓
· transport dipasang belakangan ⇒ **langsung terpakai** ✓
· transport dicabut ⇒ balik `503` ✓
· modul `:bridge` **tidak** bergantung ke `:gate` (tipe & holder di `:shared`) ✓
| 15 | `device-apps/shared/src/test/java/id/mdd/ticketing/gate/hardware/SerialBarrierChannelTest.kt` | **BARU** — TDD (16 test): perintah tanpa spasi & sama persis dengan `GateBarrierProtocol`, channel 1..4, terminator CRLF/LF, buffer 2 respons, normalisasi, respons sah/tidak sah, alur buka sukses & gagal |
| 16 | `device-apps/gate/src/test/java/…/GateBarrierControllerTest.kt` | **BARU** — TDD: transport null ⇒ `false`; transport lambat ⇒ timeout ⇒ `false`; respons OK ⇒ `true`; jadwal auto-close |
| 17 | `device-apps/gate/src/test/java/…/GateCardCoordinatorBarrierTest.kt` | **BARU** — TDD: palang gagal ⇒ `cardRollback` dipanggil; palang sukses ⇒ rollback **tidak** dipanggil |
| 18 | `docs/device/Kontrak-Device.md` | update §5: status implementasi transport + port yang dipakai + temuan discovery |
| 18b | `docs/device/Analisis-Palang-Gerbang.md` | **BARU** — analisis lengkap palang (fakta tablet, peta kode, 5 opsi transport, batas bukti) |
| 18c | `deploy/scripts/probe-gate-serial.ps1` | **BARU** — probe perangkat keras, 1 perintah ⇒ keputusan A/B/E |
| 18d | `device-apps/shared/src/main/java/id/mdd/ticketing/gate/hardware/AutoBarrierTransport.kt` | **BARU** (Fase 4b) — transport yang **memilih sendiri** kandidat: auto-select + cache + auto-reconnect + cooldown 30 dtk + fail-closed + `status()` |
| 18e | `device-apps/shared/src/test/java/id/mdd/ticketing/gate/hardware/AutoBarrierTransportTest.kt` | **BARU** (Fase 4b) — 11 test: auto-select, cache winner, auto-reconnect, cooldown, fail-closed, status |
| 18f | `device-apps/gate/src/test/java/id/mdd/ticketing/gate/domain/GateBarrierControllerTest.kt` | **BARU** (Fase 4) — 7 test: fail-closed, respons, **timeout keras**, auto-close |
| 18g | `device-apps/gate/src/test/java/id/mdd/ticketing/gate/domain/GateCardCoordinatorBarrierTest.kt` | **BARU** (Fase 4) — 3 test: kontrak suspending + rollback |
| 19 | `docs/superpowers/plans/2026-12-23-transport-palang-gerbang.md` | plan ini |

**File yang TIDAK boleh ikut berubah:** `device-apps/bridge/**` & `device-apps/card-reader-vendor/**` yang sudah punya modifikasi pre-existing (LoketCardCoordinator, MddNativeEngine, CardService, dll.) — semuanya harus tetap **unstaged** saat commit.

---

## 📋 Urutan Eksekusi

### Status

| Fase | Status | Bukti |
|:-:|:--|:--|
| **0** Discovery perangkat | ⏸️ **TERBLOKIR** — tablet tak terjangkau | alat siap: `deploy/scripts/probe-gate-serial.ps1` (belum pernah dijalankan) |
| **1** Abstraksi `BarrierTransport` ke `:shared` | ✅ **SELESAI 23 Des 2026** | `BarrierTransport.kt` baru; `BarrierService.Transport` ⇒ typealias; `GateBarrierController.transport` ⇒ `BarrierTransport`; **8 berkas guardrail utuh** (checksum diverifikasi) |
| **2** `SerialBarrierChannel` murni | ✅ **SELESAI 23 Des 2026** | TDD: RED (compile error) → GREEN; 16 test baru hijau |
| **3** Implementasi I/O (A / B / E) | ⏸️ menunggu Fase 0 | |
| **4** Anti-ANR (suspend + timeout) | ✅ **SELESAI 23 Des 2026** | `openBarrier` → `suspend () -> Boolean`; `GateBarrierController.open/close` suspending + timeout keras 1200 ms ditegakkan di thread I/O (`Future.get(timeout)` + `cancel`) · auto-close setelah `openHoldMs` (default 5 s) · `lastError` untuk operator · 7 test controller + 3 test koordinator baru |
| **5** Setting + tombol Tes Palang | ✅ **SELESAI 23 Des 2026** | `DeviceSettings` +3 field (`gateSerialPort` default `/dev/ttyS2`, `gateChannel` 1, `gateOpenHoldMs` 5000) + DataStore · `GateBarrierInstaller` (apply/test/status) + `GateBarrierController.defaultChannel` · slot `barrierSection` di layar Setup (khusus Gate) + `GateBarrierSetupSection` (field + status + tombol Tes Palang + dialog konfirmasi) · MainActivity memasang transport tiap pengaturan berubah · 7 test installer + 2 test settings · APK Gate naik ke **0.3.2** (versionCode 5) |
| **6** Bridge `/barrier/open` | ✅ **SELESAI 23 Des 2026** | `BarrierTransportHolder` di `:shared` = **satu sumber kebenaran** transport + channel · `GateBarrierController.transport` & `defaultChannel` delegasi ke holder · `BridgeRoutes.standard(barrierProvider = …)` dibaca **saat request** (bukan saat rute dibuat) ⇒ transport yang dipasang/dicabut belakangan tetap terpakai · `BridgeRuntime.barrierProvider` + `BridgeForegroundService` memasang provider dari holder · default channel route ikut holder · 4 test bridge + 3 test gate |
| **7** Uji lapangan | ⏸️ butuh tablet + palang asli | |
| **8** Docs + commit akhir | ⏸️ | |



### Fase 0 — ⭐ Discovery di perangkat nyata (WAJIB, gerbang keputusan)

> Tanpa fase ini,implementasi bisa meleset (port/media yang salah).

Perintah (adb shell):

```bash
adb shell getprop ro.product.cpu.abi              # arm64-v8a atau armeabi-v7a
adb shell ls -l /dev/tty*                         # adakah ttyS2? permission-nya?
adb shell cat /proc/tty/driver/serial             # daftar UART yang aktif
adb shell id                                      # user app (bukan root)
adb shell lsusb 2>/dev/null; adb shell dumpsys usb | grep -i 'vendorId\|productId'
adb shell 'cat /proc/cmdline' | grep -o 'androidboot\..*' | head
```

| Temuan | Arti | Keputusan |
|:--|:--|:--|
| `/dev/ttyS2` ada **dan** bisa ditulis app (mode 0666/0660 + grup yang sama, atau device root) | UART built-in | ⭐ **Opsi A (NDK/JNI)** |
| `/dev/ttyS2` ada tapi permission-nya `root:shell 0660` & app bukan shell/root | UART ada tapi tidak bisa dibuka app | → Opsi **B** (re-wire ke USB-serial adapter) atau **C** (grant permission dari sisi device) |
| Ada USB device dengan vendorId USB-serial (CDC/CH340/FTDI) | controller via USB | → ⭐ **Opsi B (UsbSerial)** |
| Tidak ada `/dev/tty*` untuk app & tidak ada USB-serial | controller tak terjangkau dari tablet | → **STOP** + laporkan ke Aji (opsi hardware lain) |

⭐ **Koreksi (terverifikasi, Rekon 11 Nov 2026):** kekhawatiran "port bentrok" **tidak berlaku di tablet Gate** — reader kartu DECARD di tablet Gate menempel **SPI on-board** (`/dev/dc_spi32765.0`, 115200), **bukan** UART. String `/dev/ttyS1|ttyS2` di `libSmartPosJni.so` berasal dari lib **EDC/SmartPos** yang dipakai di tablet **LOKET**, bukan Gate.
⭐ **Tablet Gate:** DECARD `p18q_dual_extend`, Android 9 (API 28), **tanpa root** (`uid=2000(shell)`), **SELinux permissive** ⇒ yang menghalangi hanya **DAC** (izin file). App gate vendor (`co.id.mdd.gatep18q`, app biasa di `/data/app`) **berhasil** membuka port palang di lokasi ⇒ **app non-root pun bisa**.
⭐ **adb harus dijalankan dari SISI WINDOWS** — WSL tidak melihat bus USB Windows ⇒ probe script ditulis dalam PowerShell.

**Stop condition:** keputusan **A / B / E** + port + channel + baud **tertulis di plan ini**.

⭐ **Alat bantu:** `deploy/scripts/probe-gate-serial.ps1` (PowerShell, sisi Windows) — 1 perintah menjawab U1 (izin `/dev/ttyS2`), U2 (`android.serialport.SerialPort` ada/tidak), U3 (UART aktif), U4 (ada USB-serial adapter) + langsung mencetak **keputusan A/B/E**.
⚠️ Script **belum pernah dijalankan** (tablet tak terjangkau saat ditulis) ⇒ harus dijalankan sekali dan output-nya dipakai untuk mengunci keputusan.

### Fase 1 — Abstraksi transport (TDD, tanpa mengubah perilaku)

**Files:** #4, #8

1. `BarrierTransport` (fun interface) dipindah ke `:shared`.
2. `BarrierService.Transport` → `typealias BarrierTransport`.
3. `GateBarrierController` tetap `transport = null` ⇒ **perilaku hari ini tidak berubah** (fail-closed).

**Verifikasi:** `gradle :shared:test :bridge:test :gate:test :loket:test` — angka baseline **tidak boleh berubah**.

**Stop condition:** build hijau + baseline test identik.

**Commit:** `refactor(shared): abstraksi BarrierTransport ke :shared (tanpa ubah perilaku)`

### Fase 2 — Channel serial murni (TDD, tanpa I/O)

**Files:** #5, #15

`SerialBarrierChannel` (pure Kotlin, bisa diuji penuh di JVM):
- `commandFor(action, channel)` → `*OUT1ON#` / `*OUT1OFF#` (pakai `GateBarrierProtocol`)
- `readResponse(buffer)` → ambil satu baris terminated `\r`/`\n`, buang sisa
- `isSuccess(response)` → pakai `GateBarrierProtocol.isSuccess`
- `normalize(raw)` → trim + uppercase

**Test (RED → GREEN):**
- `*OUT1ON#` tepat tanpa spasi; channel 1..4; channel di luar 1..4 ⇒ exception
- respons `OUTPUT ON OK\r\n` → `OUTPUT ON OK` ⇒ sukses
- respons kosong/garbled/`OUTPUT1 ON OK` ⇒ gagal
- buffer berisi 2 respons ⇒ respons pertama diambil, sisanya tersisa

**Verifikasi:** `gradle :shared:test` → test baru hijau, angka lama tak berubah.

**Stop condition:** test hijau.

**Commit:** `feat(shared): SerialBarrierChannel murni (parse perintah & respons)`

### Fase 3 — Implementasi I/O (sesuai keputusan Fase 0)

**Files:** #1, #2, #3, #6 (opsi A) atau #7 (opsi B)

**Opsi A — NDK/JNI:**
1. `shared/build.gradle.kts`: `externalNativeBuild { cmake { path = file("src/main/cpp/CMakeLists.txt") } }`, `ndkVersion = "28.2.13676358"`, `abiFilters += listOf("arm64-v8a", "armeabi-v7a")`.
2. `CMakeLists.txt`: target `gate_serial` shared lib.
3. `gate_serial.cpp`:
   - `open(port, baud)` → `open()` flags `O_RDWR | O_NOCTTY | O_NONBLOCK`, `tcgetattr` → set `cfmakeraw`, `cfsetspeed(B9600)`, `CRTSCTS` off, `VMIN=0 VTIME=0`, `tcsetattr`, `tcflush`
   - `write(fd, bytes)` → tulis
   - `readWithTimeout(fd, timeoutMs)` → `poll()` (POLLIN) → `read()` → sisanya dibuang
   - `close(fd)`
4. `SerialBarrierTransport.kt`: `send(command)` → buka port **lazily** (cache fd), tulis, baca dengan timeout, kembalikan respons; kalau gagal ⇒ `null` (fail-closed).

**Opsi B — UsbSerial:** dependensi `com.github.felHR85:UsbSerial` (pure Kotlin), `UsbSerialDevice.createUsbSerialDevice(...)`, set baud 9600, tulis, baca dengan timeout.

**PENTING — batasan pengujian:**
- I/O native **tidak bisa diuji di JVM**. Unit test hanya untuk bagian murni (Fase 2).
- Uji I/O nyata = **field test** (Fase 7).
- API native harus punya error message jelas (bukan crash) saat port tak ada.

**Stop condition:** `gradle :shared:assembleRelease` sukses + `.so` ada di APK untuk **kedua ABI**.

**Commit:** `feat(shared): transport serial palang (NDK/JNI termios 9600)`

### Fase 4 — ⭐ Threading, timeout & fail-closed (TDD)

**Files:** #9, #10, #16, #17

1. `GateCardCoordinator.openBarrier: () -> Boolean` → **`suspend () -> Boolean`**.
2. `GateBarrierController.open(context, channel)` → `suspend`, dengan **timeout keras yang benar-benar membatasi**.
   ⚠️ **Temuan teknis saat implementasi:** `withTimeoutOrNull { withContext(Dispatchers.IO) { blockingCall() } }`
   **TIDAK** membatasi waktu — coroutine tidak bisa interrupting kode blocking, jadi
   `withTimeout` baru selesai setelah blok selesai (terbukti: test timeout gagal,
   durasi 3 detik meski batas 1200 ms).
   ⇒ **Perbaikan:** deadline ditegakkan **di thread**:
   ```kotlin
   val future = ioExecutor.submit(Callable { blockingOpen(tr, channel) })
   future.get(IO_TIMEOUT_MS, TimeUnit.MILLISECONDS)   // ← deadline nyata
   // TimeoutException → future.cancel(true) + lastError
   ```
   Thread I/O khusus: `gate-barrier-io` (daemon).
3. Auto-close: `open()` sukses ⇒ jadwalkan `close()` setelah `openHoldMs` (default 5 s);
   `open()` berikutnya ⇒ batalkan auto-close yang tertunda.
4. `lastError: String?` untuk ditampilkan di layar setup.
5. `installTransport(transport)` untuk memasang/melepas transport (dipakai Fase 5).

**Test (RED → GREEN):**
- `transport = null` ⇒ `open()` false
- transport fake yang **tidur 3 detik** ⇒ `open()` false **tepat dalam ~1,2 detik** (tidak hang) ⇒ ini yang mencegah ANR
- transport fake balas `OUTPUT ON OK` ⇒ `open()` true, dan `*OUT1OFF#` terkirim setelah hold
- respons `OUTPUT FAIL` ⇒ `open()` false
- **koordinator**: palang false ⇒ `cardRollback` **dipanggil**; palang true ⇒ `cardRollback` **tidak** dipanggil

**Stop condition:** semua test hijau, angka test modul lain tak berubah.

**Commit:** `feat(gate): openBarrier suspend + timeout keras + auto-close (anti ANR)`

### Fase 4b — ⭐⭐ Koneksi palang **sustain tanpa perlu menjalankan script**

> Permintaan Aji (23 Des 2026): *"koneksi APK ke gate ini bisa sustain di segala
> jenis kondisi tanpa harus menjalankan script itu."*

**Prinsip:** detect + pilih + pulih **secar otomatis di dalam app**. Teknisi
**tidak perlu** menjalankan `probe-gate-serial.ps1` (script itu tetap berguna
untuk diagnosis, tapi **tidak lagi syarat** agar palang berfungsi).

| Syarat dunia nyata |penyelesaian otomatis |
|:--|:--|
| Ada beberapa UART (`/dev/ttyS0..2`) ⇒ harus pilih yang benar | **auto-select**: kandidat di-probe satu per satu, yang merespons dipakai |
| Kabel palang dicabut / dicolak | kandidat gagal ⇒ dicoret + **cooldown 30 detik**, lalu dicoba lagi ⇒ pulih sendiri |
| Controller relay reboot (listrik padam) | sama — kandidat dicoret, dicoba ulang setelah cooldown |
| Tablet sleep / app restart | daftar kandidat diambil **saat runtime** (supplier), bukan saat app start ⇒ perangkat baru langsung terdeteksi |
| USB-serial adapter dicolak-colak | supplier mengembalikan daftar baru tiap kali kandidat dipilih ⇒ yang baru langsung dipakai |
| Semua kandidat mati | **fail-closed**: `send()` = `null` ⇒ palang tidak dibuka ⇒ coordinator rollback ke server |

**Implementasi (Sudah ada, TDD):** `shared/.../gate/hardware/AutoBarrierTransport.kt`
· `candidates: () -> List<BarrierTransport>` — **supplier**, dievaluasi saat runtime
· `probe: (BarrierTransport) -> Boolean` — default: kirim `*OUT{n}OFF#` (idempoten, fail-safe)
· kandidat aktif di-**cache** (probe tidak diulang tiap tap)
· kandidat gagal ⇒ dicoret + cooldown 30 detik (`RETRY_COOLDOWN_MS`)
· `status()` ⇒ kandidat aktif, jumlah kandidat, `lastError`, waktu sukses terakhir
· **11 test** (`:shared`) — auto-select, cache, auto-reconnect, cooldown, fail-closed, status

⭐ **Sisa pekerjaan Fase 3** (perlu tablet):_transport konkret per kandidat —
(A) NDK/JNI termios, (E) platform API `android.serialport.SerialPort`, (B) UsbSerial.
Setelah itu, supplier-nya cukup: `AutoBarrierTransport { listOfNotNull(jni, platformApi, usbSerial) }`
⇒ **palang langsung hidup tanpa setting manual**.

### Fase 5 — Konfigurasi, pemasangan transport & tombol Tes Palang

**Files:** #12, #13, #11

1. `DeviceSettings` + `gateSerialPort` (default `/dev/ttyS2`), `gateChannel` (default 1), `gateOpenHoldMs` (default 5000) — plus key DataStore & load/save.
2. `MainActivity`: **pasang transport tiap kali pengaturan berubah** (bukan hanya saat app start) ⇒ perangkat baru/kabel nyutuk langsung terdeteksi:
   ```kotlin
   LaunchedEffect(settings.gateSerialPort, settings.gateChannel, settings.gateOpenHoldMs) {
       GateBarrierInstaller.apply(GateBarrierInstaller.Settings(...))
   }
   ```
   ⭐ **Penyimpangan dari plan (diserahkan):** plan menyebut `SerialBarrierTransport` langsung — kelas itu **belum ada** (Fase 3, butuh tablet).
   ⇒ supaya Fase 5 selesai & tetap bisa diuji,transport dibuat **pluggable**:
   `GateBarrierInstaller.transportFactory: ((Settings) -> BarrierTransport?)?` — diisi Fase 3.
   Sampai itu: `apply()` memasang **tidak ada** transport ⇒ palang **tidak aktif** ⇒ fail-closed (aturan A/B/C utuh) dan **status di layar Setup menyatakannya terus terang**.
3. Layar setup: slot `barrierSection` (dipakai APK Gate saja; Loket tetap bersih) → `GateBarrierSetupSection`:
   field port/channel/durasi + **status palang** + tombol **Tes Palang** (dialog konfirmasi "Palang akan terbuka 3 detik" → `GateBarrierInstaller.test()`).
4. `GateBarrierController.defaultChannel` — channel & durasi tahan bisa diubah dari layar setup tanpa rebuild APK.

**Verifikasi:** `gradle :shared:test :gate:test` hijau.

**Stop condition:** test hijau + setting baru tersimpan & terbaca balik (test DataStore).

**Commit:** `feat(gate): setting palang + tombol Tes Palang di layar setup`

### Fase 6 — Bridge memakai transport yang sama

**Files:** #14

`BridgeForegroundService` (atau `BridgeLauncher`) meneruskan `barrier = BarrierService(GateBarrierController.transportOrNull())` ke `BridgeRuntime.start(...)` ⇒ route `POST /barrier/open` (dipakai PWA) punya transport yang sama.

> Catatan: modul `:bridge` **tidak boleh** bergantung ke `:gate` (circular). Karena `BarrierTransport` & `SerialBarrierTransport` ada di `:shared`, wiring dilakukan dari `:bridge` via `:shared` — aman.

**Verifikasi:** `gradle :bridge:test` hijau + test baru: `/barrier/open` dengan barrier null ⇒ tetap "tidak didukung" (perilaku lama), dengan barrier fake ⇒ 200.

**Stop condition:** test hijau.

**Commit:** `feat(bridge): route /barrier/open memakai transport palang yang sama`

### Fase 7 — ⭐ Uji lapangan (butuh tablet + palang asli)

> **Tidak bisa digantikan test otomatis.** Butuh perangkat nyata + controller gerbang.

| # | Skenario | Ekspektasi |
|:-:|:--|:--|
| 1 | **Tes Palang** dari layar setup | "*OUT1ON#" → "OUTPUT ON OK"; palang terbuka 3 detik lalu tertutup |
| 2 | Kabel dicabut | "Port serial gerbang tidak bisa dibuka"; palang **tidak** terbuka; saldo **tidak** terpotong |
| 3 | Controller tidak merespons | timeout ~1,2 s ⇒ "Gerbang tidak merespons"; saldo **dikembalikan** (rollback) |
| 4 | Tap kartu sungguhan, palang tersambung | deduct server sukses → palang terbuka 5 detik → saldo terpotong **tetap** (tanpa rollback) |
| 5 | Tap kartu, palang dicabut saat akan buka | palang gagal ⇒ **rollback** ⇒ saldo kembali; pesan jelas ke operator |
| 6 | Server dimatikan, lalu tap kartu | tap **ditolak** ("Server tidak terjangkau"), palang **tidak** buka |
| 7 | Tap kartu 2× beruntun (anti tap ganda) | taps kedua ditolak server, palang hanya buka 1× |

**Bukti yang dikumpulkan:** logcat (`GateBarrier` + `GateBarrierController`), screenshot tiap skenario, angka saldo sebelum/sesudah.

**Stop condition:** skenario 1, 4, 5, 6, 7 lolos + bukti log/screenshot tersimpan.

### Fase 8 — Dokumentasi + commit akhir

**Files:** #18, #19

1. `docs/device/Kontrak-Device.md` §5 → update: status implementasi (port, media, baud, channel, timeout, hold), temuan Fase 0, sisa limitations (mis. sensor `INPUT ON/OFF` belum dipakai).
2. Plan ini diisi hasil terukur tiap fase + mirror ke Obsidian (`Plan-Transport-Palang-Gerbang-2026-12-23.md`) — **byte-identik**.
3. `Index.md` vault (baris baru: `Transport-Palang-Gerbang-2026-12-23`).

**Commit:** `docs(gate): dokumentasi transport palang + update plan & vault`

---

## 🔐 Batas Keamanan & Keselamatan

| # | Batas | Mitigasi |
|:-:|:--|:--|
| 1 | Palang **tidak boleh** terbuka tanpa deduct server sukses | sudah ada (aturan A) — **tidak diubah** |
| 2 | Deduct sukses tapi palang gagal ⇒ saldo kembali | sudah ada (aturan B, rollback server) — **tidak diubah** |
| 3 | Server tak terjangkau ⇒ tap ditolak | sudah ada (fail-closed K-A1) — **tidak diubah** |
| 4 | Blocking I/O di UI thread ⇒ ANR | **Fase 4**: `suspend` + `Dispatchers.IO` + timeout 1200 ms |
| 5 | Palang nyangkut terbuka | auto-close setelah hold + `close()` saat app berhenti + `open()` berikutnya menutup dulu |
| 6 | Sumber daya serial leak | fd di-cache, ditutup saat transport dilepas / app berhenti |
| 7 | "Tes Palang" disalahgunakan operator | hanya di layar Setup, ada konfirmasi, di-log |
| 8 | Perintah palang masuk log | respons & perintah dicatat (tanpa secret) — berguna untuk diagnosa lapangan |

---

## 🚫 Di luar Scope (sengaja tidak dikerjakan)

| Item | Alasan |
|:--|:--|
| Sensor orang lewat (`INPUT ON/OFF`) + `GATE_INTERFACE_WAIT_INPUT` | `gate/activity` tidak dipakai di arsitektur server-authoritative (kontrak §2) ⇒ fase terpisah nanti |
| Menutup palang otomatis saat saldo habis / timeout orang | butuh aturan bisnis baru |
| Buka palang manual dari layar operator | berisiko buka gerbang tanpa bayar ⇒ hanya ada di layar Setup (installer) |
| Multi-channel & multi-palang | kontrak mendukung 4 channel; cukup 1 untuk pilot |
| Dashboard monitoring palang | butuh endpoint server baru |
| Ganti reader/bridge | tidak terkait |

---

## 📎 Lampiran — Rekaman Fakta (evidence boundary)

| Klaim | Status | Sumber |
|:--|:--|:--|
| `GateBarrierController.transport` = `null`, tak pernah diisi produksi | **PROVEN** | `gate/…/GateBarrierController.kt:43` + grep seluruh repo |
| `BarrierService.Transport` = `fun interface { send(String): String? }` | **PROVEN** | `bridge/…/gate/BarrierService.kt` |
| Protokol: `*OUT{n}ON#` → `OUTPUT ON OK`, baud 9600, 4 channel, tanpa spasi | **PROVEN** | `shared/…/GateBarrierProtocol.kt` + `docs/device/Kontrak-Device.md` §5 (decompile APK vendor) |
| `openBarrier: () -> Boolean` (blocking) dipanggil dari `viewModelScope.launch` | **PROVEN** | `GateCardCoordinator.kt` + `GateViewModel.kt` |
| Rollback ke server kalau palang gagal | **PROVEN** | `GateCardCoordinator.processTap` → `gateApi.cardRollback` |
| `BridgeRuntime.start(card, barrier, printer)` menerima barrier | **PROVEN** | `bridge/…/BridgeRuntime.kt` |
| `BridgeLauncher.start(context, mode)` **tidak** mengirim barrier | **PROVEN** | `bridge/…/android/BridgeLauncher.kt` |
| Library palang vendor `co.id.mdd.p18qlib` **tidak ada** di repo | **PROVEN** | `find`/`nm` pada `jniLibs/armeabi-v7a/*.so` |
| `libmdd-lib.so` hanya ekspor fungsi kartu/uang, tanpa fungsi gate | **PROVEN** | `nm -D --defined-only libmdd-lib.so` |
| `/dev/ttyS1` & `/dev/ttyS2` muncul di `libSmartPosJni.so` (bukan palang) | **PROVEN** | `strings libSmartPosJni.so` ⇒ risiko **port bentrok** dengan EDC |
| Repo belum punya CMake/NDK build (cuma `.so` vendor prebuilt) | **PROVEN** | `grep externalNativeBuild` ⇒ kosong; NDK 28.2 terpasang |
| Port serial default `/dev/ttyS2` | **PROVEN (dari kontrak vendor)** — perlu **dikonfirmasi** di perangkat | `docs/device/Kontrak-Device.md` §6 (`GATE_INTERFACE_PORT`) |
| Tablet punya `/dev/ttyS2` yang bisa dibuka app non-root | **UNCONFIRMED** | butuh Fase 0 di perangkat nyata |
| Arti listrik `*TRIG{n}#` | **UNCONFIRMED** | tidak ada di kontrak ⇒ tidak dipakai di v1 |

### Koreksi terhadap premis lama
- "Script untuk menjalankan gerbang sudah ada" ⇒ **sebagian benar**: logika + protokol + wiring **ada**, tapi **kaki I/O ke hardware tidak ada** ⇒ di lapangan selalu `false` ⇒ rollback.
- "APK Gate sudah teruji" ⇒ yang teruji adalah **alur deduct/rollback**; **buka palang belum pernah teruji di perangkat** karena transport belum ada.

---

## 🧾 Checklist Review Plan (self-check)

- [x] Hanya 1 jalur utama dipilih (Opsi A), alternatif + trigger-nya jelas (Fase 0 menentukan)
- [x] Setiap fase punya perintah + stop condition
- [x] Fase 0 = baseline discovery, bukan asumsi
- [x] Tidak ada perubahan DB (dinyatakan eksplisit + alasan)
- [x] Perilaku fail-closed existing **tidak diubah** — hanya diberi transport
- [x] Risiko ANR & palang nyangkut ditangani di Fase 4 & 5
- [x] Klaim diberi status PROVEN / UNCONFIRMED
- [x] Uji lapangan dipisahkan dari yang bisa diuji otomatis
- [x] File pre-existing (bridge/card-reader/Loket) tidak ikut ter-commit
