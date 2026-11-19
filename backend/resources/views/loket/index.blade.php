@extends('layouts.pwa')

@section('title', 'Loket · Ticketing Wahana')

@section('content')
<div x-data="loketApp" class="flex min-h-screen flex-col">

    <header class="flex flex-wrap items-center gap-3 border-b border-slate-800 bg-slate-900/60 px-4 py-3">
        <span class="rounded-lg bg-sky-500/15 px-3 py-1.5 text-sm font-bold tracking-widest text-sky-300 ring-1 ring-sky-500/40">
            LOKET
        </span>

        <label class="flex items-center gap-2 text-sm">
            <span class="text-slate-400">Terminal</span>
            <select class="rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100 focus:border-sky-500 focus:outline-none">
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

        <span class="ml-auto text-xs text-slate-500">{{ $userName }}</span>
    </header>

    <main class="grid flex-1 gap-4 p-4 lg:grid-cols-[2fr_1fr]">

        {{-- ══ PRODUK ═════════════════════════════════════════════════ --}}
        <section class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
            <h1 class="mb-1 text-sm font-semibold uppercase tracking-wider text-slate-500">Produk</h1>

            <div class="grid grid-cols-2 gap-3 sm:grid-cols-3">
                <div class="col-span-full rounded-xl border border-dashed border-slate-700 px-4 py-8 text-center">
                    <p class="text-sm font-medium text-slate-300">Daftar produk belum tersedia di endpoint web</p>
                    <p class="mt-1 text-xs text-slate-500">
                        Master produk sudah ada di server (F4.1) tetapi belum ada endpoint JSON untuk
                        dipakai halaman loket. Endpoint ini menyusul — alur transaksi loket
                        <span class="font-mono">/loket</span> sengaja tidak menampilkan keranjang palsu.
                    </p>
                </div>
            </div>
        </section>

        {{-- ══ KERANJANG ══════════════════════════════════════════════ --}}
        <aside class="flex flex-col gap-3">
            <div class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
                <h2 class="mb-2 text-sm font-semibold uppercase tracking-wider text-slate-500">Keranjang</h2>
                <p class="text-sm text-slate-500">Keranjang kosong.</p>
            </div>

            <div class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
                <h2 class="mb-2 text-sm font-semibold uppercase tracking-wider text-slate-500">Hardware</h2>
                <p class="text-xs text-slate-500">
                    Operasi hardware (baca kartu, cetak struk) dijalankan lewat bridge native di
                    <span class="font-mono">127.0.0.1:8xxx</span>.
                </p>
                <span class="mt-2 inline-block rounded-full px-3 py-1 text-xs font-medium ring-1"
                      :class="bridge.online ? 'bg-emerald-500/10 text-emerald-300 ring-emerald-500/40' : 'bg-rose-500/10 text-rose-300 ring-rose-500/40'"
                      x-text="bridge.label"></span>
            </div>
        </aside>
    </main>
</div>
@endsection
