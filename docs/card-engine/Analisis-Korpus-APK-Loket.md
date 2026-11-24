# Analisis Korpus Decompile APK LOKET — Alur Kartu Fisik & Kunci Kripto

> **Sumber:** `ticketing-wahana/.corpus/loket_apk/` (APK `com.mdd.dolan_tablet`, versionName `2.0.54-D8-TKL`)
> **Metode:** APK dex di-decompile dengan jadx API (bundled di `jadx-headless-mcp-0.7.1-all.jar`) → **8.493 file `.java`**
> **Lokasi hasil decompile:** `.corpus/jadx_apiutils/sources/` (dex1 → `com/decard`, dex2 → `com/mdd`, `id/mdd`)
> **Tanggal analisis:** 24 November 2026
> **CATATAN PENTING:** korpus asli `.corpus/` **tidak berisi file `.java`** — hanya APK mentah (`classes.dex`, `classes2.dex`, `resources.arsc`, `res/`, `lib/`). Folder `.corpus/jadx_apiutils/` sebelumnya **kosong**. Semua path di bawah merujuk pada hasil decompile yang baru dibuat di `.corpus/jadx_apiutils/sources/`.

---

## 0. Ringkasan Eksekutif (jawaban singkat)

| # | Pertanyaan | Jawaban |
|:-:|:--|:--|
| 1 | Top-up: tulis kartu **sebelum** atau **sesudah** `topup-confirm`? | **SEBELUM.** Kartu ditulis dulu (`mddTicketingBalanceTopupJNI`), baru `topup-confirm` dipanggil dari callback sukses. `topup-inquiry` justru dipanggil **sebelum** tulis kartu. |
| 2 | Deduct: potong saldo **sebelum** atau **sesudah** server? | **SEBELUM.** Kartu dipotong dulu (`mddTicketingDeductJNI`), server (`/pos/transaction`) menyusul **secara asinkron/offline** lewat `CloudService`. Endpoint `/deduct` library **tidak pernah dipanggil** dari app. |
| 3 | `com/decard` | **Bukan** SDK ticketing MIFARE. Itu SDK terminal pembayaran (PBOC/UnionPay/EMV/KTP-e) vendor **Decard**. Wrapper-nya: `com.medicom.dcard_d8_nlibrary.dcard_d8_nDriver` (extends `OrganicDriver`). **Tidak ada** `getMKey`/MK/MC/WK/key-ceremony/shared-key di dalam `com/decard`. |
| 4 | `exit_reset` / `card_session` | **TIDAK DITEMUKAN** (nol kemunculan, Whole Corpus, termasuk raw string `.dex` & `.so`). Yang ada: `cSessionId` (epoch detik) dan `reff_no` / `perso_reff`. |
| 5 | Alur "tap kartu di gerbang"? | **TIDAK ADA APLIKASI GERBANG.** Korpus ini **100% LOKET/kasir**. Ada operasi gate *di dalam* loket (menulis tiket gate ke kartu), tapi **bukan** aplikasi gerbang yang独立的. |

---

## 1. URUTAN PERSIS — TOP-UP KARTU

### 1.1 Alur utama (mode lokal / non-server-binding)

**K Judgment kunci:** aplikasi menulis saldo ke kartu fisik **SEBELUM** memanggil `POST /topup-confirm`.

Urutan lengkap, dengan file + method:

**Langkah 1 — Baca kartu & tentukan nominal top-up**
- `com/mdd/dolan_tablet/Fragment/PembayaranFragment.java:5006` — `doGetBalanceTopup()`
```java
public void doGetBalanceTopup() {
    this.CURRENT_STATE = this.STATE_GET_BALANCE_TOPUP;
    this.mifareTicketingV3.getCardInfo(true, true, requireContext().getSharedPreferences("payment_config", 0).getString("card_validation", "false").equalsIgnoreCase("true"), false);
}
```

**Langkah 2 — `POST /topup-inquiry` ke server (DULUAN, sebelum tulis kartu)**
- `com/mdd/dolan_tablet/MainActivity.java:9670` — `doInquiryTopup(Ticket ticket, boolean z)`
```java
public void doInquiryTopup(final Ticket ticket, final boolean z) {
    this.deviceTimeStamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
    ...
    String str = "TOPUP" + System.currentTimeMillis();          // reff_no generator
    String strValueOf3 = String.valueOf(ticket.getBalance());    // prev_balance
    TopupInquiryResponse topupInquiryResponse = mifareTicketing.topupInquiry(strReplace, "M", cardNumber, strValueOf2, str, strValueOf3, str2, str2, this.goption.LoggedinUsername, strValueOf, ticket.getRegDb());
    this.topupInquiryResponse = topupInquiryResponse;
    if (topupInquiryResponse != null) {
        if (!topupInquiryResponse.getData().getApprovalCode().equals("0")) {
            ...
            pembayaranFragment.setPrevBalanceCardTopup(ticket);   // ← lanjut ke tulis kartu
```
> `ticket.getRegDb()` = **perso_reff** (lihat §4).

**Langkah 3 — Tulis saldo ke kartu fisik (native MIFARE)**
- `com/mdd/dolan_tablet/Fragment/PembayaranFragment.java:5011` — `doTopUpBalance(Ticket ticket)`
```java
public void doTopUpBalance(Ticket ticket) {
    this.CURRENT_STATE = this.STATE_TOPUP_BALANCE;
    this.cardReport = new String[1];
    ticket.setTrxReff(this._saleData.SaleNumber);
    this.mifareTicketingV3.topupBalanceCard(ticket, ticket.getTopupAmount());
}
```
- `id/mdd/mifare_mdd_lib/MifareTicketingV3.java:1596` — `topupBalanceCardTask(Ticket lastCardFromApp, int amount)`
```java
public final TicketingResult topupBalanceCardTask(Ticket lastCardFromApp, int amount) {
    ...
    this.cSessionId = (int) (new Date().getTime() / ((long) 1000));   // ← "session" = epoch detik
    ...
    this.lib.getCallback().onProcessRunnning("topupBalanceCardTask", "mddTicketingBalanceTopupJNI", Intrinsics.stringPlus("Try topupBalance ", Integer.valueOf(amount)));
    mddMoneyLib mddLib = this.lib.getMddLib();
    c = 0;
    try {
        if (!mddLib.mddTicketingBalanceTopupJNI(this.cSessionId, amount, iArr2, strArr, iArr)) {
            ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
            ...
            return ticketingResult;
        }
        this.lib.getCallback().onProcessRunnning("topupBalanceCardTask", "mddTicketingBalanceTopupJNI", "Success", "LastBalance " + iArr2[0] + ", Report: " + ((Object) strArr[0]));
        int balance = this.lastCard.getBalance() + amount;
        int i = iArr2[0];
        if (balance != i) {   // ← validasi saldo hasil tulis vs ekspektasi
            ticketingResult.setCode(TicketingCode.ERROR_TOPUP_BALANCE);
            ticketingResult.setMessage("Result Balance Mismatch, lastcard.balance " + balance + " vs " + iArr2[0]);
            return ticketingResult;
        }
        this.lastCard.setBalance(i);
        this.lastCard.setReport(String.valueOf(strArr[0]));
        ticketingResult.setTicket(this.lastCard);
        raiseAppTrxCounter("topupBalanceCardTask", iArr);
        ticketingResult.setCode(TicketingCode.NO_ERROR);
```
> `mddTicketingBalanceTopupJNI` = **native** di `libmdd-lib.so` (bukan JNI vendor reader), tulis value block MIFARE. Deklarasi: `com/medicom/dudikov/mybanklibrary/mddMoneyLib.java:18`.

