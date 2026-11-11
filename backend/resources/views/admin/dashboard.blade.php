@extends('layouts.admin')

@section('title', 'Dashboard · Ticketing Wahana')
@section('heading', 'Dashboard')

@section('content')
<div class="grid gap-4 sm:grid-cols-2 lg:grid-cols-4">

    {{-- Kartu lisensi --}}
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

    {{-- Kartu terminal --}}
    <div class="rounded-xl border border-slate-200 bg-white p-5">
        <p class="text-xs uppercase tracking-wider text-slate-500">Terminal</p>
        <p class="mt-2 text-2xl font-semibold">{{ $terminalCount }}</p>
        <p class="mt-1 text-xs text-slate-500">gate · pos · edc · kiosk</p>
    </div>

    {{-- Kartu perangkat --}}
    <div class="rounded-xl border border-slate-200 bg-white p-5">
        <p class="text-xs uppercase tracking-wider text-slate-500">Perangkat</p>
        <p class="mt-2 text-2xl font-semibold text-slate-400">0</p>
        <p class="mt-1 text-xs text-slate-500">online / terdaftar</p>
    </div>

    {{-- Kartu antrean --}}
    <div class="rounded-xl border border-slate-200 bg-white p-5">
        <p class="text-xs uppercase tracking-wider text-slate-500">Antrean sync</p>
        <p class="mt-2 text-2xl font-semibold text-slate-400">0</p>
        <p class="mt-1 text-xs text-slate-500">menunggu sinkronisasi</p>
    </div>
</div>

<div class="mt-6 rounded-xl border border-slate-200 bg-white p-5">
    <h2 class="text-sm font-semibold text-slate-700">Status Build</h2>
    <dl class="mt-3 grid grid-cols-[1fr_auto] gap-y-2 text-sm">
        <dt class="sr-only">Komponen</dt><dd class="sr-only">Status</dd>
        <div class="flex justify-between border-b border-slate-100 py-1.5">
            <dt class="text-slate-500">Fase</dt><dd class="font-medium">F0 — Fondasi</dd>
        </div>
        <div class="flex justify-between border-b border-slate-100 py-1.5">
            <dt class="text-slate-500">Server lokal (site)</dt><dd class="font-medium text-amber-600">Belum di-deploy</dd>
        </div>
        <div class="flex justify-between border-b border-slate-100 py-1.5">
            <dt class="text-slate-500">API Gate</dt><dd class="font-medium text-amber-600">Fase F1</dd>
        </div>
        <div class="flex justify-between border-b border-slate-100 py-1.5">
            <dt class="text-slate-500">Card engine</dt><dd class="font-medium text-amber-600">Fase F1</dd>
        </div>
    </dl>
</div>
@endsection
