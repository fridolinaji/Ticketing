# Plan: Buka Blokir Provisioning Kartu Stock (MDD MIFARE)

> **Untuk Hermes:** gunakan skill `executing-plans` atau `subagent-driven-development` untuk menjalankan plan ini task per task. **Jangan melebar** — plan ini punya 4 Fase dengan gate yang eksplisit. Setiap gate punya konsekuensi yang sudah dipetakan di dalam plan (tidak perlu re-plan).

**Goal:** Menentukan secara definitif apakah kartu stock MDD bisa diprovisioning dari tablet, dan membuka jalur provisioning bila memungkinkan — tanpa menunggu vendor.

**Arsitektur:** Satu jalur penentu (Fase 1: raw APDU write via `dc_pro_commandhex`) membuktikan atau menyingkirkan hipotesis "write ditolak karena jalur API, bukan kartu". Bila positif, Fase 2 memakainya untuk memasang kunci working key. Bila negatif, Fase 3 mengoleksi material master (kartu master + sumber server) dan Fase 4 menyiapkan permintaan ke vendor dengan bukti.

**Stack:** Kotlin/Gradle (Android app `loket` + `card-reader-vendor`), DECARD reader USB-A via `libdc_mobile_mate.so`, MySQL/PostgreSQL backend Laravel, ADB TCP `192.168.1.22:5555`.

---

## 💡 Konsep — Jawaban atas "apakah ada solusi yang benar-benar worth it"

**Ada, tapi BUKAN lewat jalur "cari kunci ke vendor".** Yang blocking adalah **jalur tulis**, bukan pengetahuan kunci. Bukti:

- `dc_write_hex` (jalur tulis yang dipakai semua probe sebelumnya) **gagal total** — di SEMUA blok, di 2 kartu berbeda, termasuk kartu venue `CB77F59F` yang **native-nya justru berhasil menulis** (top-up native `0x9000` 2x, persona write B06+B08 terbukti lewat diff 64 blok).
- ⇒ `FFFF` yang selalu muncul adalah **artefak jalur API DECARD**, bukan penolakan kartu.
- Jalur tulis yang **tidak pernah dicoba** dan tersedia di library: `BasicOper.dc_pro_commandhex(commandHex, timeout)` — raw APDU. Ada di `BasicOper.java:146`, dipakai driver vendor `dcard_d8_nDriver.java:214`, tapi **belum pernah dipakai untuk write di repo ini**.
- PC via pyscard juga gagal (`sw=6300` di 45+ blok) — tapi PC **tidak punya reader** (`READERS: []`, reader ada di tablet), jadi tes PC tidak pernah memakai jalur APK yang benar-benar berjalan di produksi.

**Hipotesis utama (Fase 1):** write `0xA2` via raw APDU **berhasil**, karena native `libmdd-lib.so` menulis dengan jalur APDU yang sama pada kartu venue. Bila benar ⇒ kartu stock bisa diprovisioning **dari tablet, tanpa vendor**.

**Status klaim (batas bukti):**
- **PROVEN:** write `dc_write_hex` gagal di semua blok pada 2 kartu; native write sukses pada kartu venue; `dc_pro_commandhex` ada di library dan belum pernah dipakai untuk write; master card `CB77F59F` baru pernah di-dump blok 4 saja (B05/B06 belum).
- **INFERRED:** `FFFF` adalah artefak API, bukan penolakan kartu — dib circumstantial dari write venue via native yang sukses.
- **UNCONFIRMED:** raw APDU write akan berhasil di kartu stock (hanya Phase 1 yang bisa jawab).

---

## 📌 AMENDMENT 1 — 15 Des 2026 (setelah Task 1.1, sebelum Gate 1 dieksekusi)

**Premis plan yang TERBUKTI KELIRU dan dikoreksi** — koreksi ini berdasarkan
pembacaan source, bukan asumsi:

| # | Premis lama di plan | Fakta dari source | Dampak |
|:--|:--|:--|:--|
| A1 | "native `libmdd-lib.so` menulis dengan jalur APDU yang **sama**" ⇒ raw APDU akan berhasil | `dcard_d8_nDriver.m1WriteBlock` (jalur tulis native) memanggil `BasicOper.dc_write_hex` — **API yang sama**, bukan raw APDU | Hipotesis utama Fase 1 harus diuji, **tidak boleh diasumsikan** |
| A2 | "`FFFF` adalah artefak API DECARD" | Script PC `d8_matrix_write.py` memakai APDU `FF D6 00 <blk> 10 <data>` dan menghasilkan SW **kartu asli** `6300` di semua blok ⇒ `6300` = kartu menolak; `FFFF` = error library (tanpa SW) | `FFFF` **tidak** bisa dipakai sebagai bukti penolakan kartu |
| A3 | "Jalur tulis yang **tidak pernah dicoba**: `dc_pro_commandhex`" | Driver vendor memakai `dc_procommandInt_hex` (bukan `dc_pro_commandhex`) di `clSendApdu`; source vendor PC memakai `send_apdu` (PCSC) | Probe harus menguji **4 jalur** (lihat Task 1.1) dan melaporkan SW masing-masing |
| A4 | "Trailer/sector-auth belum pernah diuji" | Benar — `matrix_out.txt` (PC) **tidak pernah** menguji blok trailer B03/B07/B11/B15 | Celah uji yang nyata; tetapi **tidak boleh** dilakukan sebelum write blok data menghasilkan SW eksplisit |
| A5 | "tulis trailer dengan `0xA2`" | Kontrak MIFARE: `0xA2` menulis blok **data**; **trailer** ditulis dengan `0xA2` pada blok trailer *hanya* bila Key A diizinkan (pabrik) | Trailer = W5/W6, **setelah** W1..W4 gagal, supaya kartu sacrificial tetap berguna |

