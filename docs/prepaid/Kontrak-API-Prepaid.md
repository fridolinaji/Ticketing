# Kontrak API Prepaid / Loket (F2)

> **Status:** ✅ **terimplementasi & terverifikasi** (HTTP nyata + 24 test)
> **Sumber kontrak:** decompile APK loket `com.mdd.dolan_tablet` v2.0.54
> (`id.mdd.mifare_mdd_lib.model.*`, `com.mdd.mddapilib.model.cardhistory.response.*`)
> **Implementasi:** `backend/app/Http/Controllers/Api/Prepaid/PrepaidController.php`

---

## 0. ⚠️ Temuan paling penting: nama field wire = `snake_case`

Model Kotlin memakai `@SerializedName`, jadi **nama property Kotlin ≠ nama field di JSON**.

| Property Kotlin | Field wire (JSON) | Tipe wire |
|:--|:--|:--|
| `approvalCode` | `approval_code` | String |
| `cardNumber` | `card_number` | String |
| `deductAmount` (topup) | **`topup_amount`** | String |
| `deductAmount` (deduct) | **`deduct_amount`** | String |
| `prevBalance` | `prev_balance` | String |
| `lastBalance` | `last_balance` | String |
| `reffNo` | `reff_no` | String |
| `cardExpirity` | **`card_expirity_epoch`** | String (epoch detik) |
| `cardExtendExpirity` | `card_extend_expirity` | String |
| `depositAmount` | **`card_deposit_amount`** | String |
| `isBlock` / `isExists` / `isSuspect` | `is_block` / `is_exists` / `is_suspect` | boolean |
| `blockList` | **`block_list`** | `ArrayList<String>` |
| `amounts` | `amounts` | `ArrayList<Integer>` |

> ⚠️ **`topup_amount` ≠ `deduct_amount`** — top-up dan deduct memakai nama BERBEDA
> untuk nominal, walau sama-sama String.
> ⚠️ **`card_expirity_epoch` berisi epoch**, bukan tanggal.

---

## 1. Endpoint

| Method | Path | Request (wire) | Response `data` |
|:--|:--|:--|:--|
| POST | `/api/v1/topup-amount-list` | `mid` | `{ amounts: List<Integer> }` |
| POST | `/api/v1/topup-inquiry` | `amount, bid, card_number, device_timestamp, outlet_id, perso_reff, prev_balance, reff_no, request_timestamp, tid, username` | `{ approval_code, card_number, topup_amount, prev_balance, reff_no }` |
| POST | `/api/v1/topup-confirm` | `approval_code, card_number, last_balance, payment_method, payment_notes, payment_provider, reff_no, sam_report, tid` | `{ approval_code, card_number, topup_amount, last_balance, prev_balance, reff_no }` |
| POST | `/api/v1/deduct` | `amount, bid, card_number, device_timestamp, last_balance, mid, prev_balance, reff_no, request_timestamp, sam_report, tid` | `{ card_number, deduct_amount, last_balance, prev_balance, reff_no }` |
| POST | `/api/v1/pos/refund` | `amount, bid, card_number, device_timestamp, last_balance, mid, prev_balance, reader_date, reff_no, request_timestamp, sam_report, tid` | `{ amounts: List<Integer> }` |
| POST | `/api/v1/get-block-list` | `mid` | `{ block_list: List<String> }` |
| POST | `/api/v1/card-validation` | `bin, card_number, card_uid` | `{ bin, card_expirity_epoch, card_extend_expirity, card_number, card_uid, card_deposit_amount, is_block, is_exists, is_suspect }` |
| POST | `/api/v1/key-ceremony` | `debug_token` | `{ key_ceremony_data, key_ceremony_response }` |
| POST | `/api/v1/dolan/v1/edc/card-history` | `card_number`, `card_uid` | `{ data: List<DataItem>, response: {...} }` |
| POST | `/api/v1/dolan/v1/terminal/product-code` | `mid` | `{ terminals, product_codes }` |
| POST | `/api/v1/dolan/v1/diagnostic` | `mid`, `tid` | `{ active_session, active_user, battery, brand, cpu, disk, memory, mid, sn, tid, type, unreleased_kit, unsynced_close_cashier, unsynced_refund, unsynced_sale, unsynced_topup, user_role }` |

> ⚠️ `TopupConfirmRequest` **TIDAK** punya field `transactionId` (dokumentasi lama
> keliru). Semua field request bertipe String.

---

## 2. Envelope

```json
{
  "data": { },
  "response": {
    "code": 0, "message": "OK",
    "host_timestamp": "2026-11-16 11:24:55",
    "ip": "127.0.0.1", "latency": 73
  },
  "errors": []
}
```

⭐ **Semua error bisnis = HTTP 200** + `response.code` = `TicketingCode`.
Client loket hanya mem-parse body saat HTTP 200.

Pengecualian: `/dolan/v1/edc/card-history` memakai envelope `{data, response}`
**tanpa** array `errors` (mengikuti model `HistoryCardResponse`).

---

## 3. Kode error (`TicketingCode`, 33 kode)

Nilai int diambil **persis** dari deklarasi enum APK.

