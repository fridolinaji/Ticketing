@extends('layouts.admin')

@section('title', $report['title'].' · Ticketing Wahana')
@section('heading', $report['title'])

@section('content')
    {{--
        ⭐ F4.7 — Halaman laporan generik.

        Data diambil dari endpoint API yang sama dengan F4.2–F4.6 (sumber
        tunggal). Halaman ini TIDAK menghitung apa pun sendiri.

        ⭐ Config disimpan di blok `<script type="application/json">`, BUKAN
        di atribut `x-data`. Alasannya: `json_encode()` TIDAK meng-escape
        kutip struktural JSON, sehingga JSON di dalam atribut HTML membuat
        atribut terpotong ("dashboardWidgets([{") → Alpine gagal inisialisasi
        dan halaman tampil kosong. `JSON_HEX_TAG` aman untuk blok script
        (mencegah `</script>` breakout).
    --}}
    <script type="application/json" id="report-config">{!! json_encode([
        'endpoint' => $report['endpoint'],
        'columns' => $columns,
        'defaultFrom' => now()->subDays(30)->format('Y-m-d'),
        'defaultTo' => now()->format('Y-m-d'),
    ], JSON_UNESCAPED_SLASHES | JSON_HEX_TAG | JSON_HEX_APOS | JSON_HEX_AMP | JSON_HEX_QUOT) !!}</script>

    <div x-data="reportPage(JSON.parse(document.getElementById('report-config').textContent))" class="space-y-4">

        {{-- Filter --}}
        <form class="rounded-lg border border-slate-200 bg-white p-4 shadow-sm"
              @submit.prevent="load(1)">
            <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-5">
                <label class="block text-xs font-medium text-slate-600">
                    Dari Tanggal
                    <input type="date" x-model="from" class="mt-1 w-full rounded border border-slate-300 px-2 py-1.5 text-sm">
                </label>
                <label class="block text-xs font-medium text-slate-600">
                    Sampai Tanggal
                    <input type="date" x-model="to" class="mt-1 w-full rounded border border-slate-300 px-2 py-1.5 text-sm">
                </label>
                <label class="block text-xs font-medium text-slate-600">
                    Outlet
                    <select x-model="outletId" class="mt-1 w-full rounded border border-slate-300 px-2 py-1.5 text-sm">
                        <option value="">Semua Outlet</option>
                        @foreach ($outlets as $outlet)
                            <option value="{{ $outlet->id }}">{{ $outlet->code }} — {{ $outlet->name }}</option>
                        @endforeach
                    </select>
                </label>
                <label class="block text-xs font-medium text-slate-600">
                    Terminal
                    <select x-model="terminalId" class="mt-1 w-full rounded border border-slate-300 px-2 py-1.5 text-sm">
                        <option value="">Semua Terminal</option>
                        @foreach ($terminals as $terminal)
                            <option value="{{ $terminal->id }}">{{ $terminal->terminal_code }}</option>
                        @endforeach
                    </select>
                </label>
                <div class="flex items-end gap-2">
                    <button type="submit"
                            class="rounded bg-slate-800 px-4 py-1.5 text-sm font-medium text-white hover:bg-slate-700">
                        Terapkan
                    </button>
                    @if ($report['export'])
                        <a :href="exportUrl" download
                           class="rounded border border-slate-300 px-3 py-1.5 text-sm font-medium text-slate-700 hover:bg-slate-50">
                            {{ $report['export']['label'] }}
                        </a>
                    @endif
                </div>
            </div>
        </form>

        {{-- Status --}}
        <div x-show="error" x-cloak
             class="rounded-lg border border-rose-300 bg-rose-50 px-4 py-3 text-sm text-rose-900"
             x-text="error"></div>

        {{-- Ringkasan --}}
        <div x-show="Object.keys(summary).length" x-cloak
             class="grid gap-3 sm:grid-cols-2 lg:grid-cols-4">
            <template x-for="(value, key) in summary" :key="key">
                <div class="rounded-lg border border-slate-200 bg-white p-3 shadow-sm">
                    <p class="text-xs uppercase tracking-wide text-slate-500" x-text="summaryLabels[key] ?? key"></p>
                    <p class="mt-1 text-lg font-semibold" x-text="format(value)"></p>
                </div>
            </template>
        </div>

        {{-- Tabel --}}
        <div class="overflow-hidden rounded-lg border border-slate-200 bg-white shadow-sm">
            <div class="flex items-center justify-between border-b border-slate-200 px-4 py-3">
                <p class="text-sm font-medium text-slate-700">
                    <span x-text="meta.total ?? 0"></span> baris
                    <span class="text-xs text-slate-400" x-show="loading">· memuat…</span>
                </p>
                <div class="flex items-center gap-2">
                    <button @click="load(page - 1)" :disabled="page <= 1 || loading"
                            class="rounded border border-slate-300 px-2 py-1 text-xs disabled:opacity-40">Sebelumnya</button>
                    <span class="text-xs text-slate-500"><span x-text="page"></span> / <span x-text="totalPages"></span></span>
                    <button @click="load(page + 1)" :disabled="page >= totalPages || loading"
                            class="rounded border border-slate-300 px-2 py-1 text-xs disabled:opacity-40">Berikutnya</button>
                </div>
            </div>

            <div class="overflow-x-auto">
                <table class="min-w-full text-sm">
                    <thead class="bg-slate-50 text-left text-xs uppercase tracking-wide text-slate-500">
                        <tr>
                            <th class="px-4 py-2">No</th>
                            @foreach ($columns as $col)
                                <th class="px-4 py-2 whitespace-nowrap">{{ $col['label'] }}</th>
                            @endforeach
                        </tr>
                    </thead>
                    <tbody class="divide-y divide-slate-100">
                        <template x-for="(row, i) in rows" :key="i">
                            <tr class="hover:bg-slate-50">
                                <td class="px-4 py-2 text-xs text-slate-400" x-text="(page - 1) * perPage + i + 1"></td>
                                @foreach ($columns as $col)
                                    <td class="px-4 py-2 whitespace-nowrap" x-text="format(row['{{ $col['key'] }}'], '{{ $col['type'] }}')"></td>
                                @endforeach
                            </tr>
                        </template>
                        <tr x-show="!loading && rows.length === 0" x-cloak>
                            <td colspan="{{ count($columns) + 1 }}" class="px-4 py-8 text-center text-sm text-slate-400">
                                Tidak ada data pada rentang/filter ini.
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </div>
    </div>