**Tambahan baru di Fase 1 (hasil Task 1.1):**
- `MifareCrcA.kt` — CRC-A + pembentuk frame/PDU, **dengan 12 unit test** (RED
  terbukti: `Unresolved reference 'MifareCrcA'` ⇒ GREEN 12/12). Tanpa ini, CRC-A
  salah ⇒ kartu balas `6982` dan kita salah menyimpulkan "kartu menolak".
- `RawApduWriteProbeTest.kt` — 4 test penjaga nama kelas receiver.
  Bug nyata tertangkap: `ProbeReceiver` di dalam `companion object` ⇒ JVM
  memberi nama `...$Companion$ProbeReceiver`, sedangkan manifest memakai
  `...$ProbeReceiver` ⇒ `ClassNotFoundException` saat broadcast.
- Backup 64 blok on-device (file `files/backup/`) SEBELUM write apa pun.
- Guard UID di kode: hanya `CBD9049F` boleh di-write.

**Gate 1 tetap sama tujuannya** — menghasilkan SW eksplisit — tapibedanya
sekarang: **4 jalur tulis diuji, masing-masing dengan SW sendiri**, dan
`6982` (CRC salah) dipisahkan dari `6300` (kartu menolak) dan dari
tanpa-SW (`FFFF` = error library).

---

## 📌 AMENDMENT 2 — 15 Des 2026 (temuansilang-verifikasi dari laporan 7 Des & source)

**Temuan yang mengubah EKSPEKTASI Gate 1:**

| # | Temuan | Sumber | Dampak ke Gate 1 |
|:--|:--|:--|:--|
| B1 | **"ACCESS BITS DIBATALKAN"** — byte access `000070` ⇒ `C1C2C3=001` ⇒ write dengan **Key A diizinkan**; write tetap `FFFF` | `Laporan-Status-2026-12-07-Sesi-C-2H.md` §5.13.1 (bukti keras di kartu venue `CB77F59F`) | Hipotesis "write butuh Key B" **tidak berlaku** ⇒ Gate 1 harus menguji write dengan **Key A**, bukan menunggu Key B |
| B2 | Trailer stock `CBD9049F` (B03/B07/B11/B15) identik `00000000000070FF0800...`; blok B04 & B06 **kosong** (semua nol) | `vendor/mdd/dumps/newcard-CBD9049F-0943.txt` | Kartu stock benar-benar **virgin** — belum ada hierarki key venue |
| B3 | Decoder `MifareAccessBits` (offset access = trailer[4..6], Key B = trailer[12..15]) → untuk B07 semua blok `C1C2C3=000` ⇒ **write A\|B diizinkan** | `AccessBitsProbe.kt` (reimplementasi diverifikasi di Python) | Konfirmasi B1 — write **hanya** butuh auth yang benar, bukan izin khusus |
| B4 | Driver native `m1Auth` (L227-253): `keyType = b2==65 ? 0 : 4`, `sector = b>>2`, tolak kunci bukan 6 byte | `dcard_d8_nDriver.java` | Probe auth sudah benar: `keyIndexForSector(sector)` + `KEY_TYPE_A=0` |
| B5 | **Baca trailer via Key A me-mask byte kunci** (Key A byte 4-5, Key B byte 10-11 → `0x00`) | kontrak MIFARE Classic | ⛔ Menulis trailer dengan bacaan yang ter-mask **menghancurkan kunci sektor permanen**, dan backup 64 blok juga ter-mask ⇒ **tidak bisa dipulihkan** |

**Perubahan probe (Task 1.1, revisi 2):**
- ⛔ Write trailer (W5/W6) jadi **OPSIONAL**, default NONAKTIF, butuh intent extra
  `allowTrailerWrite=true`. Alasannya B5.
- Probe melaporkan **indikasi masking byte kunci trailer** (read-only) supaya
  kita tahu apakah bacaan trailer aman ditulis balik.
- Semua write blok **data** tetap byte-identik no-op.

**Implikasi untuk Fase 2/3 (revisi expectations):**
- Gate 1 `6300` **tidak** lagi berarti "access bits butuh Key B" — lebih mungkin
  berarti auth gagal / write path salah.
- Gate 1 `9000` di blok data ⇒ kartu stock **bisa** ditulis dengan Key A ⇒
  provisioning **tidak perlu** material master sama sekali.

---

## 🎯 Sebelum vs Sesudah

