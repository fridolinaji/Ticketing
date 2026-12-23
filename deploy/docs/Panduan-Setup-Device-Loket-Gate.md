# Panduan Instalasi APK Ticketing Wahana
## Aplikasi Loket dan Gate

**Alamat server:** `https://192.168.2.8/`  
**Untuk:** teknisi yang menyiapkan tablet kasir atau gerbang wahana

---

## 🆕 Perubahan di versi 0.3.1 (23 Des 2026)

| # | Perubahan | Kenapa |
|:--|:--|:--|
| 1 | **Alamat Server terisi otomatis** (`https://192.168.2.8/`) | Sumber salah ketik #1 bagi operator non-IT dihilangkan. Masih bisa diubah bila server dipindah |
| 2 | **Keyboard Kode Pairing diubah ke teks biasa** | ⭐ **Bug nyata**: keyboard `Password` di Android sering **tanpa tombol huruf** ⇒ operator tak bisa mengetik kode 8 karakter |
| 3 | **Judul layar** "Provisioning Device" → **"Setup Perangkat"** | Bahasa operator, bukan istilah developer |
| 4 | **Tombol** "Pairing & Mulai" → **"Hubungkan ke Server"** | Tindakan yang terjadi jadi jelas |
| 5 | **Pesan error SERVER-friendly** | Tiap status HTTP (401/404/409/422/429/5xx) dipetakan ke bahasa operator: *apa yang terjadi* + *apa yang harus dilakukan*. Detail teknis tetap disertakan untuk admin |
| 6 | **Panduan baru untuk non-IT** | `Panduan-Instalasi-APK-Sederhana.md` / `.html` — 3 langkah, tabel "Ada Masalah", tanpa istilah teknis |

> 📄 **Dokumen ini = referensi teknis.** Untuk kasir & petugas gerbang, pakai
> `Panduan-Instalasi-APK-Sederhana.md` (versi HTML untuk dibaca di browser/print).

---

## Isi paket

- `APK/loket-release.apk` — aplikasi kasir/loket.
- `APK/gate-release.apk` — aplikasi gerbang wahana.
- `APK/gate-release.apk` & `APK/loket-release.apk` — **versi 0.3.1** (alur pairing baru).
- `Tool-Server/provision-device.php` — **alat pemulihan** (lihat catatan di bawah). Tidak dipakai untuk setup normal.
- `Tool-Server/verify-apk-connectivity.sh` — skrip diagnosis (dijalankan dari PC se-jaringan, bukan di tablet).
- `Dokumen/Panduan-Instalasi-APK.md` — panduan ini.
- `Dokumen/Panduan-Instalasi-APK.html` — versi browser/siap cetak.
- `SHA256SUMS` — checksum file paket.

Paket tidak berisi password admin, token perangkat, kode pairing, ataupun shared key.

> ℹ️ **Perubahan besar sejak versi 0.2.0:**
> Gate **dan** Loket sekarang memakai setup yang **sama persis** — 3 field saja.
> Tidak ada lagi langkah "jalankan skrip di server" untuk Loket.
> `provision-device.php` **tetap ada** sebagai alat pemulihan (mis. server sedang bermasalah
> dan pairing tidak bisa dipakai), **bukan** jalur setup utama.

---

## 1. Pastikan koneksi ke server

Tablet perlu tersambung ke jaringan lokal yang dapat menjangkau server.

1. Sambungkan tablet ke Wi-Fi operasional.
2. Buka Chrome dan kunjungi `https://192.168.2.8/`.
3. Jika halaman tidak terbuka, minta teknisi jaringan memeriksa koneksi ke server sebelum melanjutkan.

Gunakan persis `https://192.168.2.8/` tanpa `:8080`. HTTPS memakai port 443; port 8080 tidak menyediakan HTTPS untuk aplikasi. Sebaiknya admin jaringan menjaga alamat server tetap.

---

## 2. CA sudah ikut di dalam APK — tidak perlu dipasang manual

