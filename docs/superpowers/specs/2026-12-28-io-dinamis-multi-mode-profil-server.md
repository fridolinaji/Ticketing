# Design — I/O Dinamis Multi-Mode + Profil Server (Reader & Palang)

> **Tanggal:** 28 Des 2026 · **Status:** 📋 **DESIGN — menunggu persetujuan Aji**
> **Pemicu:** Aji — *"kita tidak bisa uji palangnya apakah benar-benar terbuka …
> pikirkan cara agar palang ini benar-benar sustain di segala kondisi ketika APK Gate
> sudah diinstal di device sesungguhnya."*
> **Sumber kunci:** `docs/device/Analisis-Palang-Gerbang.md` (rekon tablet Gate asli,
> 11 Nov 2026) · `docs/device/Kontrak-Device.md` (RE APK Gate vendor `GP18Q_1.56`) ·
> `.corpus/jadx_apiutils` (SDK DECARD vendor).

---

## 0. ⭐⭐ KOREKSI atas dua asumsi saya sebelumnya (penting)

### 0.1 `/dev/ttyS2` **benar** untuk perangkat Gate asli

Setting vendor di perangkat Gate asli (`Kontrak-Device.md` §6):

```
GATE_INTERFACE_PORT=/dev/ttyS2   GATE_INTERFACE_IN=1   GATE_INTERFACE_OUT=1
GATE_INTERFACE_WAIT_INPUT=0      MODE_GATE_OUT=false
```

⇒ Temuan "ttyS2 tidak ada" itu **khusus tablet uji T2mini** (reader-nya USB,
bukan board). **Default port palang di repo sudah benar untuk device asli.**
⇒ Klaim saya sebelumnya ("default palang salah") **tidak berlaku untuk device asli** —
saya koreksi di sini.

### 0.2 ⭐⭐⭐ Akar penyebab "Kode 5" di klien — reader Gate asli itu **SPI on-board**, bukan USB

Recon 11 Nov 2026 (tablet Gate di lokasi Ecopark):

| Properti | Nilai |
|:--|:--|
| Model | `p18q_dual_extend` (DECARD) · Android 9 (API 28) · **tanpa root** · SELinux permissive |
| ⭐ Reader kartu | **SPI on-board**: `BasicOper.dc_open("COM", null, "/dev/dc_spi32765.0", 115200)` |
| USB terpasang | `0bda:8152` (USB LAN) · `046d:c534` (Logitech) · `0424:2514` (hub) · **tidak ada reader USB** |
| ⭐ API serial vendor | `p18qlib.serial.SerialDevice` + `com.decard.driver.utils.SerialPortFinder` ⇒ **platform API tersembunyi `android.serialport.SerialPort`** (MediaTek) |
| Bukti app non-root bisa | App vendor (`co.id.mdd.gatep18q`, app biasa di `/data/app`) **berhasil membuka port serial palang** di lokasi |

⇒ SDK DECARD (`.corpus/jadx_apiutils/.../BasicOper.java`) punya **dua mode**:

```java
public static native int dc_open(String mode, Context ctx, String arg, int baud);
// ① mode board/SPI : BasicOper.dc_open("COM", null, "/dev/dc_spi32765.0", 115200)
// ② mode USB       : BasicOper.dc_open("AUSB", ctx, "257b:a001:bulk:bulk", 0)
// ③ mode USB auto  : BasicOper.dc_open("AUSB", ctx, "", 0)   ← vendor pakai ini
```

⇒ ⭐ **APK kita (S2) hanya mencoba mode ②.** Di perangkat Gate asli reader-nya **mode ①**
⇒ **`dc_open("AUSB", …)` tidak akan pernah berhasil di sana** ⇒ itu sebabnya klien
selalu "Kode 5 / Kartu tidak ditemukan" — **bukan kartu rusak, tapi mode I/O yang salah.**

⇒ Konsekuensi: **S2 (USB dinamis) BELUM cukup.** Rantai transport harus multi-mode.

---

## 1. Prinsip: APK generik + **profil per perangkat** dari server

