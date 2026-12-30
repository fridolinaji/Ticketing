@extends('layouts.admin')

@section('title', 'Dashboard · Ticketing Wahana')
@section('heading', 'Dashboard')

@section('content')
{{--
    ⭐ F4.7 — Config widgetdashboard di blok `<script type="application/json">`,
    BUKAN di atribut `x-data` — `json_encode()` tidak meng-escape kutip
    struktural JSON sehingga atribut HTML jadi terpotong dan Alpine gagal
    inisialisasi (halaman tampil kosong).
--}}
<script type="application/json" id="dashboard-widgets">{!! json_encode($widgets, JSON_UNESCAPED_SLASHES | JSON_HEX_TAG | JSON_HEX_APOS | JSON_HEX_AMP | JSON_HEX_QUOT) !!}</script>

<div x-data="dashboardWidgets(JSON.parse(document.getElementById('dashboard-widgets').textContent))" class="space-y-6">

    {{-- Kartu sistem (lisensi, terminal, perangkat, antrean) --}}
    <div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
        <div class="rounded-xl border border-slate-200 bg-white p-5">
            <p class="text-xs uppercase tracking-wider text-slate-500">Lisensi</p>
            @if ($licenseStatus)
                <p class="mt-2 text-2xl font-semibold
                    {{ $licenseStatus->value === 'active' ? 'text-emerald-600' :
                       ($licenseStatus->value === 'warning' ? 'text-amber-600' :
                       ($licenseStatus->value === 'perpetual' ? 'text-sky-600' : 'text-rose-600')) }}">
                    {{ $licenseStatus->label() }}
                </p>
                <p class="mt-1 text-xs text-slate-500">
                    @if ($remainingDays === null)
                        Perpetual
                    @else
                        {{ $remainingDays }} hari tersisa
                    @endif
                </p>
            @else
                <p class="mt-2 text-2xl font-semibold text-slate-400">Belum ada</p>
            @endif
        </div>

        <div class="rounded-xl border border-slate-200 bg-white p-5">
            <p class="text-xs uppercase tracking-wider text-slate-500">Terminal</p>
            <p class="mt-2 text-2xl font-semibold">{{ $terminalCount }}</p>
            <p class="mt-1 text-xs text-slate-500">gate · pos · edc · kiosk</p>
        </div>

        <div class="rounded-xl border border-slate-200 bg-white p-5">
            <p class="text-xs uppercase tracking-wider text-slate-500">Perangkat</p>
            <p class="mt-2 text-2xl font-semibold text-slate-400">0</p>
            <p class="mt-1 text-xs text-slate-500">online / terdaftar</p>
        </div>

        <div class="rounded-xl border border-slate-200 bg-white p-5">
            <p class="text-xs uppercase tracking-wider text-slate-500">Antrean sync</p>
            <p class="mt-2 text-2xl font-semibold text-slate-400">0</p>
            <p class="mt-1 text-xs text-slate-500">menunggu sinkronisasi</p>
        </div>
    </div>

    {{-- ⭐ F4.7 — Widget laporan (9 panel dari 8 endpoint F4.2) --}}
    <div x-show="loading" class="text-sm text-slate-500">Memuat widget laporan…</div>

    <div x-show="error" x-cloak
         class="rounded-lg border border-rose-300 bg-rose-50 px-4 py-3 text-sm text-rose-900"
         x-text="error"></div>

    <template x-for="w in widgets" :key="w.slug">
        <div class="rounded-xl border border-slate-200 bg-white shadow-sm">
            <div class="flex items-center justify-between border-b border-slate-200 px-5 py-3">
                <h2 class="text-sm font-semibold text-slate-700" x-text="w.title"></h2>
                <span class="text-xs text-slate-400" x-text="w.rows.length + ' baris'"></span>
            </div>

            {{-- KPI --}}
            <div x-show="w.kind === 'kpi'" class="grid gap-4 p-5 sm:grid-cols-2 lg:grid-cols-4">
                <template x-for="kpi in w.parsed_kpis" :key="kpi.key">
                    <div>
                        <p class="text-xs uppercase tracking-wide text-slate-500" x-text="kpi.label"></p>
                        <p class="mt-1 text-2xl font-semibold" x-text="format(w.summary[kpi.key], kpi.type)"></p>
                    </div>
                </template>
            </div>

            {{-- Graf batang (CSS, tanpa library chart) --}}
            <div x-show="w.kind === 'bars'" class="space-y-2 p-5">
                <template x-for="row in w.rows" :key="row[w.barKey]">
                    <div class="flex items-center gap-3">
                        <span class="w-24 shrink-0 text-xs text-slate-500" x-text="row[w.labelKey]"></span>
                        <div class="h-4 flex-1 rounded bg-slate-100">
                            <div class="h-4 rounded bg-slate-700"
                                 :style="`width: ${barPercent(row[w.barKey], w.maxBar)}%`"></div>
                        </div>
                        <span class="w-28 shrink-0 text-right text-xs font-medium" x-text="format(row[w.barKey], w.barType)"></span>
                    </div>
                </template>
                <p x-show="w.rows.length === 0" class="py-6 text-center text-sm text-slate-400">Tidak ada data.</p>
            </div>

            {{-- Tabel ringkas — kolom diambil dari widget yang sedang tampil --}}
            <div x-show="w.kind === 'table'" class="overflow-x-auto">
                <table class="min-w-full text-sm">
                    <thead class="bg-slate-50 text-left text-xs uppercase tracking-wide text-slate-500">
                        <tr>
                            <template x-for="col in w.parsed_columns" :key="col.key">
                                <th class="px-5 py-2 whitespace-nowrap" x-text="col.label"></th>
                            </template>
                        </tr>
                    </thead>
                    <tbody class="divide-y divide-slate-100">
                        <template x-for="(row, i) in w.rows" :key="i">
                            <tr class="hover:bg-slate-50">
                                <template x-for="col in w.parsed_columns" :key="col.key">
                                    <td class="px-5 py-2 whitespace-nowrap" x-text="format(row[col.key], col.type)"></td>
                                </template>
                            </tr>
                        </template>
                        <tr x-show="w.rows.length === 0">
                            <td :colspan="w.parsed_columns.length" class="px-5 py-6 text-center text-sm text-slate-400">
                                Tidak ada data.
                            </td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </div>
    </template>