**Langkah 4 — Callback sukses → baru panggil `POST /topup-confirm`**
- `com/mdd/dolan_tablet/MainActivity.java:7879` — `onSuccessTopupBalanceCard(Ticket ticket)`
```java
public void onSuccessTopupBalanceCard(Ticket ticket) {
    ...
    MainActivity.this.showDialogSuccess("Pengisian Saldo berhasil");
    ...
    Prepaid prepaid = new Prepaid();
    prepaid.CardNumber = ticket.getCardNumber();
    prepaid.Amount = String.valueOf(ticket.getBalance() - Integer.parseInt(MainActivity.this.topupInquiryResponse.getData().getPrevBalance()));
    prepaid.ReffNo = MainActivity.this.topupInquiryResponse.getData().getApprovalCode() + " " + MainActivity.this.topupInquiryResponse.getData().getReffNo();
    ...
    prepaid.LastBalance = String.valueOf(ticket.getBalance());
    prepaid.SamReport = checkStringNull(ticket.getReport()) ? ticket.getReport() : "GENERATED," + System.currentTimeMillis() + "," + MainActivity.this.saledata.SaleNumber;
    prepaid.TransactionType = "TOPUP";
    prepaid.addPrepaid(MainActivity.this);                       // ← simpan lokal dulu
    ...
    TopupConfirmResponse topupConfirmResponse = mainActivity.mifareTicketingPresenter.topupConfirm(   // ← BARU panggil server
            ticket.getCardNumber(),
            String.valueOf(ticket.getBalance()),
            prepaid.SamReport,
            MainActivity.this.topupInquiryResponse.getData().getApprovalCode(),
            str2, "",
            MainActivity.this.saledata.SaleNumber,
            MainActivity.this.saledata.SaleNumber,
            MainActivity.this.saledata.PaymentNotes,
            MainActivity.this.goption.OutletName);
    if (MainActivity.this.topupConfirmResponse != null && MainActivity.this.topupConfirmResponse.getResponse().getCode().intValue() == 200) {
        prepaid.ConfirmTimestamp = new SimpleDateFormat("ddMMyyyyHHmmss", Locale.US).format(new Date());
        MainActivity.this.mDBAdapter.getDaortDeductPrepaid().update(prepaid);
    }
```

**Langkah 5 — Wiring ke endpoint HTTP**
- `id/mdd/mifare_mdd_lib/MifareTicketing.java:1383` — `topupConfirm(...)`
```java
public TopupConfirmResponse topupConfirm(String cardNumber, String lastBalance, String samReport, String approvalCode, String paymentMethod, String paymentProvider, String transactionId, String reffNo, String paymentNotes, String tid) {
    ...
    return this.apiUtils.prepaidTopupConfirm(new TopupConfirmRequest(cardNumber, samReport, lastBalance, paymentMethod, paymentProvider, transactionId, reffNo, approvalCode, paymentNotes, tid));
}
```
- `id/mdd/mifare_mdd_lib/services/ApiServices.java:92`
```java
@Headers({"Content-Type: application/json"})
@POST("/topup-confirm")
Call<TopupConfirmResponse> topupConfirm(@Body TopupConfirmRequest topupConfirmRequest);
```
- `id/mdd/mifare_mdd_lib/services/ApiUtils.java:389` — `prepaidTopupConfirm(TopupConfirmRequest)`
```java
public final TopupConfirmResponse prepaidTopupConfirm(TopupConfirmRequest topupConfirmRequest) {
    ...
    responseExecute = getAPIService(readHostPrepaid()).topupConfirm(topupConfirmRequest).execute();
```

### 1.2 Diagram urutan top-up

```
[1] PembayaranFragment.doGetBalanceTopup()          → baca kartu (getCardInfo)
        ↓
[2] MainActivity.doInquiryTopup()                   → POST /topup-inquiry   ★ SERVER (pertama)
        ↓  (approval_code != "0")
[3] PembayaranFragment.setPrevBalanceCardTopup()     → cek PrevBalance==0 / < balance
        ↓
[4] PembayaranFragment.doTopUpBalance()              → mifareTicketingV3.topupBalanceCard()
        ↓
[5] MifareTicketingV3.topupBalanceCardTask()        → mddTicketingBalanceTopupJNI(session, amount, ...)
        ★ TULIS VALUE BLOCK KE KARTU FISIK  ★        ← cSessionId = epoch detik
        ↓ (sukses + validasi saldo cocok)
[6] MainActivity.onSuccessTopupBalanceCard()         → Prepaid lokal + sale
        ↓
[7] MifareTicketing.topupConfirm() → ApiUtils.prepaidTopupConfirm()
        ★ POST /topup-confirm                        ★ SERVER (kedua)
```

### 1.3 Konsekuensi (penting untuk replika)

- **Kartu sudah berisi saldo baru** ketika `topup-confirm` dipanggil. Kalau `topup-confirm` gagal (timeout/offline), **saldo di kartu tetap bertambah** — dan `Prepaid` tersimpan lokal dengan `ConfirmTimestamp` kosong → dikirim ulang lewat `CloudService.SyncDataPrepaidTopupNotConfirm()` (`CloudService.java:1001`).
- Ada **dua jalur top-up confirm** yang identik (duplikasi kode):
  - `MainActivity.onSuccessTopupBalanceCard()` → `MainActivity.java:7937`
  - `PembayaranFragment.setPrevBalanceCardTopup()` → `PembayaranFragment.java:1755` (jalur saat `PrevBalance < ticket.getBalance()`, yaitu top-up lanjutan di loket)
- **Jalur `/topup-inquiry` → `/topup-confirm` di HOST PREPAID** (`readHostPrepaid()`), bukan `readHostDolan()`.

---

## 2. URUTAN PERSIS — DEDUCT / POTONG SALDO

**K Judgment kunci:** aplikasi **memotong kartu fisik DULU**, lalu server年度ellular sync menyusul **secara asinkron** (bukan blocking).

### 2.1 Alur deduct

**Langkah 1 — Baca kartu, cek saldo cukup**
- `com/mdd/dolan_tablet/Fragment/PembayaranFragment.java:4980` — `doDeduct(final Ticket ticket)`
```java
public void doDeduct(final Ticket ticket) {
    try {
        this.CURRENT_STATE = this.STATE_PAYMENT;
        new Handler().postDelayed(new Runnable() {
            @Override
            public void run() {
                ticket.setTrxReff(PembayaranFragment.this._saleData.SaleNumber);
                PembayaranFragment.this.mifareTicketingV3.deductBalanceCard(ticket, (int) PembayaranFragment.this._saleData.PriceWithTax);
            }
        }, 250L);
    } catch (Exception e) { ... }
}
```
- `com/mdd/dolan_tablet/Fragment/PembayaranFragment.java:1777` — `setPrevBalanceCardDeduct(Ticket ticket)` — guarda sebelum potong:
```java
if (this._saleData.PrevBalance == 0 || this._saleData.PrevBalance == ticket.getBalance()) {
    this._saleData.PrevBalance = ticket.getBalance();
    ...
    if (this._saleData.Total > ticket.getBalance()) {
        showDialogFailed("Saldo Tidak Mencukupi", ...);
        return;                                   // ← stop, jangan potong
    }
    ...
    doDeduct(ticket);                              // → potong kartu
    return;
}
```

