# Kontrak Device (Gate + Loket) — hasil RE APK

> Sumber: decompile APK `co_id_mdd_gatep18q.apk` (gate, `GP18Q_1.56`) &
> `dolan_tablet.apk` (`com.mdd.dolan_tablet`, loket).
> Semua nama field, tipe, dan path di bawah **diambil dari binary**, bukan asumsi.

---

## 0. Aturan wire yang berlaku untuk SEMUA device

| Aturan | Nilai | Sumber |
|:--|:--|:--|
| Format datetime | `yyyy-MM-dd HH:mm:ss` (tanpa timezone) | `new SimpleDateFormat("yyyy-MM-dd HH:mm:ss")` |
| Envelope | `{ "data": …, "details": "", "response": { code, message, host_timestamp, ip, latency } }` | `DolanResponse` / `GBKResponse` / `ApiGeneralResponse` |
| Error bisnis | **HTTP 200** + `response.code` (bukan HTTP 4xx) | client hanya parse body bila HTTP 200 |
| Path device | di **ROOT** server (tanpa `/api`) | Retrofit `baseUrl = http://IP:PORT/` |
| Auth | **body** `debug_token` (bukan header Authorization) | `key-ceremony` body |
| Angka (loket) | diserialisasi sebagai **STRING** | `amount: String`, `last_balance: String` |
| Array kosong | kirim `[]`, bukan `null` | Gson `TypeToken<List<…>>` |

Kode bisnis yang dipakai device:
`200` OK · `401` unauthorized · `404` not found · `600` error umum · `601` expired · `602` already used.

---

## 1. GATE (`GP18Q_1.56`) — ALUR AKTIF, 6 endpoint

Path relatif terhadap root server. Semua tanpa prefix `/api`.

| # | Path | Body request | `data` respons | Implementasi |
|:--|:--|:--|:--|:--|
| 1 | `POST /dolan/v1/ticket/inquiry` | `{ticket_no, terminal}` | `DolanTicket` | ✅ |
| 2 | `POST /dolan/v1/ticket/redeem` | `{ticket_no, terminal}` | `DolanTicket` | ✅ |
| 3 | `POST /dolan/v1/ticket/exit` | `{ticket_no, terminal}` | `DolanTicket` | ✅ |
| 4 | `POST /dolan/v1/gate/sync` | `{terminal}` | `TerminalData` | ✅ |
| 5 | `POST /dolan/v1/key-ceremony` | `{debug_token, sn, enable_mdd_card}` | `KeyCeremonyData` | ✅ |
| 6 | `POST /gate/transaction` | `CardTransaction` | bebas | ✅ |

### `DolanTicket` (data ticket)
```json
{ "ticket_no": "…", "terminal": "GATE01",
  "expired_at": "2026-11-11 12:54:06", "redeemed_at": "", "exited_at": "" }
```
⭐ Field kosong harus **string kosong** (client cek `x == null || x.isEmpty()`).
⭐ Client **memvalidasi sendiri** `expired_at` vs `redeemed_at` → server tetap otoritatif.

### `TerminalData` (hasil sync)
```json
{ "terminal": "GATE01", "name": "…", "type": "2", "sn": "…", "merchant": "ECOPARK",
  "product": ["Wahana Utama"], "product_code": ["WHA-001"],
  "default_product_code": "WHA-001", "product_price": 50000,
  "status": "online", "last_sync": "2026-11-11 12:54:12",
  "qris_mid": "…", "qris_tid": "…", "qris_provider": "…", "qris_token": "",
  "debug_token": "…", "enable_mdd_card": 1 }
```
⭐ `product` & `product_code` = **List** · `product_price` & `enable_mdd_card` = **int**.
⭐ `type` = kode terminal type **ANGKA** (`2` = Gate).

### `CardTransaction`
`gate_id, raw_data, bank_mid, bank_type, bank_tid, card_number, amount, last_balance,
prev_balance, reader_date, transaction_type, perso_reff, product_id, kode_gate`
(`transaction_type`: `topup|deduct|redeem|refund|void|exit_reset|adjustment`)

### `KeyCeremonyData`
`{ created_at, expired_at, imei, state, debug_response }` — `state` = `SUCCESS` (asumsi terdokumentasi).

---

## 2. GATE — 8 endpoint GBK ⭐ LAYAK (TIDAK DIPAKAI)

`GBKService` **tidak pernah dipanggil** di APK versi ini — hanya definisinya. Tidak diimplementasikan.

| Path | Request | `data` yang diharapkan client |
|:--|:--|:--|
| `POST /gate/config` | `GBKConfig{terminal_id, debug_token}` | `GBKConfig` |
| `POST /gate/verify` | `GBKVerify{qr, type, ip, timestamp}` | String (hanya `response` dibaca) |
| `POST /gate/availability` | `GBKAvailabilityRequest{prepaid, qr, type, ip, timestamp}` | `GBKAvailability{quota, session_active}` **hanya kalau prepaid=true** |
| `POST /gate/activity` | `GBKActivity{qr, type, ip, timestamp, promo_code, initial_price, last_price}` | String |
| `POST /gate/init-promo` | `GBKPromoRequest{gate_id, venue_id}` | `ArrayList<GBKPromo>` |
| `POST /gate/promo` | `GBKPromoRequest{gate_id, venue_id, card_no, initial_price}` | `GBKPromo` |
| `POST /gate/user-action` | `GBKUserAction{gate_id, venue_id, data, session_id}` | String |

⭐ `GBKConfig` bersifat **self-describing**: server memberi tahu device URL mana yang dipanggil
(`gate.activity_url`, `gate.availability_url`, `qr.redeem_url`, `qr.verify_url`) +
feature flag (`qr.redeem_active`, `qr.verify_active`, `qr.qr_anti_passback`,
`qprox.prepaid_anti_passback`) + port hardware (`gate.gate_port`, `qr.qr_port`, `qprox.reader_port`).

