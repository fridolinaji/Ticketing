# Panduan Teknisi — Diagnostik Reader Gate (APK Diagnostik)

**Untuk siapa:** teknisi klien yang memegang **perangkat Gate asli**.
**Tujuan:** figuring out kenapa Gate reports "Kode 5 / Kartu tidak ditemukan", **tanpa** device itu perlu dibawa ke developer.

---

## 1. Yang perlu disiapkan

- Tablet/terminal Gate asli milik klien
- File APK: `Gate-Diagnostic.apk` (paket `Ticketing-Wahana-APK-...-v0.3.3`, folder `deploy/dist/apk-debug-local-test/`)
- Kartu venue yang dipakai di gerbang (mis. kartu UID `CB77F59F`)

---

## 2. Langkah

1. **Install** APK `Gate-Diagnostic.apk` di perangkat Gate
   (melalui USB, atau salin ke penyimpanan lalu buka dari File Manager).
   Label aplikasinya: **"Diagnostik Gate"**.
2. Buka aplikasinya.
3. Tekan **"JALANKAN DIAGNOSTIK"**.
4. **Kalau muncul dialog izin USB → pilih "Allow"** (centang *Always allow* kalau ada).
   ⚠️ Tanpa izin USB, driver **tidak bisa** membuka reader ⇒ hasil probe tidak valid.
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
| 3. **Uji buka reader** | `dc_open` dicoba pada **setiap** device USB dengan VID:PID **yang terdeteksi** (bukan hardcode) ⇒ membuktikan apakah reader built-in bisa dibuka driver DECARD |
| 4. NFC built-in | adapter, status reader mode MIFARE |
| 5. Port serial | kandidat port palang gerbang (yang bisa read **dan** write) |
| 6. Catatan | **kesimpulan jujur** — reader dibuka atau tidak, kartu terbaca atau tidak |

---

## 4. Cara membaca hasilnya

| Baris di laporan | Artinya | Tindakan |
|:--|:--|:--|
| `reader USB DECARD TERBUKA` + `card=1003` | Reader **terbuka & normal**, tapi kartu belum terbaca | Tempelkan kartu lebih lama/posisi benar; coba kartu lain |
| `dc_open` gagal untuk **semua** device | Reader **tidak bisa dibuka** oleh driver DECARD ⇒ kemungkinan besar reader built-in **bukan** USB DECARD | Kirim laporan ⇒ tim developer mengaktifkan jalur NFC/serial |
| `readerModeSupported = false` | NFC built-in **tidak bisa** baca MIFARE di perangkat ini | Jalur NFC tidak tersedia ⇒ butuh reader USB/serial |
| `Port serial: /dev/ttyHSL1 (rw)` | Kandidat port palang | Catat nilainya untuk setup palang di device ini |

⭐ **Penting:** kalau reader tidak bisa dibuka, **jangan menyalahkan kartu** — itu masalah perangkat/transport, bukan kartu.

---

## 5. Kalau ada dialog izin USB

Android selalu minta izin sekali per device. Kalau dialognya tidak muncul:
- Cabut-pasang kabel USB reader (atau matikan/nyalakan perangkat),
- lalu tekan **"JALANKAN DIAGNOSTIK"** lagi.

---

## 6. Privasi

Laporan **tidak memuat** UID kartu, saldo, token, atau credential apa pun — hanya informasi perangkat dan hasil uji reader.