| Aspek | Sebelum ❌ | Sesudah ✅ |
|:--|:--|:--|
| Jalur tulis yang dicoba | Hanya `dc_write_hex` (gagal di semua blok, 2 kartu) | `dc_pro_commandhex` raw APDU — jalur yang sama dengan native yang terbukti sukses |
| Bukti penolakan kartu | Tidak ada — `FFFF` ambigu | Ada: SW APDU eksplisit (`9000` / `6300` / `6982`) |
| Kunci working key kartu stock | Belum ada (`WORK.KEY` = placeholder, `wk_workkey.txt` = placeholder) | Tergantung Phase 1: kalau write berhasil ⇒ kunci venue bisa dipasang sendiri; kalau tidak ⇒ material master dari kartu master/server |
| Blokir stock | "Tidak bisa dari app" (kesimpulan 10 Des, berdasarkan jalur yang salah) | Ter definitif: **write berhasil atau tidak**, dengan SW eksplisit |
| Batch stock | Tidak ada jalur | Jalur Native `SetPerso` (sudah terbukti di venue) + persona block write |
| Risiko | — | Semua write di kartu **sacrificial** `CBD9049F`; `54082C39` & `CB77F59F` tidak boleh disentuh |

---

## 🗃️ Database

**Tidak ada migrasi database di Phase 1–3.**

Reason: Fase 1–3 adalah operasi bytes pada kartu fisik + probe Kotlin. `cards` table sudah punya kolom `card_uid`, `card_type`, `card_expirity`, `balance_cached`, `status` — semua terisi oleh `CardRegistrationService` yang sudah bekerja (terbukti: `cards.id=12`).

Fase 4 (fix kode) **tidak** menambah kolom. `card_origin` (metadata asal kartu) **ditunda** — bukan blokir.

---

## 🖥️ Tampilan

Tidak ada perubahan UI pada plan ini. Alur produksi KASIR **tidak berubah**:

```
┌─ LOKET ───────────────────────────────────────┐
│ KASIR · Kunci perangkat: OK · Reader: siap     │
│ Kartu  [54082C39]                             │
│ Saldo: Rp100.000                              │
│ Top Up / Potong / Refund · Rp50.000 ...        │
└───────────────────────────────────────────────┘
```

Yang berubah hanya **kartu mana yang bisa dipakai**: setelah Phase 1–3 sukses, kartu stock yang sudah diprovisioning masuk ke alur KASIR yang **sama persis** — tidak ada mode operator, tidak ada pilihan tipe kartu.

---

## 📂 File yang Kena

| # | File | Perubahan |
|:-:|:-----|:----------|
| 1 | `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/RawApduWriteProbe.kt` | **Create** — probe raw APDU write (Fase 1) |
| 2 | `device-apps/loket/src/main/AndroidManifest.xml` | **Modify** — daftarkan receiver `RAW_APDU_WRITE_PROBE` |
| 3 | `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/RawApduWriteProbe.kt` | **Modify** — Fase 2: mode pasang working key (bila Phase 1 positif) |
| 4 | `device-apps/tools/run_raw_apdu_probe.sh` | **Create** — runner ADU + rangkum hasil log |
| 5 | `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/MasterCardDumpProbe.kt` | **Create** — dump read-only kartu master B04/B05/B06 (Fase 3) |
| 6 | `device-apps/tools/run_master_dump_probe.sh` | **Create** — runner dump master |
| 7 | `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/VenuePayloadProvider.kt` | **Modify** — RC-01: forged tidak lagi diprioritaskan di jalur produksi |
| 8 | `device-apps/loket/src/main/java/id/mdd/ticketing/loket/domain/LoketCardCoordinator.kt` | **Modify** — RC-05 + RC-10: UID terikat, read gagal ≠ saldo 0 |
| 9 | `backend/app/Http/Controllers/Api/Prepaid/PrepaidController.php` | **Modify** — RC-12: `cardValidation` tenant-scoped |
| 10 | `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/NativeCardActivator.kt` | **Modify** — RC-04: expiry persona dicek, status `RE-PERSONA REQUIRED` |
| 11 | `device-apps/shared/src/main/java/id/mdd/ticketing/shared/card/CardProvisioningDetector.kt` | **Modify** — RC-04: deteksi persona kedaluwarsa |
| 12 | `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/MddNativeEngine.kt` | **Modify** — RC-06 + RC-07: `lastUid` di-clear, read pendek jadi exception |
| 13 | `docs/superpowers/plans/2026-12-15-buka-blokir-provisioning-kartu-stock.md` | **Modify** — status tiap task di-update saat eksekusi |
| 14 | `/mnt/d/Obsidian-Hermes/Projects/Ticketing Wahana/Laporan-Status-2026-12-15-Sesi-M.md` | **Create** — laporan hasil akhir Fase 1–4 |
| 15 | `/mnt/d/Obsidian-Hermes/Projects/Ticketing Wahana/Index.md` | **Modify** — entri Sesi M |

**Tidak boleh disentuh:** `device-apps/gate/**` (GATE deduct), `device-apps/shared/.../GateCardCoordinator.kt`, `54082C39`, `CB77F59F`.

---

## 📋 Urutan Eksekusi

### Fase 0 — Persiapan (30 menit, tanpa kartu di reader)

> Prasyarat: Micro-USB **dicabut** dari tablet (USB-A host reader tidak enumerate selama Micro-USB tersambung — terbukti `ls /sys/bus/usb/devices` = 0 device, `sys.usb.config = mtp,adb`).

