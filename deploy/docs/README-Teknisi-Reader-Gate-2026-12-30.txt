=====================================================================
 TICKETING WAHANA - PAKET PERBAIKAN READER KARTU GATE
=====================================================================
 Tanggal      : 30 Des 2026
 Untuk        : TEKNISI di lokasi gerbang (TKL Ecopark)
 Isi paket   : Gate-v0.3.5.apk  ·  Gate-Diagnostic.apk  ·  Panduan


 MASALAH YANG DILAPORKAN
=====================================================================
 APK Gate tidak bisa membaca kartu dan tidak bisa membuka palang.
 Laporan dari operator: "Reader tidak tersedia di perangkat ini"
 (DECARD: tidak ada · NFC: tidak ada adapter · 30 port serial).

 TEMUAN TIM TEKNIS
=====================================================================
 Laporan "Reader tidak tersedia" itu BELUM TENTU benar. Diagnostik
 versi lama hanya MENEBAK ("USB? NFC? port /dev/tty*?") dan tidak
 pernah mencoba membuka reader. Padahal:

  1. Reader Gate asli adalah SPI ON-BOARD (node /dev/dc_spi*),
     bukan reader DECARD USB seperti di tablet uji.
  2. Node SPI itu tidak berawalan "tty" => tidak pernah terlihat.
  3. 30 port di layar itu PORT HANTU kernel (/dev/ttyC*, ttyGS*,
     ttyP*) => teknisi disuruh mencari di tempat yang salah.

  => diagnoses baru (Gate v0.3.5 + Gate-Diagnostic) benar-benar
     MEMBUKA reader (dc_open mode USB & mode COM/SPI) dan melaporkan
     hasilnya apa adanya.


 LANGKAH 1 (PALING PENTING) - PASANG APK DIAGNOSTIK
=====================================================================
 Gate-Diagnostic.apk TIDAK butuh server, tidak butuh pairing, tidak
 butuh login. Bisa langsung dipasang di tablet Gate.

  1. Salin Gate-Diagnostic.apk ke tablet Gate.
  2. Buka dari File Manager, izinkan "install unknown apps".
  3. Buka aplikasi "Diagnostik Gate".
  4. Tekan "JALANKAN DIAGNOSTIK".
  5. Kalau muncul dialog izin USB -> Allow (centang Always allow).
  6. Tempelkan kartu venue di reader.
  7. Tekan "JALANKAN DIAGNOSTIK" sekali lagi.
  8. Tekan "SALIN LAPORAN KE CLIPBOARD" -> kirim ke tim kami.

  Catat: mode COM (SPI) TIDAK butuh izin USB.


 LANGKAH 2 - KIRIM HASILNYA
=====================================================================
 Yang kami butuhkan dari laporan:
   - baris "3b. UJI BUKA READER BOARD" (hasil dc_open mode COM)
   - baris device USB (ada/tidak)
   - baris "Port serial" (port mana yang bisa rw)
   - "Kesimpulan" di bagian akhir


 LANGKAH 3 (OPSIONAL, BIKA ADA AKSES ADB)
=====================================================================
  adb shell ls -l /dev/dc* /dev/spidev* /dev/ttyUSB* /dev/ttyACM* /dev/ttyHSL* 2>/dev/null
  adb shell getprop sys.usb.state
  adb shell getprop ro.product.model

  sys.usb.state = configured / adb  => tablet sedang MODE GADGET
  (mengecas lewat USB) => port USB-A tidak jadi host => reader & relay
  tidak terlihat. Solusi: lepas kabel pengisi daya dari port data,
  pakai port pengisi daya terpisah, colok reader ke port USB-A.

  sys.usb.state = none => USB netral; reader memang belum terpasang.


 SELAMADA INI - PALANG TETAP BISA DIBUKA
=====================================================================
 Di APK Gate (versi lama juga):
   - SCAN QR TIKET  => flow Gate = scan QR -> inquiry -> redeem ->
     buka barrier. Jalur ini TIDAK memakai reader kartu sama sekali.
   - TOMBOL "TES PALANG" => memisahkan masalah palang dari masalah
     kartu. Kalau palang terbuka, berarti relay & port serialnya
     sehat dan masalahnya hanya di reader.
   - TOMBOL "BUKA PALANG MANUAL" => membuka palang tanpa validasi
     kartu (darurat; status tetap tercatat di server).


 PASANG APK GATE v0.3.5 (SETELAH DIAGNOSIS SELESAI)
=====================================================================
 Gate-v0.3.5.apk ditandatangani dengan key yang SAMA dengan APK Gate
 yang sudah terpasang => bisa di-update (INSTALL -r), data & pairing
 TIDAK hilang.

  adb install -r Gate-v0.3.5.apk
  (atau pasang manual: uninstall TIDAK boleh dilakukan)


 YANG BERUBA DI v0.3.5
=====================================================================
  1. Diagnostik reader benar-benar mencoba membuka reader
     (USB + mode COM/SPI) dan melaporkan hasilnya apa adanya.
  2. Diagnostik menampilkan node board/SPI reader & hanya port serial
     yang nyata (port hantu kernel dibuang).
  3. Diagnostik membedakan "tidak ada perangkat USB" dari
     "ada perangkat USB tapi tidak dikenali".
  4. Izin USB diminta ke reader yang benar (tidak lagi hanya
     VID:PID 257B:A001) => reader model lain bisa terbaca.
  5. APK Gate mendeklarasikan dukungan USB HOST (seperti APK Loket).
  6. Kandidat port palang membuang port hantu kernel => palang tidak
     lagi timeout di port yang salah.


 PRIVASI
=====================================================================
 Laporan diagnostik TIDAK memuat UID kartu, saldo, token, atau
 credential. Hanya info perangkat + hasil uji reader.
