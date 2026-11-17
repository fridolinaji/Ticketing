# Kontrak Key Ceremony & Debug Certificate

> Sumber: disassembly `libnative-lib.so` (APK loket `com.mdd.dolan_tablet`) +
> implementasi server `backend/app/Services/Gate/DebugCertificate.php`.
> Status: **terverifikasi dari binary + E2E test** (bukan dokumentasi vendor).

---

## 1. Rantai dependency native (terverifikasi dari disassembly)

| Simbol native | Alamat | Peran |
|:--|--:|:--|
| `nativeLib_setRandom` | `0x3dccc` | **Menyimpan 24 byte seed APA ADANYA** ke global buffer + set flag `randomHasSet = 1`. **Tidak ada PRNG sama sekali.** |
| `nativeLib_getStoredRandom` | `0x3dd08` | Mengembalikan 24 byte seed tersimpan. |
| `nativeLib_isRandomHasSet` | `0x3dd18` | Membaca flag `randomHasSet`. |
| `nativeLib_getKeyJNI` | `0x3d8bc` | **Mengembalikan 24 byte dari global `setRandom`** ⇒ inilah **KUNCI 3DES**. |
| `nativeLib_getDataJNI` | `0x3d90c` | Mengembalikan isi **global string** ⇒ inilah **plaintext** yang dienkripsi. |
| `nativeLib_setDebugResponsJNI` | `0x3dd34` | Memecah debug response jadi **chunk 10 karakter** (`str_split(fp, 10)`); memakai `time(NULL)`. |
| `getKeyActivation` | `0x39ac4` | Flag/key aktivasi reader. |
| `keyActivation` | — | State aktivasi key. |
| `geterateRandom` | `0x3886c` | PRNG (dipakai jalur lain, **bukan** untuk `setRandom`). |

### Bukti `setRandom`

```asm
3dd10  strb  #0, [r1, #24]      ; terminator
3dd14  vld1.8 {d16-d17}, [r0]!  ; 16 byte pertama
3dd18  vld1.8 {d18},     [r0]   ; 8 byte berikutnya  -> 24 byte
3dd1c  vst1.64 {d16-d17}, [r1]! ; simpan apa adanya
3dd20  str  #1, [r2]            ; randomHasSet = 1
```

### Bukti `getKeyJNI`

```asm
3d8bc  NewByteArray(24)          ; 24 byte = panjang kunci 3DES
3d8c8  vld1.8 {d16-d17}, [r0]!   ; baca 16 byte dari global
3d8cc  vldr  d18, [r0]           ; baca 8 byte lagi
```

---

## 2. Konsekuensi: "random" = KUNCI

`setRandom("0123456789AB0123456789AB")` = **24 byte** = persis panjang kunci DESede.
⇒ Pada APK existing, kunci 3DES device = "random" yang disimpan.

⭐⭐ **Temuan penting (Sesi 56):** kunci card engine yang tersimpan di server
**TIDAK SAMA** dengan konstanta hardcoded APK ⇒ konstanta itu adalah
**factory/handshake key**, sedangkan kunci server adalah **runtime key**.
⇒ Protokol yang benar:

```
1. Device & server punya SHARED KEY (24 byte, per-device)
2. Server: 3DES-CBC(sharedKey, IV, runtimeKey || data)  -> debug_response
3. Device: 3DES-CBC(sharedKey, IV, ...) -> dapat RUNTIME KEY
4. Device: setRandom(runtimeKey) -> runtimeKey = kunci enkripsi KARTU
```

---

## 3. Shared key PER-DEVICE (bukan factory key global)

| Aspek | Keputusan | Alasan |
|:--|:--|:--|
| Jumlah key | **1 per device**, 24 byte | Factory key global ada di dalam APK ⇒ bisa diekstrak siapa saja |
| Distribusi | Dipasang saat provisioning (bukan hardcoded di APK) | APK kita tidak boleh meniru kelemahan APK existing |
| Transport | **TIDAK PERNAH** travels di network | Hanya device & server yang tahu |
| Penyimpanan di server | `device_credentials.device_key_ciphertext` = 3DES(masterKey, iv, deviceKey) | Tidak plaintext di DB |
| Penyimpanan di device |/appsettings terenkripsi / storage internal | — |
| Revocation | Bisa dicabut per device | — |
| Rotasi | ⬜ belum dirancang | TODO produksi |