**Langkah 2 — Potong saldo dari kartu fisik (native)**
- `id/mdd/mifare_mdd_lib/MifareTicketingV3.java:2018` (`deductBalanceCardTask`)
```java
this.cSessionId = (int) (new Date().getTime() / ((long) 1000));
...
this.lib.getCallback().onProcessRunnning("deductBalanceCardTask", "mddTicketingDeductJNI", Intrinsics.stringPlus("Try Deduct ", Integer.valueOf(amount)));
mddMoneyLib mddLib = this.lib.getMddLib();
...
if (!mddLib.mddTicketingDeductJNI(this.cSessionId, amount, iArr2, strArr, iArr)) {
    ticketingResult.setCode(TicketingCode.ERROR_DEDUCT_BALANCE);
    ...
}
this.lib.getCallback().onProcessRunnning("deductBalanceCardTask", "mddTicketingDeductJNI", "Success", "LastBalance " + iArr2[0] + ", Report: " + ((Object) strArr[0]));
int balance = this.lastCard.getBalance() - amount;
int i = iArr2[0];
if (balance != i) {   // ← validasi saldo hasil potong vs ekspektasi
    ticketingResult.setCode(TicketingCode.ERROR_DEDUCT_BALANCE);
    ticketingResult.setMessage("ERROR missMatchBalance After Deduct expected " + (this.lastCard.getBalance() - amount) + ", result = " + iArr2[0]);
    return ticketingResult;
}
this.lastCard.setBalance(i);
this.lastCard.setReport(String.valueOf(strArr[0]));
```
> `mddTicketingDeductJNI` = native di `libmdd-lib.so`. Deklarasi: `mddMoneyLib.java:28`.

**Langkah 3 — Catat transaksi LOKAL (belum ke server)**
- `com/mdd/dolan_tablet/MainActivity.java:7971` — `onSuccessDeductBalanceCard(Ticket ticket)`
```java
public void onSuccessDeductBalanceCard(Ticket ticket) {
    ...
    Prepaid prepaid = new Prepaid();
    prepaid.CardNumber = ticket.getCardNumber();
    prepaid.Amount = String.valueOf(Double.valueOf(MainActivity.this.saledata.Total).intValue());
    prepaid.ReffNo = str3;                       // = saledata.SaleNumber
    prepaid.DeviceTimestamp = MainActivity.this.deviceTimeStamp;
    prepaid.Mid = MainActivity.this.goption.PerusahaanID;
    prepaid.Tid = MainActivity.this.goption.OutletName.toLowerCase(Locale.ROOT).replace(" ", "-");
    prepaid.Bid = "M";
    prepaid.MifareRegDB = ticket.getRegDb();      // ← perso_reff
    prepaid.PaymentMode = 3;
    prepaid.PrevBalance = String.valueOf(ticket.getBalance() + Double.valueOf(MainActivity.this.saledata.Total).intValue());
    prepaid.LastBalance = String.valueOf(ticket.getBalance());
    prepaid.SamReport = str4;
    prepaid.TransactionType = "DEDUCT";
    prepaid.addPrepaid(MainActivity.this);       // ← SQLite lokal
}
```
- Jalur kembar di `PembayaranFragment.java:1937-1966` (`prepaid.TransactionType = "DEDUCT"; prepaid.addPrepaid(requireContext());`).

**Langkah 4 — Sync ke server (ASINKRON, via `CloudService`)**
- `com/mdd/dolan_tablet/CloudService.java:745` — `SyncData(Prepaid prepaid)`
```java
void SyncData(Prepaid prepaid) {
    ...
    Date date = new Date();
    ...
    prepaid.RequestTimestamp = simpleDateFormat.format(date);
    RestClient restClient2 = new RestClient(getApplicationContext().getSharedPreferences("base_url", 0).getString("dolan", "") + "/pos/transaction");
    restClient2.AddParam("amount", prepaid.Amount);
    restClient2.AddParam("bank_type", prepaid.Bid);
    restClient2.AddParam(str5, prepaid.Mid);        // mid
    restClient2.AddParam(str9, prepaid.Tid);        // tid
    restClient2.AddParam(str8, prepaid.CardNumber); // card_number
    restClient2.AddParam(str7, prepaid.MifareRegDB);// perso_reff
    restClient2.AddParam(str6, prepaid.DeviceTimestamp);
    restClient2.AddParam("reader_date", prepaid.DeviceTimestamp);
    restClient2.AddParam("gate_id", prepaid.Tid);
    restClient2.AddParam("raw_data", "");
    restClient2.AddParam("request_timestamp", prepaid.RequestTimestamp);
    restClient2.AddParam("sam_report", "BALANCE|" + prepaid.SamReport);
    restClient2.AddParam("prev_balance", prepaid.PrevBalance);
    restClient2.AddParam("last_balance", prepaid.LastBalance);
    restClient2.AddParam("transaction_type", "card");
    restClient2.AddParam("transaction_id", prepaid.ReffNo);
    restClient2.AddParam("username", GetOption().LoggedinUsername);
    restClient2.AddParam("outlet_id", String.valueOf(GetOption().OutletID));
    restClient2.SetRequestMethod(RestClient.RequestMethod.POST);
    String str13 = restClient2.execute("").get();
```
- Trigger: `CloudService.java:421-425` → `getPrepaidNotSync()` (query `RequestTimestamp == ""`) → `SyncDataPrepaid()` → `SyncData()`.
  ```java
  cloudService17.prepaids = cloudService17.getPrepaidNotSync();
  if (CloudService.this.prepaids != null && CloudService.this.prepaids.size() > 0) {
      cloudService18.SyncDataPrepaid(cloudService18.prepaids);
  ```
- `getPrepaidNotSync()` (`CloudService.java:2990`):
```java
public List<Prepaid> getPrepaidNotSync() {
    ...
    return daortDeductPrepaid.query(daortDeductPrepaid.queryBuilder().where().eq("RequestTimestamp", "").prepare());
```

### 2.2 Diagram urutan deduct

```
[1] PembayaranFragment.doGetBalanceDeduct()      → baca kartu (getCardInfo)
        ↓
[2] PembayaranFragment.setPrevBalanceCardDeduct() → cek "Saldo Tidak Mencukupi"
        ↓
[3] PembayaranFragment.doDeduct(ticket)           → mifareTicketingV3.deductBalanceCard()
        ↓
[4] MifareTicketingV3.deductBalanceCardTask()     → mddTicketingDeductJNI(session, amount, ...)
        ★ POTONG SALDO DARI KARTU FISIK ★
        ↓ (sukses + validasi saldo cocok)
[5] MainActivity.onSuccessDeductBalanceCard()     → Prepaid{TransactionType="DEDUCT"} → SQLite lokal
        ↓  ... (sinkron, bisa lama / offline)
[6] CloudService.getPrepaidNotSync()               → query Prepaid WHERE RequestTimestamp=""
        ↓
[7] CloudService.SyncData(prepaid)                → POST /pos/transaction   ★ SERVER (terlambat)
```

### 2.3 Catatan penting soal endpoint deduct

- **`POST /deduct`** (`ApiServices.java:44-46`, method `deductPrepaid`) **ADA** di library, tapi **TIDAK PERNAH dipanggil** dari kode aplikasi LOKET — hanya `ApiUtils.prepaidDeduct()` (`ApiUtils.java:427`) yang memakainya, dan `MifareTicketing.prepaidDeduct()` (`MifareTicketing.java:1428`) **tidak** dipanggil dari app. Verifikasi:
  ```
  $ grep -rn "deductPrepaid(" <sources> | grep -v ApiServices.java
  → hanya ApiUtils.java:431 (pemanggilan internal)
  $ grep -rn "prepaidDeduct" <sources>/com/mdd  → 0 hasil
  ```
