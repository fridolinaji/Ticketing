# Kontrak Kripto Permukaan `library/v1/*` (Crypto Service)

> Sumber: decompile `id.mdd.mifare_mdd_lib.services.ApiUtils` + model
> `id.mdd.mifare_mdd_lib.model.*` (APK loket existing).
> Status: **terverifikasi byte-per-byte** (PHP OpenSSL == Java JCE) dan
> **loop penuh teruji** (APK → crypto-service → server ticketing → DB).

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
Tiap lapisan 16 byte di-`hex` → **32 char ASCII** → dipakai sebagai kunci
AES-256 berformat teks hex.

### 2.2 `initDeriveKey()` — turunan 3 tahap

```
MK  --AES-CBC(MC)-->  hex(64 char)  --AES-CBC(WK)[0..15]-->  hex(32 char)  ==  DK
```

Semua tahap: `AES/CBC/PKCS5Padding`, **IV = 16 byte NOL** (bukan acak) ⇒
enkripsi **deterministik**.

### 2.3 ⭐ Bentuk wire request — `{"_": "<base64>"}`

⭐⭐⭐ **TEMUAN KRITIS (Sesi 59):** `SecureApiRequest` memakai
`@SerializedName("_")` ⇒ **field JSON-nya `_`, BUKAN `data`**:

```java
public final /* data */ class SecureApiRequest {
    @SerializedName("_")
    private final String data;
}
```

⭐ Crypto-service menerima **keduanya**: `_` (wire asli, kanonik) dan `data`
(alias untuk tooling internal & APK baru).

```
body  = { "_": Base64( AES-CBC-PKCS5(json, DK) ) }
```

⭐ APK memakai `Base64.encodeToString(..., Base64.DEFAULT)` ⇒ **76 char per
baris + newline di akhir**. Server wajib toleran whitespace ✅.

### 2.4 Response — ciphertext MENTAH

⭐ Respons **bukan JSON** — body-nya ciphertext Base64 langsung (client yang
mendekripsi). Status HTTP diteruskan dari server ticketing.

---

## 3. Sembilan endpoint

| Path | Operasi | Kode error khusus |
|:--|:--|:--|
| `POST /library/v1/card-info` | info kartu | `ERROR_CARD_INFO=514` |
| `POST /library/v1/topup-balance` | top up saldo | `ERROR_TOPUP_BALANCE=521` |
| `POST /library/v1/topup-tickets` | top up kuota wahana | `ERROR_TOPUP_TICKET=520` |
| `POST /library/v1/deduct-balance` | potong saldo | `ERROR_DEDUCT_BALANCE=523` |
| `POST /library/v1/void-balance` | batalkan topup | `ERROR_VOID_BALANCE=527` |
| `POST /library/v1/card-refund` | refund kartu | `ERROR_REFUND_CARD=524` |
| `POST /library/v1/redeem-ticket` | redeem tiket di loket | `ERROR_REDEEM_TICKET=522` |
| `POST /library/v1/post-perso` | personalisasi kartu | `ERROR_POST_PERSO=518` |
| `POST /library/v1/audit-history` | riwayat kartu | — |

### 3.1 Route internal di server ticketing

⭐ Public `/library/v1/*` (body terenkripsi) **hanya ada di crypto-service**.
Server ticketing menyediakannya sebagai **JSON biasa** di
`/internal/library/v1/*` ⭐ (dijaga middleware token internal).

---

## 4. Bentuk request & response

### 4.1 Request

| Endpoint | Bentuk | Sumber |
|:--|:--|:--|
| card-info | `CardInfoRequest { acak:long, card_uid:String }` | DEX |
| topup/deduct/void/refund | `BalanceRequest { amount, bid, card_number, device_timestamp, last_balance, mid, prev_balance, reff_no, request_timestamp, sam_report, tid }` | DEX |
| redeem-ticket | `CardRedeemTicketRequest { acak:long, amount:String, auto_switch_balance:boolean, card_uid:String, kodeGate:String, terminal:String }` | DEX |
| post-perso / topup-tickets | `SecureApiRequest` (payload dalam) | DEX |
| audit-history | `GetCardHistoryRequest { card_number, limit }` | DEX |

⭐ **Perhatikan:** penamaan lama **campuran** — `card_uid`/`auto_switch_balance`
snake_case, tapi `kodeGate`/`deviceTimestamp` camelCase. Kontrak ini
**dipertahankan** agar flow existing tetap identik.

### 4.2 Response