</div>
@endsection

@push('scripts')
<script nonce="{{ $cspNonce ?? '' }}">
    /**
     * ⭐ Komponen Alpine dashboard (F4.7).
     *
     * Mengambil 9 widget dari endpoint API F4.2. Widget yang tidak diizinkan
     * (403) DILEWATI — bukan ditampilkan kosong yang menyesatkan.
     */
    function dashboardWidgets(widgets) {
        return {
            widgets: widgets,
            loading: true,
            error: '',

            init() {
                this.loadAll();
            },

            async loadAll() {
                this.loading = true;
                this.error = '';

                const from = new Date();
                from.setDate(from.getDate() - 30);
                const to = new Date();
                const fmt = (d) => d.toISOString().slice(0, 10);

                // ⭐ Inisialisasi dulu — template akses `w.rows.length` SEBELUM
                //    fetch selesai; tanpa ini → "Cannot read properties of undefined".
                for (const w of this.widgets) {
                    w.rows = [];
                    w.summary = {};
                }

                for (const w of this.widgets) {
                    try {
                        const res = await fetch(w.endpoint + '?from=' + fmt(from) + '&to=' + fmt(to), {
                            headers: { 'Accept': 'application/json', 'X-Requested-With': 'XMLHttpRequest' },
                            credentials: 'same-origin',
                        });

                        // 403 = widget tidak diizinkan untuk role ini → lewati.
                        if (res.status === 403) {
                            w.rows = []; w.summary = {}; w.skipped = true;
                            continue;
                        }

                        if (!res.ok) {
                            w.error = 'HTTP ' + res.status;
                            continue;
                        }

                        const body = await res.json();
                        w.rows = body.data ?? [];
                        w.summary = body.summary ?? {};

                        // ⭐ Tentukan kolom graf batang: key numerik kedua (nilai).
                        if (w.kind === 'bars') {
                            w.labelKey = w.parsed_kpis[0]?.key ?? 'date';
                            const numeric = w.parsed_kpis.slice(1).map((k) => k.key);
                            w.barKey = numeric[0] ?? 'value';
                            w.barType = w.parsed_kpis.find((k) => k.key === w.barKey)?.type ?? 'money';
                            w.maxBar = Math.max(1, ...w.rows.map((r) => Number(r[w.barKey]) || 0));
                        }
                    } catch (e) {
                        w.error = e.message;
                    }
                }

                this.loading = false;
            },

            barPercent(value, max) {
                const n = Number(value) || 0;
                return Math.max(0, Math.min(100, (n / (max || 1)) * 100));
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
        };
    }
</script>
@endpush