---

## 3. LOKET (`com.mdd.dolan_tablet`) — 11 endpoint milik server ticketing

| # | Path | Body | `data` respons |
|:--|:--|:--|:--|
| 1 | `POST /topup-inquiry` | `TopupInquiryRequest` | `TopupInquiryResponse` |
| 2 | `POST /topup-amount-list` | `TopupAmountListRequest{mid}` | `TopupAmountListResponse` |
| 3 | `POST /topup-confirm` | `TopupConfirmRequest` | `TopupConfirmResponse` |
| 4 | `POST /card-validation` | `ValidationRequest{bin, card_number, card_uid}` | `ValidationResponse` |
| 5 | `POST /key-ceremony` | `KeyRequest{debug_token}` | `KeyResponse` |
| 6 | `POST /deduct` | `DeductPrepaidRequest` | `DeductPrepaidResponse` |
| 7 | `POST /dolan/v1/edc/refund` | `List<RefundPrepaidRequest>` | `RefundPrepaidResponse` |
| 8 | `POST /get-block-list` | `PrepaidBlockListRequest{mid}` | `BlockListResponse` |
| 9 | `POST /dolan/v1/edc/card-history` | `GetCardHistoryRequest{card_number, limit}` | String |
| 10 | `POST /dolan/v1/terminal/product-code` | — (tanpa body) | String |
| 11 | `POST /dolan/v1/diagnostic` | `DiagnosticModel` | String |

### Model request (semua nilai = String di wire)
| Model | Field |
|:--|:--|
| `TopupInquiryRequest` | amount, bid, card_number, device_timestamp, outlet_id, perso_reff, prev_balance, reff_no, request_timestamp, tid, username |
| `TopupAmountListRequest` | mid |
| `TopupConfirmRequest` | approval_code, card_number, last_balance, payment_method, payment_notes, payment_provider, reff_no, sam_report, tid |
| `ValidationRequest` | bin, card_number, card_uid |
| `DeductPrepaidRequest` | amount, bid, card_number, device_timestamp, last_balance, mid, prev_balance, reff_no, request_timestamp, sam_report, tid |
| `RefundPrepaidRequest` | amount, bid, card_number, device_timestamp, last_balance, mid, prev_balance, reader_date, reff_no, request_timestamp, sam_report, tid |
| `KeyRequest` | debug_token |
| `GetCardHistoryRequest` | card_number, limit |
| `PrepaidBlockListRequest` | mid |
| `DiagnosticModel` | active_session, active_user, battery, brand, cpu, disk, memory, mid, sn, tid, type, unreleased_kit, unsynced_close_cashier, unsynced_refund |

⭐ **`sam_report`** = laporan Secure Access Module → kunci card engine MIFARE DESFire.

### Topup 3 fase
`topup-inquiry` → (validasi kartu & saldo) → `topup-amount-list` (daftar nominal) → `topup-confirm` (setor + `approval_code`).

---

## 4. LOKET — 8 endpoint `library/v1/*` ⭐ SERVER LAIN (bukan server ticketing)

Semua body = `SecureApiRequest { "data": "<base64>" }` → **terenkripsi `AES/CBC/PKCS5Padding`**
(`SecretKeySpec(…, "AES")` + `IvParameterSpec`), mode 1 = encrypt.

`library/v1/card-info` · `library/v1/deduct-balance` · `library/v1/post-perso` ·
`library/v1/redeem-ticket` · `library/v1/card-refund` · `library/v1/topup-balance` ·
`library/v1/topup-tickets` · `library/v1/void-balance`

⚠️ **Keputusan:** endpoint ini milik **server kriptografi kartu terpisah**, bukan server ticketing
yang kita bangun. Kontrak & kunci **tidak di-reuse** (hard rule: no secrets in code, isolasi tenant).
Dokumentasi dulu; implementasi Butuh keputusan Aji (server mana?).

---

## 5. Hardware gerbang (protokol serial)

`GateInterface` (paket `co.id.mdd.p18qlib`), **9600 baud**, 4 channel:
| Perintah | Format | Respons device |
|:--|:--|:--|
| Trigger | `*TRIG{channel}#` | `TRIGGER OK` |
| Output ON | `*OUT{channel}ON#` | `OUTPUT ON OK` |
| Output OFF | `*OUT{channel}OFF#` | `OUTPUT OFF OK` |
| (input sensor) | — | `INPUT ON` / `INPUT OFF` |

⭐ Artinya **tablet = gate controller**: server validasi tiket → tablet buka barrier via serial →
sensor mendeteksi orang lewat → tablet lapor `gate/activity`.

---

## 6. Provisioning device (dari `SettingsFragment`)

| Key | Default | Arti |
|:--|:--|:--|
| `TERMINAL_ID` | — | identitas device ke server |
| `URL_SYNC` | — | base URL server |
| `SPV_PASSWORD` | `<default factory>` | ⚠️ **password default factory — WAJIB dirotasi** |
| `GATE_INTERFACE_PORT` | `/dev/ttyS2` | port serial gerbang |
| `GATE_INTERFACE_IN` | `1` | channel sensor masuk |
| `GATE_INTERFACE_OUT` | `1` | channel trigger keluar |
| `GATE_INTERFACE_WAIT_INPUT` | `0` | timeout tunggu orang lewat |
| `MODE_GATE_OUT` | false | mode gate = scan keluar (bukan masuk) |
| `MINIMUM_EXPIRITY_DATE` | — | masa berlaku minimum kartu |
| MIFARE MID / TID / Mandiri SAM slot | — | parameter kartu + SAM |

Versi app: `GP18Q_1.56`.