⛔ **Langkah installing CA manual sudah DIHAPUS.** APK release sudah memuat CA
server sebagai aset (`assets/ticketing-ca.crt`) dan memakainya lewat
`DeviceSsl`, sehingga HTTPS ke `192.168.2.8` langsung jalan.

⚠️ Kenapa langkah manual tidak dipakai lagi:

- Di Android 7.1, certificate **user** tidak bisa di-install lewat UI →
  gagal dengan `credential not saved, err: 0`.
- Android 7.1 juga **menolak** certificate user untuk koneksi yang dilakukan
  app biasa (hanya app dengan Network Security Config yang boleh).
- Kalau CA tidak dipercaya, seluruh koneksi HTTPS gagal ⇒ pairing, top-up,
  dan potong saldo semuanya tidak bisa jalan.

Yang perlu Dicek (bukan dipasang):

1. Buka `https://192.168.2.8/` di Chrome.
2. Chrome akan menampilkan peringatan sertifikat (normal — CA internal, bukan CA publik).
3. Pilih **Advanced → Proceed anyway** untuk memastikan HTTPS bisa dijangkau.
4. Kalau muncul `ERR_CERT_DATE_INVALID`, aktifkan **tanggal dan waktu otomatis** pada tablet.

> ℹ️ Kalau tabletnya Android 7.1 atau Android 8, captive portal kadang
> menulis ulang sertifikat. Pastikan Wi-Fi tablet tidak memakai portal login
> (wajib: tablet langsung ke jaringan lokal server).

---

## 3. Pasang APK

1. Salin APK yang sesuai dari folder `APK/` ke tablet.
2. Buka APK melalui aplikasi Files dan izinkan pemasangan dari aplikasi tersebut bila Android meminta izin.
3. Selesaikan pemasangan lalu buka aplikasi.

Pastikan APK yang dipasang sesuai peran: package ID Loket `id.mdd.ticketing.loket`, Gate `id.mdd.ticketing.gate`. Jangan pasang varian debug.

---

## 4. Setup admin (sekali saja, untuk semua tablet)

Semua tablet — Gate maupun Loket — memakai **3 field yang sama**. Yang dibutuhkan
dari admin hanya **Base URL**, **Kode Terminal**, dan **Kode Pairing**.

### 4.1 Setup lewat Wizard (disarankan)

1. Buka `https://192.168.2.8/` dan masuk ke panel admin.
2. Buka **⭐ Wizard Setup** (ada tombol di halaman **Terminal & Gate** maupun **Wahana**).
3. Ikuti 4 langkahnya:
   - **Langkah 1 — Tambah Wahana:** nama + jenis + harga. *Kode gate dibuat otomatis.*
   - **Langkah 2 — Tambah Terminal:** nama + tipe. *Kode terminal dibuat otomatis* (contoh `GTE-01`).
   - **Langkah 3 — Hubungkan Gerbang:** pilih terminal + wahana. *Wajib* — tanpa ini device ditolak server.
   - **Langkah 4 — Terbitkan Kode Pairing:** tekan tombol di halaman **Terminal & Gate**.
4. Catat **Kode Terminal** (contoh `GTE-01`) dan **Kode Pairing** (8 karakter).

### 4.2 Kalau memakai halaman lama

Halaman **Terminal & Gate** dan **Wahana** tetap berfungsi seperti biasa.
Untuk menerbitkan kode pairing: buka **Terminal & Gate**, lalu tekan
**Kode pairing device** pada baris terminal yang mau dipakai.

> ⭐ **Kode pairing (versi 0.3.1):**
> - **8 karakter** alfanumerik (huruf + angka, tanpa simbol), contoh `7K2M9XQP`
> - berlaku **24 jam**
> - **sekali pakai**
> - tampil **sekali** di layar admin lalu hilang — catat atau langsung teruskan ke teknisi

---

## 5. Setup di tablet (Gate & Loket — sama persis)