Konfigurasi I/O **tidak** dipatok di dalam APK; diambil dari server per terminal
(HTTP sudah ada: `dolan/v1/gate/sync`) dan **di-integrity-kan** memakai `sharedKeyHex`
yang sudah ada di perangkat.

```json
{
  "reader": {
    "mode": "com",                       // com | ausb
    "path": "/dev/dc_spi32765.0",        // mode com
    "baud": 115200,
    "auto_pick": true,                   // coba AUSB "" lebih dulu
    "vid_pid": "257b:a001"               // mode ausb (fallback)
  },
  "barrier": {
    "media": "serial",                   // serial | tcp
    "port": "/dev/ttyS2",
    "host": null,                        // media tcp
    "baud": 9600,
    "channel": 1,
    "open_ms": 5000,
    "open_cmd": "*OUT1ON#",
    "close_cmd": "*OUT1OFF#",
    "expect": "OUTPUT ON OK"
  }
}
```

⭐ **Perintah & baud palang dari server ⇒ model palang berbeda tanpa rebuild APK.**
⭐ **Mode/path reader dari server ⇒ reader board vs USB tanpa rebuild APK.**

---

## 2. Mesin reader — rantai kandidat multi-mode

Urutan percobaan (tiap kandidat punya **cooldown**, single-flight):

| # | Mode | Panggilan | Kapan dipakai |
|:-:|:--|:--|:--|
| 1 | USB auto-pick | `dc_open("AUSB", ctx, "", 0)` | USB reader tanpa VID:PID (vendor pakai ini) |
| 2 | USB per-device | `dc_open("AUSB", ctx, "<vid>:<pid>:bulk:bulk", 0)` | USB reader (T2mini: `257b:a001`) ✔ sudah ada |
| 3 | ⭐ **COM/board** | `dc_open("COM", null, "<path>", baud)` | **Reader SPI on-board Gate asli** ⇪ mode baru |
| 4 | UART | mode COM ke `/dev/ttyHSL*` | reader lewat UART (opsional) |

**Discovery jalur board (tanpa device asli):**
- `SerialPortFinder.getAllDevicesPath()` dari SDK DECARD — **persis** cara vendor mencari port ✔
- fallback: pindai `/dev` untuk `dc_*`, `spidev*`, `tty*` (rw) + `/sys/class/tty/*/device/{idVendor,idProduct}`.

**Bukti benar/tidaknya tiap kandidat = UID terbaca** (`dc_card_n_hex` status `0000`),
bukan sekadar `dc_open` sukses (terbukti: `dc_open` sukses di device non-reader).

---

## 3. Mesin palang — multi-media + fallback kandidat

| Media | Mekanisme (urutan) | Catatan |
|:--|:--|:--|
| **serial** | ① **platform API `android.serialport.SerialPort`** (MediaTek) via refleksi | ⭐ **persis yang dipakai vendor** ⇒ peluang berhasil tertinggi, tanpa root |
| | ② **NDK/JNI + termios** (`open`/`tcsetattr` 9600 8N1/`poll`/`read`) | andal, butuh CMake |
| | ③ `FileInputStream`/`FileOutputStream` mentah | fallback terakhir (baud tak bisa diatur) |
| **tcp** | `Socket` biasa | ⭐ palang networked **dan** jalur **uji tanpa device asli** |

- **Fallback runtime:** daftar kandidat (profil + hasil discovery) ⇒ coba berurutan,
  cooldown per kandidat, **hanya satu aktif** (single-flight).
- **Guardrail tetap:** `GateBarrierProtocol.kt` **tidak diubah** (checksum test) — perintah
  default tetap lewat `GateBarrierProtocol`; override dari profil hanya menambah variasi.

---

## 4. ⭐⭐ Cara MEMBUKTIKAN palang tanpa device Gate asli

**Simulator palang** (menggantikan controller relay4) di PC/WSL:

```
$ python3 tools/barrier-sim/palang_sim.py --tcp-port 9911
[palang-sim] *OUT1ON#  -> OUTPUT ON OK   (channel 1 OPEN)
[palang-sim] *OUT1OFF# -> OUTPUT OFF OK  (channel 1 CLOSED)
```

