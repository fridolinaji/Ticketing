@extends('layouts.admin')

@section('title', $title . ' Kartu · Ticketing Wahana')
@section('heading', $title . ' Kartu')

@section('content')
{{--
    ⭐ F8.5 — Riwayat {{ $title }} kartu (ledger `card_transactions`).

    ⭐ **Read-only.** Saldo kartu hanya berubah lewat `TopupService` /
    `CardLedger` (dengan idempotency key). Halaman ini membaca ledger,
    tidak pernah menulis — supaya tak ada jalur kedua yang bisa mengubah
    saldo tanpa jejak.
--}}

<div class="space-y-6">

    {{-- ══ Ringkasan ══════════════════════════════════════════════════ --}}
    <div class="grid grid-cols-1 gap-4 md:grid-cols-3">
        <div class="rounded-lg border border-slate-200 bg-white p-5">
            <p class="text-xs uppercase tracking-wider text-slate-400">Total {{ $title }}</p>
            <p class="mt-1 text-2xl font-semibold text-slate-800">
                Rp {{ number_format($totalNominal, 0, ',', '.') }}
            </p>
        </div>
        <div class="rounded-lg border border-slate-200 bg-white p-5">
            <p class="text-xs uppercase tracking-wider text-slate-400">Jumlah Transaksi</p>
            <p class="mt-1 text-2xl font-semibold text-slate-800">{{ $count }}</p>
        </div>
        <div class="rounded-lg border border-slate-200 bg-white p-5">
            <p class="text-xs uppercase tracking-wider text-slate-400">Jenis</p>
            <p class="mt-1 text-2xl font-semibold text-slate-800">{{ $type }}</p>
            <p class="mt-1 text-xs text-slate-500">
                Menampilkan 200 transaksi terbaru.
            </p>
        </div>
    </div>

    {{-- ══ Tabel ══════════════════════════════════════════════════════ --}}
    <div class="rounded-lg border border-slate-200 bg-white p-5">
        <h2 class="text-base font-semibold text-slate-800">Riwayat {{ $title }}</h2>

        <div class="mt-4 overflow-x-auto">
            <table class="w-full text-sm">
                <thead>
                    <tr class="border-b border-slate-200 text-left text-xs uppercase tracking-wider text-slate-400">
                        <th class="py-2 pr-3">Waktu</th>
                        <th class="py-2 pr-3">Kartu</th>
                        <th class="py-2 pr-3">Terminal</th>
                        <th class="py-2 pr-3">Kode Gate</th>
                        <th class="py-2 pr-3">Nominal</th>
                        <th class="py-2 pr-3">Saldo Sebelum</th>
                        <th class="py-2 pr-3">Saldo Sesudah</th>
                        <th class="py-2">Ref</th>
                    </tr>
                </thead>
                <tbody class="divide-y divide-slate-100">
                    @forelse ($transactions as $tx)
                        <tr class="hover:bg-slate-50">
                            <td class="py-2 pr-3 text-xs text-slate-600">
                                {{ $tx->created_at?->format('d M Y H:i:s') ?? '—' }}
                            </td>
                            <td class="py-2 pr-3 font-mono text-xs text-slate-700">
                                {{ $tx->card?->card_number ?: $tx->card?->card_uid ?: '—' }}
                            </td>
                            <td class="py-2 pr-3 text-xs text-slate-600">{{ $tx->terminal_id ?? '—' }}</td>
                            <td class="py-2 pr-3 font-mono text-xs text-slate-600">{{ $tx->kode_gate ?? '—' }}</td>
                            <td class="py-2 pr-3 font-semibold text-slate-800">
                                {{ number_format($tx->amount, 0, ',', '.') }}
                            </td>
                            <td class="py-2 pr-3 text-xs text-slate-500">
                                {{ number_format($tx->prev_balance, 0, ',', '.') }}
                            </td>
                            <td class="py-2 pr-3 text-xs font-medium text-slate-700">
                                {{ number_format($tx->last_balance, 0, ',', '.') }}
                            </td>
                            <td class="py-2 font-mono text-[11px] text-slate-500">{{ $tx->reff_no ?? '—' }}</td>
                        </tr>
                    @empty
                        <tr>
                            <td colspan="8" class="py-6 text-center text-sm text-slate-500">
                                Belum ada transaksi {{ strtolower($type) }}.
                            </td>
                        </tr>
                    @endforelse
                </tbody>
            </table>
        </div>

        <p class="mt-3 text-xs text-slate-400">
            ⭐ Halaman ini read-only. Top-up dilakukanKasir di menu
            <span class="font-semibold">Loket</span> (mode kartu); refund &amp; void perlu
            persetujuan supervisor.
        </p>
    </div>
</div>
@endsection
