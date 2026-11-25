@extends('layouts.pwa')

@section('title', 'Registrasi Kartu · Ticketing Wahana')

@section('content')
<div x-data="cardRegisterApp" class="flex min-h-screen flex-col">

    <header class="flex flex-wrap items-center gap-3 border-b border-slate-800 bg-slate-900/60 px-4 py-3">
        <span class="rounded-lg bg-sky-500/15 px-3 py-1.5 text-sm font-bold tracking-widest text-sky-300 ring-1 ring-sky-500/40">
            KARTU
        </span>

        <h1 class="text-sm font-semibold text-slate-200">Registrasi Kartu</h1>

        <a href="/loket"
           class="ml-auto rounded-lg border border-slate-700 px-3 py-1.5 text-xs text-slate-300 hover:border-sky-500">
            ← Kembali ke Loket
        </a>

        <span class="ml-auto text-xs text-slate-500">{{ $userName }}</span>
    </header>

    <main class="mx-auto grid w-full max-w-4xl flex-1 gap-4 p-4 lg:grid-cols-2">

        {{-- ══ FORM ═══════════════════════════════════════════════════ --}}
        <section class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
            <h2 class="mb-3 text-sm font-semibold uppercase tracking-wider text-slate-500">
                Data kartu
            </h2>

            <label class="block text-sm">
                <span class="text-slate-400">Nomor kartu</span>
                <input type="text" x-model="form.card_number" inputmode="numeric" placeholder="6281xxxxxxxxxxxx"
                       class="mt-1 w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 font-mono text-sm text-slate-100">
                <span class="mt-1 block text-[11px] text-slate-500">
                    Boleh kosong kalau kartu tidak bernomor cetak — UID tetap wajib.
                </span>
            </label>

            <label class="mt-3 block text-sm">
                <span class="text-slate-400">UID kartu <span class="text-rose-400">*</span></span>
                <input type="text" x-model="form.card_uid" placeholder="UID dari reader"
                       class="mt-1 w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 font-mono text-sm text-slate-100">
            </label>

            <label class="mt-3 block text-sm">
                <span class="text-slate-400">Masa berlaku</span>
                <input type="date" x-model="form.card_expirity"
                       class="mt-1 w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-slate-100">
            </label>

            <label class="mt-3 block text-sm">
                <span class="text-slate-400">Saldo awal (Rp)</span>
                <input type="number" x-model="form.balance" min="0" step="1000" placeholder="0"
                       class="mt-1 w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-2 text-sm text-slate-100">
                <span class="mt-1 block text-[11px] text-slate-500">
                    Kosongkan = 0. Saldo awal dicatat di ledger, bukan hanya di cache.
                </span>
            </label>

            <button type="button" @click="submit()" :disabled="busy || !form.card_uid"
                    class="mt-4 w-full rounded-xl bg-sky-500 px-4 py-3 text-sm font-bold text-slate-950 disabled:opacity-40">
                <span x-show="!busy">Daftarkan Kartu</span>
                <span x-show="busy" x-cloak>Menyimpan…</span>
            </button>

            {{-- Pesan --}}
            <div x-show="message" x-cloak
                 class="mt-3 rounded-xl px-3 py-2 text-sm font-medium ring-1"
                 :class="{
                    'bg-emerald-500/10 text-emerald-200 ring-emerald-500/40': tone === 'ok',
                    'bg-rose-500/10 text-rose-200 ring-rose-500/40': tone === 'error',
                    'bg-sky-500/10 text-sky-200 ring-sky-500/40': tone === 'info'
                 }"
                 x-text="message"></div>
        </section>

        {{-- ══ HASIL ═══════════════════════════════════════════════════ --}}
        <section class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
            <h2 class="mb-3 text-sm font-semibold uppercase tracking-wider text-slate-500">
                Kartu terdaftar
            </h2>

            <template x-if="registered">
                <dl class="grid grid-cols-2 gap-y-2 text-sm">
                    <dt class="text-slate-500">Nomor</dt>
                    <dd class="font-mono text-slate-100" x-text="registered.card_number || '—'"></dd>

                    <dt class="text-slate-500">UID</dt>
                    <dd class="font-mono text-slate-100" x-text="registered.card_uid"></dd>

                    <dt class="text-slate-500">Status</dt>
                    <dd>
                        <span class="rounded-full bg-emerald-500/10 px-2 py-0.5 text-xs text-emerald-300 ring-1 ring-emerald-500/40"
                              x-text="registered.status"></span>
                    </dd>

                    <dt class="text-slate-500">Saldo</dt>
                    <dd class="font-bold text-sky-300" x-text="formatRupiah(registered.balance)"></dd>

                    <dt class="text-slate-500">Terdaftar</dt>
                    <dd class="text-slate-100" x-text="registered.registered_at"></dd>
                </dl>
            </template>

            <p x-show="!registered" x-cloak class="text-sm text-slate-500">
                Belum ada kartu yang didaftarkan pada sesi ini.
            </p>

            {{-- Daftar kartu tenant --}}
            <div class="mt-5 border-t border-slate-800 pt-4">
                <div class="mb-2 flex items-center justify-between">
                    <h3 class="text-xs font-semibold uppercase tracking-wider text-slate-500">
                        Kartu tenant
                    </h3>
                    <button type="button" @click="loadCards()"
                            class="rounded-lg border border-slate-700 px-2.5 py-1 text-[11px] text-slate-300 hover:border-sky-500">
                        Muat ulang
                    </button>
                </div>

                <p x-show="cards.length === 0" x-cloak class="text-sm text-slate-500">
                    Belum ada kartu terdaftar.
                </p>

                <ul class="space-y-1.5">
                    <template x-for="card in cards" :key="card.card_id">
                        <li class="flex items-center gap-2 rounded-lg border border-slate-800 bg-slate-950 px-3 py-2 text-sm">
                            <span class="font-mono text-xs text-slate-300" x-text="card.card_uid"></span>
                            <span class="ml-auto text-xs font-semibold text-sky-300"
                                  x-text="formatRupiah(card.balance)"></span>
                        </li>
                    </template>
                </ul>
            </div>
        </section>
    </main>
</div>
@endsection
