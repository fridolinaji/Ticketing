@extends('layouts.pwa')

@section('title', 'Gate · Ticketing Wahana')

@section('content')
<div x-data="gateApp" class="flex min-h-screen flex-col">

    {{-- ══ HEADER ══════════════════════════════════════════════════ --}}
    <header class="flex flex-wrap items-center gap-3 border-b border-slate-800 bg-slate-900/60 px-4 py-3">
        <span class="rounded-lg bg-emerald-500/15 px-3 py-1.5 text-sm font-bold tracking-widest text-emerald-300 ring-1 ring-emerald-500/40">
            GATE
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

        <span class="rounded-full px-3 py-1 text-xs font-medium ring-1
                     {{ ($license['status'] ?? '') === 'active' ? 'bg-sky-500/10 text-sky-300 ring-sky-500/40' : 'bg-rose-500/10 text-rose-300 ring-rose-500/40' }}">
            {{ $license['label'] ?? 'Lisensi' }}
            @if (($license['days_left'] ?? null) !== null)
                · {{ $license['days_left'] }} hari
            @endif
        </span>

        {{-- ⭐ F6.13 — badge antrean offline (menunggu sinkron) --}}
        <span x-show="pendingSync > 0"
              class="rounded-full bg-amber-500/10 px-3 py-1 text-xs font-medium text-amber-300 ring-1 ring-amber-500/40"
              x-text="'Menunggu sinkron: ' + pendingSync"></span>

        {{-- ⭐ F8.4 — link ke mode gate KARTU (tab terpisah) --}}
        <a href="/gate/kartu"
           class="rounded-lg border border-emerald-500/40 px-3 py-1.5 text-xs font-semibold text-emerald-300 hover:bg-emerald-500/10">
            Mode Kartu
        </a>

        <span class="ml-auto text-xs text-slate-500">{{ $userName }}</span>
    </header>

    <main class="grid flex-1 gap-4 p-4 lg:grid-cols-2">

        {{-- ══ SCAN ═══════════════════════════════════════════════════ --}}
        <section class="flex flex-col gap-3">
            <div class="relative overflow-hidden rounded-2xl border border-slate-800 bg-slate-900">
                <video x-ref="video" playsinline muted
                       class="aspect-[4/3] w-full object-cover"></video>
                <canvas x-ref="canvas" class="hidden"></canvas>

                {{-- Bingkai scan --}}
                <div class="pointer-events-none absolute inset-0 flex items-center justify-center">
                    <div class="h-40 w-40 rounded-2xl border-2 border-emerald-400/80 shadow-[0_0_0_9999px_rgba(2,6,23,0.55)]"></div>
                </div>

                <div x-show="cameraError"
                     x-cloak
                     class="absolute inset-x-3 bottom-3 rounded-xl bg-rose-950/90 px-3 py-2 text-xs text-rose-200 ring-1 ring-rose-500/40"
                     x-text="cameraError"></div>
            </div>

            <div class="flex flex-wrap gap-2">
                <button type="button" @click="startCamera()"
                        class="rounded-lg bg-emerald-600 px-4 py-3 text-sm font-semibold text-white hover:bg-emerald-500">
                    Mulai Kamera
                </button>
                <button type="button" @click="stopCamera()"
                        class="rounded-lg border border-slate-700 px-4 py-3 text-sm font-semibold text-slate-300 hover:bg-slate-800">
                    Stop Kamera
                </button>
            </div>

            {{-- Input manual (kalau QR rusak / tiket dicetak) --}}
            <div class="flex gap-2">
                <input type="text" x-model="ticketNo" placeholder="Kode tiket, mis. TKL-2026-000123"
                       class="flex-1 rounded-lg border border-slate-700 bg-slate-900 px-3 py-3 font-mono text-sm text-slate-100 placeholder:text-slate-600 focus:border-emerald-500 focus:outline-none">
                <button type="button" @click="inquiry()"
                        :disabled="busy"
                        class="rounded-lg bg-slate-700 px-4 py-3 text-sm font-semibold text-slate-100 hover:bg-slate-600 disabled:opacity-50">
                    Validasi
                </button>
            </div>
        </section>

        {{-- ══ TIKET + AKSI ══════════════════════════════════════════ --}}
        <section class="flex flex-col gap-3">
            <div class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
                <div x-show="message"
                     x-cloak
                     class="mb-3 rounded-xl px-3 py-2 text-sm font-medium ring-1"
                     :class="{
                        'bg-emerald-500/10 text-emerald-200 ring-emerald-500/40': tone === 'ok',
                        'bg-rose-500/10 text-rose-200 ring-rose-500/40': tone === 'error',
                        'bg-sky-500/10 text-sky-200 ring-sky-500/40': tone === 'info',
                        'bg-amber-500/10 text-amber-200 ring-amber-500/40': tone === 'warn'
                     }"
                     x-text="message"></div>

                <template x-if="ticket">
                    <dl class="grid grid-cols-2 gap-y-2 text-sm">
                        <dt class="text-slate-500">Tiket</dt>
                        <dd class="font-mono text-slate-100" x-text="ticket.ticket_no || ticket.ticketNo || '—'"></dd>

                        <dt class="text-slate-500">Status</dt>
                        <dd class="text-slate-100" x-text="ticket.status || '—'"></dd>

                        <dt class="text-slate-500">Berlaku sampai</dt>
                        <dd class="text-slate-100" x-text="ticket.expired_at || ticket.expiredAt || '—'"></dd>

                        <dt class="text-slate-500">Saldo</dt>
                        <dd class="text-slate-100" x-text="ticket.balance ?? ticket.amount ?? '—'"></dd>
                    </dl>
                </template>

                <p x-show="!ticket" x-cloak class="text-sm text-slate-500">
                    Belum ada tiket yang dipilih. Arahkan kamera ke QR tiket atau ketik kodenya.
                </p>
            </div>

            <div class="grid grid-cols-2 gap-2">
                <button type="button" @click="redeem()" :disabled="busy || !ticketNo"
                        class="rounded-xl bg-amber-500 px-4 py-4 text-base font-bold text-slate-950 hover:bg-amber-400 disabled:opacity-40">
                    REDEEM
                </button>
                <button type="button" @click="openGate()"
                        class="rounded-xl bg-emerald-600 px-4 py-4 text-base font-bold text-white hover:bg-emerald-500">
                    BUKA GERBANG
                </button>
            </div>

            {{-- ══ RIWAYAT ═════════════════════════════════════════════ --}}
            <div class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
                <h2 class="mb-2 text-xs font-semibold uppercase tracking-wider text-slate-500">Riwayat terakhir</h2>
                <ol class="flex flex-col gap-1 text-sm">
                    <template x-for="(item, index) in history" :key="index">
                        <li class="flex items-center gap-2">
                            <span class="h-1.5 w-1.5 rounded-full"
                                  :class="item.ok ? 'bg-emerald-400' : 'bg-rose-400'"></span>
                            <span class="font-mono text-slate-300" x-text="item.ticket_no"></span>
                            <span class="ml-auto text-xs text-slate-500"
                                  x-text="new Date(item.at).toLocaleTimeString('id-ID')"></span>
                        </li>
                    </template>
                </ol>
                <p x-show="history.length === 0" x-cloak class="text-sm text-slate-500">Belum ada riwayat.</p>
            </div>
        </section>
    </main>
</div>
@endsection