Layar setup kedua aplikasi menampilkan judul **"Setup Perangkat"**. Isi 3 field:

| Field | Nilai | Keterangan |
|:--|:--|:--|
| **Alamat Server** | `https://192.168.2.8/` | ⭐ **sudah terisi otomatis** (versi 0.3.1) — operator tak perlu mengetik URL. Tetap bisa diubah |
| **Kode Terminal** | `GTE-01` / `LOKET1` / dst. | Dari admin. Huruf + angka. **Untuk Loket Masuk: `LOKET1`.** |
| **Kode Pairing** | 8 karakter, contoh `7K2M9XQP` | Dari admin. Berlaku 24 jam, sekali pakai. |

Tekan **"Hubungkan ke Server"**. Token, shared key, merchant, dan kode terminal
diterima otomatis dari server setelah pairing berhasil — **tidak ada lagi
field Device Token / Shared Key yang harus disalin manual**.

Identitas/nomor seri perangkat diisi otomatis oleh aplikasi.

> ⭐ **Kode Gate TIDAK lagi diminta** di aplikasi. Server menentukannya sendiri
> dari pemetaan terminal→wahana. Kalau pemetaannya ambigu atau belum ada,
> server menolak dengan pesan jelas — dan itu memang harus diperbaiki admin.

### 5.1 Langkah tambahan khusus Loket

Setelah pairing berhasil, aplikasi Loket meminta **Nama Operator** sebelum
layar kasir terbuka.

> ⭐ **Nama operator wajib diisi.** Nama ini ikut tercatat di setiap transaksi
> top-up dan potong saldo, supaya bisa ditelusuri ke orangnya.
> (Versi lama memakai nama hardcode "cashier" — semua transaksi tercatat
> sebagai "cashier", tidak bisa ditelusuri.)

Nama operator tersimpan di tablet, jadi **tidak perlu diisi ulang** tiap kali
aplikasi dibuka.

---

## 6. Checklist setelah setup

Periksa setiap tablet dan catat hasilnya:

| Pemeriksaan | Hasil |
|:--|:--|
| Chrome membuka server tanpa peringatan sertifikat | ☐ |
| APK yang benar terpasang dan dapat dibuka | ☐ |
| Pairing berhasil (**"Hubungkan ke Server"** tanpa pesan error) | ☐ |
| Loket: nama operator sudah diisi | ☐ |
| Aplikasi mencapai layar utama dan dapat berkomunikasi dengan server | ☐ |
| Pembaca kartu terdeteksi (jika digunakan) | ☐ |
| Gate: tiket uji yang disetujui terbaca dan pemakaian ulang tiket ditolak | ☐ |
| Loket: transaksi uji sesuai prosedur yang disetujui | ☐ |
| Tablet muncul di menu Device pada panel admin setelah berkomunikasi | ☐ |

Gunakan hanya tiket/kartu uji yang disetujui klien. Jangan membuat transaksi pengujian memakai data nyata tanpa persetujuan.

---

## 7. Pemecahan masalah