```json
{
  "code": 0,
  "message": "OK",
  "readerCode": 0,
  "ticket": { ...21 field... }
}
```
⭐ `TicketingResult { code, message, readerCode, ticket }` — DEX.

⭐ `ticket` = `Ticket` (camelCase, 21 field):
`acak, amount, balance, bankMid, bankTid, bankType, bankTypeStr, benefitMember,
cardExpirity, cardNumber, cardType, cardUid, cashOutOnly, deposit, historyCard,
isMember, listDataTicketRedeemed, listGate, minBalance, name`

⭐ `listGate` / `listDataTicketRedeemed` = `Gate { kodeGate:int, quantity:int }`.
⭐ **Sisa kuota authoritative ada DI KARTU**, bukan di server — server hanya
melaporkan slot yang sudah pernah ia terbitkan.

⭐ `audit-history` berbeda bentuknya: `HistoryCardResponse { data, response }`
dengan item `DataCard { amount, card_number, created_at, last_balance,
prev_balance, terminal_id, trx_desc, trx_type }`.

---

## 5. Diagram alur

```
APK LOKET
  │ readerLib.getMKey() -> MK/MC/WK (48 byte, dari reader)
  │ turunkan DK (3 tahap, lokal)
  │ { "_": Base64(AES(json, DK)) }
  ▼
CRYPTO SERVICE                      SERVER TICKETING (internal)
  │ dekripsi (DK)                     │
  │ POST /internal/library/v1/...  ───▶  operasi kartu (sumber data tunggal)
  │ Authorization: Bearer <token>      │   ⭐ middleware token internal
  │ ◀── JSON plaintext ───────────────
  │ enkripsi (DK)
  ▼
APK: dekripsi respons (ciphertext mentah)
```

⭐⭐ **Kunci hanya bepergian antara reader dan crypto service.**
Server ticketing tidak pernah melihat MK/MC/WK.

---

## 6. Provisioning material kunci

```bash
php tools/provision_keys.php     --site=ECOPARK     --mkey=<96 hex>     --out=/etc/ticketing/crypto/keys.json
```

⭐ Tool **tidak pernah** mencetak nilai kunci ke stdout.
⭐ `keys.json` **wajib** mode 600 dan di luar repo.

⭐ Token service internal: env `INTERNAL_SERVICE_TOKEN` (wajib di produksi).
⭐ Kalau kosong ⇒ route internal **fail-closed** (503), tidak pernah diloloskan.

---

## 7. Verifikasi

| Bukti | Hasil |
|:--|:--|
| `tools/verify_parity.sh` (Java JCE vs PHP OpenSSL) | **4/4 OK**, exit 0 |
| `phpunit` crypto-service | **29 test, 79 assertion** OK |
| `tools/e2e_http_test.sh` (server crypto + curl) | **13/13 OK**, exit 0 |
| ⭐ `tools/e2e_full_loop.sh` (APK→crypto→ticketing→DB) | **6/6 OK**, exit 0 |
| `tools/lint_psr4.php` | OK |
| Backend `php artisan test` | **173 lulus (680 assertion)** |
| Golden vector | `tests/Fixtures/golden_vectors.json` |

⭐ Test suite **menangkap 5 bug nyata**, termasuk yang HANYA terlihat di
E2E: (1) lupa ambil `$decoded['data']`, (2) validasi panjang material kunci
salah, (3) Base64 tak valid bocor jadi HTTP 500, (4) field wire `_` vs
`data`, (5) ⭐ **`void-balance` meng-credit (menambah saldo) — harusnya
debit**.

⭐⭐ **BUG KODIFIKASI ditemukan & diperbaiki:** backend punya
`ERROR_INSUFFICIENT_FUND=4106` & `ERROR_HOST_VALIDATION_FAILED=2049`,
padahal DEX bilang **4099** & **1025**. Kode ini dikirim ke device ⇒
pesan error yang tampil ke kasir sempat salah.

---

## 8. Yang MASIH terbuka

| # | Item | Status |
|:--|:--|:--|
| 1 | ⛔ Nilai `getMKey()` nyata | butuh reader + file SDK reader vendor |
| 2 | ⬜ Rotasi MK/MC/WK | belum dirancang |
| 3 | ⬜ Kanal aman untuk provisioning kunci | perlu ada (QR/USB/manual) |
| 4 | ⬜ Audit log akses crypto service | belum ada |
| 5 | ⬜ TLS | wajib di produksi (repo lokal boleh HTTP) |
| 6 | ⬜ `topup-tickets` & `post-perso`: payload dalam | perlu konfirmasi dari call site APK |
