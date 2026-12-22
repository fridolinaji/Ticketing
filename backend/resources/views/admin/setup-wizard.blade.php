@extends('layouts.admin')

@section('title', 'Wizard Setup · Ticketing Wahana')
@section('heading', 'Wizard Setup Gerbang & Wahana')

@section('content')
{{--
    ⭐ WIZARD SETUP (design doc 22 Des 2026, D2).

    1 wizard, 4 langkah — menggantikan 3 form terpisah di 2 halaman.
    ⭐ `kode_gate` & `terminal_code` DIBUAT OTOMATIS ⇒ operator tak pilih nomor.

    Langkah:
      1. Tambah Wahana      → kode gate otomatis
      2. Tambah Terminal    → kode terminal otomatis
      3. Hubungkan Gerbang  → petakan terminal ke wahana
      4. Terbitkan Kode     → kode pairing 8 karakter (24 jam, sekali pakai)

    ⭐ QR pairing TIDAK termasuk scope S1 (butuh library + font + test).
       Kode 8 karakter diketik operator — cukup & aman.
--}}

<div class="space-y-6">

    @if (session('status'))
        <div class="rounded-lg border border-emerald-300 bg-emerald-50 px-4 py-3 text-sm text-emerald-900">
            {{ session('status') }}
        </div>
    @endif

    @if ($errors->any())
        <div class="rounded-lg border border-rose-300 bg-rose-50 px-4 py-3 text-sm text-rose-900">
            <ul class="list-disc pl-5">
                @foreach ($errors->all() as $error)
                    <li>{{ $error }}</li>
                @endforeach
            </ul>
        </div>
    @endif

    {{-- ══ LANGKAH 1 — Tambah Wahana ══════════════════════════════════ --}}
    <section class="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <header class="mb-4">
            <p class="text-xs font-semibold uppercase tracking-wide text-slate-400">Langkah 1</p>
            <h2 class="text-lg font-semibold text-slate-800">Tambah Wahana</h2>
            <p class="text-sm text-slate-500">
                Kode gate dibuat otomatis — Anda tidak perlu memilih nomor.
            </p>
        </header>

        <form method="POST" action="{{ route('admin.setup.wahana.store') }}"
              class="grid grid-cols-1 gap-3 md:grid-cols-3">
            @csrf
            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700" for="w_product_name">Nama Wahana</label>
                <input id="w_product_name" name="product_name" type="text" required maxlength="150"
                       value="{{ old('product_name') }}"
                       class="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
                @error('product_name')
                    <p class="mt-1 text-xs text-rose-600">{{ $message }}</p>
                @enderror
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700" for="w_product_type">Jenis</label>
                <select id="w_product_type" name="product_type" required
                        class="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
                    <option value="wahana">Wahana</option>
                    <option value="bundle">Bundle / Paket</option>
                    <option value="wahana_tambahan">Wahana Tambahan</option>
                    <option value="event">Event</option>
                    <option value="deposit">Deposit</option>
                    <option value="ticket">Tiket</option>
                    <option value="voucher">Voucher</option>
                </select>
                @error('product_type')
                    <p class="mt-1 text-xs text-rose-600">{{ $message }}</p>
                @enderror
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700" for="w_price">Harga (Rp)</label>
                <input id="w_price" name="price" type="number" required min="0" step="500"
                       value="{{ old('price', 0) }}"
                       class="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
                @error('price')
                    <p class="mt-1 text-xs text-rose-600">{{ $message }}</p>
                @enderror
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700" for="w_duration">Durasi (menit)</label>
                <input id="w_duration" name="duration_minutes" type="number" min="0" max="1440"
                       value="{{ old('duration_minutes', 0) }}"
                       class="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700" for="w_quota">Kuota per Sesi</label>
                <input id="w_quota" name="quota_number" type="number" min="0"
                       value="{{ old('quota_number', 0) }}"
                       class="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700" for="w_sector_name">Nama Sektor</label>
                <input id="w_sector_name" name="sector_name" type="text" maxlength="150"
                       value="{{ old('sector_name') }}"
                       placeholder="Kosong = sama dengan nama wahana"
                       class="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
            </div>

            <div class="flex items-end">
                <button type="submit"
                        class="w-full rounded-lg bg-slate-800 px-4 py-2 text-sm font-semibold text-white hover:bg-slate-900">
                    Tambah Wahana
                </button>
            </div>
        </form>

        @if ($sectors->isNotEmpty())
            <div class="mt-4 overflow-x-auto">
                <table class="w-full text-left text-sm">
                    <thead class="text-xs uppercase tracking-wide text-slate-400">
                        <tr>
                            <th class="py-2">Wahana</th>
                            <th class="py-2">Sektor</th>
                            <th class="py-2">Kode Gate</th>
                            <th class="py-2">Kuota</th>
                        </tr>
                    </thead>
                    <tbody class="divide-y divide-slate-100">
                        @foreach ($sectors as $sector)
                            <tr>
                                <td class="py-2 font-medium text-slate-700">{{ $sector->product?->name }}</td>
                                <td class="py-2 text-slate-600">{{ $sector->sector_name }}</td>
                                <td class="py-2">
                                    <span class="rounded bg-slate-100 px-2 py-0.5 font-mono text-xs font-semibold text-slate-700">
                                        {{ $sector->kode_gate }}
                                    </span>
                                </td>
                                <td class="py-2 text-slate-600">{{ $sector->quota_number }}</td>
                            </tr>
                        @endforeach
                    </tbody>
                </table>
            </div>
        @endif
    </section>

    {{-- ══ LANGKAH 2 — Tambah Terminal ═════════════════════════════════ --}}
    <section class="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <header class="mb-4">
            <p class="text-xs font-semibold uppercase tracking-wide text-slate-400">Langkah 2</p>
            <h2 class="text-lg font-semibold text-slate-800">Tambah Terminal / Gerbang</h2>
            <p class="text-sm text-slate-500">
                Kode terminal dibuat otomatis (contoh <span class="font-mono">GTE-01</span>).
            </p>
        </header>

        <form method="POST" action="{{ route('admin.setup.terminal.store') }}"
              class="grid grid-cols-1 gap-3 md:grid-cols-3">
            @csrf
            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700" for="t_name">Nama Terminal</label>
                <input id="t_name" name="name" type="text" required maxlength="150"
                       value="{{ old('name') }}"
                       class="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
                @error('name')
                    <p class="mt-1 text-xs text-rose-600">{{ $message }}</p>
                @enderror
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700" for="t_type">Tipe</label>
                <select id="t_type" name="terminal_type_id" required
                        class="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
                    @foreach ($types as $type)
                        <option value="{{ $type->id }}">{{ $type->name ?? $type->code }}</option>
                    @endforeach
                </select>
                @error('terminal_type_id')
                    <p class="mt-1 text-xs text-rose-600">{{ $message }}</p>
                @enderror
            </div>

            <div class="flex items-end">
                <button type="submit"
                        class="w-full rounded-lg bg-slate-800 px-4 py-2 text-sm font-semibold text-white hover:bg-slate-900">
                    Tambah Terminal
                </button>
            </div>
        </form>

        @if ($terminals->isNotEmpty())
            <div class="mt-4 overflow-x-auto">
                <table class="w-full text-left text-sm">
                    <thead class="text-xs uppercase tracking-wide text-slate-400">
                        <tr>
                            <th class="py-2">Kode</th>
                            <th class="py-2">Nama</th>
                            <th class="py-2">Tipe</th>
                            <th class="py-2">Status</th>
                        </tr>
                    </thead>
                    <tbody class="divide-y divide-slate-100">
                        @foreach ($terminals as $terminal)
                            <tr>
                                <td class="py-2">
                                    <span class="rounded bg-slate-100 px-2 py-0.5 font-mono text-xs font-semibold text-slate-700">
                                        {{ $terminal->terminal_code }}
                                    </span>
                                </td>
                                <td class="py-2 font-medium text-slate-700">{{ $terminal->name }}</td>
                                <td class="py-2 text-slate-600">{{ $terminal->terminalType?->name ?? $terminal->terminalType?->code }}</td>
                                <td class="py-2 text-slate-600">{{ $terminal->active ? 'Aktif' : 'Non-aktif' }}</td>
                            </tr>
                        @endforeach
                    </tbody>
                </table>
            </div>
        @endif
    </section>

    {{-- ══ LANGKAH 3 — Hubungkan Gerbang ke Wahana ══════════════════════ --}}
    <section class="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <header class="mb-4">
            <p class="text-xs font-semibold uppercase tracking-wide text-slate-400">Langkah 3</p>
            <h2 class="text-lg font-semibold text-slate-800">Hubungkan Gerbang ke Wahana</h2>
            <p class="text-sm text-slate-500">
                Tanpa pemetaan ini, device tidak bisa claim (ditolak server).
            </p>
        </header>

        <form method="POST" action="{{ route('admin.setup.mapping.store') }}"
              class="grid grid-cols-1 gap-3 md:grid-cols-4">
            @csrf
            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700" for="m_terminal">Terminal</label>
                <select id="m_terminal" name="terminal_id" required
                        class="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
                    <option value="">— pilih —</option>
                    @foreach ($terminals as $terminal)
                        <option value="{{ $terminal->id }}">
                            {{ $terminal->terminal_code }} — {{ $terminal->name }}
                        </option>
                    @endforeach
                </select>
                @error('terminal_id')
                    <p class="mt-1 text-xs text-rose-600">{{ $message }}</p>
                @enderror
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700" for="m_sector">Wahana</label>
                <select id="m_sector" name="product_sector_id" required
                        class="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
                    <option value="">— pilih —</option>
                    @foreach ($sectors as $sector)
                        <option value="{{ $sector->id }}">
                            {{ $sector->product?->name }} (kode gate {{ $sector->kode_gate }})
                        </option>
                    @endforeach
                </select>
                @error('product_sector_id')
                    <p class="mt-1 text-xs text-rose-600">{{ $message }}</p>
                @enderror
            </div>

            <div>
                <label class="mb-1 block text-sm font-medium text-slate-700" for="m_quota">Kuota</label>
                <input id="m_quota" name="quota_number" type="number" min="0" value="0"
                       class="w-full rounded-lg border border-slate-300 px-3 py-2 text-sm">
            </div>

            <div class="flex items-end">
                <button type="submit"
                        class="w-full rounded-lg bg-slate-800 px-4 py-2 text-sm font-semibold text-white hover:bg-slate-900">
                    Hubungkan
                </button>
            </div>
        </form>

        @if ($mappings->isNotEmpty())
            <div class="mt-4 overflow-x-auto">
                <table class="w-full text-left text-sm">
                    <thead class="text-xs uppercase tracking-wide text-slate-400">
                        <tr>
                            <th class="py-2">Terminal</th>
                            <th class="py-2">Kode Gate</th>
                            <th class="py-2">Wahana</th>
                        </tr>
                    </thead>
                    <tbody class="divide-y divide-slate-100">
                        @foreach ($mappings as $mapping)
                            <tr>
                                <td class="py-2 font-mono text-xs font-semibold text-slate-700">
                                    {{ $mapping->terminal?->terminal_code }}
                                </td>
                                <td class="py-2">
                                    <span class="rounded bg-slate-100 px-2 py-0.5 font-mono text-xs font-semibold text-slate-700">
                                        {{ $mapping->productSector?->kode_gate }}
                                    </span>
                                </td>
                                <td class="py-2 text-slate-600">{{ $mapping->productSector?->product?->name }}</td>
                            </tr>
                        @endforeach
                    </tbody>
                </table>
            </div>
        @endif
    </section>

    {{-- ══ LANGKAH 4 — Terbitkan Kode Pairing ════════════════════════════ --}}
    <section class="rounded-xl border border-slate-200 bg-white p-5 shadow-sm">
        <header class="mb-4">
            <p class="text-xs font-semibold uppercase tracking-wide text-slate-400">Langkah 4</p>
            <h2 class="text-lg font-semibold text-slate-800">Terbitkan Kode Pairing Device</h2>
            <p class="text-sm text-slate-500">
                Kode berlaku <strong>24 jam</strong> dan <strong>sekali pakai</strong>.
                Operator mengetik kode ini di aplikasi Gate/Loket.
            </p>
        </header>

        <div class="rounded-lg border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-900">
            <p class="font-semibold">Kode pairing diterbitkan dari halaman Terminal &amp; Gate.</p>
            <p class="mt-1">
                Di halaman itu, tekan tombol <strong>Kode pairing device</strong> pada terminal yang mau dipakai.
                Kode tampil <strong>sekali</strong> ( hanya disimpan hash-nya di server ) — catat atau langsung
                teruskan ke operator sebelum halaman di-refresh.
            </p>
            <a href="{{ route('admin.terminal.index') }}"
               class="mt-3 inline-block rounded-lg bg-slate-800 px-4 py-2 text-sm font-semibold text-white hover:bg-slate-900">
                Buka Terminal &amp; Gate
            </a>
        </div>

        <div class="mt-4 rounded-lg border border-slate-200 bg-slate-50 px-4 py-3 text-sm text-slate-700">
            <p class="font-semibold">Cara pakai di tablet:</p>
            <ol class="mt-2 list-decimal space-y-1 pl-5">
                <li>Base URL — contoh <span class="font-mono">https://192.168.2.8/</span></li>
                <li>Kode Terminal — contoh <span class="font-mono">GTE-01</span></li>
                <li>Kode Pairing — 8 karakter, contoh <span class="font-mono">7K2M9XQP</span></li>
            </ol>
        </div>
    </section>

</div>
@endsection
