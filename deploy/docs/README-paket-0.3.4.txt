=====================================================================
 TICKETING WAHANA - PAKET APK GATE & LOKET
=====================================================================
 Versi paket : 0.3.4 (29 Des 2026)
 Alamat server: https://192.168.2.8/ (HTTPS/443). Jangan pakai port 8080.
 Backend claim: SUDAH LIVE di server (23 Des 2026, 09:06-09:16 WIB).


DOKUMEN YANG MANA YANG SAYA BACA?
=====================================================================
  ADMIN SISTEM (buat terminal & wahana di server) - MULAI DARI SINI
    -> Dokumen/Panduan-Admin-Panel.html   (buka di Chrome, atau print)
    -> Dokumen/Panduan-Admin-Panel.md     (kalau mau dibaca di HP)
       Isinya: cara bikin Wahana, Terminal/Gerbang, meng hubungkan keduanya,
       dan menerbitkan kode pairing untuk tablet.

  ORANG AWAM (kasir, petugas gerbang)
    -> Dokumen/Panduan-Instalasi-APK.html   (buka di Chrome, atau print)
    -> Dokumen/Panduan-Instalasi-APK.md     (kalau mau dibaca di HP)

  ORANG IT (teknisi)
    -> Dokumen/Panduan-Teknis-Referensi.md  (detail setup, CA, provisioning)
    -> Tool-Server/verify-apk-connectivity.sh  (diagnosa, jalankan dari PC)


CARA PAKAI SINGKAT (3 LANGKAH)
=====================================================================
 1. Pasang APK sesuai tugas (lihat tabel di bawah).
 2. Buka aplikasi -> isi 3 KOTAK:
      Kode Terminal  : dari admin, contoh GTE-01 atau LOKET1
      Kode Pairing   : dari admin, 8 huruf/angka, contoh 7K2M9XQP
      Alamat Server  : SUDAH TERISI OTOMATIS, jangan diubah
    Tekan "Hubungkan ke Server".
 3. (Khusus Kasir/Loket) ketik NAMA OPERATOR, lalu Simpan.

  Yang lain (token, kunci, kode gerbang) terisi OTOMATIS dari server.
  Ada yang minta Anda mengisikan Device Token / Shared Key? itu tipu.


PASANG YANG MANA?
=====================================================================
  APK/loket-release.apk  -> kasir / loket  (id.mdd.ticketing.loket)
  APK/gate-release.apk   -> gerbang wahana (id.mdd.ticketing.gate)

  Tablet boleh punya keduanya. Jangan tertukar.


SEBELUM PASANG
=====================================================================
 1. Tablet konek ke Wi-Fi lokasi ini.
 2. Tanggal & jam tablet = otomatis (Pengaturan -> Sistem -> Tanggal & waktu).
 3. Kalau Android minta izin installing dari sumber, pilih IZINKAN.

  APLIKASI TIDAK PERLU PASANG CA MANUAL - CA sudah ikut di dalam APK.
  (Cara manual justru gagal di Android 7.1: "credential not saved, err: 0".)


CEK FILE PAKET TIDAK RUSAK (opsional, untuk teknisi)
=====================================================================
  Linux/WSL  : sha256sum -c SHA256SUMS
  PowerShell : Get-FileHash <file> -Algorithm SHA256
  Harusnya semua "OK".


ISI PAKET
=====================================================================
  APK/gate-release.apk            aplikasi gerbang (0.3.4)
  APK/loket-release.apk           aplikasi kasir/loket (0.3.2)
  CA/ca.crt                       sertifikat CA server (untuk diagnosa PC)
  Dokumen/Panduan-Instalasi-APK.md    panduan untuk kasir/petugas gerbang
  Dokumen/Panduan-Instalasi-APK.html  panduan yang sama, siap buka di browser
  Dokumen/Panduan-Admin-Panel.md/html   panduan admin panel (terminal & wahana)
  Dokumen/Panduan-Teknis-Referensi.md referensi teknis lengkap
  Tool-Server/provision-device.php     ALAT PEMULIHAN di server (bukan jalur setup)
  Tool-Server/verify-apk-connectivity.sh  skrip diagnosa (dari PC, bukan tablet)
  SHA256SUMS                     checksum semua file
  README.txt                     file ini