- **Mode TCP** ⇒ tablet T2mini (Gate) bicara ke simulator ⇒ **palang benar-benar "terbuka"**
  ⇒ bukti end-to-end lengkap: tap → deduct → `*OUT1ON#` → `OUTPUT ON OK` → hold →
  `*OUT1OFF#` → refund kalau gagal.
- **Mode serial virtual** (`socat pty`) ⇒ menguji jalur device-node yang sama.
- Skenario yang diuji: open sukses · timeout (tanpa respons) → refund · close otomatis
  setelah `open_ms` · fallback kandidat · cooldown · "belum terkonfigurasi" → 503.

⇒ **Hasil: APK Gate terbukti membuka palang sungguhan (terhadap simulator).**
⇒ Saat dipasang di device asli, yang tersisa hanya **kabel & port** — dan itu bisa
dipastikan teknisi lewat tombol **"Tes Palang"** + laporan diagnostik.

---

## 5. Fail-closed & operasional (tidak boleh lemperah)

| Kondisi | Perilaku |
|:--|:--|
| Server mati / tidak terjangkau | tap **ditolak**, palang **tidak** buka (K-A1) |
| `may_open_barrier=false` | palang tidak buka, saldo tidak dipotong |
| Palang tidak terkonfigurasi | `503 barrier_unavailable` + banner operator, **bukan** kode ambigu |
| Palang timeout / tidak merespons | **fail-closed** → refund otomatis ✔ (terbukti di T2mini) |
| 3 gagal berturut | banner "Palang bermasalah — hubungi teknisi" (tidak diam-diam) |
| Butuh buka manual (mis. listrik mati) | tombol buka manual untuk petugas + **alasan wajib** + audit ke server |

---

## 6. Jujur: apa yang TIDAK bisa dijamin

1. **Tidak ada desain yang menjamin palang device asli akan buka tanpa satu validasi
   lapangan.** Mitigasi: discovery + profil + self-test + panduan teknisi + laporan.
2. Kalau ternyata `/dev/ttyS2` butuh izin DAC yang tidak diberikan ke app non-root
   (meski vendor berhasil ⇒ kemungkinan besar bisa), **fallback B**: palang lewat
   **TCP** (adapter serial-to-ethernet) ⇒ cukup 1 alat kecil.
3. Jalur **COM/board** tidak bisa diuji di T2mini (reader-nya USB) ⇒ validasi mode ini
   harus di device asli —hence **APK diagnostik (S3) harus bisa mencoba mode COM** dan
   hasilnya dikirim teknisi sebagai bahan isi profil.

---

## 7. Rencana kerja

| Fase | Isi | Butuh device asli? |
|:-:|:--|:--:|
| **P1** | Simulator palang (TCP + serial virtual) + mode TCP di palang + media serial (platform API → JNI → file I/O) + **profil I/O dari server** (skema, API, signature) + kontrak/test | ❌ |
| **P2** | Reader multi-mode (AUSB auto-pick + COM/board) + discovery board path + **APK diagnostik mencoba mode COM** + UI setup profil | ❌ (diagnostik: di lapangan) |
| **P3** | Multi-kandidat runtime (reader & palang) + cooldown + health check + banner + buka manual + audit | ❌ |
| **P4** | Uji tablet penuh **terhadap simulator** (bukti palang terbuka) + regresi money-flow + bundel **0.3.4** + panduan teknisi | ❌ (T2mini cukup) |

⇒ **Tidak ada fase yang butuh perangkat Gate asli** — kecuali validasi final mode COM
di lokasi (dilakukan teknisi lewat APK diagnostik, hasilnya jadi isi profil server).

---

## 8. Rekomendasi

Kerjakan **P1–P4 sekarang** ⇒ rilis 0.3.4 dengan:
- reader multi-mode (USB ✔ + COM/board untuk Gate asli),
- palang multi-media + **terbukti membuka** (terhadap simulator),
- profil default persis setting vendor (`/dev/ttyS2`, 9600, ch 1) ⇒ device asli
  kemungkinan besar langsung jalan,
- fallback TCP + auto-discovery + self-test ⇒ kalau ada yang berbeda di lapangan,
  **tidak perlu rebuild APK** — cukup ubah profil di server.
