@extends('layouts.pwa')

@section('title', 'Gate · Mode Kartu · Ticketing Wahana')

@section('content')
{{--
    ⭐ F8.4 — Layar "Gate mode kartu" (tab terpisah dari mode tiket).

    ⭐ Alur dijaga `card-gate-flow.js` (modul murni, diuji `node --test`):
        inquiry → deduct → barrier → (rollback kalau barrier gagal)
    ⇒ palang TIDAK PERNAH dibuka sebelum potong saldo sukses.
--}}
<div x-data="cardGateApp" class="flex min-h-screen flex-col">

    <header class="flex flex-wrap items-center gap-3 border-b border-slate-800 bg-slate-900/60 px-4 py-3">
        <span class="rounded-lg bg-emerald-500/15 px-3 py-1.5 text-sm font-bold tracking-widest text-emerald-300 ring-1 ring-emerald-500/40">
            GATE · KARTU
        </span>

        <label class="flex items-center gap-2 text-sm">
            <span class="text-slate-400">Terminal</span>
            <select x-model="terminal"
                    class="rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100 focus:border-emerald-500 focus:outline-none">
                <option value="">— pilih —</option>
                @foreach ($terminals as $terminal)
                    <option value="{{ $terminal->terminal_code }}">
                        {{ $terminal->terminal_code }}{{ $terminal->name ? ' · '.$terminal->name : '' }}
                    </option>
                @endforeach
            </select>
        </label>

        <span class="rounded-full px-3 py-1 text-xs font-medium ring-1"
              :class="bridge.online ? 'bg-emerald-500/10 text-emerald-300 ring-emerald-500/40' : 'bg-rose-500/10 text-rose-300 ring-rose-500/40'"
              x-text="bridge.label"></span>

        <a href="/gate"
           class="ml-auto rounded-lg border border-slate-700 px-3 py-1.5 text-xs text-slate-300 hover:border-emerald-500">
            ← Mode Tiket
        </a>

        <span class="ml-auto text-xs text-slate-500">{{ $userName }}</span>
    </header>

    <main class="mx-auto grid w-full max-w-4xl flex-1 gap-4 p-4 lg:grid-cols-2">

        {{-- ══ TAP KARTU ═══════════════════════════════════════════════ --}}
        <section class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
            <h2 class="mb-3 text-sm font-semibold uppercase tracking-wider text-slate-500">
                Tap kartu
            </h2>

            <label class="block text-sm">
                <span class="text-slate-400">UID / nomor kartu</span>
                <input type="text" x-model="cardInput" @keyup.enter="readCard()"
                       placeholder="Tap atau ketik UID kartu"
                       class="mt-1 w-full rounded-lg border border-slate-700 bg-slate-950 px-3 py-3 font-mono text-sm text-slate-100">
            </label>

            <button type="button" @click="readCard()" :disabled="busy || !terminal || !cardInput"
                    class="mt-3 w-full rounded-xl border border-emerald-500/40 px-4 py-3 text-sm font-bold text-emerald-300 disabled:opacity-40">
                <span x-show="!busy">Baca Kartu</span>
                <span x-show="busy" x-cloak>Memproses…</span>
            </button>

            {{-- Ringkasan saldo --}}
            <template x-if="info">
                <dl class="mt-4 grid grid-cols-2 gap-y-2 rounded-xl border border-slate-800 bg-slate-950 p-3 text-sm">
                    <dt class="text-slate-500">Kartu</dt>
                    <dd class="font-mono text-slate-100" x-text="info.card_uid"></dd>

                    <dt class="text-slate-500">Saldo sebelum</dt>
                    <dd class="text-base font-bold text-sky-300" x-text="formatRupiah(info.balance_before)"></dd>

                    <dt class="text-slate-500">Biaya</dt>
                    <dd class="text-base font-bold text-amber-300" x-text="formatRupiah(info.fee)"></dd>

                    <dt class="text-slate-500">Saldo sesudah</dt>
                    <dd class="text-base font-bold"
                        :class="info.sufficient ? 'text-emerald-300' : 'text-rose-300'"
                        x-text="formatRupiah(info.balance_after)"></dd>
                </dl>
            </template>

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

        {{-- ══ AKSI ════════════════════════════════════════════════════ --}}
        <section class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
            <h2 class="mb-3 text-sm font-semibold uppercase tracking-wider text-slate-500">
                Aksi
            </h2>

            {{-- ⭐ Tombol ini memanggil orchestrator card-gate-flow.js:
                 potong dulu (server), baru buka palang (bridge).
                 Kalau palang gagal ⇒ rollback otomatis. --}}
            <button type="button" @click="tapAndOpen()" :disabled="busy || !info || !info.sufficient"
                    class="w-full rounded-xl bg-emerald-600 px-4 py-4 text-base font-bold text-white hover:bg-emerald-500 disabled:opacity-40">
                <span x-show="!busy">Potong &amp; Buka Gerbang</span>
                <span x-show="busy" x-cloak>Memproses…</span>
            </button>

            <p x-show="info && !info.sufficient" x-cloak
               class="mt-2 rounded-xl bg-rose-950/60 px-3 py-2 text-xs text-rose-200 ring-1 ring-rose-500/40">
                ⭐ Saldo tidak cukup — gerbang TIDAK akan dibuka.
            </p>

            {{-- Jejak langkah --}}
            <div class="mt-5 border-t border-slate-800 pt-4">
                <h3 class="mb-2 text-xs font-semibold uppercase tracking-wider text-slate-500">
                    Jejak alur
                </h3>

                <p x-show="steps.length === 0" x-cloak class="text-sm text-slate-500">
                    Belum ada tap kartu.
                </p>

                <ol class="space-y-1">
                    <template x-for="(step, index) in steps" :key="index">
                        <li class="flex items-center gap-2 text-sm">
                            <span class="h-1.5 w-1.5 rounded-full"
                                  :class="step.ok ? 'bg-emerald-400' : 'bg-rose-400'"></span>
                            <span class="text-slate-300" x-text="stepLabel(step.name)"></span>
                            <span class="ml-auto font-mono text-[11px] text-slate-500"
                                  x-text="step.code ? 'kode ' + step.code : ''"></span>
                        </li>
                    </template>
                </ol>
            </div>

            {{-- Riwayat --}}
            <div class="mt-5 border-t border-slate-800 pt-4">
                <h3 class="mb-2 text-xs font-semibold uppercase tracking-wider text-slate-500">
                    Riwayat terakhir
                </h3>

                <p x-show="history.length === 0" x-cloak class="text-sm text-slate-500">
                    Belum ada riwayat.
                </p>

                <ol class="space-y-1">
                    <template x-for="(item, index) in history" :key="index">
                        <li class="flex items-center gap-2 text-sm">
                            <span class="h-1.5 w-1.5 rounded-full"
                                  :class="item.ok ? 'bg-emerald-400' : 'bg-rose-400'"></span>
                            <span class="font-mono text-xs text-slate-300" x-text="item.card_uid"></span>
                            <span class="ml-auto text-xs text-slate-500"
                                  x-text="formatRupiah(item.balance_after ?? 0)"></span>
                        </li>
                    </template>
                </ol>
            </div>
        </section>
    </main>
</div>
@endsection