- Endpoint yang **benar-benar dipakai** untuk deduct adalah **`POST {hostDolan}/pos/transaction`** (REST form-encoded lewat `RestClient`, bukan Retrofit) — path host **Dolan**, bukan Prepaid.
- Bentuk JSON `/deduct` (`prepaid_models.json` → `DataDeductPrepaid`) punya `card_number`, `deduct_amount`, `last_balance`, `prev_balance`, `reff_no` — konsisten dengan kontrak yang sudah ada di `docs/prepaid/Kontrak-API-Prepaid.md`.

---

## 3. ISI PACKAGE `com/decard` — BUKAN SDK KARTU TICKETING

### 3.1 Inventaris file (33 file, semua dari `classes.dex`)

Path: `.corpus/jadx_apiutils/sources/com/decard/`

```
BusinessLogic/OnPbocReadInfoListener.java
BusinessLogic/PbocPro.java
NDKMethod/BasicOper.java          (448 baris — API utama)
NDKMethod/BuildConfig.java
NDKMethod/EGovernment.java
NDKMethod/FirmwareUpgrade.java
NDKMethod/FirmwareUpgradeResultInterface.java
NDKMethod/PbocOper.java
NDKMethod/R.java
NDKMethod/SSCardDriver.java
NDKMethod/UnionpayPayment.java
driver/bluetooth/BluetoothPortManage.java
driver/bluetooth/a/a.java
driver/bluetooth/a/a/a.java
driver/bluetooth/classic/a.java
driver/bluetooth/classic/sub/BluetoothClassicManagerOptimized.java
driver/usb/UsbPortJManage.java
driver/usb/a/a.java
driver/usb/a/b.java
driver/utils/HexDump.java
driver/utils/SerialPortFinder.java
driver/utils/a.java  b.java  c.java  d.java  e.java
entitys/IDCard.java
entitys/SSCard.java
print/PrinterLogic.java
print/a.java
print/b.java
references/DCCallBack.java
references/ErrorCode.java
```

### 3.2 Wrapper API Decard — class + method

**Wrapper yang dipakai aplikasi: `com.medicom.dcard_d8_nlibrary.dcard_d8_nDriver`** (file: `com/medicom/dcard_d8_nlibrary/dcard_d8_nDriver.java`, 276 baris).

Bentuk: `public class dcard_d8_nDriver extends OrganicDriver` — ia **mengimplementasikan** antarmuka HAL reader (`com.medicom.organicdrv.HalInterface`) dan menerjemahkan setiap operasi reader ke API native Decard `BasicOper`.

| Method HAL (Loket) | Decard API (`com.decard.NDKMethod.BasicOper`) | Baris |
|:--|:--|:--|
| `initializeDriver(Context)` | `dc_setLanguageEnv(1)` + `dc_open("AUSB", ctx, "", 0)` | 155-160 |
| `deviceSN()` | `dc_getver()` | 163-166 |
| `samPowerOn(int)` | `dc_setcpu(slot)` → `dc_cpureset_hex()` | 169-172 |
| `samPowerOff(int)` | `dc_cpudown()` | 177-179 |
| `samSendApdu(int, byte[])` | `dc_cpuapduInt_hex(...)` | 182-187 |
| `clDetect(int, int[])` | `dc_reset()` → `dc_config_card(0)` → `dc_card_n_hex(1)` | 191-205 |
| `clDisconnect()` | `dc_halt()` | 208-210 |
| `clSendApdu(byte[])` | `dc_procommandInt_hex(..., 7)` | 213-218 |
| `m1Auth(byte, byte, byte[], byte[], int[])` | **`dc_load_key_hex(keyIdx, block, hexKey)` → `dc_authentication(keyIdx, block)`** | 227-231 |
| `m1ReadBlock(byte, byte[], int[])` | `dc_read_hex(block)` | 234-241 |
| `m1WriteBlock(byte, byte[], int[])` | `dc_write_hex(block, hexData)` | 244-246 |
| `m1ValueOps(int, byte, int, int[])` | `dc_increment(block, amount)` / `dc_decrement(block, amount)` | 249-257 |
| `Beep()` / `Led(byte, boolean)` | `dc_beep(50)` / `dc_ctlled(led, on)` | 260-267 |
| `close()` | `dc_exit()` | 270-272 |

Kutipan bukti (`dcard_d8_nDriver.java:227-231`):
```java
@Override
public boolean m1Auth(byte b, byte b2, byte[] bArr, byte[] bArr2, int[] iArr) throws RemoteException {
    int i = b2 == 65 ? 0 : 4;
    int i2 = b >> 2;
    return BasicOper.dc_load_key_hex(i, i2, utilsLib.ByteArrayToHexString(bArr)).startsWith("0000") && BasicOper.dc_authentication(i, i2).startsWith("0000");
}
```

Dan `dcard_d8_nDriver.java:244-246`:
```java
@Override
public boolean m1WriteBlock(byte b, byte[] bArr, int[] iArr) throws RemoteException {
    return BasicOper.dc_write_hex(b, utilsLib.ByteArrayToHexString(bArr)).startsWith("0000");
}
```

### 3.3 characterised: `com/decard` ITU APA?

**`com/decard` = SDK terminal pembayaran Decard (D8-N), BUKAN SDK ticketing MIFARE.**

Bukti:
- `NDKMethod/BasicOper.java:20` → `System.loadLibrary("dc_mobile_mate");` (ada `libdc_mobile_mate.so` di `lib/armeabi-v7a/`)
- Metode Payment: `dc_QpbocDebit` (PBOC debit), `dc_GetArqc`, `dc_InstallKbKey`, `dc_CreatDesData`, `dc_CreatSm4Data`, `dc_tripledes_hex`, `dc_CreatMacDataECB` (kartu bank/EMV)
- Metode identitas: `dc_CitizenCard`, `dc_get_i_d_raw_string`, `dc_SamAReadCardInfo` → `entitys/IDCard.java` (KTP-elektronik Indonesia), `entitys/SSCard.java` (kartu selfiesafe)
- `NDKMethod/SSCardDriver.java` → `iDoDebit`, `iReadCard`, `iChangePIN`, `iReloadPIN`, `iReadDebitRecord` (kartuwyn)
- `BusinessLogic/PbocPro.java` → `ReadPbocInfo`, `ReadPbocInfoAsyn`
- `NDKMethod/UnionpayPayment.java`, `NDKMethod/EGovernment.java`
- `print/PrinterLogic.java` — printer struk
- Transport: USB (`driver/usb/UsbPortJManage.java`, `dc_AUSB_ReqPermission`) dan Bluetooth serial (`driver/bluetooth/...`)

**Nama "D8-N"** = model terminal Decard D8-N. Driver ini adalah **backend reader alternatif** untuk kartu MIFARE ticketing — hardwareDecard berdiri sebagai *card reader* (bukan proprietary MIFARE ticketing). Aplikasi memakainya lewat `OrganicDriver` abstraction yang sama dengan reader Medicom (`readerLib`).

### 3.4 Derivasi/paparan kunci kartu di `com/decard`? → **TIDAK ADA**