**Task 0.1 — Pastikan ADB TCP hidup**
```bash
ADB="/mnt/c/bstools/platform-tools/adb.exe"
timeout 60 $ADB connect 192.168.1.22:5555
timeout 30 $ADB devices -l
```
Expected: `192.168.1.22:5555 device`. Bila `unauthorized` ⇒ jalankan `bash device-apps/tools/reconnect-adb-tcp.sh` (pola 2× `tcpip 5555` + `connect`, sudah terbukti berhasil 15 Des).

**Task 0.2 — Pastikan reader USB-A enumerate**
```bash
timeout 30 $ADB -s 192.168.1.22:5555 shell "ls /sys/bus/usb/devices/ | wc -l"
```
Expected: `>= 1` (bukan `0`). Bila `0` ⇒ Micro-USB masih colok → cabut, tunggu 10 detik, ulangi.

**Task 0.3 — Verifikasi backend hidup**
```bash
timeout 15 curl -s -o /dev/null -w "%{http_code}\n" http://192.168.1.24:8137/api/v1/card-validation
```
Expected: `405` (route POST-only ⇒ 405 = server hidup). `000` ⇒ backend mati → start dulu.

**Task 0.4 — Baseline kartu stock (read-only)**
```bash
cd /home/hype_amd/workspace/ticketing-wahana
python3 device-apps/tools/capture_card_dump.py 2>&1 | tail -20
```
Expected: dump 64 blok kartu di reader. Simpan sebagai `vendor/mdd/dumps/pre-phase1-<UID>.txt`.
**Verifikasi:** file ada, 64 baris blok, bandingkan dengan `vendor/mdd/dumps/newcard-CBD9049F-0943.txt` (baseline known-good).

**Gate 0 — lulus ⇒ lanjut Fase 1. Tidak lulus ⇒ STOP, laporkan.**
Kartu stock yang dipakai = **`CBD9049F` (sacrificial)**. `54082C39` dan `CB77F59F` **tidak boleh** masuk reader selama Fase 1–3.

---

### Fase 1 — Raw APDU write (PENTING — 90 menit, menentukan)

> **Hanya Fase 1 ini yang menjalankan write.** Semua write di kartu `CBD9049F` yang sudah di-backup.

**Task 1.1 — Tulis probe raw APDU (failing test dulu)**

Buat `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/RawApduWriteProbe.kt`:

```kotlin
package id.mdd.ticketing.cardreadervendor

import android.content.Context
import android.util.Log
import com.decard.NDKMethod.BasicOper

/**
 * ⭐⭐⭐ PROBE RAW APDU WRITE (15 Des 2026)
 *
 * TUJUAN
 * ------
 * Membuktikan atau menyingkarkan hipotesis: write MIFARE lewat `dc_write_hex`
 * gagal karena ARTEFAK JALUR API DECARD, bukan karena kartu menolak.
 *
 * BUKTI YANG MENDAKANI HIPOTESIS INI (lihat Laporan Sesi C Tahap 8, 9-10 Des):
 * - `dc_write_hex` gagal (FFFF) di SEMUA blok, di 2 kartu berbeda.
 * - Termasuk kartu venue `CB77F59F` yang NATIVE-nya berhasil menulis
 *   (top-up native 0x9000, persona write B06+B08 terbukti via diff 64 blok).
 * - `BasicOper.dc_pro_commandhex` (raw APDU) ADA di library dan dipakai
 *   driver vendor `dcard_d8_nDriver.java:214`, tapi belum pernah dipakai
 *   untuk write di repo ini.
 *
 * JALUR: MIFARE CLASSIC 1K — write data block = APDU 0xA2 (MIFARE WRITE)
 *   0xA2 <block> <16 byte data> <CRC-A 2 byte>
 * Trailer write (blok 3/7/11/...) juga 0xA2 dengan block trailer.
 *
 * ⚠️ Semua write WAJIB no-op byte-identik (baca dulu, tulis balik sama persis)
 *    kecuali Task 1.4. Kartu sacrificial: CBD9049F.
 */
class RawApduWriteProbe {

    private fun log(m: String) = Log.i(TAG, m)

    fun run(context: Context) {
        try {
            runInner(context)
        } catch (t: Throwable) {
            Log.e(TAG, "probe: CRASH ${t.javaClass.simpleName}: ${t.message}")
            log("probe: selesai")
        }
    }

    private fun runInner(context: Context) {
        // 1. Buka reader
        if (!BasicOper.loadLibrary()) {
            log("probe: loadLibrary gagal"); log("probe: selesai"); return
        }
        BasicOper.dc_setLanguageEnv(1)
        val open = BasicOper.dc_open("AUSB", context, "", 0)
        log("probe: dc_open=$open")
        if (open <= 0) { log("probe: selesai"); return }

        try {
            // 2. UID kartu
            val uid = readUid()
            log("probe: uid=$uid")

            // 3. Backup: baca blok 4,5,6,7 (sektor 1) + blok 3 (sektor 0 trailer)
            val backup = mutableMapOf<Int, String>()
            for (b in listOf(3, 4, 5, 6, 7)) {
                val raw = BasicOper.dc_read_hex(b)
                if (raw.startsWith("0000")) {
                    backup[b] = raw.substring(4)
                    log("probe: backup blok $b OK")
                } else {
                    log("probe: backup blok $b GAGAL -> $raw")
                }
            }

            // 4. Auth Key A factory (FF x 6) sektor 1
            BasicOper.dc_load_key_hex(KEY_TYPE_A, 1, "FFFFFFFFFFFF")
            val auth = BasicOper.dc_authentication(KEY_TYPE_A, 1)
            log("probe: auth Key A FFx6 sektor 1 -> $auth")

            // 5. UJI 1: raw APDU write NO-OP ke blok data 4 (byte-identik)
            val b4 = backup[4]
            if (b4 != null) {
                val sw = rawWrite(4, b4)
                log("probe: RAW WRITE blok 4 (no-op) -> SW=$sw")
            } else {
                log("probe: RAW WRITE blok 4 dilewati (backup tidak ada)")
            }

            // 6. UJI 2: raw APDU write NO-OP ke trailer blok 7 (byte-identik)
            val b7 = backup[7]
            if (b7 != null) {
                val sw = rawWrite(7, b7)
                log("probe: RAW WRITE trailer blok 7 (no-op) -> SW=$sw")
            } else {
                log("probe: RAW WRITE trailer blok 7 dilewati (backup tidak ada)")
            }

            // 7. READ-BACK: pastikan kartu tidak berubah
            for (b in listOf(3, 4, 5, 6, 7)) {
                val now = BasicOper.dc_read_hex(b)
                val nowData = if (now.startsWith("0000")) now.substring(4) else "ERR:$now"
                val before = backup[b]
                val verdict = if (before == null) "TIDAK-TAHU"
                    else if (before == nowData) "IDENTIK" else "BEDA"
                log("probe: read-back blok $b = $verdict")
            }
        } finally {
            BasicOper.dc_exit()
        }
        log("probe: selesai")
    }

    /** MIFARE WRITE raw: 0xA2 <block> <16 byte> <CRC-A> */
    private fun rawWrite(block: Int, dataHex: String): String {
        val apdu = "A2" + "%02X".format(block) + dataHex
        val crc = crcA(hexToBytes(dataHex))
        val full = apdu + "%04X".format(crc and 0xFFFF)
        val res = BasicOper.dc_pro_commandhex(full, 3000)
        // Format balasan DECARD: "0000" + payload, atau kode error
        return if (res.length >= 4) res.substring(0, 4) else res
    }

    /** CRC-A MIFARE (poly 0x1021, init 0x6363, tanpa refleksi). */
    private fun crcA(data: ByteArray): Int {
        var crc = 0x6363
        for (b in data) {
            crc = crc xor (b.toInt() shl 8)
            repeat(8) {
                crc = if (crc and 0x8000 != 0) (crc shl 1) xor 0x1021 else (crc shl 1)
                crc = crc and 0xFFFF
            }
        }
        return crc
    }

    private fun readUid(): String {
        val sel = BasicOper.dc_pro_commandhex("FFCA000000", 3000)
        return if (sel.length > 4) sel.substring(4) else sel
    }

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.filter { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' }
        return ByteArray(clean.length / 2) { i ->
            clean.substring(i * 2, i * 2 + 2).toInt(16).toByte()
        }
    }

    companion object {
        private const val TAG = "RawApduWrite"
        private const val KEY_TYPE_A = 0
        private const val KEY_TYPE_B = 4
    }
}
```

> **Catatan CRC-A:** `crcA` di atas adalah CRC-16/CCITT MIFARE (init `0x6363`, poly `0x1021`, MSB-first). **Verifikasi dulu** dengan test vector: `crcA("00"*16)` harus menghasilkan `0x0000` untuk data 16 byte nol? — Benar, CRC-A 16 byte nol = `0x0000`. Kalau tidak cocok, gunakan `crcA` yang sudah ada di repo (cari di `BasicOper.java`/driver vendor) sebelum lanjut. **Jangan menebak** — kalau CRC-A salah, write akan ditolak `6982` dan kita salah menyimpulkan.

**Task 1.2 — Daftarkan receiver di manifest**

Di `device-apps/loket/src/main/AndroidManifest.xml`, tambahkan receiver baru dengan action `id.mdd.ticketing.cardreadervendor.RAW_APDU_WRITE_PROBE` — **salin persis pola receiver probe lain** yang sudah ada (lihat `STOCK_PROVISION_PROBE`).

**Task 1.3 — Build + install**
```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
export JAVA_HOME=/home/hype_amd/jdk17
export PATH=/home/hype_amd/gradle-8.13/bin:$PATH
gradle :loket:assembleDebug --console=plain
```
Expected: `BUILD SUCCESSFUL`.
```bash
adb -s 192.168.1.22:5555 install -r app/build/outputs/apk/debug/loket-debug.apk
```
Expected: `Success`.

**Task 1.4 — Jalankan probe (dengan kartu stock `CBD9049F` di reader)**

Buat `device-apps/tools/run_raw_apdu_probe.sh` (salin pola `run_stock_key_probe.sh`):
```bash
#!/usr/bin/env bash
set -uo pipefail
ADB="/mnt/c/bstools/platform-tools/adb.exe -s 192.168.1.22:5555"
ACTION="id.mdd.ticketing.cardreadervendor.RAW_APDU_WRITE_PROBE"
PKG="id.mdd.ticketing.loket.debug"
$ADB logcat -c
$ADB shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1
sleep 2
$ADB shell am broadcast --include-stopped-packages -a $ACTION
for i in $(seq 1 20); do
  sleep 10
  if $ADB logcat -d -s RawApduWrite | grep -q "probe: selesai"; then break; fi
done
$ADB logcat -d -s RawApduWrite | grep "probe:"
```

