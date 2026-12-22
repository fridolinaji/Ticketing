# Panduan Instalasi APK Ticketing Wahana
## Aplikasi Loket dan Gate

**Alamat server:** `https://192.168.2.8/`  
**Untuk:** teknisi yang menyiapkan tablet kasir atau gerbang wahana

---

## Isi paket

- `APK/loket-release.apk` — aplikasi kasir/loket.
- `APK/gate-release.apk` — aplikasi gerbang wahana.
- `CA/ca.crt` — sertifikat yang perlu dipercaya tablet agar HTTPS dapat digunakan.
- `Tool-Server/provision-device.php` — alat untuk membuat kredensial Loket. Dijalankan di server, bukan di tablet.
- `Dokumen/Panduan-Instalasi-APK.md` — panduan ini.
- `Dokumen/Panduan-Instalasi-APK.html` — versi browser/siap cetak.
- `SHA256SUMS` — checksum file paket.

Paket tidak berisi password admin, token perangkat, kode pairing, ataupun shared key.

> **Catatan teknisi server:** versi `provision-device.php` dalam paket ini memiliki guard agar credential lama tidak dirotasi tanpa opsi eksplisit. Penyiapan paket ini tidak mengganti file yang sedang terpasang di server. Sebelum provisioning Loket, teknisi berwenang harus mencadangkan file aktif dan memasang versi paket melalui prosedur perubahan server yang disetujui.

---

## Perbedaan setup

| | Loket | Gate |
|:--|:--|:--|
| APK | `loket-release.apk` | `gate-release.apk` |
| Package ID | `id.mdd.ticketing.loket` | `id.mdd.ticketing.gate` |
| Cara setup | Kredensial dibuat teknisi di server, lalu diisi manual | Admin menerbitkan kode pairing, lalu tablet dipasangkan |
| Device Token dan Shared Key | Diisi dari output alat provisioning | Diterima dan disimpan otomatis setelah pairing |
| Kode pairing | Tidak dipakai | 6 digit, berlaku 15 menit, satu kali pakai |

Gunakan prosedur masing-masing; jangan tukar APK atau langkah setup.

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

## 4. Setup Gate dengan pairing

### Di panel admin

1. Buka `https://192.168.2.8/` dan masuk menggunakan akun yang diberikan terpisah.
2. Buka **Terminal & Gate**.
3. Pastikan terminal untuk gerbang tersebut bertipe **Gate** dan dipetakan ke wahana yang benar.
4. Pilih **Kode pairing** pada baris terminal. Berikan kode 6 digit tersebut kepada teknisi tablet.

Kode hanya berlaku 15 menit dan sekali pakai. Jika kedaluwarsa atau sudah digunakan, admin harus membuat kode baru.

### Di tablet Gate

Layar setup aplikasi Gate menampilkan judul **Provisioning Gerbang**. Isi:

| Field | Nilai |
|:--|:--|
| **Base URL server** | `https://192.168.2.8/` |
| **Kode Gate** | Kode wahana yang dipetakan untuk gerbang tersebut. **Untuk gerbang Loket Masuk: `2`.** ⚠️ Nilai ini **tidak boleh ditebak** — konfirmasi di panel admin **Terminal & Gate**, atau jalankan `verify-apk-connectivity.sh` yang menampilkannya. |
| **Kode Pairing** | Kode 6 digit dari admin |

Identitas/nomor seri perangkat diisi otomatis. Tekan **Pairing & Mulai**. Token dan shared key disimpan otomatis setelah pairing berhasil. Jangan menggunakan satu kode pairing untuk tablet lain.

---

## 5. Setup Loket secara manual

Setiap tablet Loket harus mendapat kode terminal unik dan credential tersendiri. Pada build ini, layar setup Loket juga menggunakan judul **Provisioning Gerbang**; pastikan APK yang dibuka tetap APK Loket.

### Buat credential Loket di server

Teknisi berwenang harus memastikan versi alat dalam paket sudah dipasang di folder aplikasi server melalui perubahan yang disetujui. Untuk instalasi ini, folder aplikasi server adalah `D:\Aplikasi\Ticketing\app`.

Di PowerShell pada server, jalankan satu baris berikut dan ganti kode, nama, serta serial tablet:

```powershell
cd D:\Aplikasi\Ticketing\app
..\php\php.exe .\provision-device.php --code=LOKET-01 --name="Loket Kasir 01" --type=POS --sn=SERIAL_TABLET
```