Pencarian menyeluruh di `com/decard`:
```
$ grep -rniE "getMKey|\bMK\b|\bMC\b|\bWK\b|masterKey|workingKey|macKey|keyCeremony|sharedKey|deriveKey|secretKey" com/decard
→ 0 hasil
```
Satu-satunya jejak "key" di `com/decard` bersifat **operasional payment terminal**, bukan kunci ticketing:
- `BasicOper.java:341` → `public static native String dc_load_key_hex(int i, int i2, String str);` — muat kunci MIFARE ke *terminal* untuk otentikasi kartu bank (dipakai `m1Auth` di wrapper).
- `BasicOper.java:345/347` → `dc_pass_key_value(int)` / `dc_pass_key_value2(int)` — baca slot kunci terminal.
- `BasicOper.java:96/216` → `dc_InstallKbKey`, `dc_SetKbKeyID` — kunci keyboard PIN.
- `BasicOper.java:254` → `dc_changekey_ulc_hex` — ganti kunci ULC.

**Kesimpulan: tidak ada derivasi/paparan kunci kartu ticketing (MK/MC/WK) di `com/decard`.** Semua itu ada di paket **`com/medicom/dudikov/mybanklibrary`** (lihat §3.5).

### 3.5 Di mana MK/MC/WK sebenarnya hidup (bukan di com/decard)

- `com/medicom/dudikov/mybanklibrary/nativeLib.java:96` → `public native byte[] getMKey();` (native, 48 byte)
- `com/medicom/dudikov/mybanklibrary/readerLib.java:1022` → wrapper `getMKey()`
- `id/mdd/mifare_mdd_lib/MifareTicketing.java:949` — `initApiKey()` — **pemecahan 48 byte jadi MK/MC/WK**:
```java
private final void initApiKey() {
    byte[] mKey;
    readerLib readerlib = this.myReader;
    if (readerlib == null || (mKey = readerlib.getMKey()) == null) {
        return;
    }
    ApiUtils.Companion companion = ApiUtils.INSTANCE;
    String strByteArrayToHexString = utilsLib.ByteArrayToHexString(ArraysKt.sliceArray(mKey, new IntRange(0, 15)));
    byte[] bytes = strByteArrayToHexString.getBytes(Charsets.UTF_8);
    companion.setMk(new SecretKeySpec(bytes, "AES"));           // mKey[0..15]  → MK
    ...
    String strByteArrayToHexString2 = utilsLib.ByteArrayToHexString(ArraysKt.sliceArray(mKey, new IntRange(16, 31)));
    companion2.setMc(new SecretKeySpec(bytes2, "AES"));          // mKey[16..31] → MC
    ...
    String strByteArrayToHexString3 = utilsLib.ByteArrayToHexString(ArraysKt.sliceArray(mKey, new IntRange(32, 47)));
    companion3.setWk(new SecretKeySpec(bytes3, "AES"));          // mKey[32..47] → WK
    getApiUtils().initDeriveKey();
}
```
- `id/mdd/mifare_mdd_lib/services/ApiUtils.java:187` — `initDeriveKey()` — **DK turunan**:
```java
public final void initDeriveKey() {
    Companion companion = INSTANCE;
    byte[] encoded = companion.getMk().getEncoded();
    String strByteArrayToHexString = utilsLib.ByteArrayToHexString(encryptData(encoded, companion.getMc()));
    byte[] bytes = strByteArrayToHexString.getBytes(Charsets.UTF_8);
    String strByteArrayToHexString2 = utilsLib.ByteArrayToHexString(CollectionsKt.toByteArray(ArraysKt.sliceArray(encryptData(bytes, companion.getWk()), new IntRange(0, 15))));
    byte[] bytes2 = strByteArrayToHexString2.getBytes(Charsets.UTF_8);
    companion.setDk(new SecretKeySpec(bytes2, "AES"));
}
```
  Rumus: `DK = hex( AES_MK( hex( AES_WK( hex(AES_MC(MK_bytes)) ) )[0..15] )` dengan **IV = 16 byte nol**, `AES/CBC/PKCS5Padding` (`ApiUtils.java:202-212`).
- `ApiUtils.java:214` — `encryptRequest()` — payload `library/v1/*` dienkripsi DK + Base64, dan **dk dicetak ke log**:
```java
private final String encryptRequest(String strData) throws ... {
    ...
    StringBuilder sb = new StringBuilder("dk:");
    byte[] encoded = companion.getDk().getEncoded();
    logFile.d(str, sb.append(StringsKt.decodeToString(encoded)).append(" -> ").append(strData).toString());
    ...
```
- Key ceremony: `ApiServices.java:40-42` → `POST /key-ceremony` (`debugResponseRequest`), dan `MifareTicketing.java:268` `initEngine(String debugResponse)`:
```java
nativeLib nativelib = new nativeLib(this.mContext, 1);
this.myReader = new readerLib(this.mContext, true, 1);
nativelib.setRandom("0123456789AB0123456789AB");   // ⚠️ konstanta
nativelib.generateDebugCert();
readerLib readerlib = this.myReader;
if (readerlib != null) {
    readerlib.activateDebug(this.mContext, debugResponse);
}
readerLib readerlib2 = this.myReader;
if (readerlib2 != null) {
    readerlib2.enableMifareClassicBaseCard(true);
}
readerLib readerlib3 = this.myReader;
if (readerlib3 != null) {
    readerlib3.readerMddTicketingLoadKey();     // ← muat kunci kartu dari server
}
this.mddLib = new mddMoneyLib();
initApiKey();
```
- `com/medicom/dudikov/mybanklibrary/mddMoneyLib.java:62/72/76` → `mddTicketingLoadKey()`, `mddTicketingSetKey(master, working, mac)`, `mddTicketingValidateKeyJNI(key)`.
- Aktivasi kunci non-RFID: `MifareTicketing.java:873` `validateNonRFIDKey(String key)` → `mddTicketingValidateKeyJNI(key)` → `initApiKey()`.

---

## 4. `exit_reset`, `card_session`, `reff_no`, `perso_reff`

### 4.1 `exit_reset` → **TIDAK DITEMUKAN**

```
$ grep -rl "exit_reset" .corpus/           → 0 file   (seluruh korpus, termasuk .dex/.so/.xml/.json)
$ grep -rl "Exit_Reset" <sources>          → 0
$ grep -rl "ExitReset" <sources>           → 0
$ grep -rl "exitReset" <sources>           → 0
$ grep -rl "EXIT_RESET" <sources>          → 0
$ strings -a classes.dex | grep -i exit_reset   → kosong
$ strings -a classes2.dex | grep -i exit_reset  → kosong
$ grep -rl "exit_reset" lib/armeabi-v7a/*.so    → kosong (juga exitReset/ExitReset)
```

**Istilah yang paling mendekati (dan memang ada):**
- `com/decard/NDKMethod/BasicOper.java:403` → `public static native String dc_reset();`
- `com/decard/NDKMethod/BasicOper.java:405` → `public static native String dc_reset_close();`
- `com/decard/NDKMethod/BasicOper.java:292` → `public static native int dc_exit();`
- `com/decard/NDKMethod/BasicOper.java:331` → `public static native String dc_halt();`
- Pemakaian: `dcard_d8_nDriver.java:192` (`dc_reset()` di `clDetect`), `:209` (`dc_halt()` di `clDisconnect`), `:271` (`dc_exit()` di `close()`).

Tidak ada endpoint/field bernama `exit_reset`. **Hipotesis:** terms ini berasal dari proyek/server yang berbeda (bukan dari APK ini), atau dari versi SDK lain.

### 4.2 `card_session` → **TIDAK DITEMUKAN**

