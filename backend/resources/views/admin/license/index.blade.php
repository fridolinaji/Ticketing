@extends('layouts.admin')

@section('title', 'Lisensi')
@section('heading', 'Lisensi')

@section('content')
    {{--
        ⭐ F5.8 — Panel operasional lisensi bulanan flat.

        ⭐ Config di blok `<script type="application/json">`, BUKAN di atribut `x-data`:
        `json_encode()` tidak meng-escape kutip struktural JSON → atribut HTML terpotong
        → Alpine gagal inisialisasi → halaman kosong tanpa error (bug F4.7).
    --}}
    <script type="application/json" id="license-config">{!! json_encode([
        'statusEndpoint'     => '/api/license/status',
        'activationsEndpoint' => '/api/license/activations',
        'eventsEndpoint'     => '/api/license/events',
        'activateEndpoint'   => '/api/license/activate',
        'renewEndpoint'      => '/api/license/renew-request',
        'cloudEndpoint'      => '/api/license/cloud-status',
        'revokeEndpoint'     => '/api/license/activations/{id}/revoke',
        'restoreEndpoint'    => '/api/license/activations/{id}/restore',
    ], JSON_UNESCAPED_SLASHES | JSON_HEX_TAG | JSON_HEX_APOS | JSON_HEX_AMP | JSON_HEX_QUOT) !!}</script>

    <div x-data="licensePanel(JSON.parse(document.getElementById('license-config').textContent))" class="space-y-6">

        {{-- Status lisensi --}}
        <div class="rounded-lg border border-slate-200 bg-white p-5">
            <div class="flex items-start justify-between gap-4">
                <div>
                    <h1 class="text-lg font-semibold text-slate-800">Lisensi</h1>
                    <p class="text-sm text-slate-500">Lisensi durasi bulanan flat — berlaku untuk seluruh wahana & outlet.</p>
                </div>
                <span x-show="status.status"
                      class="rounded-full px-3 py-1 text-xs font-semibold"
                      :class="{
                          'bg-emerald-100 text-emerald-800': status.status === 'active',
                          'bg-amber-100 text-amber-800': status.status === 'warning',
                          'bg-red-100 text-red-800': status.status === 'expired' || status.status === 'locked',
                          'bg-slate-100 text-slate-700': !['active','warning','expired','locked'].includes(status.status)
                      }"
                      x-text="status.label || status.status || '-'"></span>
            </div>

            <div class="mt-4 grid grid-cols-2 gap-4 md:grid-cols-4">
                <div>
                    <p class="text-xs uppercase tracking-wider text-slate-400">Periode</p>
                    <p class="text-lg font-semibold text-slate-800" x-text="status.period || '-'"></p>
                </div>
                <div>
                    <p class="text-xs uppercase tracking-wider text-slate-400">Berlaku sampai</p>
                    <p class="text-lg font-semibold text-slate-800" x-text="formatDate(status.not_after)"></p>
                </div>
                <div>
                    <p class="text-xs uppercase tracking-wider text-slate-400">Sisa hari</p>
                    <p class="text-lg font-semibold text-slate-800" x-text="status.remaining_days ?? '-'"></p>
                </div>
                <div>
                    <p class="text-xs uppercase tracking-wider text-slate-400">Perangkat aktif</p>
                    <p class="text-lg font-semibold text-slate-800" x-text="activations.length"></p>
                </div>
            </div>

            <p x-show="error" x-cloak class="mt-4 rounded bg-red-50 px-3 py-2 text-sm text-red-700" x-text="error"></p>
        </div>

        {{-- Aksi: redeem kode manual (jalur cadangan saat cloud tidak terjangkau) --}}
        <div class="rounded-lg border border-slate-200 bg-white p-5">
            <h2 class="text-sm font-semibold uppercase tracking-wider text-slate-500">Aktivasi</h2>

            <form class="mt-3 grid gap-3 md:grid-cols-3" @submit.prevent="redeem()">
                <div class="md:col-span-2">
                    <label class="block text-xs font-medium text-slate-600" for="code">Kode aktivasi</label>
                    <input id="code" name="code" type="text" x-model="code" autocomplete="off"
                           placeholder="LIC1.…"
                           class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none" />
                </div>
                <div>
                    <label class="block text-xs font-medium text-slate-600" for="device_id">Device ID (opsional)</label>
                    <input id="device_id" name="device_id" type="text" x-model="deviceId"
                           placeholder="gate-01"
                           class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm focus:border-indigo-500 focus:outline-none" />
                </div>
                <div class="flex items-center gap-3 md:col-span-3">
                    <button type="submit" :disabled="busy"
                            class="rounded bg-indigo-600 px-4 py-2 text-sm font-medium text-white hover:bg-indigo-700 disabled:opacity-50">
                        Redeem kode
                    </button>
                    <button type="button" @click="requestRenewal()" :disabled="busy"
                            class="rounded border border-slate-300 px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 disabled:opacity-50">
                        Minta perpanjangan
                    </button>
                    <button type="button" @click="testCloud()" :disabled="busy"
                            class="rounded border border-slate-300 px-4 py-2 text-sm font-medium text-slate-700 hover:bg-slate-50 disabled:opacity-50">
                        Test koneksi cloud
                    </button>
                    <span x-show="notice" x-cloak class="text-sm text-emerald-700" x-text="notice"></span>
                </div>
            </form>

            {{-- Status koneksi cloud — gagal ≠ fatal, panel tetap hidup --}}
            <p x-show="cloudStatus" x-cloak class="mt-3 text-xs text-slate-500"
               x-text="'Cloud: ' + cloudStatus"></p>
        </div>

        {{-- Perangkat --}}
        <div class="rounded-lg border border-slate-200 bg-white p-5">
            <div class="flex items-center justify-between">
                <h2 class="text-sm font-semibold uppercase tracking-wider text-slate-500">Perangkat aktif</h2>
                <button type="button" @click="load()" class="text-xs text-indigo-600 hover:underline">Perbarui</button>
            </div>

            <div class="mt-3 overflow-x-auto">
                <table class="min-w-full text-sm">
                    <thead class="border-b border-slate-200 text-left text-xs uppercase tracking-wider text-slate-400">
                        <tr>
                            <th class="py-2 pr-4">Device</th>
                            <th class="py-2 pr-4">IMEI</th>
                            <th class="py-2 pr-4">HW Fingerprint</th>
                            <th class="py-2 pr-4">Terakhir Seen</th>
                            <th class="py-2 pr-4">Status</th>
                            <th class="py-2 pr-4">Aksi</th>
                        </tr>
                    </thead>
                    <tbody>
                        <template x-for="a in activations" :key="a.id">
                            <tr class="border-b border-slate-100">
                                <td class="py-2 pr-4 font-medium text-slate-700" x-text="a.device_id || '-'"></td>
                                <td class="py-2 pr-4 text-slate-500" x-text="a.imei || '-'"></td>
                                <td class="py-2 pr-4 text-slate-500" x-text="a.hw_fingerprint || '-'"></td>
                                <td class="py-2 pr-4 text-slate-500" x-text="formatDateTime(a.last_seen_at)"></td>
                                <td class="py-2 pr-4">
                                    <span class="rounded px-2 py-0.5 text-xs"
                                          :class="a.revoked_at ? 'bg-red-100 text-red-700' : 'bg-emerald-100 text-emerald-800'"
                                          x-text="a.revoked_at ? 'Dicabut' : 'Aktif'"></span>
                                </td>
                                <td class="py-2 pr-4">
                                    <button type="button" @click="toggleActivation(a)" :disabled="busy"
                                            class="rounded border px-2 py-1 text-xs disabled:opacity-50"
                                            :class="a.revoked_at
                                                ? 'border-emerald-300 text-emerald-700 hover:bg-emerald-50'
                                                : 'border-red-300 text-red-700 hover:bg-red-50'"
                                            x-text="a.revoked_at ? 'Pulihkan' : 'Cabut'"></button>
                                </td>
                            </tr>
                        </template>
                        <tr x-show="!loading && activations.length === 0">
                            <td colspan="6" class="py-3 text-center text-slate-400">Belum ada perangkat teraktivasi.</td>
                        </tr>
                    </tbody>
                </table>
            </div>
        </div>

        {{-- Riwayat event --}}
        <div class="rounded-lg border border-slate-200 bg-white p-5">
            <h2 class="text-sm font-semibold uppercase tracking-wider text-slate-500">Riwayat event</h2>

            <div class="mt-3 overflow-x-auto">
                <table class="min-w-full text-sm">
                    <thead class="border-b border-slate-200 text-left text-xs uppercase tracking-wider text-slate-400">
                        <tr>
                            <th class="py-2 pr-4">Waktu</th>
                            <th class="py-2 pr-4">Jenis</th>
                            <th class="py-2 pr-4">Sumber</th>
                            <th class="py-2 pr-4">Detail</th>
                        </tr>
                    </thead>
                    <tbody>
                        <template x-for="e in events" :key="e.id">
                            <tr class="border-b border-slate-100">
                                <td class="py-2 pr-4 text-slate-500" x-text="formatDateTime(e.created_at)"></td>
                                <td class="py-2 pr-4 font-medium text-slate-700" x-text="e.event_type"></td>
                                <td class="py-2 pr-4 text-slate-500" x-text="e.source || '-'"></td>
                                <td class="py-2 pr-4 text-slate-500" x-text="detailText(e.detail)"></td>
                            </tr>
                        </template>
                        <tr x-show="!loading && events.length === 0">
                            <td colspan="4" class="py-3 text-center text-slate-400">Belum ada event.</td>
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
     * ⭐ Komponen Alpine panel lisensi (F5.8).
     *
     * Semua angka berasal dari endpoint API lisensi — komponen ini TIDAK
     * menghitung apa pun sendiri.
     */
    function licensePanel(config) {
        return {
            config: config,
            status: {},
            activations: [],
            events: [],
            loading: true,
            busy: false,
            error: '',
            notice: '',
            code: '',
            deviceId: '',
            cloudStatus: '',

            init() {
                this.load();
            },

            async load() {
                this.loading = true;
                this.error = '';

                // ⭐ Inisialisasi dulu — template akses `activations.length` sebelum
                //    fetch selesai; tanpa ini → "Cannot read properties of undefined".
                this.activations = [];
                this.events = [];

                try {
                    const [statusRes, actRes, evRes] = await Promise.all([
                        this.fetchJson(this.config.statusEndpoint),
                        this.fetchJson(this.config.activationsEndpoint),
                        this.fetchJson(this.config.eventsEndpoint),
                    ]);

                    this.status = statusRes.data ?? {};
                    this.activations = actRes.data ?? [];
                    this.events = evRes.data ?? [];
                } catch (e) {
                    this.error = e.message;
                }

                this.loading = false;
            },

            async fetchJson(url, options = {}) {
                const res = await fetch(url, {
                    headers: { 'Accept': 'application/json', 'X-Requested-With': 'XMLHttpRequest' },
                    credentials: 'same-origin',
                    ...options,
                });

                const body = await res.json().catch(() => ({}));

                if (!res.ok) {
                    throw new Error(body.response?.message ?? ('HTTP ' + res.status));
                }

                return body;
            },

            /**
             * ⭐ POST ke endpoint session-auth WAJIB membawa token CSRF
             * (dari meta tag) — tanpa ini Laravel menjawab 419.
             */
            csrfHeaders() {
                const meta = document.querySelector('meta[name="csrf-token"]');
                return {
                    'Content-Type': 'application/json',
                    'Accept': 'application/json',
                    'X-Requested-With': 'XMLHttpRequest',
                    'X-CSRF-TOKEN': meta ? meta.getAttribute('content') : '',
                };
            },

            /**
             * ⭐ Cabut / pulihkan aktivasi perangkat.
             * Perangkat yang dicabut tidak lagi bisa heartbeat.
             */
            async toggleActivation(activation) {
                this.busy = true;
                this.error = '';
                this.notice = '';

                const template = activation.revoked_at ? this.config.restoreEndpoint : this.config.revokeEndpoint;
                const url = template.replace('{id}', encodeURIComponent(activation.id));

                try {
                    const body = await this.fetchJson(url, {
                        method: 'POST',
                        headers: this.csrfHeaders(),
                        body: JSON.stringify({}),
                    });

                    this.notice = body.response?.message ?? 'Status perangkat diperbarui.';
                    await this.load();
                } catch (e) {
                    this.error = e.message;
                }

                this.busy = false;
            },

            async redeem() {
                this.busy = true;
                this.error = '';
                this.notice = '';

                try {
                    const body = await this.fetchJson(this.config.activateEndpoint, {
                        method: 'POST',
                        headers: this.csrfHeaders(),
                        body: JSON.stringify({ code: this.code, device_id: this.deviceId || null }),
                    });

                    this.notice = body.response?.message ?? 'Kode aktivasi berhasil diredeem.';
                    this.code = '';
                    await this.load();
                } catch (e) {
                    this.error = e.message;
                }

                this.busy = false;
            },

            async requestRenewal() {
                this.busy = true;
                this.error = '';
                this.notice = '';

                try {
                    const body = await this.fetchJson(this.config.renewEndpoint, {
                        method: 'POST',
                        headers: this.csrfHeaders(),
                        body: JSON.stringify({}),
                    });

                    this.notice = body.response?.message ?? 'Permintaan perpanjangan tercatat.';
                    await this.load();
                } catch (e) {
                    this.error = e.message;
                }

                this.busy = false;
            },

            /**
             * ⭐ Test koneksi cloud. Endpoint ini SELALU 200 — status `offline`
             * dilaporkan di body, jadi kegagalan cloud tidak mematikan panel.
             */
            async testCloud() {
                this.busy = true;
                this.error = '';
                this.notice = '';

                try {
                    const body = await this.fetchJson(this.config.cloudEndpoint);
                    this.cloudStatus = body.data?.status ?? 'offline';
                    this.notice = body.response?.message ?? 'Status cloud: ' + this.cloudStatus;
                } catch (e) {
                    this.error = e.message;
                    this.cloudStatus = 'offline';
                }

                this.busy = false;
            },

            formatDate(value) {
                if (!value) return '-';
                const d = new Date(value);
                if (Number.isNaN(d.getTime())) return String(value);
                return d.toLocaleDateString('id-ID', { day: '2-digit', month: 'short', year: 'numeric' });
            },

            formatDateTime(value) {
                if (!value) return '-';
                const d = new Date(value);
                if (Number.isNaN(d.getTime())) return String(value);
                return d.toLocaleString('id-ID', { day: '2-digit', month: 'short', year: 'numeric', hour: '2-digit', minute: '2-digit' });
            },

            detailText(detail) {
                if (!detail) return '-';
                if (typeof detail === 'string') return detail;
                return Object.entries(detail).map(([k, v]) => k + '=' + v).join(', ');
            },
        };
    }
</script>
@endpush
