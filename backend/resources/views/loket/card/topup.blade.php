@extends('layouts.pwa')

@section('title', 'Top-up Kartu · Ticketing Wahana')

@section('content')
<div x-data="cardTopupApp" class="flex min-h-screen flex-col">

    <header class="flex flex-wrap items-center gap-3 border-b border-slate-800 bg-slate-900/60 px-4 py-3">
        <span class="rounded-lg bg-sky-500/15 px-3 py-1.5 text-sm font-bold tracking-widest text-sky-300 ring-1 ring-sky-500/40">
            KARTU
        </span>

        <h1 class="text-sm font-semibold text-slate-200">Top-up Kartu</h1>

        <a href="/loket"
           class="ml-auto rounded-lg border border-slate-700 px-3 py-1.5 text-xs text-slate-300 hover:border-sky-500">
            ← Kembali ke Loket
        </a>

        <span class="ml-auto text-xs text-slate-500">{{ $userName }}</span>
    </header>

    <main class="mx-auto grid w-full max-w-4xl flex-1 gap-4 p-4 lg:grid-cols-2">

        {{-- ══ CARI KARTU + NOMINAL ════════════════════════════════════ --}}
        <section class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
            <h2 class="mb-3 text-sm font-semibold uppercase tracking-wider text-slate-500">
                1 · Cari kartu
            </h2>

            <div class="flex gap-2">
                <input type="text" x-model="query" @keyup.enter="search()"
                       placeholder="Nomor kartu atau UID"
                       class="flex-1 rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 font-mono text-sm text-slate-100">
                <button type="button" @click="search()" :disabled="busy"
                        class="rounded-lg bg-slate-700 px-4 py-2 text-sm font-semibold text-slate-100 hover:bg-slate-600 disabled:opacity-50">
                    Cari
                </button>
            </div>

            {{-- Kartu ditemukan --}}
            <template x-if="card">
                <div class="mt-4 rounded-xl border border-slate-800 bg-slate-950 p-3">
                    <dl class="grid grid-cols-2 gap-y-1.5 text-sm">
                        <dt class="text-slate-500">UID</dt>
                        <dd class="font-mono text-slate-100" x-text="card.card_uid"></dd>

                        <dt class="text-slate-500">Nomor</dt>
                        <dd class="font-mono text-slate-100" x-text="card.card_number || '—'"></dd>

                        <dt class="text-slate-500">Status</dt>
                        <dd class="text-slate-100" x-text="card.status"></dd>

                        <dt class="text-slate-500">Saldo</dt>
                        <dd class="text-base font-bold text-sky-300" x-text="formatRupiah(card.balance)"></dd>
                    </dl>

                    {{-- ⭐ FASE 7 — saldo PER GATE (D1). Saldo kartu hanya
                         berlaku untuk 1 wahana, jadi kasir WAJIB tahu saldo
                         tiap wahana sebelum memilih. --}}
                    <template x-if="gateRows().length > 0">
                        <div class="mt-3 rounded-lg border border-slate-800 bg-slate-900/60 p-2">
                            <h4 class="mb-1 text-[11px] font-semibold uppercase tracking-wider text-slate-500">
                                Saldo per wahana
                            </h4>
                            <template x-for="g in gateRows()" :key="g.kode_gate">
                                <div class="flex items-center justify-between py-0.5 text-xs">
                                    <span class="text-slate-300" x-text="g.label"></span>
                                    <span class="font-mono font-semibold text-emerald-300"
                                          x-text="formatRupiah(g.balance)"></span>
                                </div>
                            </template>
                        </div>
                    </template>

                    <h3 class="mt-4 mb-2 text-xs font-semibold uppercase tracking-wider text-slate-500">
                        2 · Pilih wahana
                    </h3>

                    {{-- ⭐ O1 — top-up WAJIB memilih wahana: saldo hanya berlaku
                         untuk satu gate, jadi kasir tidak boleh top-up "generic". --}}
                    <label class="block text-sm">
                        <span class="text-slate-400">Wahana (gate)</span>
                        <select x-model="form.kode_gate"
                                class="mt-1 w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100">
                            <option value="">— pilih wahana —</option>
                            <template x-for="w in wahana" :key="w.kode_gate">
                                <option :value="w.kode_gate"
                                        x-text="w.name + ' (gate ' + w.kode_gate + ')' + (w.fee > 0 ? ' · ' + formatRupiah(w.fee) : '')"></option>
                            </template>
                        </select>
                    </label>

                    <p x-show="wahana.length === 0" x-cloak class="mt-1 text-[11px] text-amber-300">
                        Belum ada wahana terdaftar — top-up tidak bisa dilakukan.
                    </p>

                    <h3 class="mt-4 mb-2 text-xs font-semibold uppercase tracking-wider text-slate-500">
                        3 · Pilih nominal
                    </h3>

                    <div class="grid grid-cols-3 gap-2">
                        <template x-for="amount in amounts" :key="amount">
                            <button type="button" @click="form.amount = amount"
                                    :class="form.amount === amount
                                        ? 'border-sky-500 bg-sky-500/15 text-sky-200'
                                        : 'border-slate-700 bg-slate-900 text-slate-300 hover:border-sky-500/60'"
                                    class="rounded-lg border px-2 py-2 text-xs font-semibold"
                                    x-text="formatRupiah(amount)"></button>
                        </template>
                    </div>

                    <label class="mt-3 block text-sm">
                        <span class="text-slate-400">Nominal lain (Rp)</span>
                        <input type="number" x-model="form.amount" min="1000" step="1000"
                               class="mt-1 w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100">
                    </label>

                    {{-- ⭐ Fase 1: inquiry --}}
                    <button type="button" @click="inquiry()" :disabled="busy || form.amount <= 0 || !form.kode_gate"
                            class="mt-3 w-full rounded-xl border border-sky-500/40 px-4 py-3 text-sm font-bold text-sky-300 disabled:opacity-40">
                        <span x-show="!busy">Lanjut ke Konfirmasi</span>
                        <span x-show="busy" x-cloak>Memproses…</span>
                    </button>
                </div>
            </template>

            {{-- Pesan --}}
            <div x-show="message" x-cloak
                 class="mt-3 rounded-xl px-3 py-2 text-sm font-medium ring-1"
                 :class="{
                    'bg-emerald-500/10 text-emerald-200 ring-emerald-500/40': tone === 'ok',
                    'bg-rose-500/10 text-rose-200 ring-rose-500/40': tone === 'error',
                    'bg-sky-500/10 text-sky-200 ring-sky-500/40': tone === 'info',
                    'bg-amber-500/10 text-amber-200 ring-amber-500/40': tone === 'warn'
                 }"
                 x-text="message"></div>
        </section>

        {{-- ══ KONFIRMASI (FASE 2) ═════════════════════════════════════ --}}
        <section class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
            <h2 class="mb-3 text-sm font-semibold uppercase tracking-wider text-slate-500">
                4 · Konfirmasi pembayaran
            </h2>

            <template x-if="approval">
                <div>
                    <dl class="grid grid-cols-2 gap-y-2 text-sm">
                        <dt class="text-slate-500">Kartu</dt>
                        <dd class="font-mono text-slate-100" x-text="approval.card_number || approval.card_uid"></dd>

                        <dt class="text-slate-500">Nominal</dt>
                        <dd class="text-base font-bold text-sky-300" x-text="formatRupiah(approval.topup_amount)"></dd>

                        <dt class="text-slate-500">Saldo sebelum</dt>
                        <dd class="text-slate-100" x-text="formatRupiah(approval.prev_balance)"></dd>

                        <dt class="text-slate-500">Saldo sesudah</dt>
                        <dd class="font-bold text-emerald-300"
                            x-text="formatRupiah(Number(approval.prev_balance) + Number(approval.topup_amount))"></dd>

                        <dt class="text-slate-500">Gate (wahana)</dt>
                        <dd class="font-mono text-slate-100" x-text="approval.kode_gate || '—'"></dd>

                        <dt class="text-slate-500">Kode approval</dt>
                        <dd class="font-mono text-xs text-slate-400" x-text="approval.approval_code"></dd>
                    </dl>

                    <div class="mt-4 grid grid-cols-2 gap-2">
                        <button type="button" @click="cancel()"
                                class="rounded-xl border border-slate-700 px-4 py-3 text-sm font-semibold text-slate-300 hover:bg-slate-800">
                            Batal
                        </button>
                        <button type="button" @click="confirm()" :disabled="busy"
                                class="rounded-xl bg-emerald-600 px-4 py-3 text-sm font-bold text-white hover:bg-emerald-500 disabled:opacity-40">
                            <span x-show="!busy">Terima Pembayaran</span>
                            <span x-show="busy" x-cloak>Memproses…</span>
                        </button>
                    </div>

                    <p class="mt-2 text-[11px] text-slate-500">
                        Saldo baru dikreditkan setelah tombol ditekan — sebelum itu saldo belum berubah.
                    </p>
                </div>
            </template>

            <p x-show="!approval" x-cloak class="text-sm text-slate-500">
                Belum ada permintaan top-up. Cari kartu lalu pilih nominal.
            </p>

            {{-- Struk --}}
            <template x-if="receipt">
                <div class="mt-5 border-t border-slate-800 pt-4">
                    <h3 class="mb-2 text-xs font-semibold uppercase tracking-wider text-slate-500">
                        Struk
                    </h3>
                    <dl class="grid grid-cols-2 gap-y-1.5 text-sm">
                        <dt class="text-slate-500">Kartu</dt>
                        <dd class="font-mono text-slate-100" x-text="receipt.card_number || receipt.card_uid"></dd>

                        {{-- ⭐ FASE 7 — struk HARUS menyebut gate: saldo kartu
                             hanya berlaku untuk 1 wahana (D1). --}}
                        <dt class="text-slate-500">Wahana</dt>
                        <dd class="text-slate-100" x-text="wahanaName(receipt.kode_gate)"></dd>

                        <dt class="text-slate-500">Gate</dt>
                        <dd class="font-mono text-slate-100"
                            x-text="receipt.kode_gate ? ('gate ' + receipt.kode_gate) : '—'"></dd>

                        <dt class="text-slate-500">Saldo akhir</dt>
                        <dd class="font-bold text-emerald-300" x-text="formatRupiah(receipt.last_balance)"></dd>
                    </dl>
                </div>
            </template>
        </section>
    </main>
</div>
@endsection