Jalankan, lalu **BACA HASILNYA**.

**Gate 1 — KEPUTUSAN (peta konsekuensi sudah ada di plan, tidak perlu re-plan):**

| Hasil raw write blok 4 (data) | Arti | TINDAKAN LANJUT |
|:--|:--|:--|
| **`9000`** | Jalur raw APDU BEKERJA | → **Fase 2A** (pasang working key di kartu stock) |
| **`9000` di blok 4 tapi `6300` di trailer** | Data block bisa ditulis, trailer tidak | → **Fase 2B** (pasang working key langsung ke blok 4, tanpa sentuh trailer) |
| **`6300`** | Kartu menolak dengan key ini | → **Fase 3** (material master: kartu master + server) |
| **`6982`** / error lain | CRC-A salah atau APDU salah | → **Perbaiki CRC-A** (cari implementasi vendor), ulangi Task 1.4. **Jangan** menyimpulkan kartu menolak |
| **Tidak ada log sama sekali** | Probe tidak jalan / crash | Ambil stack trace penuh (`logcat -d` lalu grep RawApduWrite), perbaiki, ulangi |

> **Semua cabang di atas punya tindakan lanjutan di dalam plan ini.** Tidak ada cabang yang mengharuskan re-plan.

**Task 1.5 — Bukti read-back wajib**
Setiap write harus diikuti read-back. Kriteria selesai:
- `read-back blok 4 = IDENTIK` (write no-op tidak mengubah kartu), **atau**
- `read-back blok 4 = BEDA` **hanya** bila `SW=9000` (artinya write berhasil dan mengubah isi ⇒ ada bug di read-back, investigasi).

**Task 1.6 — Commit**
```bash
cd /home/hype_amd/workspace/ticketing-wahana
git add device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/RawApduWriteProbe.kt \
        device-apps/loket/src/main/AndroidManifest.xml device-apps/tools/run_raw_apdu_probe.sh
git commit -m "feat(probe): raw APDU write (0xA2) untuk uji tulis kartu stock via jalur yang dipakai native"
```

---

### Fase 2 — Provisioning (90 menit, HANYA kalau Gate 1 = 9000)

> **Prasyarat:** Gate 1 `9000` di blok 4 atau trailer.

**Task 2.1 — Tentukan isi yang akan ditulis**

Dua sub-kasus:

| Sub-kasus | Yang ditulis | Kunci |
|:--|:--|:--|
| **2A** (trailer `9000`) | Trailer sektor 1: Key A baru + Key B baru + access bits, lalu blok 4 = working key venue | Auth dengan Key A lama (`FF`x6), lalu auth dengan kunci baru |
| **2B** (hanya blok 4 `9000`) | Blok 4 = working key venue (16 byte turunan venue) | Auth Key A `FF`x6 |

**Sumber working key venue:** `files/venue.triple` di tablet (bytes `MDD_WK`). **Jangan pernah print nilainya** — cukup sidik jari SHA-256 6 byte hex.

**Task 2.2 — Backup byte WAJIB sebelum write**
```bash
python3 device-apps/tools/capture_card_dump.py 2>&1 | tail -20
```
Simpan `vendor/mdd/dumps/pre-provision-<UID>.txt`. **Verifikasi file 64 blok ada dan tidak kosong.** Tanpa ini, Task 2.3 tidak boleh jalan.

**Task 2.3 — Tulis working key**
Tambahkan mode `provision` pada `RawApduWriteProbe.kt`:
- baca working key venue dari `files/venue.triple`
- auth Key A `FF`x6
- tulis blok 4 (dan trailer bila sub-kasus 2A) via raw APDU
- **read-back** dan bandingkan dengan working key venue (bandingkan sidik jari, jangan print nilai)

**Task 2.4 — Verifikasi**
```bash
adb -s 192.168.1.22:5555 shell am broadcast --include-stopped-packages -a id.mdd.ticketing.cardreadervendor.VENDOR_SESSION_PROBE
adb -s 192.168.1.22:5555 logcat -d -s VendorSession | grep -i "activate\|validate\|fp"
```
Expected: `mddTicketingActivate -> true err=0x9000` **dan** fingerprint working key kartu = fingerprint venue (`7FD365`).

> **Positive control (wajib):** `54082C39` punya fingerprint `7FD365` (venue, top-up sukses) dan `CBD9049F` punya `374708` (stock). Aturan "stock = fingerprint bukan venue" **tidak** bisa membedakan kalau hanya satu contoh — dua contoh ini adalah kontrol positif & negatif dari populasi yang sama. Kalau setelah provisioning `CBD9049F` masih `374708`, provisioning **gagal** — jangan lanjut.

**Task 2.5 — Persona + registrasi + top-up E2E**
1. `POST_PERSONO_PROBE` (sudah terbukti di venue) → persona tertulis.
2. Diff 64 blok sebelum/sesudah persona (`capture_card_dump.py` 2× + banding) — harus hanya B06/B08 berubah.
3. Registrasi via UI LOKET → `cards` row baru.
4. Inquiry → top-up → konfirmasi **saldo fisik == saldo server**.

