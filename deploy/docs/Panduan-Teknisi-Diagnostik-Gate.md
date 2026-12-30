# Panduan Teknisi — Diagnostik Reader Gate (APK Diagnostik)

**Untuk siapa:** teknisi klien yang memegang **perangkat Gate asli**.
**Tujuan:** memastikan kenapa Gate tidak bisa baca kartu & buka palang,
**tanpa** device itu perlu dibawa ke developer.

> **Penting (30 Des 2026):** reader Gate asli adalah **SPI on-board**
> (`/dev/dc_spi32765.0`), **bukan** reader DECARD USB `257B:A001` seperti di
> tablet uji T2mini. APK diagnostik versi ini sudah **menguji mode `COM`**
> (board/SPI). Laporan lama dari APK Gate hanya mengecek USB/NFC/port `tty*`
> sehingga **tidak pernah melihat reader SPI** ⇒ muncul pesan
> "Reader tidak tersedia di perangkat ini" padahal reader-nya ada.

---

## 1. Yang perlu disiapkan

- Tablet/terminal Gate asli milik klien
- File APK: `Gate-Diagnostic.apk` (paket `Ticketing-Wahana-APK-...`, folder
  `deploy/dist/apk-debug-local-test/`)
- Kartu venue yang dipakai di gerbang (mis. kartu UID `CB77F59F`)

---

## 2. Langkah

1. **Install** APK `Gate-Diagnostic.apk` di perangkat Gate
   (melalui USB, atau salin ke penyimpanan lalu buka dari File Manager).
   Label aplikasinya: **"Diagnostik Gate"**.
2. Buka aplikasinya.
3. Tekan **"JALANKAN DIAGNOSTIK"**.
4. **Kalau muncul dialog izin USB → pilih "Allow"** (centang *Always allow* kalau ada).
   ⚠️ Tanpa izin USB, driver **tidak bisa** membuka reader USB ⇒ hasil probe
   tidak valid. (Mode `COM`/SPI **tidak** butuh izin USB.)
5. Tempelkan **kartu venue** di reader Gate.
6. Tekan **"JALANKAN DIAGNOSTIK"** sekali lagi (agar status kartu ikut terbaca).
7. Tekan **"SALIN LAPORAN KE CLIPBOARD"** → paste ke WhatsApp/email → kirim ke tim developer.
   (Alternatif: **"KIRIM LAPORAN (WHATSAPP/EMAIL)"** langsung dari aplikasi.)

⏱️ Proses ±20 detik per percobaan.

---

## 3. Apa yang dibaca aplikasi ini

| Bagian | Isi |
|:--|:--|
| 1. Informasi perangkat | model, Android, build, fingerprint hardware |
| 2. Device USB | semua USB yang terlihat + status izin + class |
| 3. Uji buka reader USB | `dc_open` dicoba pada **setiap** device USB dengan VID:PID **yang terdeteksi** (bukan hardcode) |
| **3b. Uji buka reader board/SPI** | `dc_open("COM", null, path, 115200)` pada tiap node `/dev/dc_*` dan `/dev/spidev*` ⭐ **ini reader Gate asli** |
| 4. NFC built-in | adapter, status reader mode MIFARE |
| 5. Port serial | kandidat port palang gerbang (yang bisa read **dan** write) |
| 6. Catatan | **kesimpulan jujur** — reader dibuka atau tidak, kartu terbaca atau tidak |

---

## 4. Cara membaca hasilnya

