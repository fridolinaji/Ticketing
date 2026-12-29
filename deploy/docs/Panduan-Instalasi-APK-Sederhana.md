# Panduan Instalasi APK Ticketing Wahana

## Untuk Kasir & Petugas Gerbang — TANPA perlu tahu IT

**Versi aplikasi:** 0.3.4 (gerbang) / 0.3.4 (kasir) · **Waktu:** sekitar 15 menit · **Alamat server:** `https://192.168.2.8/`

---

> ### 🎯 Ringkasan 3 langkah
>
> 1. **Pasang** aplikasi (.apk) dari folder `APK/` ke tablet.
> 2. **Isi 3 kotak** di layar setup: Alamat Server (sudah terisi), Kode Terminal, Kode Pairing.
> 3. **Ketik nama** kamu sendiri (khusus aplikasi Kasir/Loket).
>
> Selesai. Semua yang lain (token, kunci, kode gerbang) terisi otomatis dari server.

---

## 📦 Yang Anda Butuhkan

| # | Yang Dibutuhkan | Keterangan |
|:--|:--|:--|
| 1 | **Tablet Android** | Tablet kasir atau tablet gerbang |
| 2 | **Wi-Fi tempat ini** | Tablet harus terhubung ke jaringan yang bisa menjangkau server |
| 3 | **Folder paket ini** | Sudah di-copy ke tablet atau ke flashdisk |
| 4 | **2 kode dari admin** | ✍️ *Kode Terminal* dan ✍️ *Kode Pairing* — Mintakan sebelum mulai |

> 💡 **Kode Terminal** = kode alat Anda, contoh `GTE-01` atau `LOKET1`.
> **Kode Pairing** = 8 huruf/angka, contoh `7K2M9XQP`. Berlaku **24 jam** dan **hanya bisa dipakai 1x**.

---

## 👀 Sebelum Mulai (1 menit)

1. **Sambungkan tablet ke Wi-Fi** di lokasi ini.
2. **Cek tanggal & jam tablet** sudah benar (Pengaturan → Sistem → Tanggal & waktu → **Otomatis**).
   Kesalahan tanggal membuat aplikasi menolak koneksi.
3. **Pastikan tablet tidak terkunci** ke mode hemat baterai saat dipakai.

---

## 📲 LANGKAH 1 — Pasang Aplikasi (3 menit)

1. Buka aplikasi **Files** / **PengManage** di tablet.
2. Cari folder paket ini, lalu masuk ke folder **`APK/`**.
3. Pilih file yang sesuai dengan tugas Anda:

   | Tugas Anda | File yang dipasang |
   |:--|:--|
   | **Kasir / Loket** (jual tiket, top-up, potong saldo) | `loket-release.apk` |
   | **Gerbang Wahana** (scan tiket masuk wahana) | `gate-release.apk` |

4. Android akan bertanya *"Izinkan installing dari sumber ini?"* → tekan **Izinkan / Install**.
5. Tunggu sampai selesai, lalu tekan **Buka**.

> 📌 Tablet boleh punya kedua aplikasi sekaligus. Jangan sampai tertukar — yang satu untuk kasir, yang satu untuk gerbang.

---

## ⚙️ LANGKAH 2 — Isi 3 Kotak (2 menit)

Saat aplikasi pertama kali dibuka, muncul layar **"Setup Perangkat"**. Ada **3 kotak**. Isi seperti ini:

| Kotak | Apa yang diisi | Keterangan |
|:--|:--|:--|
| **Alamat Server** | ➖ **sudah terisi sendiri** | `https://192.168.2.8/` — **jangan diubah** kecuali admin minta |
| **Kode Terminal** | ✍️ dari admin | Huruf besar + angka, contoh `GTE-01`. Aplikasi otomatis jadi huruf besar |
| **Kode Pairing** | ✍️ dari admin | **8 huruf/angka**, contoh `7K2M9XQP` |

Setelah ketiga kotak terisi, tekan tombol besar **"Hubungkan ke Server"**.

Tunggu beberapa detik. Kalau berhasil, layar setup **hilang sendiri** dan aplikasi masuk ke layar utama.

