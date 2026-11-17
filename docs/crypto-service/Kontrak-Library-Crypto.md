# Kontrak Kripto Permukaan `library/v1/*` (Crypto Service)

> Sumber: decompile `id.mdd.mifare_mdd_lib.services.ApiUtils` (APK loket existing)
> + oracle JCE (`javax.crypto`) yang menyalin algoritma persis.
> Status: **terverifikasi byte-per-byte** (PHP OpenSSL == Java JCE).

---

## 1. Kenapa ada service terpisah

| Lapis | Isi | Secret |
|:--|:--|:--|
| **Server ticketing** | admin, gate API, prepaid, sync, laporan | token device, DB |
| ⭐ **Crypto service** | ⭐ permukaan `library/v1/*` | ⭐ **MK / MC / WK (master key)** |

⭐ **Aturan isolasi (hard rule proyek):**
- Master key **tidak pernah** ada di server ticketing
- Server ticketing **tidak pernah** melihat ciphertext maupun kunci
- Crypto service **tidak** memegang data bisnis kartu — ia hanya
  mendekripsi → meneruskan → mengenkripsi
- Kunci tidak pernah ada di version control; berkas privat mode 600

---

## 2. Algoritma (terverifikasi dari DEX)

### 2.1 Pecahan `getMKey()` → MK / MC / WK

`readerLib.getMKey()` mengembalikan **48 byte** = 3 × 16 byte.

```java
mKey[0..15]  -> ByteArrayToHexString -> 32 char ASCII -> SecretKeySpec("AES") -> MK
mKey[16..31] -> ByteArrayToHexString -> 32 char ASCII -> SecretKeySpec("AES") -> MC
mKey[32..47] -> ByteArrayToHexString -> 32 char ASCII -> SecretKeySpec("AES") -> WK
```

⭐ **Kunci adalah 32 karakter ASCII heksadesimal** (32 byte), bukan 16 byte
biner ⇒ AES-256 dengan kunci berformat teks hex.

### 2.2 `initDeriveKey()` — turunan 3 tahap

```
MK  --AES-CBC(MC)-->  hex(64 char)  --AES-CBC(WK)[0..15]-->  hex(32 char)  ==  DK
```

Semua tahap: `AES/CBC/PKCS5Padding`, **IV = 16 byte NOL** (bukan acak).

```java
byte[] encoded = mk.getEncoded();                       // 32 byte ASCII
String key1str = ByteArrayToHexString(encryptData(encoded, mc));
byte[] bytes   = key1str.getBytes(UTF_8);               // 64 char ASCII
String key2B16 = ByteArrayToHexString(slice(encryptData(bytes, wk), 0, 15));
dk = new SecretKeySpec(key2B16.getBytes(UTF_8), "AES"); // 32 char ASCII
```

### 2.3 `encryptRequest()` — body request

```
body  = { "data": Base64( AES-CBC-PKCS5(json, DK) ) }
```

⭐ APK memakai `Base64.encodeToString(..., Base64.DEFAULT)` ⇒ **76 char per
baris + newline di akhir**. Server wajib toleran whitespace ✅.

### 2.4 Response — ciphertext MENTAH

⭐ Respons **bukan JSON** — body-nya adalah ciphertext Base64 langsung
(client yang mendekripsi). Status HTTP diteruskan dari server ticketing.

---

## 3. Sembilan endpoint

| Path | Operasi |
|:--|:--|
| `POST /library/v1/card-info` | info kartu |
| `POST /library/v1/topup-balance` | top up saldo |
| `POST /library/v1/topup-tickets` | top up tiket |
| `POST /library/v1/deduct-balance` | potong saldo |
| `POST /library/v1/void-balance` | void / batal |
| `POST /library/v1/card-refund` | refund kartu |
| `POST /library/v1/redeem-ticket` | redeem tiket |
| `POST /library/v1/post-perso` | tulis perso kartu |
| `POST /library/v1/audit-history` | riwayat audit kartu |

Diteruskan ke server ticketing sebagai `/internal/library/v1/*` (JSON biasa).

---

## 4. Diagram alur

```
APK LOKET
  │ readerLib.getMKey() -> MK/MC/WK (48 byte, dari reader)
  │ turunkan DK (3 tahap, lokal)
  │ encryptRequest(json) -> {data: Base64(...)}
  ▼
CRYPTO SERVICE                      SERVER TICKETING (internal)
  │ dekripsi (DK)                     │
  │ POST /internal/library/v1/...  ───▶  operasi kartu (satu-satunya sumber data)
  │ ◀── JSON plaintext ───────────────
  │ enkripsi (DK)
  ▼
APK: dekripsi respons (ciphertext mentah)
```

⭐⭐ **Kunci hanya boleh bepergian antara reader dan crypto service.**
Server ticketing tidak pernah melihat MK/MC/WK.

---

## 5. Provisioning material kunci

```bash
# 1. Ambil mkey dari reader (48 byte / 96 hex) — dikirim lewat kanal aman
php tools/provision_keys.php \
    --site=ECOPARK \
    --mkey=<96 hex> \
    --out=/etc/ticketing/crypto/keys.json

# Tool TIDAK pernah mencetak nilai kunci ke stdout.
```

⭐ `keys.json` **wajib** mode 600 dan di luar repo (`.gitignore` sudah
menutup `keys.json`, `*.pem`, `*.key`, `.env`).

---

## 6. Verifikasi

| Bukti | Hasil |
|:--|:--|
| `tools/verify_parity.sh` (Java JCE vs PHP OpenSSL) | **4/4 OK**, exit 0 |
| `phpunit` crypto-service | **26 test, 74 assertion** OK |
| `tools/e2e_http_test.sh` (server nyata + curl) | **12/12 OK**, exit 0 |
| `tools/lint_psr4.php` | OK |
| Golden vector | `tests/Fixtures/golden_vectors.json` |

⭐ Test suite **menangkap 3 bug nyata** yang tidak terlihat dari unit test
saja: (1) lupa ambil `$decoded['data']`, (2) validasi panjang material kunci
salah, (3) Base64 tak valid bocor jadi HTTP 500.

---

## 7. Yang MASIH terbuka

| # | Item | Status |
|:--|:--|:--|
| 1 | ⛔ Nilai `getMKey()` nyata | butuh reader + file SDK reader vendor |
| 2 | ⛔ Server ticketing belum punya `/internal/library/v1/*` (9 endpoint) | belum dikerjakan |
| 3 | ⬜ Rotasi MK/MC/WK | belum dirancang |
| 4 | ⬜ Kanal aman untuk provisioning kunci | perlu ada (QR/USB/manual) |
| 5 | ⬜ Audit log akses crypto service | belum ada |
| 6 | ⬜ TLS | wajib di produksi (repo lokal boleh HTTP) |