**Task 2.6 — Commit + laporan**

---

### Fase 3 — Material master (120 menit, kalau Gate 1 = 6300)

> **Prasyarat:** Gate 1 `6300` (kartu menolak dengan key yang ada). Ini cabang "butuh kunci asli".

**Task 3.1 — Dump read-only kartu master `CB77F59F`**

Buat `MasterCardDumpProbe.kt` (read-only): auth Key A `FF`x6 per sektor, baca blok 4/5/6 + trailer, **tidak ada write sama sekali**.
```bash
adb -s 192.168.1.22:5555 shell am broadcast --include-stopped-packages -a id.mdd.ticketing.cardreadervendor.MASTER_CARD_DUMP
```
Expected: blok 5 & 6 terbaca (selama ini **hanya blok 4** yang pernah di-dump).
**PROVEN gap:** `vendor/mdd/sesi-I-artifacts/master_card_key.bin` = 16 byte dan nilainya placeholder.

**Task 3.2 — Bandingkan dengan venue triple (tanpa print nilai)**
Bandingkan sidik jari SHA-256 blok 4/5/6 kartu master vs `MDD_MK`/`MDD_MC`/`MDD_WK` dari `venue.triple`. Kalau blok 5/6 kartu master = turunan dari MK/MC ⇒ **material master ditemukan** ⇒ lanjut Task 3.3. Kalau berbeda ⇒ material master tidak ada di kartu master.

**Task 3.3 — Turunkan Key B dari material master (bila Task 3.2 positif)**
Gunakan `VendorKeyDerivation.deriveSectorKey(mk, mc, wk, uid, sector)` — sudah ada di repo (`VendorKeyDerivation.kt:87`) dan sudah diverifikasi PASS terhadap implementasi Python vendor.
Auth Key B turunan tersebut di kartu stock. Kalau LOLOS ⇒ tulis working key (Fase 2B) ⇒ provisioning **terbuka**.

**Task 3.4 — Kalau Task 3.2 negatif: kumpulkan bukti untuk vendor**
Buat paket bukti: sidik jari (bukan nilai) dari semua material yang ada + hasil semua tes + SW eksplisit dari Gate 1. Ini yang Aji bawa ke klien/vendor — **lebih mudah** daripada minta "kunci untuk sistem yang tidak kami pahami".

---

### Fase 4 — Fix kode dari audit (120 menit, repo-only, TIDAK menyentuh kartu)

> **Prasyarat:** Fase 1–3 selesai (atau diputuskan bahwa pengerjaan dilanjutkan ke vendor). Fase ini **independen** dari kartu — bisa dikerjakan paralel, tapi **tidak boleh mulai sebelum Gate 1 jelas**, supaya tidak mencampur hasil.

Setiap fix: **test gagal dulu → implementasi → test lulus → commit.**

**Task 4.1 — RC-01: forged payload tidak diprioritaskan**
`VenuePayloadProvider.kt:140` — `forgedFile(filesDir)?.let { return it }` prioritizing forged.
- Test: file forged dengan isi berbeda harus **tidak** dipakai di jalur produksi.
- Fix: prioritise `vendor_dr.hex` asli; forged hanya lewat flag eksplisit (probe).
- **PROVEN sekarang:** sha256 `vendor_dr.hex` == `vendor_dr_forged.hex` (`8aa06d26…7782`) ⇒ saat ini tidak merusak, tapi rapuh.

**Task 4.2 — RC-05 + RC-10: UID terikat & read gagal ≠ saldo 0**
`LoketCardCoordinator.kt:210` — `.getOrElse { 0 }` menjadikan saldo 0 saat read gagal, lalu registrasi tetap jalan.
- Test: read gagal ⇒ registrasi **dibatalkan** (fail-closed), bukan lanjut dengan saldo 0.
- Test: UID yang dideteksi ≠ UID yang diaktivasi ⇒ batal.

**Task 4.3 — RC-12: `cardValidation` tenant-scoped**
`PrepaidController.php:117` — query `Card` tanpa filter `merchant_id`.
- Test: kartu tenant lain tidak terlihat dari endpoint tenant ini.

**Task 4.4 — RC-04: expiry persona → `RE-PERSONA REQUIRED`**
`NativeCardActivator.kt` — klasifikasi hanya dari value block (balance/ATC/MAC), tidak baca expiry persona.
- Test: persona expired ⇒ status `RE-PERSONA_REQUIRED`, bukan `ACTIVE`.

**Task 4.5 — RC-06 + RC-07: `lastUid` di-clear, read pendek jadi exception**
`MddNativeEngine.kt:1116` (`isCardPresent()` = `lastUid != null`, tidak pernah di-clear) dan `:1035` (`return ByteArray(16)` saat read pendek ⇒ error tersamar jadi "kartu valid").
- Test: kartu dicabut ⇒ `isCardPresent()` false.
- Test: read pendek ⇒ exception, bukan 16 byte nol.