⭐ Shared key **tidak pernah** dikirim dalam respons mana pun.

---

## 4. IV DETERMINISTIK (WAJIB)

Versi awal `DebugCertificate` memakai IV acak (`random_bytes(8)`).
Device hanya menerima `debug_response` (ciphertext) ⇒ **tanpa IV, dekripsi
mustahil** (IV = 64 bit, tidak ada kandidat yang bisa dicoba).

Karena server & device memakai shared key yang **sama**, IV diturunkan dari kunci:

```
IV = SHA-256( sharedKey || "ticketing-debug-iv-v1" )[0..8]
```

| Sisi | Implementasi |
|:--|:--|
| Server | `DebugCertificate::deriveIv()` — `backend/app/Services/Gate/DebugCertificate.php` |
| Device | `KeyCeremonyClient.deriveIv()` — `device-apps/shared/.../gate/KeyCeremonyClient.kt` |

⭐ **Karena IV bisa diturunkan sendiri, `debug_iv` TIDAK perlu dikirim** ⇒
**kontrak wire tetap PERSIS 5 field** seperti device existing. (Dulu sempat
dirancang menambah `debug_iv`, lalu dibuang karena tidak perlu.)

### Golden vector (lintas bahasa)

| Item | Nilai |
|:--|:--|
| shared key (ASCII) | `0123456789AB0123456789AB` |
| shared key (hex) | `303132333435363738394142303132333435363738394142` |
| **IV** | `6EF4066A994A686D` |
| plaintext | `0123456789ABCDEF01234567` (24 byte) |
| **ciphertext** | `74AA5001C5697285CEBD6DDBF8D3B4B8A522E216010ED348` |

Diuji identik di PHP (`DebugCertificateTest`) dan Kotlin (`KeyCeremonyClientTest`).

---

## 5. Format wire key ceremony

`POST /dolan/v1/key-ceremony`

**Request** (snake_case, kontrak existing):

```json
{ "debug_token": "...", "sn": "...", "enable_mdd_card": 1 }
```

**Response** — envelope `DolanResponse`, `data` **tepat 5 field**:

```json
{
  "data": {
    "created_at": "2026-11-17 10:00:00",
    "expired_at": "2026-11-18 10:00:00",
    "imei": "...",
    "state": "SUCCESS",
    "debug_response": "<hex ciphertext>"
  },
  "response": { "code": 200, "message": "OK" }
}
```

⭐ Nama field **snake_case dan konsisten** dengan endpoint lain (tiket,
prepaid). Bentuk ini dikunci test `GateApiTest` + `KeyCeremonyE2ETest`.

---

## 6. Status verifikasi

| Bukti | Hasil |
|:--|:--|
| `DebugCertificateTest` (PHP) | 6 lulus — IV deterministik + golden vector |
| `DeviceKeyServiceTest` (PHP) | 7 lulus (10 assertion) — key per-device, tidak plaintext, import/export |
| `KeyCeremonyE2ETest` (PHP) | 4 lulus — **server → wire → device dekripsi → runtime key** |
| `KeyCeremonyClientTest` (Kotlin) | 5 lulus — golden vector + `decryptPayload` |
| Suite penuh | **147 lulus (558 assertion)**, 0 gagal |

---

## 7. Yang MASIH terbuka

| # | Item | Status | Dampak |
|:--|:--|:--|:--|
| 1 | `activateDebug(ctx, debugResponse)` — reader vendor mendekripsi `debug_response` | ⛔ butuh **file SDK reader** (belum diterima) | Menahan pembuktian round-trip di perangkat |
| 2 | Format `debug_response` yang Divers Vendor terima | ⏎ belum diketahui | Kita kirim ciphertext hex apa adanya (tanpa `debug_iv`) |
| 3 | Alur refresh / rotasi key ceremony | ⬜ belum dirancang | TODO produksi |
| 4 | Penyiapan shared key ke device (UI/QR) | ⬜ belum diimplementasikan |.device baru belum bisa key ceremony sungguhan |
| 5 | `debug_token` masih disimpan plaintext di `device_credentials` | ⚠️ perlu di-hash (terpisah dari `token_hash`) | Risiko kebocoran kredensial |

⭐ Item 1–2 menunggu file SDK reader. Item 3–5 adalah pekerjaan lanjutan yang
tidak memerlukan perangkat.