| Kode | Nama | Kode | Nama |
|--:|:--|--:|:--|
| 0 | `NO_ERROR` | 4114 | `ERROR_HOST_VALIDATION` |
| 5 | `ERROR_INVALID_CARD` | 4115 | `ERROR_DAILY_VALIDATION` |
| 514 | `ERROR_CARD_INFO` | 4135 | `ERROR_CRC_ERROR` |
| 515 | `ERROR_GET_TICKET_LIST` | 65488 | `ERROR_CARD_NOT_FOUND` |
| 516 | `ERROR_GET_TICKET_QUOTA` | 65535 | `ERROR_UNKNOWN` |
| 517 | `ERROR_GET_REG_DB` | 2049 | `ERROR_HOST_VALIDATION_FAILED` |
| 518 | `ERROR_POST_PERSO` | 4106 | `ERROR_INSUFFICIENT_FUND` |
| 519 | `ERROR_GET_CARD_TYPE` | 4107 | `ERROR_INSUFFICIENT_FUND1` |
| 520 | `ERROR_TOPUP_TICKET` | 4111 | `ERROR_CARD_EXPIRED` |
| 521 | `ERROR_TOPUP_BALANCE` | 4112 | `ERROR_TICKET_NOT_FOUND` |
| 522 | `ERROR_REDEEM_TICKET` | 4113 | `ERROR_TICKET_EXPIRED` |
| 523 | `ERROR_DEDUCT_BALANCE` | 20481 | `ERROR_MIFARE_AUTH` |
| 524 | `ERROR_REFUND_CARD` | 20482 | `ERROR_WRONG_CARD_TYPE` |
| 525 | `ERROR_REFUND_DEPOSIT_BALANCE_CARD` | 20485 | `ERROR_MIFARE_READ` |
| 526 | `ERROR_MULTIBINDING` | 20486 | `ERROR_MIFARE_WRITE` |
| 527 | `ERROR_VOID_BALANCE` | 20489 | `ERROR_BROKEN_CARD` |

⭐ **Konfirmasi silang:** `ERROR_CRC_ERROR = 4135` **cocok persis** dengan
`movw r0, #4135` pada disassembly `mddTicketingValidateCrc` — kode yang ditulis
native saat CRC value block gagal.

---

## 4. Aturan bisnis

| # | Aturan | Penerapan |
|:--|:--|:--|
| 1 | ⭐ **Top-up 2 fase** — inquiry tidak pernah mengkreditkan saldo | `topup_intents` dibuat dengan `status=approved` + `approval_code`; saldo baru berubah saat `confirm` |
| 2 | **Approval code berlaku 5 menit** | `topup_intents.expires_at` |
| 3 | **Idempoten confirm** | `topup_transactions` unik per `(merchant_id, approval_code)`; confirm ulang mengembalikan hasil lama, **tidak** kredit 2× |
| 4 | **Idempoten deduct/refund** | `card_transactions.idempotency_key` = `deduct:{reff_no}` / `refund:{reff_no}` |
| 5 | **Saldo atomik** | `SELECT ... FOR UPDATE` pada baris kartu, lalu tulis 3 tempat (ledger, `card_balances`, `cards.balance_cached`) dalam 1 transaksi |
| 6 | **Uang = integer rupiah** | tidak ada float; `diff = last - prev` |
| 7 | **Kartu tak ditemukan / expired / blokir** | ditolak **sebelum** membuat intent |
| 8 | **Dana kurang** | kode 4106, saldo tidak berubah |

---

## 5. Skema yang dipakai

`cards`, `card_transactions`, `card_balances`, `card_histories`, `card_blocks`,
`topup_intents`, `topup_transactions`, `refund_transactions`, `settings`,
`device_sync_batches`.

---

## 6. Verifikasi

| Bukti | Hasil |
|:--|:--|
| `php artisan test --filter=PrepaidApiTest` | **24 lulus (184 assertion)** |
| `php artisan test` (seluruh suite) | **121 lulus (467 assertion)** |
| HTTP nyata `php artisan serve` + curl | inquiry → confirm → confirm-ulang → deduct → deduct-kurang-dana → refund → card-validation ✅ |
| Data uji E2E | **dihapus bersih** (0 kartu, 0 transaksi tersisa) |

⭐ **Regresi yang tertangkap:** `deduct` sempat membaca `reffNo` (camelCase) →
`reff_no` kosong di respons **dan** idempotensi deduct mati. Test
`test_wire_snake_case_only_is_fully_honoured` sekarang mengunci wire snake_case murni.

### Field identitas merchant — `bid` vs `mid` (WAJIB DIBACA)

⭐⭐ **Tidak semua endpoint prepaid memakai nama field yang sama untuk
merchant.** Ini berasal dari model wire APK existing (hasil DEX), dan
sudah causing bug nyata.

| Endpoint | Field merchant di APK existing | Alias backend |
|:--|:--|:--|
| `POST /api/v1/topup-amount-list` | `mid` | `mid` |
| ⭐ `POST /api/v1/topup-inquiry` | **`bid`** | ✅ `bid` **dan** `mid` |
| `POST /api/v1/topup-confirm` | — (cukup `approval_code`) | — |
| `POST /api/v1/deduct` | `mid` (+ `bid`) | `mid` / `bid` |
| `POST /api/v1/refund` | `mid` (+ `bid`) | `mid` / `bid` |
| `POST /api/v1/card-validation` | — (cukup nomor kartu) | — |
| `POST /api/v1/block-list` | `mid` | `mid` |

⭐ **Response `refund` hanya berisi `amounts`** (list nilai yang
dikembalikan) — **TIDAK** ada `last_balance` maupun `reff_no`.
Endpoint `deduct` **baru** mengembalikan `card_number`, `deduct_amount`,
`last_balance`, `prev_balance`, `reff_no`.