**Task 4.6 — Full test suite + commit**
```bash
cd /home/hype_amd/workspace/ticketing-wahana/device-apps
export JAVA_HOME=/home/hype_amd/jdk17
export PATH=/home/hype_amd/gradle-8.13/bin:$PATH
gradle :shared:test :loket:test :card-reader-vendor:test --console=plain
```
Expected: 0 failure/error/skipped. Baseline saat ini: shared 178, loket 57, vendor 116 = **351 hijau** (commit `91c2bf1`).

---

## 🛡️ Aturan Pelaksanaan (berlaku di semua fase)

1. **Kartu sacrificial:** hanya `CBD9049F` (dan `AB02DF9E` bila perlu) boleh di-write. `54082C39` (target aktif) dan `CB77F59F` (master) **read-only**.
2. **Backup byte wajib sebelum write** + **diff 64 blok sesudah write**.
3. **Power-cycle** (cabut-pasang kartu) tiap ronde auth gagal — counter auth MIFARE mengunci setelah 3× gagal.
4. **Tidak ada nilai rahasia di output/log/git.** Hanya sidik jari SHA-256 6 byte hex, status, dan lokasi file. Semua `[REDACTED]`.
5. **Parameterized query** di backend; tidak ada SQL concatenation.
6. **WIB end-to-end.**
7. **Tidak ada write ke DB produksi tanpa backup** (`device-apps/tools/backup_db.sh`).
8. **Tidak ada refactor di luar daftar file Phase 4.**
9. **`vendor/` tetap gitignored** (sudah ada di `.gitignore:1` — diverifikasi).
10. **Setiap task di plan ini di-update statusnya** (`[ ]` → `[x]`) saat selesai, lalu di-commit.

---

## ✅ Definition of Done

| Fase | Selesai bila | Bukti |
|:--|:--|:--|
| **0** | ADB TCP hidup, reader enumerate, backend hidup, baseline 64 blok tersimpan | Output 3 perintah di atas |
| **1** | SW raw APDU write **eksplisit** terPeroleh (`9000`/`6300`/`6982`), read-back konsisten | Log `RawApduWrite` + dump 64 blok |
| **2** | Fingerprint `CBD9049F` = `7FD365`, persona tertulis, diff 64 blok hanya B06/B08, registrasi + top-up sukses, **saldo fisik == server** | Dump 2× + query DB + log native |
| **3** | Material master ditemukan **atau** paket bukti vendor selesai | Byte B05/B06 master + sidik jari, atau dokumen bukti |
| **4** | 5 fix kode + test, suite 351+ hijau, commit bersih | Output `gradle test` + `git log` |
| **Semua** | Laporan Sesi M di Obsidian + `Index.md` ter-update; `vendor/` ignored; tidak ada secret di git | `git status` bersih, `git check-ignore vendor/` |

**Repo-provable vs field work:**

| Jenis | Item |
|:--|:--|
| **Repo-provable** (test otomatis) | Fase 4 seluruhnya; build APK Fase 1; fingerprint comparison |
| **Field work** (perangkat nyata) | Fase 0–3 — butuh kartu di reader USB-A dan Micro-USB dicabut |

---

## 📌 Catatan Koreksi (agar plan tidak menyesatkan pembaca berikutnya)

Tiga kesimpulan lama **tidak lagi berlaku** dan plan ini dibangun di atas koreksinya:

1. **"Write kartu stock tidak bisa dari app" (10 Des)** —-dihasilkan dari `dc_write_hex` yang **gagal juga di kartu venue yang native-nya berhasil tulis**. Jalur tulis yang dipakai native (`raw APDU`) **belum pernah diuji**. ⇒ Gate 1 mengujinya.
2. **"crypto-service memegang master key"** — **SALAH**. `crypto-service` memegang triple **venue** (sama dengan `venue.triple`), bukan material master. Menghidupkan service itu **tidak** membuka blokir stock. Plan ini **tidak** overclock ke sana.
3. **"Key B FF×6 / turunan venue gagal ⇒ master material tidak ada"** — belum pernah diuji dengan **power-cycle fair per kandidat** di jalur yang benar (`StockKeyProbe` v2 tidak menghasilkan log final). Plan ini tidak mengulang sweep lama; ia menguji **jalur tulis**, bukan menebak kunci.

---

## 📎 Referensi

- Plan sebelumnya: `docs/superpowers/plans/2026-12-15-alur-kartu-stock-dan-venue-terpadu.md` (2 mode STOK/KASIR — tidak diubah plan ini)
- Laporan Sesi L: `docs/superpowers/plans/2026-12-15-laporan-sementara-sesi-L.md`
- Audit: `/mnt/d/Nugraha Group/Project Ticketing/Full Audit TKL.txt` (RC-01..RC-12)
- Bukti write gagal: `/mnt/d/Obsidian-Hermes/Projects/Ticketing Wahana/Laporan-Status-2026-12-09-Sesi-C-Tahap-8-Topup-Native-Produksi.md:1291-1304`
- Bukti matrix PC: `vendor/mdd/sesi-I-artifacts/matrix_out.txt`
- Derivasi kunci: `device-apps/card-reader-vendor/src/main/java/id/mdd/ticketing/cardreadervendor/VendorKeyDerivation.kt`
- Raw APDU API: `device-apps/card-reader-vendor/src/main/java/com/decard/NDKMethod/BasicOper.java:146`