@endsection

@push('scripts')
<script nonce="{{ $cspNonce ?? '' }}">
    /**
     * ⭐ Komponen Alpine untuk halaman laporan generik.
     *
     * Formatting:
     *  - money   → rupiah tanpa desimal (uang WAJIB integer)
     *  - percent → 2 desimal
     *  - int     → pemisah ribuan
     *  - text    → apa adanya, null → "-"
     */
    function reportPage(config) {
        return {
            endpoint: config.endpoint,
            columns: config.columns,
            from: config.defaultFrom,
            to: config.defaultTo,
            outletId: '',
            terminalId: '',
            rows: [],
            summary: {},
            meta: {},
            page: 1,
            perPage: 25,
            loading: false,
            error: '',
            summaryLabels: {
                total_revenue: 'Total Pendapatan', total_sales: 'Total Penjualan',
                total_tickets: 'Total Tiket', total_visitors: 'Pengunjung',
                grand_total: 'Total', amount_total: 'Total', total_amount: 'Total',
                net_amount: 'Bersih', net_change: 'Perubahan Net', difference_total: 'Selisih',
                ticket_count: 'Jumlah Tiket', transaction_count: 'Jumlah Transaksi',
                product_count: 'Jumlah Produk', card_count: 'Jumlah Kartu',
                void_count: 'Jumlah Void', topup_total: 'Total Top-up', refund_total: 'Total Refund',
                floating_money: 'Saldo Mengambang', cash_total: 'Tunai', non_cash_total: 'Non-Tunai',
                topup_count: 'Jumlah Top-up', refund_count: 'Jumlah Refund',
                sales_total: 'Penjualan', subtotal_total: 'Subtotal', discount_total: 'Diskon',
                redeemed_count: 'Diter redeem', net_total: 'Total Bersih',
            },

            get totalPages() {
                const per = this.meta.per_page || this.perPage;
                return Math.max(1, Math.ceil((this.meta.total || 0) / per));
            },

            get exportUrl() {
                const params = this.query();
                return '{{ $report['export']['url'] ?? '' }}' + (params ? '?' + params : '');
            },

            query() {
                const params = new URLSearchParams();
                if (this.from) params.set('from', this.from);
                if (this.to) params.set('to', this.to);
                if (this.outletId) params.set('outlet_id', this.outletId);
                if (this.terminalId) params.set('terminal_id', this.terminalId);
                return params.toString();
            },

            async load(page = 1) {
                this.loading = true;
                this.error = '';

                // ⭐ query() mengembalikan STRING → buat objek URLSearchParams
                //    (kalau tidak, `params.set` bukan fungsi → halaman kosong).
                const params = new URLSearchParams(this.query());
                params.set('page', page);

                try {
                    const res = await fetch(this.endpoint + '?' + params.toString(), {
                        headers: {
                            'Accept': 'application/json',
                            'X-Requested-With': 'XMLHttpRequest',
                        },
                        credentials: 'same-origin',
                    });

                    if (res.status === 403) {
                        this.rows = []; this.summary = {}; this.meta = {};
                        this.error = 'Anda tidak memiliki akses ke laporan ini.';
                        return;
                    }

                    if (!res.ok) {
                        this.error = 'Gagal memuat laporan (HTTP ' + res.status + ').';
                        return;
                    }

                    const body = await res.json();
                    this.rows = body.data ?? [];
                    this.summary = body.summary ?? {};
                    this.meta = body.meta ?? {};
                    this.page = body.meta?.page ?? page;
                    this.perPage = body.meta?.per_page ?? this.perPage;
                } catch (e) {
                    this.error = 'Koneksi gagal: ' + e.message;
                } finally {
                    this.loading = false;
                }
            },

            format(value, type = 'text') {
                if (value === null || value === undefined || value === '') return '-';

                if (type === 'money') {
                    const n = Number(value);
                    if (Number.isNaN(n)) return '-';
                    return 'Rp ' + n.toLocaleString('id-ID');
                }

                if (type === 'percent') {
                    const n = Number(value);
                    if (Number.isNaN(n)) return '-';
                    return n.toLocaleString('id-ID', { minimumFractionDigits: 2, maximumFractionDigits: 2 }) + '%';
                }

                if (type === 'int') {
                    const n = Number(value);
                    if (Number.isNaN(n)) return '-';
                    return n.toLocaleString('id-ID');
                }

                return String(value);
            },

            init() {
                this.load(1);
            },
        };
    }
</script>
@endpush