| Baris di laporan | Artinya | Tindakan |
|:--|:--|:--|
| `reader USB DECARD TERBUKA` + `card=1003` | Reader **terbuka & normal**, tapi kartu belum terbaca | Tempelkan kartu lebih lama/posisi benar; coba kartu lain |
| `/dev/dc_spi32765.0: dc_open=180, card=0000` | ⭐ **Reader SPI on-board TERBUKA dan kartu terbaca** | Reader sehat ⇒ masalah ada di sisi server/validasi, bukan hardware |
| `/dev/dc_spi32765.0: dc_open=gagal` | Node SPI ada tapi driver tidak bisa membuka | Catat hasilnya ⇒ tim developer menyesuaikan baud/mode; cek izin file node |
| `(tidak ada node kandidat board reader: /dev/dc_*, /dev/spidev*)` | Tablet ini **tidak punya** node reader SPI | Reader kemungkinan USB ⇒ jalankan lagi sambil **colok reader USB** |
| `dc_open` gagal untuk **semua** device | Reader **tidak bisa dibuka** oleh driver DECARD | Kirim laporan ⇒ tim developer menyesuaikan jalur reader |
| `readerModeSupported = false` | NFC built-in **tidak bisa** baca MIFARE di perangkat ini | Jalur NFC tidak tersedia ⇒ butuh reader USB/serial/SPI |
| `Port serial: /dev/ttyHSL1 (rw)` | Kandidat port palang | Catat nilainya untuk setup palang di device ini |

⭐ **Penting:** kalau reader tidak bisa dibuka, **jangan menyalahkan kartu** — itu
masalah perangkat/transport, bukan kartu.

---

## 5. Langkah ADB (opsional, tapi paling menentukan)

Kalau teknisi punya akses ADB ke tablet:

```bash
adb shell ls -l /dev/dc* /dev/spidev* /dev/ttyUSB* /dev/ttyACM* /dev/ttyHSL* 2>/dev/null
adb shell dumpsys usb
adb shell getprop sys.usb.state
adb shell getprop ro.product.model
```

| Hasil | Arti | Tindakan |
|:--|:--|:--|
| `sys.usb.state = configured` atau `adb` | Tablet sedang **mode GADGET** (mengecas lewat USB) ⇒ port USB-A **tidak** jadi host | Lepas kabel pengisi daya dari port data; pakai port pengisi daya terpisah; colok reader ke port USB-A |
| `sys.usb.state = none` | USB netral | Reader memang belum terpasang / tidak ter-enumerate |
| `ls` memunculkan `/dev/dc_spi*` | Reader SPI on-board **ada** | Lanjut uji `dc_open` mode COM (bagian 3b) |
| `ls` **tidak** memunculkan `/dev/ttyUSB*`/`ttyACM*`/`ttyHSL*` | Tidak ada perangkat serial nyata | Relay palang juga tidak terpasang ⇒ palang tidak akan bisa dibuka |

---

## 6. Workaround sampai reader selesai

Sementara reader belum terbaca, palang **tetap bisa dibuka** dari APK Gate:

1. ⭐ **Scan QR tiket** — flow Gate = `scan QR → inquiry → redeem → buka barrier`.
   Jalur ini **tidak memakai reader kartu** sama sekali.
2. ⭐ **Tombol "Tes Palang"** di footer layar operator — memisahkan masalah
   *palang* dari masalah *kartu*. Kalau palang terbuka ⇒ relay & port serial
   sehat, masalahnya cuma di reader.
3. ⭐ **Tombol "Buka Palang Manual"** — membuka palang tanpa validasi kartu
   (situasi darurat; status tetap tercatat server).

---

## 7. Kalau ada dialog izin USB

Android selalu minta izin sekali per device. Kalau dialognya tidak muncul:
- Cabut-pasang kabel USB reader (atau matikan/nyalakan perangkat),
- lalu tekan **"JALANKAN DIAGNOSTIK"** lagi.

⚠️ Tablet harus dalam **mode USB HOST**. Kalau kabel USB disambungkan ke PC,
mode tablet berubah jadi GADGET ⇒ reader kehilangan daya dan tidak terlihat.

---

## 8. Privasi

Laporan **tidak memuat** UID kartu, saldo, token, atau credential apa pun — hanya
informasi perangkat dan hasil uji reader.
