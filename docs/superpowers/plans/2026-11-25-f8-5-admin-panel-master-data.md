# Plan F8.5 — Admin Panel: Halaman Master Data + Panduan

> Tanggal: 25 Nov 2026 · Opsi **A** (disetujui Aji) · Butuh hardware: ❌ **TIDAK**
> Sumber: `Alur-Admin-Panel-Existing.md` (recon existing, 132 route) + `Plan-F8-Persiapan-Hardware.md`

## Goal

Menutup 7 menu admin yang "menggantung" (`href="#"`), lalu membuat **panduan
lengkap semua menu admin panel** (fungsi · data · aksi).

---

## 1. Diagnosis (terbukti, bukan asumsi)

`resources/views/layouts/admin.blade.php:62` — ternary hanya punya 2 cabang:

```php
href="{{ $perm === 'master.product' ? route('admin.products.import.page')
     : ($perm === 'license.view' ? route('admin.license.index') : '#') }}"
```

⇒ 7 menu jatuh ke `'#'`. Reproduksi browser: 32 link, **7 dead**.

| Menu | Existing (Dolan) | Padanan DB kita | Keputusan |
|:--|:--|:--|:--|
| Wahana | `/product-sector` (+`/product`) | `product_sectors`, `products` | **halaman baru** |
| Terminal | `/terminal` | `terminals` | **halaman baru** |
| Gate | `/terminal` + filter tipe | `terminals` bertipe `Gate` | **filter preset** → halaman Terminal |
| Top-up | `/transaction`, `/card-transaction-report` | `card_transactions` type `topup` | **halaman baru** (riwayat top-up) |
| Refund | `/topup-refund-report`, `/void-report` | `card_transactions` type `refund` | **halaman baru** (riwayat refund) |
| Device | `/terminal/terminal-user` | `device_credentials` | **halaman baru** |
| Pengaturan | `/custom-setting` | `settings` | ✅ **route sudah ada** — tinggal arahkan |

⭐ **Keputusan Terminal vs Gate** (usulan Aji, disetujui):
**1 halaman Terminal + filter tipe.** Menu "Gate" = link preset
`/admin/terminal?type=gate`. Alasan: di existing pun cuma 1 halaman dengan
filter; CRUD dobel = dua tempat harus sinksron.

---

## 2. Halaman baru (5)

| # | Route | Isi | Data |
|:-:|:--|:--|:--|
| 1 | `/admin/terminal` | CRUD terminal + filter tipe + relasi produk (gate_sectors) | `terminals`, `terminal_types`, `gate_sectors` |
| 2 | `/admin/wahana` | CRUD produk + sektor (kode_gate, kuota) + harga | `products`, `product_sectors`, `product_prices`, `product_categories` |
| 3 | `/admin/device` | Daftar device: status, terminal, sn/imei, last_seen | `device_credentials` |
| 4 | `/admin/topup` | Riwayat top-up kartu (ledger) | `card_transactions` type `topup` |
| 5 | `/admin/refund` | Riwayat refund kartu (ledger) | `card_transactions` type `refund` |

### Perbaikan sidebar
- 7 menu → href Route:: (bukan `#`)
- **Penanda menu aktif** diperbaiki: `request()->routeIs(...)` per menu (sekarang
  cuma Lisensi yang bisa aktif ⇒ Produk/Pengaturan nggak highlighted).

---

## 3. Aturan yang tidak boleh dilanggar

1. **Tenant dari SESI** — semua query difilter `merchant_id` dari user.
2. **Permission fail-closed** — halaman.master.data & friends; SuperAdmin bypass.
3. **Uang = integer** — tak ada float untuk harga/saldo.
4. **CSRF** pada semua POST.
5. **Tanpa JS required** — server-rendered (admin bukan PWA operator).
6. **Jangan sentuh** alur prepaid/`TopupService`/`CardLedger` — halaman baca ledger.
7. **Validation** — `validate()` dengan pesan Bahasa Indonesia.

---

## 4. Urutan Eksekusi (TDD)

| # | Task | Verifikasi |
|:-:|:--|:--|
| T1 | Test `AdminMasterDataTest` (route 200/403/tenant isolation) | RED→GREEN |
| T2 | `AdminTerminalController` + view `admin/terminal` | test |
| T3 | `AdminWahanaController` + view `admin/wahana` | test |
| T4 | `AdminDeviceController` + view `admin/device` | test |
| T5 | `AdminCardLedgerController` (topup + refund) + views | test |
| T6 | Sidebar: 7 href + penanda menu aktif | test browser |
| T7 | Panduan admin panel (vault + repo) | review manual |

---

## 5. Definition of Done

- [ ] 7 menu lama tidak ada yang `href="#"`
- [ ] Semua halaman ter-filter tenant (test dengan 2 tenant)
- [ ] Permission fail-closed (403 tanpa permission)
- [ ] Penanda menu aktif jalan di semua halaman
- [ ] Panduan admin panel lengkap (semua 32+ menu)
- [ ] `php artisan test` tetap hijau (596 + baru)
