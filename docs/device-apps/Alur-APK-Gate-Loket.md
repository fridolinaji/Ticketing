# Alur APK Gate & Loket (Versi Baru)

> APK **dibangun dari nol** — hanya *flow* dan aturan bisnis dari sistem
> existing yang diwarisi. Kontrak wire yang dipakai tetap yang sudah
> diverifikasi (lihat `docs/prepaid/Kontrak-API-Prepaid.md` dan
> `docs/device/Kontrak-Device.md`).

---

## 1. Peta modul

| Modul | Isi |
|:--|:--|
| `shared/` | Engine kartu (CRC/MAC/3DES), API client, DTO gate & prepaid, config device, state machine bersama |
| `gate/` | APK Gerbang — QR scan, validasi tiket, buka barrier, sensor exit |
| `loket/` | APK Kasir — top up / potong / refund kartu |
| `card-reader-vendor/` | **Satu-satunya** modul yang boleh mengimpor SDK reader vendor |

Rule: modul `gate` & `loket` **tidak boleh** mengimpor SDK reader.
Mereka hanya bergantung pada interface `CardReader` milik proyek.

---

## 2. APK GATE — alur

### 2.1 State machine (`gate/domain/GateFlow.kt`)

```
Idle --scan--> Busy(INQUIRY) --ok--> TicketFound --> Busy(REDEEM)
                                                       |
                          +----------------------------+
                          v
                      Redeemed --sensor--> Busy(EXIT) --ok--> Completed
                          |
                          +--kode bisnis--> Error(code) --reset--> Idle
```

| Aturan | Kenapa penting | Diuji |
|:--|:--|:--|
| `inquiry` **wajib mendahului** `redeem` | Validasi sebelum tukar | ya |
| Barrier **hanya boleh buka** setelah redeem sukses | Mencegah akses gratis | ya (`canOpenBarrier`) |
| **Tidak boleh scan tiket berikutnya** sebelum `exit` | Mencegah 1 tiket = 2 akses | ya (`canScanNext`) |
| Error membawa `operation` yang gagal | Operator tahu tahap mana | ya |

### 2.2 Kode bisnis gate (`shared/gate/GateDtos.kt` -> `GateCode`)

| Kod | Arti | Tampilan operator |
|:--:|:--|:--|
| 200 | Sukses | - |
| 401 | Device/token tidak valid | "Device tidak terdaftar / token tidak valid" |
| 404 | Tiket tidak ditemukan | "Tiket tidak ditemukan" |
| 600 | Error umum | "Terjadi kesalahan di server" |
| 601 | Tiket kedaluwarsa | "Tiket sudah kedaluwarsa" |
| 602 | Tiket sudah dipakai | "Tiket sudah pernah dipakai" |

### 2.3 Komponen

| File | Tanggung jawab |
|:--|:--|
| `gate/domain/GateFlow.kt` | state machine murni (tanpa Android) |
| `gate/data/GateRepository.kt` | bungkus `GateApi` -> `GateResult` |
| `gate/ui/GateViewModel.kt` | driving state machine + I/O |
| `gate/ui/GateScreen.kt` | UI Compose (kontras tinggi, font besar) |
| `gate/ui/QrScannerView.kt` | CameraX + ML Kit **bundled** (offline) |

---

## 3. APK LOKET — alur

### 3.1 Aturan inti: TOP UP DUA FASE

```
baca kartu --> inquiry --> approval_code --> [TOMBOL KONFIRMASI] --> confirm
                 |                                                     |
                 +-- SALDO BELUM BERUBAH                              +-- SALDO DIKREDITKAN
```

| Fase | Endpoint | Efek saldo |
|:--|:--|:--|
| 1 | `POST /api/v1/topup-inquiry` | **TIDAK** berubah |
| 2 | `POST /api/v1/topup-confirm` | berubah |

Kalau inquiry ikut kredit, transaksi gagal di tengah akan membuat pelanggan
ditagih dua kali. Aturan ini punya **satu sumber kebenaran**
(`LoketFlow.inquiryCreditsBalance`) dan diuji eksplisit.

### 3.2 State machine (`loket/domain/LoketFlow.kt`)

