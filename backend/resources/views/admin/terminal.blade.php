@extends('layouts.admin')

@section('title', 'Terminal & Gate · Ticketing Wahana')
@section('heading', 'Terminal & Gate')

@section('content')
{{--
    ⭐ F8.5 — Master data Terminal.

    ⭐ **Terminal & Gate satu halaman** — Gate = terminal bertipe `Gate`.
    Menu "Gate" di sidebar = link preset `?type=gate` (filter), bukan
    halaman terpisah. Ini mengikuti pola sistem existing (Dolan) yang juga
    cuma punya `/terminal` + filter tipe.

    Server-rendered, tanpa JS wajib — admin bukan PWA operator.
--}}

<div class="space-y-6">

    {{-- ══ Filter tipe ═════════════════════════════════════════════ --}}
    <div class="rounded-lg border border-slate-200 bg-white p-4">
        <div class="flex flex-wrap items-center gap-2">
            <span class="text-xs uppercase tracking-wider text-slate-400">Filter tipe</span>

            <a href="{{ route('admin.terminal.index') }}"
               class="rounded-lg border px-3 py-1.5 text-xs font-semibold
                      {{ $typeFilter === null ? 'border-slate-800 bg-slate-800 text-white' : 'border-slate-300 text-slate-600 hover:bg-slate-50' }}">
                Semua
            </a>

            @foreach ($types as $type)
                <a href="{{ route('admin.terminal.index', ['type' => strtolower($type->name)]) }}"
                   class="rounded-lg border px-3 py-1.5 text-xs font-semibold
                          {{ $typeFilter === strtolower($type->name) ? 'border-slate-800 bg-slate-800 text-white' : 'border-slate-300 text-slate-600 hover:bg-slate-50' }}">
                    {{ $type->name }}
                </a>
            @endforeach

            <a href="{{ route('admin.setup') }}"
               class="rounded-lg bg-slate-800 px-3 py-1.5 text-xs font-semibold text-white hover:bg-slate-900">
                ⭐ Wizard Setup
            </a>

            <span class="text-xs text-slate-500">
                {{ $terminals->count() }} terminal ditampilkan
            </span>
        </div>
    </div>

    {{-- ══ Kode pairing device (Opsi A) — tampil SEKALI ═══════════════ --}}
    @if (session('pairing_code'))
        <div class="rounded-lg border-2 border-indigo-300 bg-indigo-50 p-5">
            <h2 class="text-base font-semibold text-indigo-900">Kode pairing device</h2>
            <p class="mt-1 text-sm text-indigo-800">
                Masukkan kode ini di tablet gerbang (layar Setup Device → "Kode pairing").
                Berlaku <strong>24 jam</strong> dan <strong>sekali pakai</strong>.
                Berlaku sampai <span class="font-semibold">{{ session('pairing_expires_at') }}</span> WIB
                dan <span class="font-semibold">hanya bisa dipakai sekali</span>.
            </p>
            <p class="mt-4 font-mono text-4xl font-bold tracking-[0.3em] text-indigo-900">
                {{ session('pairing_code') }}
            </p>
            <p class="mt-3 text-xs text-indigo-700">
                ⭐ Kode ini <span class="font-semibold">tidak bisa dilihat lagi</span> setelah halaman ini
                ditutup — server hanya menyimpan hash-nya. Kalau hilang, buat kode baru.
            </p>
        </div>
    @endif

    {{-- ══ Daftar terminal ═══════════════════════════════════════════ --}}
    <div class="rounded-lg border border-slate-200 bg-white p-5">
        <h2 class="text-base font-semibold text-slate-800">Daftar Terminal</h2>
        <p class="mt-1 text-sm text-slate-500">
            Terminal = titik operasional (gerbang, loket, kiosk). Gate adalah terminal bertipe
            <span class="font-semibold">Gate</span> — dipakai untuk memotong kuota per wahana.
        </p>

        <div class="mt-4 overflow-x-auto">
            <table class="w-full text-sm">
                <thead>
                    <tr class="border-b border-slate-200 text-left text-xs uppercase tracking-wider text-slate-400">
                        <th class="py-2 pr-3">Kode</th>
                        <th class="py-2 pr-3">Nama</th>
                        <th class="py-2 pr-3">Tipe</th>
                        <th class="py-2 pr-3">Wahana Dijual</th>
                        <th class="py-2 pr-3">Bank (MID/TID)</th>
                        <th class="py-2 pr-3">Status</th>
                        <th class="py-2">Aksi</th>
                    </tr>
                </thead>
                <tbody class="divide-y divide-slate-100">
                    @forelse ($terminals as $terminal)
                        <tr class="hover:bg-slate-50">
                            <td class="py-2 pr-3 font-mono text-xs font-semibold text-slate-800">
                                {{ $terminal->terminal_code }}
                            </td>
                            <td class="py-2 pr-3 text-slate-700">{{ $terminal->name }}</td>
                            <td class="py-2 pr-3">
                                <span class="rounded-full bg-slate-100 px-2 py-0.5 text-xs text-slate-600">
                                    {{ $terminal->terminalType?->name ?? '—' }}
                                </span>
                            </td>
                            <td class="py-2 pr-3 text-xs text-slate-600">
                                @php $mapped = $gateSectors->get($terminal->id, collect()); @endphp
                                @if ($mapped->isEmpty())
                                    <span class="text-slate-400">—</span>
                                @else
                                    @foreach ($mapped as $gs)
                                        @php $sector = $sectors->firstWhere('id', $gs->product_sector_id); @endphp
                                        <div class="mb-1 flex items-center gap-1">
                                            <span class="rounded bg-sky-50 px-1.5 py-0.5 text-[11px] text-sky-700">
                                                {{ $sector ? ('gate '.$sector->kode_gate.' · '.($sector->sector_name ?: $sector->product_name)) : ('sektor #'.$gs->product_sector_id) }}
                                            </span>
                                            @if ($sector)
                                                <span class="rounded bg-slate-100 px-1.5 py-0.5 text-[11px] text-slate-600">
                                                    kuota {{ $gs->quota_number }}
                                                </span>
                                            @endif
                                            <form method="POST" class="inline"
                                                  action="{{ route('admin.terminal.gate-sector.destroy', [$terminal->id, $gs->id]) }}"
                                                  x-data
                                                  @submit="if (! confirm('Hapus mapping wahana ini dari {{ $terminal->terminal_code }}?')) $event.preventDefault()">
                                                @csrf
                                                @method('DELETE')
                                                <button type="submit" class="rounded bg-rose-50 px-1.5 py-0.5 text-[11px] text-rose-700 hover:bg-rose-100">
                                                    hapus
                                                </button>
                                            </form>
                                        </div>
                                    @endforeach
                                @endif

                                @if ($sectors->isNotEmpty())
                                    <form method="POST" action="{{ route('admin.terminal.gate-sector.store', $terminal->id) }}"
                                          class="mt-1 flex items-center gap-1">
                                        @csrf
                                        <select name="product_sector_id" required
                                                class="rounded border border-slate-300 px-1.5 py-0.5 text-[11px]">
                                            <option value="">— pilih wahana —</option>
                                            @foreach ($sectors as $s)
                                                <option value="{{ $s->id }}">
                                                    gate {{ $s->kode_gate }} · {{ $s->sector_name ?: $s->product_name }}
                                                </option>
                                            @endforeach
                                        </select>
                                        <input type="number" name="quota_number" min="0" placeholder="kuota"
                                               class="w-16 rounded border border-slate-300 px-1.5 py-0.5 text-[11px]">
                                        <button type="submit" class="rounded bg-slate-800 px-1.5 py-0.5 text-[11px] font-semibold text-white hover:bg-slate-700">
                                            petakan
                                        </button>
                                    </form>
                                @endif
                            </td>
                            <td class="py-2 pr-3 font-mono text-[11px] text-slate-500">
                                {{ $terminal->bank_mid ?? '—' }} / {{ $terminal->bank_tid ?? '—' }}
                            </td>
                            <td class="py-2 pr-3">
                                @if ($terminal->active)
                                    <span class="rounded-full bg-emerald-100 px-2 py-0.5 text-xs text-emerald-700">Aktif</span>
                                @else
                                    <span class="rounded-full bg-slate-200 px-2 py-0.5 text-xs text-slate-600">Nonaktif</span>
                                @endif
                                @if ($terminal->online)
                                    <span class="ml-1 rounded-full bg-sky-100 px-2 py-0.5 text-xs text-sky-700">Online</span>
                                @endif
                            </td>
                            <td class="py-2">
                                <details class="relative">
                                    <summary class="cursor-pointer list-none rounded border border-slate-300 px-2 py-1 text-xs text-slate-600 hover:bg-slate-50">
                                        Ubah
                                    </summary>
                                    <form method="POST" class="mt-2 w-72 space-y-2 rounded-lg border border-slate-200 bg-white p-3 shadow-lg">
                                        @csrf
                                        @method('PUT')
                                        <p class="text-xs font-semibold text-slate-700">Ubah {{ $terminal->terminal_code }}</p>

                                        <label class="block text-xs">
                                            <span class="text-slate-500">Nama</span>
                                            <input type="text" name="name" value="{{ $terminal->name }}" required
                                                   class="mt-0.5 w-full rounded border border-slate-300 px-2 py-1 text-xs">
                                        </label>

                                        <label class="block text-xs">
                                            <span class="text-slate-500">Tipe</span>
                                            <select name="terminal_type_id" class="mt-0.5 w-full rounded border border-slate-300 px-2 py-1 text-xs">
                                                @foreach ($types as $type)
                                                    <option value="{{ $type->id }}" @selected($type->id === $terminal->terminal_type_id)>
                                                        {{ $type->name }}
                                                    </option>
                                                @endforeach
                                            </select>
                                        </label>

                                        <label class="block text-xs">
                                            <span class="text-slate-500">MID</span>
                                            <input type="text" name="bank_mid" value="{{ $terminal->bank_mid }}" placeholder="opsional"
                                                   class="mt-0.5 w-full rounded border border-slate-300 px-2 py-1 text-xs font-mono">
                                        </label>

                                        <label class="block text-xs">
                                            <span class="text-slate-500">TID</span>
                                            <input type="text" name="bank_tid" value="{{ $terminal->bank_tid }}" placeholder="opsional"
                                                   class="mt-0.5 w-full rounded border border-slate-300 px-2 py-1 text-xs font-mono">
                                        </label>

                                        <div class="flex gap-3 pt-1 text-xs">
                                            <label class="flex items-center gap-1">
                                                <input type="checkbox" name="active" value="1" @checked($terminal->active)> Aktif
                                            </label>
                                            <label class="flex items-center gap-1">
                                                <input type="checkbox" name="online" value="1" @checked($terminal->online)> Online
                                            </label>
                                        </div>

                                        <button type="submit" class="w-full rounded bg-slate-800 px-3 py-1.5 font-semibold text-white hover:bg-slate-700">
                                            Simpan
                                        </button>
                                    </form>
                                </details>

                                {{-- ⭐ FASE 4 (Opsi A) — kode pairing device.
                                     Gate ATAU Loket (23 Des 2026, Opsi B). Kode 8 karakter,
                                     berlaku 24 jam, SEKALI PAKI. --}}
                                @if (in_array(strtolower((string) ($terminal->terminalType?->name ?? '')), ['gate', 'loket'], true))
                                    <form method="POST" class="mt-1"
                                          action="{{ route('admin.terminal.pairing-code', $terminal->id) }}">
                                        @csrf
                                        <button type="submit"
                                                class="w-full rounded border border-indigo-300 px-2 py-1 text-xs font-semibold text-indigo-700 hover:bg-indigo-50">
                                            Kode pairing
                                        </button>
                                    </form>
                                @endif
                            </td>
                        </tr>
                    @empty
                        <tr>
                            <td colspan="7" class="py-6 text-center text-sm text-slate-500">
                                Belum ada terminal. Tambahkan di bawah.
                            </td>
                        </tr>
                    @endforelse
                </tbody>
            </table>
        </div>
    </div>

    {{-- ══ Tambah terminal ═══════════════════════════════════════════ --}}
    <div class="rounded-lg border border-slate-200 bg-white p-5">
        <h2 class="text-base font-semibold text-slate-800">Tambah Terminal</h2>
        <p class="mt-1 text-sm text-slate-500">
            Terminal baru akan muncul di daftar &amp; bisa langsung dipakai saat mendaftarkan tablet onsite.
        </p>

        <form method="POST" action="{{ route('admin.terminal.store') }}" class="mt-4 grid grid-cols-1 gap-3 md:grid-cols-3">
            @csrf

            <label class="block text-sm">
                <span class="text-slate-600">Kode Terminal <span class="text-rose-500">*</span></span>
                <input type="text" name="terminal_code" value="{{ old('terminal_code') }}" required
                       placeholder="GATE02"
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm font-mono">
                @error('terminal_code')
                    <span class="mt-1 block text-xs text-rose-600">{{ $message }}</span>
                @enderror
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">Nama <span class="text-rose-500">*</span></span>
                <input type="text" name="name" value="{{ old('name') }}" required
                       placeholder="Gerbang Wahanarpm"
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm">
                @error('name')
                    <span class="mt-1 block text-xs text-rose-600">{{ $message }}</span>
                @enderror
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">Tipe <span class="text-rose-500">*</span></span>
                <select name="terminal_type_id" required class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm">
                    <option value="">— pilih —</option>
                    @foreach ($types as $type)
                        <option value="{{ $type->id }}" @selected((int) old('terminal_type_id') === (int) $type->id)>
                            {{ $type->name }}
                        </option>
                    @endforeach
                </select>
                @error('terminal_type_id')
                    <span class="mt-1 block text-xs text-rose-600">{{ $message }}</span>
                @enderror
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">MID Bank</span>
                <input type="text" name="bank_mid" value="{{ old('bank_mid') }}" placeholder="opsional"
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm font-mono">
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">TID Bank</span>
                <input type="text" name="bank_tid" value="{{ old('bank_tid') }}" placeholder="opsional"
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm font-mono">
            </label>

            <div class="flex items-end gap-4 pb-1 text-sm">
                <label class="flex items-center gap-1.5">
                    <input type="checkbox" name="active" value="1" checked> Aktif
                </label>
                <label class="flex items-center gap-1.5">
                    <input type="checkbox" name="online" value="1"> Online
                </label>
            </div>

            <div class="md:col-span-3">
                <button type="submit" class="rounded-lg bg-slate-800 px-4 py-2 text-sm font-semibold text-white hover:bg-slate-700">
                    Simpan Terminal
                </button>
            </div>
        </form>
    </div>
</div>
@endsection