> ⏱️ **Selesai dalam 1–2 detik** kalau jaringan benar.
> Kalau lama melebihi 10 detik ⇒ ada masalah jaringan, lihat tabel di bagian [Ada Masalah](#-ada-masalah).

---

## 👤 LANGKAH 3 — Ketik Nama Anda (khusus Kasir/Loket)

Di aplikasi **Kasir/Loket**, setelah berhasil hubungkan server, muncul layar **"Nama Operator"**.

1. Ketik **nama lengkap Anda** (mis. `Budi Santoso`).
2. Tekan **Simpan / Lanjut**.

> ℹ️ **Kenapa nama ini penting?**
> Nama Anda ikut tercatat di setiap transaksi top-up dan potong saldo.
> Kalau nanti ada selisih kas, nama Anda akan tahu transaksi itu dilakukan siapa.
> Versi lama mencatat semua transaksi sebagai "cashier" — tidak bisa ditelusuri.

Aplikasi **Gerbang** tidak punya langkah ini.

---

## ✅ Selesai — Cek Daftar Ini

Cek semua centang ✅ sebelum meninggalkan tablet:

- [ ] Tablet terhubung ke Wi-Fi
- [ ] Aplikasi terpasang & **terbuka tanpa error**
- [ ] Layar setup **hilang sendiri** setelah diisi
- [ ] (Kasir/Loket) Nama operator sudah diketik & disimpan
- [ ] Aplikasi menampilkan data / antrean dari server (bukan kosong)

---

## 🚪 Gerbang — Kalau Pelanggan Butuh Bantuan (Buka Manual)

Di aplikasi **Gerbang**, bagian bawah layar operator ada 3 tombol kecil:

| Tombol | Kapan dipakai |
|:--|:--|
| **Diagnostik Reader** | Tablet tak bisa baca kartu — minta teknisi |
| **Tes Palang** | Teknisi mau memastikan kabel palang & channel benar |
| **Buka Manual** (oranye) | Pelanggan minta bantuan / kartu bermasalah |

### Cara pakai "Buka Manual"

1. Pastikan **area gerbang kosong** (tidak ada orang di antara pintu).
2. Tekan **Buka Manual** → muncul konfirmasi → tekan **Buka**.
3. Palang terbuka. Selesai.

> ⚠️ **Penting:** "Buka Manual" **tidak memotong saldo**. Dipakai hanya saat
> memang tidak ada transaksi (mis. kartu pelanggan tertinggal, atau
> pelanggan tidak punya kartu).
>
> ℹ️ Setiap kali tombol ini dipakai, kejadiannya **tercatat di server**:
> nama gerbang, jam berapa, dan berhasil atau tidak. Jadi jangan dipakai
> untuk transaksi normal.

> 🔒 Kalau palang di tablet ini belum terpasang, status di bawah layar
> menulis **"Palang: belum terkonfigurasi"** dan tombol "Buka Manual"
> tidak bereaksi. Itu **aman** — gerbang tetap menolak tap, jadi tidak
> ada orang masuk tanpa bayar. Minta teknisi memasang palang.

---

## 🚪 Status Palang di Layar Gerbang

| Tulisan di layar | Artinya |
|:--|:--|
| `Palang: siap (channel N)` | Palang terpasang & siap dipakai |
| `Palang: belum terkonfigurasi` | Palang belum terpasang di tablet ini ⇒ gerbang menolak tap (aman) |

## 🆘 Ada Masalah? (tabel)

### Yang muncul di layar aplikasi

| Yang tertulis di layar | Artinya sebenarnya | Yang harus Anda lakukan |
|:--|:--|:--|
| **"Tidak bisa menghubungi server…"** | Tablet tak bisa menjangkau server | ① Cek Wi-Fi menyala ② Tutup & buka lagi aplikasinya ③ Minta jaringan dicek |
| **"Kode Terminal tidak dikenal server…"** | Kode Terminal salah ketik / belum terdaftar | Minta admin **cek kode terminal** di layar Setup Device |
| **"Kode Terminal belum siap dipakai…"** | Terminal belum terhubung ke Wahana, atau statusnya nonaktif | Minta admin **hubungkan terminal ke wahana** di halaman Setup Device |
| **"Kode Pairing salah atau sudah pernah dipakai…"** | Kode salah, atau **sudah dipakai** | Minta admin **terbitkan kode pairing baru** (kode hanya bisa dipakai 1x) |
| **"Kode Pairing tidak sesuai format…"** | Kode yang diketik kurang/berlebih | Ketik ulang **tepat 8 huruf/angka** (huruf besar + angka, tanpa spasi) |
| **"Terlalu banyak percobaan…"** | Terlalu sering salah tebak | Tunggu **1 menit**, lalu coba lagi |
| **"Server sedang bermasalah…"** | Server-nya yang trouble | Minta admin **cek server** |
| **"Kode pairing sudah dipakai, mohon kode baru"** (saat setup ulang) | Normal — kode itu memang sekali pakai | Minta kode baru |

### Kalau gagal terus

1. **Coba 1x lagi** dengan kode yang sama (jarak 1 menit).
2. Gagal lagi? **Jangan menebak kode.** Minta admin menerbitkan kode pairing baru.
3. Kode pairing baru ⇒ **langkah 2 diulang** (isi ulang Kode Pairing).

> ⚠️ **Kode pairing tidak bisa dipakai dua kali.** Kalau tablet sudah pernah berhasil setup,
> kode lamanya **tidak** bisa dipakai lagi di tablet yang sama — itu normal, bukan error.

---

## 🔄 Kalau Tablet Diganti / Reset

Tablet baru perlu setup **dari nol** lagi:

1. Pasang APK (LANGKAH 1).
2. Minta **kode pairing baru** ke admin (kode lama sudah terpakai).
3. Isi ulang 3 kotak (LANGKAH 2).

---

## 💡 Tips Biar Tidak Salah

| Tips | Kenapa |
|:--|:--|
| Ketik kode pairing **huruf besar + angka**, contoh `7K2M9XQP` | Huruf kecil tetap otomatis jadi huruf besar — jadi tak salah kapitalisasi |
| **Jangan pakai spasi**. `7K2M 9XQP` akan ditolak | Aplikasi hanya menerima huruf & angka |
| Kode pairing **berlaku 24 jam** | Kalau sudah lewat, minta kode baru |
| **Catat kode pairing** saat admin kirim | Kode tampil sekali saja di layar admin |
| Jangan pernah **salin Device Token / Shared Key** | Isi otomatis oleh aplikasi. Kalau ada yang minta Anda mengisinya ⇒ **itu tipu** |
| **Jangan kirim kode pairing lewat chat/WhatsApp groups** | Kode = tiket masuk ke sistem Anda |

---

## 📞 Contacts — Siapa yang Dihubungi

| Masalah | Hubungi |
|:--|:--|
| Kode Terminal / Kode Pairing | **Admin sistem** (minta kode baru) |
| Tablet tak bisa konek / Wi-Fi | **Tim jaringan lokasi** |
| "Server sedang bermasalah" | **Admin sistem** |
| Server mati total (semua tablet gagal) | **Admin sistem** — server perlu dinyalakan |

---

## 📎 Lampiran — Untuk Tim Teknis

Dokumen ini adalah panduan ringkas untuk operator. Referensi teknis lengkap:

| Dokumen | Isi |
|:--|:--|
| `Dokumen/Panduan-Teknis-Referensi.md` | Detail setup, CA, provisioning, uji koneksi, reset |
| `Tool-Server/verify-apk-connectivity.sh` | Skrip diagnosis (dijalankan dari **PC**, bukan tablet) |
| `Tool-Server/provision-device.php` | **Alat pemulihan** di server — bukan jalur setup normal |
| `SHA256SUMS` | Checksum untuk memastikan file paket tidak rusak |

Detail teknis alur pairing (endpoint `POST /dolan/v1/device/claim`), backward compatibility
kode 6 digit, dan konfigurasi CA ada di dokumen referensi teknis.