```
$ grep -rl "card_session" .corpus/          → 0 file
$ grep -rl "Card_Session" <sources>         → 0
$ grep -rl "cardSession" <sources>          → 0
$ grep -rl "CARD_SESSION" <sources>         → 0
$ strings -a classes.dex / classes2.dex | grep -i card_session   → kosong
$ grep -rl di seluruh lib/*.so              → kosong
```

**Yang sebenarnya ada: `cSessionId`** — 58 kemunculan di `id/mdd/mifare_mdd_lib/`. Definisi: `MifareTicketingV3.java:54` → `private int cSessionId;`

Sifat & lifecycle `cSessionId`:
- Di-set sebagai **epoch detik** (`System.currentTimeMillis()/1000`) di awal setiap operasi, 11 titik di `MifareTicketingV3.java` (952, 1035, 1261, 1602, 1706, 1828, 1932, 2018, 2143, 2292, 2396) dan 7 titik di `MifareTicketingV2.java` (786, 835, 962, 1140, 1228, 1296, 1371, 1446, 1551, 1628).
- Dipakai sebagai **timestamp transaksi** yang diteruskan ke native MIFARE, bukan "session ID" server:
  - `mddTicketingBalanceTopupJNI(this.cSessionId, amount, ...)`
  - `mddTicketingDeductJNI(this.cSessionId, amount, ...)`
  - `mddTicketingSetPerso(name, regDbBytes, this.cSessionId, hostCardExpirity, ...)`
  - `mddTicketingGateTopup(kodeGate, quantity, this.cSessionId, ...)`
  - `mddTicketingGateRedeem(gate.getKodeGate(), gate.getQuantity(), this.cSessionId, iArr)`
  - `mddTicketingGateGetQuotas(..., this.cSessionId, errorCode)`
- Dipakai juga sebagai **jam pembanding kedaluwarsa kartu**: `if (Integer.parseInt(this.lastCard.getCardExpirity()) < this.cSessionId) → ERROR_CARD_EXPIRED` (MifareTicketingV3.java:1318, 2059).

**Jadi "sesi" di sini = timestamp epoch detik per-transaksi, di-reset di awal tiap operasi.** Tidak ada konsep session persisten/login card.

### 4.3 `reff_no` → **DITEMUKAN** (field JSON, 11 model)

Definisi分散 di model:

| File | Baris | Konteks |
|:--|:--|:--|
| `id/mdd/mifare_mdd_lib/model/TopupInquiryRequest.java` | 34 | request `/topup-inquiry` |
| `id/mdd/mifare_mdd_lib/model/DataTopupInquiry.java` | 23 | response `/topup-inquiry` |
| `id/mdd/mifare_mdd_lib/model/TopupConfirmRequest.java` | 32 | request `/topup-confirm` |
| `id/mdd/mifare_mdd_lib/model/DataTopupConfirm.java` | 26 | response `/topup-confirm` |
| `id/mdd/mifare_mdd_lib/model/DeductPrepaidRequest.java` | 34 | request `/deduct` |
| `id/mdd/mifare_mdd_lib/model/DataDeductPrepaid.java` | 23 | response `/deduct` |
| `id/mdd/mifare_mdd_lib/model/RefundPrepaidRequest.java` | 37 | request `/dolan/v1/edc/refund` |
| `id/mdd/mifare_mdd_lib/model/BalanceRequest.java` | 34 | — |
| `com/mdd/mddapilib/model/cardhistory/response/DataItem.java` | 25 | riwayat kartu |
| `com/mdd/mddapilib/model/qris/QrisOrderRequest.java` | 23 | QRIS |

Semua prefixed `@SerializedName("reff_no")`.

**Asal & makna `reff_no`:**
- Dibentuk client-side: `MainActivity.java:9677` → `String str = "TOPUP" + System.currentTimeMillis();` → dikirim ke `/topup-inquiry` sebagai `reffNo`.
- Untuk deduct: `prepaid.ReffNo = str3;` (`MainActivity.java:8061`) dengan `str3 = MainActivity.this.saledata.SaleNumber;` — jadi **nomor nota penjualan** kasir.
- Untuk topup confirm: `prepaid.ReffNo = approvalCode + " " + reffNo` (`MainActivity.java:7903`) — **gabungan approval_code server + reff_no client**, dipisah spasi.
- Di `CloudService.SyncData()` (`CloudService.java:771-778`) `reff_no` dipecah lagi:
```java
if (prepaid.ReffNo.split(" ").length > 1) {
    String str12 = prepaid.ReffNo.split(" ")[0];   // approval_code
    str11 = prepaid.ReffNo.split(" ")[1];          // reff_no (sale number)
    str10 = str12;
} else {
    str10 = prepaid.ReffNo;
    str11 = prepaid.ReffNo;
}
```
- Field **`host_reff_no`** juga ada di `com/mdd/mddapilib/model/qris/QrisStatusResponse.java:30` (untuk QRIS).

### 4.4 `perso_reff` → **DITEMUKAN** (6 tempat)

| File | Baris | Peran |
|:--|:--|:--|
| `id/mdd/mifare_mdd_lib/model/TopupInquiryRequest.java` | 28 | request `/topup-inquiry` → `@SerializedName("perso_reff") private String persoReff;` |
| `com/mdd/dolan_tablet/DataClass/Prepaid.java` | 25 | field DB lokal `Prepaid.MifareRegDB` |
| `com/mdd/dolan_tablet/CloudService.java` | 767, 779, 791 | nama parameter saat POST `/pos/transaction` |
| `com/mdd/dolan_tablet/CloudService.java` | 868 | nama parameter (cabang refund) |

**=`ticket.getRegDb()` — REG DB (registration database) kartu, dibaca langsung dari kartu fisik.**

- Asal: `MifareTicketingV3.java:652-665` — `mddTicketingGetRegDbJNI(...)`:
```java
this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGetRegDbJNI", "Try mddTicketingGetRegDbJNI");
if (!mddLib.mddTicketingGetRegDbJNI(strArr, errorCode)) { ... }
...
this.lastCard.setRegDb(String.valueOf(strArr[0]));
this.lib.getCallback().onProcessRunnning(libFn, "mddTicketingGetRegDbJNI", "Success", Intrinsics.stringPlus("REG DB: ", this.lastCard.getRegDb()));
```
- Dipakai di `MainActivity.doInquiryTopup()` (`MainActivity.java:9680`) sebagai argumen terakhir `topupInquiry(...)` → parameter `persoReff` (`MifareTicketing.java:1375`).
- Dipakai di `CloudService.SyncData()` (`CloudService.java:815`): `restClient2.AddParam(str7, prepaid.MifareRegDB);` dengan `str7 = "perso_reff"`.
- Di `Prepaid.java` (data class lokal) field `MifareRegDB` di-`@SerializedName("perso_reff")`.

**Artinya: `perso_reff` = identitas personalisasi kartu (REG DB block), dibaca dari kartu, dipakai server sebagai kunci lookup transaksi.** Ini yang mengikat transaksi server ke kartu fisik tertentu.

### 4.5 Ringkasan §4

| Term | Status | Yang sebenarnya |
|:--|:--|:--|
| `exit_reset` | ❌ **TIDAK ADA** | Yang ada: `dc_reset()`, `dc_reset_close()`, `dc_exit()`, `dc_halt()` (native Decard) |
| `card_session` | ❌ **TIDAK ADA** | Yang ada: `cSessionId` (epoch detik, timestamp transaksi per operasi, di-reset tiap operasi) |
| `reff_no` | ✅ **ADA** (11 model) | Nomor referensi transaksi; topup = `"TOPUP"+epoch`/sale number; confirm = `approval_code + " " + reff_no` |
| `perso_reff` | ✅ **ADA** (6 tempat) | REG DB kartu fisik (`mddTicketingGetRegDbJNI` → `ticket.getRegDb()`), kunci lookup ke kartu |