PERUBAHAN vs PAKET 0.3.3
=====================================================================
 - APK GERBANG jadi 0.3.4. APK kasir/loket juga jadi 0.3.4.
 - PALANG SEKARANG SUDAH NYANTAI STATUSNYA di layar operator:
     "Palang: siap (channel N)"  atau  "Palang: belum terkonfigurasi".
   Palang yang belum terkonfigurasi TIDAK diam-diam - operator langsung
   tahu gerbangnya belum siap.
 - Tombol "Buka Manual" (oranye) di layar operator gerbang:
     untuk kasus pelanggan minta bantuan / kartu bermasalah.
     WAJIB konfirmasi dulu, dan SELURUH kejadian tercatat di server
     (siapa, gerbang mana, jam berapa, berhasil atau tidak).
 - Tombol "Tes Palang" sekarang juga tercatat di server, jadi teknisi
   punya bukti di sisi server, bukan cuma di logcat tablet.
 - PEMBAYARAN KARTU DI GERBANG DIPERBAIKI (paling penting):
     Sebelumnya potong saldo di gerbang lewat jalur DECARD yang
     TERBUKTI GAGAL di semua kartu - jadi mungkin gerbang membuka
     palang TANPA benar-benar memotong saldo.
     Sekarang potong saldo memakai jalur NATIVE vendor
     (mddTicketingDeductJNI), sama seperti top-up kasir yang sudah
     bekerja. Plus pengecekan saldo sendiri sebelum/sesudah potong:
     kalau angkanya tidak cocok, palang TIDAK dibuka dan saldo
     dikembalikan.
 - PENGATURAN I/O PER PERANGKAT (reader & palang) sekarang bisa diambil
   dari server lewat menu Setup - jadi tablet dengan reader atau port
     palang berbeda tak perlu build APK baru.
 - PEMBACA KARTU LEBIH CERDAS: gerbang mencoba beberapa cara buka
     reader (USB / board-SPI), bukan cuma satu tipe USB.
 - APK diagnostik reader terpisah tersedia untuk teknisi (tak perlu
   pairing, tak perlu login) - bisa diinstall langsung di tablet
     gerbang asli.

 PENTING: kalau tablet di lokasi masih gerbang tanpa palang terpasang,
   status tetap menulis "Palang: belum terkonfigurasi" dan tap kartu
   ditolak (fail-closed). Itu aman - tidak ada akses tanpa pembayaran.


PERUBAHAN vs PAKET 0.3.2
=====================================================================
 - ⭐ FIX PENTING: "Kode Pairing sudah pernah dipakai" padahal kodenya baru.
   Penyebabnya: kode pairing yang dulu campur huruf, sedangkan aplikasi
   mengubahnya jadi huruf besar sebelum mengirim. Kode yang benar ditolak.
   Sekarang: kode pairingpublished HURUF BESAR saja (tanpa O/0 dan I/1),
   dan aplikasi tidak mengubah huruf yang diketik operator.
 - APK gerbang jadi 0.3.3, APK kasir/loket jadi 0.3.2.
 - GERBANG 0.3.3 juga punya pengaturan palang (port, channel, durasi) dan
   tombol "Tes Palang" di layar Setup.
 - PENTANG: sambungan ke papan relay palang BELUM terpasang di build ini.
   Selama itu, status di layar Setup menulis "Palang BELUM aktif".

PERUBAHAN vs PAKET 0.3.1
=====================================================================
 - APK GERBANG jadi 0.3.2. APK kasir/loket tetap 0.3.1 (tidak berubah).
 - Gerbang sekarang punya pengaturan PALANG di layar Setup:
     Port serial palang (default /dev/ttyS2), Channel relay (1-4),
     Durasi palang terbuka (ms), Status palang, dan tombol "Tes Palang".
 - PENTANG: SAMBUNGAN ke papan relay BELUM terpasang di build ini
   (menunggu tablet di lokasi). Selama itu, status di layar Setup menulis
   "Palang BELUM aktif". Palang yang belum aktif =aman: gerbang tetap
   menolak tap, jadi tidak ada akses tanpa pembayaran.
 - APK kasir/loket TIDAK berubah sama sekali.

PERUBAHAN vs PAKET 0.3.0
=====================================================================
 - Alamat Server sekarang TERISI OTOMATIS (operator tak perlu ketik URL).
 - Keyboard Kode Pairing diperbaiki: sebelumnya keyboard "password" yang
   sering tanpa tombol huruf, jadi kode 8 karakter tak bisa diketik.
 - Judul layar & tombol lebih jelas ("Setup Perangkat", "Hubungkan ke Server").
 - Pesan error sekarang jelas: APA yang terjadi + APA yang harus dilakukan.
   Tiap kode server (salah/sudah dipakai/tidak dikenal/belum siap/format)
   punya penjelasan sendiri, plus kode teknisnya untuk admin.
 - Kode pairing: 8 huruf/angka, berlaku 24 JAM, SEKALI PAKI.
   KODE LAMA 6 DIGIT TETAP DITERIMA - tablet lapangan tidak ikut mati.
 - Nama operator kasir WAJIB (jejak audit). Versi lama semua transaksi
   tercatat sebagai "cashier" sehingga tidak bisa ditelusuri.


DI PANEL ADMIN (sekali saja, untuk semua tablet)
=====================================================================
 Ada tombol "Wizard Setup" di halaman Terminal & Gate dan Wahana:
   Langkah 1 Tambah Wahana     -> kode gate otomatis
   Langkah 2 Tambah Terminal   -> kode terminal otomatis
   Langkah 3 Hubungkan Gerbang -> WAJIB, tanpa ini device ditolak
   Langkah 4 Terbitkan Kode    -> kode pairing 8 karakter

 Kode pairing juga bisa diterbitkan dari halaman "Terminal & Gate"
 (tombol "Kode pairing device") pada baris terminal yang mau dipakai.

 Kode Terminal tampil di kolom terminal pada halaman "Terminal & Gate".
 Untuk Loket Masuk, kodenya: LOKET1.

 Kode pairing berlaku 24 jam dan hanya bisa dipakai SATU KALI.
 Tampil sekali di layar admin lalu hilang - catat atau teruskan langsung
 ke kasir/petugas gerbang.


PENTING
=====================================================================
 Jangan kirim password, Device Token, Shared Key, atau kode pairing lewat
 chat/email/grup WhatsApp. Paket ini tidak menyertakan credential aktif.

 Lisensi server - hubungi admin bila sudah habis.