| Gejala | Tindakan |
|:--|:--|
| Server tidak terbuka | Periksa Wi-Fi/jaringan dan gunakan `https://192.168.2.8/` tanpa `:8080`. Jalankan `verify-apk-connectivity.sh` dari PC se-jaringan tablet. |
| Peringatan sertifikat di Chrome | **Normal** — CA internal bukan CA publik. Pilih **Advanced → Proceed anyway**. APK sendiri sudah mempercayai CA ini (sudah bundled), jadi pairing & transaksi tetap jalan. |
| `ERR_CERT_DATE_INVALID` | Aktifkan tanggal dan waktu otomatis. |
| "Kode pairing harus 6 digit atau 8 karakter" | Kode yang diketik salah panjang. Kode baru = 8 karakter huruf+angka. Kode lama = 6 digit angka (masih berlaku). |
| "Kode pairing salah atau kedaluwarsa" | Minta admin membuat kode baru; periksa kode belum pernah dipakai dan belum lewat 24 jam. |
| "Terminal tidak ditemukan" | Kode Terminal salah, atau terminal belum dibuat/aktif di server. Minta admin cek di **Terminal & Gate**. |
| "Terminal ini belum dipetakan ke wahana" | Belum ada pemetaan terminal→wahana. Minta admin jalankan **Wizard Setup** langkah 3, atau petakan di **Terminal & Gate**. |
| "Terminal ini dipetakan ke lebih dari satu kode gate" | Pemetaan ambigu. Minta admin hapus pemetaan yang salah lalu petakan ulang. |
| "Kode pairing ambigu" | Ada lebih dari satu kode aktif untuk terminal ini. Minta admin menerbitkan kode baru. |
| "Terlalu banyak percobaan" | Rate limit 5 percobaan/menit per terminal. Tunggu sebentar lalu coba lagi. |
| **HTTP 401 "Perangkat tidak dikenali atau tidak aktif"** saat top-up / potong saldo | Device belum mengirim `username` operator. APK **0.3.0** sudah mengirimnya dan meminta nama operator saat setup. Kalau tablet masih versi lama, lakukan setup ulang dengan APK 0.3.0. |
| "Nama operator wajib diisi" | Isi nama operator di layar setup Loket. |
| **"kode_gate wajib diisi"** saat top-up | Terminal ini memetakan lebih dari satu wahana. Minta admin memilih wahana yang benar di **Terminal & Gate**, lalu jalankan ulang setup device. |
| **"Belum ada wahana yang dipetakan untuk terminal ini"** | Belum ada `gate_sectors` untuk terminal ini di server. Minta admin memetakan wahana. |
| Token device ditolak saat key ceremony | Token hanya boleh berisi **huruf dan angka** (tanpa simbol/spasi). APK 0.3.1 sudah membuat token seperti itu. |

---

## 8. Reset atau ganti tablet

Menghapus data aplikasi akan menghapus konfigurasi lokal.

- **Gate & Loket:** minta **kode pairing baru** dari admin dan lakukan pairing kembali.
- Untuk Loket, nama operator juga ikut terhapus ⇒ isi ulang saat setup.

Jangan memakai satu kode pairing untuk dua tablet — kode itu hanya berlaku sekali.

Jika memakai ADB untuk reset, jalankan hanya satu perintah yang sesuai dengan aplikasi yang di-reset:

```bash
adb shell pm clear id.mdd.ticketing.loket
adb shell pm clear id.mdd.ticketing.gate
```

Setelah reset, lakukan setup kembali dan uji koneksi.

---

## Catatan jaringan

Alamat `https://192.168.2.8/` disiapkan untuk jaringan lokal yang dapat menjangkau server. Jika tablet harus digunakan dari jaringan lain, minta admin jaringan dan teknisi server menyiapkan akses serta sertifikat yang sesuai terlebih dahulu.

---

## Lampiran — `provision-device.php` (alat pemulihan)

Alat ini **bukan** jalur setup normal. Setup normal cukup: **Wizard Setup** di panel
admin → **Kode pairing** → pairing di tablet.

`provision-device.php` dipakai kalau proses pairing tidak bisa dipakai — misalnya
server sedang dalam kondisi tertentu atau perlu membuat kredensial terminal
secara manual dari sisi server. Jalankan hanya oleh teknisi berwenang:

```powershell
cd D:\Aplikasi\Ticketing\app
..\php\php.exe .\provision-device.php --code=LOKET-01 --name="Loket Kasir 01" --type=POS --sn=SERIAL_TABLET
```

> ⚠️ **Perhatikan:** alat ini memakai alur **lama** (kode pairing 6 digit, berlaku
> 15 menit). Jangan mencampurkannya dengan alur baru (8 karakter / 24 jam).
> Selalu cadangkan file aktif & database sebelum menjalankan tooling di server.