---

## 5. APAKAH ADA ALUR "TAP KARTU DI GERBANG"? → **TIDAK**

### 5.1 Bukti: korpus ini 100% LOKET

**Satu-satunya APK di korpus:**
```
.corpus/
├── jadx_apiutils/          (hasil decompile — 8.493 .java)
├── loket_apk/              ← SATU-SATUNYA APK
│   ├── classes.dex  classes2.dex
│   ├── AndroidManifest.xml
│   └── ...
└── prepaid_models.json
```
Tidak ada `gate_apk/`, `gerbang/`, atau APK kedua.

**Manifest (hasil decode jadx):**
```
package="com.mdd.dolan_tablet"
android:versionName="2.0.54-D8-TKL"
```
Activity yang terdaftar (tanpa satu pun bernama gate):
```
com.mdd.dolan_tablet.CloudService
com.mdd.dolan_tablet.Dialog.PrintListDialog
com.mdd.dolan_tablet.Dialog.ReceiptLayoutDialog
com.mdd.dolan_tablet.DolanApp
com.mdd.dolan_tablet.FullscreenActivity
com.mdd.dolan_tablet.LauncherActivity
com.mdd.dolan_tablet.LauncherActivityAlias
com.mdd.dolan_tablet.LoginActivity
com.mdd.dolan_tablet.MainActivity
com.mdd.dolan_tablet.MasterActivity.BluebambooActivity
com.mdd.dolan_tablet.MasterActivity.DeviceListActivity
com.mdd.dolan_tablet.RegistrasiCloudActivity
com.mdd.dolan_tablet.StartupReceiver
com.mdd.dolan_tablet.WizardGuideActivity
com.mdd.dolan_tablet.util.BlueToothServicesP25
com.mdd.dolan_tablet.util.DiscoverPrinterActivity
com.mdd.dolan_tablet.util.TcpServerService
```
`grep -i "gate" AndroidManifest.xml` → **0 hasil**. Tidak ada package direktori `*gate*` di hasil decompile.

### 5.2 Tapi ADA operasi "gate" di DALAM loket — ini bukan aplikasi gerbang

Istilah "gate" di korpus merujuk pada **fitur loket untuk menjual/menulis tiket wahana tertentu ke kartu**, bukan perangkat gerbang:

- `com/mdd/dolan_tablet/Fragment/PembayaranFragment.java:4829` — `doTopupGate(boolean z, final Ticket ticket)`:
```java
public void doTopupGate(boolean z, final Ticket ticket) {
    ...
    if (!this._saleData.IsMultiMFCardAlreadyChecked) {
        final List<Gate> gateList = getGateList();     // daftar gate dari master item
        ...
        ticket.setListGate(gateList);
        ticket.setTrxReff(PembayaranFragment.this._saleData.SaleNumber);
        PembayaranFragment.this.mifareTicketingV3.topupTicket(ticket, true);
    }
```
- `id/mdd/mifare_mdd_lib/MifareTicketingV3.java` — `topupTicket` → `mddTicketingGateTopup(kodeGate, quantity, cSessionId, hostCardExtendExpirity, 1, iArr)` / `mddTicketingGateTopups(...)` — **menulis kuota tiket per-gate ke kartu**.
- `MifareTicketingV3.java` — `redeemTicket`/`redeemMultiTicket` → `mddTicketingGateRedeem(gate, quantity, cSessionId, iArr)` / `mddTicketingGateRedeems(...)` — **redeem tiket dari kartu**.
- `MainActivity.java:5468` → `this.mifareTicketingV3.redeemMultiTicket(ticket);`
- `ApiServices.java:61-65` → `POST library/v1/redeem-ticket`, `POST library/v1/card-refund`

**Jadi: kartu di-*tap* (dibaca) di loket untuk menulis/men redeem kuota tiket per wahana ("gate").** Aplikasi ini **bukan** aplikasi yang dipakai di loket berdiri di gerbang, dan **tidak** melakukan validasi tiket di gerbang (tidak ada gate barrier, tidak ada scan QR di gerbang, tidak ada `TapCardDialog`=="gate").

### 5.3 Yang TIDAK DITEMUKAN — daftar eksplisit

| Yang dicari | Status |
|:--|:--|
| APK / package aplikasi gerbang (`com.mdd.dolan_gate`, `gate`, `gerbang`) | ❌ **TIDAK ADA** — hanya `com.mdd.dolan_tablet` |
| Activity/Service/Receiver bernama "gate" di manifest | ❌ **TIDAK ADA** |
| Package direktori `*gate*` di hasil decompile | ❌ **TIDAK ADA** |
| Alur validasi tiket di gerbang (tap → cek → buka palang) | ❌ **TIDAK ADA** |
| Gate barrier / MQTT / HTTP callback buka palang | ❌ **TIDAK ADA** |
| `exit_reset`, `card_session` | ❌ **TIDAK ADA** |
| `getMKey`/MK/MC/WK/key-ceremony di `com/decard` | ❌ **TIDAK ADA** (ada di `com.medicom.dudikov.mybanklibrary`) |
| Pemanggilan `POST /deduct` dari kode aplikasi | ❌ **TIDAK ADA** (hanya definisi di library) |
| QrScanner / QR scan di gerbang | ❌ **TIDAK ADA** (ada QR redeem di loket: `MainActivity.java:8452` `qrRedeemTopupAmount`) |

**Yang DIDUKA:** `POST /pos/transaction` (deduct sync) memuat parameter `gate_id` — nilainya `prepaid.Tid` (nama outlet), **bukan** id gerbang fisik. Lihat `CloudService.java:818`.

---

## 6. FILE & METODE KUNCI — INDEX CEPAT

Semua path relatif terhadap `.corpus/jadx_apiutils/sources/`.