- `--code`: kode unik, misalnya `LOKET-01`, `LOKET-02`, dan seterusnya.
- `--name`: nama loket yang mudah dikenali.
- `--type=POS`: tipe terminal untuk kasir.
- `--sn`: serial number tablet yang sedang disiapkan.

Alat menampilkan nilai untuk layar setup. Ketik/salin langsung di tablet; jangan foto atau kirim Device Token dan Shared Key lewat chat/email.

Jika kode terminal sudah memiliki credential, skrip berhenti tanpa perubahan. Jangan memilih ulang kode terminal perangkat aktif. `--rotate=1` hanya untuk penggantian perangkat yang disengaja; token lama akan menjadi tidak berlaku.

### Isi field di tablet Loket

| Field | Nilai |
|:--|:--|
| **Base URL server** | `https://192.168.2.8/` |
| **Merchant ID** | Nilai Merchant ID dari output alat provisioning |
| **Kode Terminal** | Kode yang diberikan pada `--code` |
| **Device Token** | Nilai Device Token dari output |
| **Nomor Seri (SN)** | Serial tablet yang sama dengan `--sn` |
| **Shared Key** | Nilai Shared Key 48 karakter heksadesimal dari output |
| **Device ID** | Gunakan kode terminal yang sama |

Tekan **Simpan & Mulai**. Jika Shared Key tidak diterima, salin ulang tanpa spasi dan pastikan seluruh 48 karakter terbawa.

---

## 6. Checklist setelah setup

Periksa setiap tablet dan catat hasilnya:

| Pemeriksaan | Hasil |
|:--|:--|
| Chrome membuka server tanpa peringatan sertifikat | ☐ |
| APK yang benar terpasang dan dapat dibuka | ☐ |
| Gate berhasil pairing / Loket berhasil menyimpan setup | ☐ |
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
| Kode pairing salah/kedaluwarsa | Minta admin membuat kode baru; periksa kode belum pernah dipakai dan belum lewat 15 menit. |
| Terminal Gate belum dapat dipasangkan | Minta admin memeriksa tipe terminal dan pemetaan wahana. |
| **HTTP 401 "Perangkat tidak dikenali atau tidak aktif"** saat top-up / potong saldo | Device belum mengirim `username` operator. APK versi **0.2.0 ke atas** sudah mengirimnya — pastikan APK di tablet sudah versi itu. Kalau tetap 401, ulangi setup device (tempel ulang credential). |
| **"kode_gate wajib diisi"** saat top-up | Terminal ini memetakan lebih dari satu wahana. Minta admin memilih wahana yang benar di **Terminal & Gate**, lalu jalankan ulang setup device. |
| **"Belum ada wahana yang dipetakan untuk terminal ini"** | Belum ada `gate_sectors` untuk terminal ini di server. Minta admin memetakan wahana. |
| Credential Loket untuk kode sudah ada | Hentikan proses dan konfirmasi ke admin. Jangan gunakan opsi rotasi kecuali perangkat memang diganti. |
| Shared Key tidak diterima | Salin ulang tepat 48 karakter heksadesimal tanpa spasi. |
| Token device ditolak saat key ceremony | Token hanya boleh berisi **huruf dan angka** (tanpa simbol/spasi). APK 0.2.0 sudah membuat token seperti itu — kalau token berasal dari provisioning manual, buat ulang lewat menu pairing. |

---

## 8. Reset atau ganti tablet

Menghapus data aplikasi akan menghapus konfigurasi lokal.

- **Gate:** minta kode pairing baru dari admin dan lakukan pairing kembali.
- **Loket:** teknisi harus menerbitkan credential untuk perangkat pengganti. Jangan merotasi token jika perangkat lama masih digunakan.

Jika memakai ADB untuk reset, jalankan hanya satu perintah yang sesuai dengan aplikasi yang di-reset:

```bash
adb shell pm clear id.mdd.ticketing.loket
adb shell pm clear id.mdd.ticketing.gate
```

Setelah reset, lakukan setup kembali dan uji koneksi.

---

## Catatan jaringan

Alamat `https://192.168.2.8/` disiapkan untuk jaringan lokal yang dapat menjangkau server. Jika tablet harus digunakan dari jaringan lain, minta admin jaringan dan teknisi server menyiapkan akses serta sertifikat yang sesuai terlebih dahulu.