| State | Arti |
|:--|:--|
| `LoadingAmounts` | memuat nominal dari server |
| `AmountsLoaded` | nominal siap (dari server, **tidak hardcode**) |
| `CardReady` | kartu tervalidasi + saldo |
| `TopupAwaitingConfirm` | fase 1 selesai, saldo belum berubah |
| `TopupConfirmed` | fase 2 selesai, saldo sudah berubah |
| `Deducted` / `Refunded` | potong / refund |
| `Error(code, operation)` | gagal |

| Aturan | Diuji |
|:--|:--|
| Inquiry **tidak** mengubah saldo | ya (`inquiryCreditsBalance`) |
| Confirm **tepat** mengubah saldo | ya (`balanceChanged`) |
| Tombol Konfirmasi hanya aktif bila ada `approval_code` | ya (`canConfirmTopup`) |
| Kartu harus ada, tidak diblokir, tidak suspect | ya (`isCardUsable`) |
| Nominal dari server | ya (`AmountsLoaded`) |

---

## 4. Dua kosakata kode yang BERBEDA

| Kanal | Sukses | Sumber |
|:--|:--:|:--|
| **Gate** (`/dolan/v1/*`) | **200** | `GateCode.OK` |
| **Prepaid/Loket** (`/api/v1/*`) | **0** | `TicketingCode.NO_ERROR` |

Ini berbeda dan **tidak boleh dicampur**. API gate dan API prepaid punya
envelope yang mirip tapi kode suksesnya berbeda.

Semua error bisnis dikirim sebagai **HTTP 200 + `response.code`**
(kontrak device existing) — client **wajib** memeriksa `response.code`,
bukan HTTP status.

---

## 5. Konfigurasi runtime device

`shared/device/DeviceConfig.kt` (DataStore) — diisi saat provisioning:

| Field | Wajib | Keterangan |
|:--|:--:|:--|
| `baseUrl` | ya | WAJIB berakhir `/` (konvensi Retrofit) |
| `tid` | ya | kode terminal/gerbang |
| `mid` | - | merchant |
| `deviceToken` | - | dikirim sebagai header + `debug_token` |
| `sn` | - | nomor seri |
| `sharedKeyHex` | - | 48 char hex (24 byte) — key ceremony, **tidak pernah dikirim** |
| `deviceId` | - | pengenal antrean offline |

Kalau `baseUrl`/`tid` kosong, APK menampilkan **layar provisioning**
(`shared/device/DeviceSetupScreen.kt`), bukan crash.

---

## 7. Protokol gerbang hardware (serial)

⭐ Kontrak diambil dari **audit device existing** — perangkatnya bukan kita
yang buat, jadi formatnya harus PERSIS.

| Perintah | Respons |
|:--|:--|
| `*OUT{channel}ON#` | `OUTPUT ON OK` |
| `*OUT{channel}OFF#` | `OUTPUT OFF OK` |
| `*TRIG{channel}#` | `TRIGGER OK` |

| Aspek | Nilai |
|:--|:--|
| Baud rate | **9600** |
| Channel | **4** (1..4) |
| Pemisah argumen | **TIDAK ADA spasi** — `*OUT1ON#`, bukan `*OUT1 ON#` |
| Nomor channel di respons | **TIDAK ADA** — respons `OUTPUT ON OK`, bukan `OUTPUT1 ON OK` |

Implementasi: `gate/hardware/GateBarrierProtocol.kt` — parser **murni**
(tanpa I/O) ⇒ bisa diuji tanpa perangkat.

⭐ Dua jebakan yang harus dijaga test:
1. Perintah dengan spasi (`*OUT1 ON#`) **ditolak perangkat** — test
   `command has no space between channel and keyword`
2. Nomor channel **tidak bisa dibaca dari respons** standar — test
   `standard response carries NO channel number`


---

## 8. Status verifikasi

| Item | Status |
|:--|:--|
| `GateFlowTest` (Kotlin) | 7 test |
| `LoketFlowTest` (Kotlin) | 7 test |
| `shared` unit test | 38 test |
| Build `:gate:assembleDebug` | sukses |
| Build `:loket:assembleDebug` | sukses |
| Uji di perangkat fisik | menyusul (menunggu klien) |
| Integrasi reader NFC | menunggu file SDK reader vendor |