| Path | Method / Baris | Isi |
|:--|:--|:--|
| `com/mdd/dolan_tablet/Fragment/PembayaranFragment.java` | `doGetBalanceTopup()` :5006 | mulai alur top-up |
| " | `doTopUpBalance(Ticket)` :5011 | → tulis kartu |
| " | `setPrevBalanceCardTopup(Ticket)` :1690 | orchestrasi top-up + `topupConfirm` :1755 |
| " | `doDeduct(Ticket)` :4980 | → potong kartu |
| " | `setPrevBalanceCardDeduct(Ticket)` :1777 | cek saldo + `doDeduct` :1835 |
| " | `doTopupGate(boolean, Ticket)` :4829 | tulis tiket gate ke kartu |
| `com/mdd/dolan_tablet/MainActivity.java` | `doInquiryTopup(Ticket, boolean)` :9670 | → `POST /topup-inquiry` :9680 |
| " | `onSuccessTopupBalanceCard(Ticket)` :7879 | → `topupConfirm` :7937 |
| " | `onSuccessDeductBalanceCard(Ticket)` :7971 | catat `Prepaid` DEDUCT lokal :8072 |
| " | `initMifareLibrary()` :7401 | gating `setMEnableServerBinding(true)` |
| `com/mdd/dolan_tablet/CloudService.java` | `SyncData(Prepaid)` :745 | → `POST /pos/transaction` :809 |
| " | `getPrepaidNotSync()` :2990 | query `RequestTimestamp=""` |
| " | `SyncDataPrepaidTopupNotConfirm()` :1001 | kirim ulang topup tanpa confirm |
| `id/mdd/mifare_mdd_lib/MifareTicketingV3.java` | `topupBalanceCardTask(Ticket,int)` :1596 | `mddTicketingBalanceTopupJNI` :1656 |
| " | `deductBalanceCardTask(...)` :2018 | `mddTicketingDeductJNI` :2073 |
| " | `voidBalanceCardTask(...)` :1700 | void saldo |
| " | `raiseAppTrxCounter(String,int[])` :836 | increment counter transaksi |
| " | `cSessionId` :54 | timestamp epoch per operasi |
| `id/mdd/mifare_mdd_lib/MifareTicketing.java` | `initApiKey()` :949 | MK/MC/WK dari `getMKey()` |
| " | `initEngine(String)` :268 | setRandom→generateDebugCert→activateDebug→LoadKey→initApiKey |
| " | `topupConfirm(...)` :1383 | → `/topup-confirm` |
| " | `topupInquiry(...)` :1360 | → `/topup-inquiry` (param `persoReff`) |
| " | `prepaidDeduct(...)` :1428 | → `/deduct` (**TIDAK dipanggil app**) |
| " | `validateNonRFIDKey(String)` :873 | validasi kunci + initApiKey |
| `id/mdd/mifare_mdd_lib/services/ApiUtils.java` | `initDeriveKey()` :187 | turunan DK |
| " | `encryptData(byte[],SecretKeySpec)` :202 | AES/CBC/PKCS5, IV nol |
| " | `encryptRequest(String)` :214 |enkripsi payload + **log dk** |
| " | `prepaidTopupConfirm(...)` :389 | → `/topup-confirm` |
| " | `prepaidDeduct(...)` :427 | → `/deduct` |
| `id/mdd/mifare_mdd_lib/services/ApiServices.java` | `topupConfirm` :93 | `POST /topup-confirm` |
| " | `topupInquiry` :97 | `POST /topup-inquiry` |
| " | `deductPrepaid` :45 | `POST /deduct` |
| " | `debugResponseRequest` :41 | `POST /key-ceremony` |
| " | `libTopupBalance` :67 | `POST library/v1/topup-balance` (mode server-binding) |
| `id/mdd/mifare_mdd_lib/model/TopupInquiryRequest.java` | `perso_reff` :28 / `reff_no` :34 | |
| `id/mdd/mifare_mdd_lib/model/TopupConfirmRequest.java` | `reff_no` :32 | |
| `id/mdd/mifare_mdd_lib/model/DataDeductPrepaid.java` | `reff_no` :23 | |
| `com/medicom/dcard_d8_nlibrary/dcard_d8_nDriver.java` | `m1Auth` :227 | `dc_load_key_hex` + `dc_authentication` |
| " | `m1WriteBlock` :244 | `dc_write_hex` |
| " | `m1ValueOps` :249 | `dc_increment` / `dc_decrement` |
| " | `clDetect` :191 | `dc_reset` + `dc_config_card` + `dc_card_n_hex` |
| " | `close` :270 | `dc_exit` |
| `com/decard/NDKMethod/BasicOper.java` | :16-448 | 180+ native; `loadLibrary("dc_mobile_mate")` :20 |
| `com/decard/NDKMethod/SSCardDriver.java` | :3 | kartu bank: `iDoDebit`, `iReadCard`, `iChangePIN` |
| `com/decard/entitys/IDCard.java` | — | KTP-elektronik (`dc_SamAReadCardInfo`) |
| `com/decard/entitys/SSCard.java` | — | kartu selfiesafe |
| `com/decard/BusinessLogic/PbocPro.java` | `ReadPbocInfo` :119 | EMV/PBOC |
| `com/medicom/dudikov/mybanklibrary/nativeLib.java` | `getMKey()` :96 | 48 byte MK/MC/WK (native) |
| " | `setRandom(String)` :158 | seed 24 byte |
| `com/medicom/dudikov/mybanklibrary/readerLib.java` | `getMKey()` :1022 | wrapper |
| " | `readerMddTicketingLoadKey()` :582 | muat kunci kartu |
| " | `readerMddTicketingSetKey()` :578 | set MASTER/WORKING/MAC |
| " | `activateDebug(Context,String)` :926 | key ceremony |
| `com/medicom/dudikov/mybanklibrary/mddMoneyLib.java` | :18 `mddTicketingBalanceTopupJNI` · :28 `mddTicketingDeductJNI` · :62 `mddTicketingLoadKey` · :72 `mddTicketingSetKey` · :76 `mddTicketingValidateKeyJNI` | API native ticketing |

---

## 7. CATATAN METODOLOGIS & RISIKO

1. **Korpus awal tidak berisi `.java`.** `.corpus/jadx_apiutils/` kosong; `.corpus/loket_apk/` berisi APK mentah. Semua file `.java` di indeks di atas **baru dibuat** oleh decompile jadx (API programmatic dari `jadx-headless-mcp-0.7.1-all.jar`, JDK 17 di `~/jdk-17.0.13+11`). Sumber sudah disimpan permanen di `.corpus/jadx_apiutils/sources/` (8.493 file).
2. **Decompile punya 17 error / 65 warning** (jadx). Semua file yang dikutip (MainActivity, PembayaranFragment, MifareTicketingV3, ApiUtils, dcard_d8_nDriver) decompile **bersih** — tidak ada `throw new UnsupportedOperationException("Method not decompiled")` di jalur yang dikutip.
3. **Peringatan kebocoran kunci (terkonfirmasi di source):** `ApiUtils.encryptRequest()` (`:214-221`) menulis **`dk` (derived key) ke logfile** pada setiap request `library/v1/*`. Ini kebocoran kunci API ke storage perangkat.
4. **`setRandom("0123456789AB0123456789AB")`** konstanta di `MifareTicketing.java:274` — sesuai temuan `docs/card-engine/Arsitektur-Kunci-Reader.md` §2; konfirmasi ulang dari korpus ini.
5. **Mode server-binding tidak aktif di build ini.** `setMEnableServerBinding(true)` hanya dieksekusi bila `versionName` memuat `"-sb-"`. Build ini = `2.0.54-D8-TKL` → **tidak** mengandung `-sb-` → mode lokal (tulis kartu di perangkat) yang berlaku. Konsekuensi: **untuk build TKL ini, kartu lokal adalah sumber kebenaran saldo**, server hanya terkait lewat `/topup-inquiry` + `/topup-confirm` (topup) dan `/pos/transaction` (deduct, async).
6. **Urutan server-binding mode (untuk referensi, TIDAK aktif di build ini):** pada `MEnableServerBinding == true`, `topupBalanceCardTask` (`:1608-1632`) dan `deductBalanceCardTask` (`:2024-2048`) **tidak menulis kartu sama sekali** — mereka memanggil `ApiUtils.topUpBalance()` (`ApiUtils.java:615` → `POST library/v1/topup-balance`) dan `ApiUtils.deductBalance()` (`ApiUtils.java:678` → `POST library/v1/deduct-balance`, `ApiServices.java:55-56`), payload `SecureApiRequest(encryptRequest(json))` — Base64 AES-CBC memakai `dk`. Server yang melakukan efeknya. Ini kebalikan dari mode lokal.
7. **Tidak ada verifikasi dynamic/ runtime.** Semua temuan berasal dari analisis statis decompile. Perilaku server (apakah `/topup-confirm` idempoten, apakah ada rollback jika gagal) **tidak bisa disimpulkan** dari korpus ini.
