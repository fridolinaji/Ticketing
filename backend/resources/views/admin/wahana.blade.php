@extends('layouts.admin')

@section('title', 'Wahana · Ticketing Wahana')
@section('heading', 'Wahana')

@section('content')
{{--
    ⭐ F8.5 — Master data Wahana (produk + sektor + harga).

    Padanan existing (Dolan): `/product` + `/product-sector`.
    - Wahana = `products` (product_type = 'wahana')
    - Sektor = `product_sectors` (kode_gate + kuota) ← sisi server dari
      kuota yang tersimpan di kartu.
    - Harga = `product_prices` (default & tambahan).
--}}

<div class="space-y-6">

    {{-- ══ Daftar wahana ═════════════════════════════════════════════ --}}
    <div class="rounded-lg border border-slate-200 bg-white p-5">
        <div class="flex flex-wrap items-start justify-between gap-3">
            <div>
                <h2 class="text-base font-semibold text-slate-800">Daftar Wahana</h2>
                <p class="mt-1 text-sm text-slate-500">
                    ⭐ Setup cepat &amp; bebas salah: pakai
                    <a href="{{ route('admin.setup') }}" class="font-semibold underline">Wizard Setup</a>
                    — kode gate dibuat otomatis.
                </p>
            </div>
            <a href="{{ route('admin.setup') }}"
               class="rounded-lg bg-slate-800 px-3 py-1.5 text-xs font-semibold text-white hover:bg-slate-900">
                ⭐ Wizard Setup
            </a>
        </div>
        <p class="mt-1 text-sm text-slate-500">
            Satu wahana = satu produk + satu sektor (kode gate &amp; kuota).
            Kode gate dipakai bridge untuk memotong kuota di kartu.
        </p>

        <div class="mt-4 overflow-x-auto">
            <table class="w-full text-sm">
                <thead>
                    <tr class="border-b border-slate-200 text-left text-xs uppercase tracking-wider text-slate-400">
                        <th class="py-2 pr-3">Kode</th>
                        <th class="py-2 pr-3">Nama</th>
                        <th class="py-2 pr-3">Tipe</th>
                        <th class="py-2 pr-3">Harga</th>
                        <th class="py-2 pr-3">Kode Gate</th>
                        <th class="py-2 pr-3">Kuota</th>
                        <th class="py-2 pr-3">Durasi</th>
                        <th class="py-2 pr-3">Status</th>
                        <th class="py-2">Aksi</th>
                    </tr>
                </thead>
                <tbody class="divide-y divide-slate-100">
                    @forelse ($products as $product)
                        @php $sector = $product->sectors->first(); @endphp
                        <tr class="hover:bg-slate-50">
                            <td class="py-2 pr-3 font-mono text-xs font-semibold text-slate-800">{{ $product->code }}</td>
                            <td class="py-2 pr-3 text-slate-700">{{ $product->name }}</td>
                            <td class="py-2 pr-3">
                                <span class="rounded-full bg-slate-100 px-2 py-0.5 text-xs text-slate-600">
                                    {{ $product->product_type }}
                                </span>
                            </td>
                            <td class="py-2 pr-3 font-medium text-slate-800">{{ number_format($product->price, 0, ',', '.') }}</td>
                            <td class="py-2 pr-3 font-mono text-xs text-slate-600">{{ $sector?->kode_gate ?? '—' }}</td>
                            <td class="py-2 pr-3 text-xs text-slate-600">{{ $sector?->quota_number ?? '—' }}</td>
                            <td class="py-2 pr-3 text-xs text-slate-600">
                                {{ $product->duration_minutes ? $product->duration_minutes . ' mnt' : '—' }}
                            </td>
                            <td class="py-2 pr-3">
                                @if ($product->active)
                                    <span class="rounded-full bg-emerald-100 px-2 py-0.5 text-xs text-emerald-700">Aktif</span>
                                @else
                                    <span class="rounded-full bg-slate-200 px-2 py-0.5 text-xs text-slate-600">Nonaktif</span>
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
                                        <p class="text-xs font-semibold text-slate-700">Ubah {{ $product->code }}</p>

                                        <label class="block text-xs">
                                            <span class="text-slate-500">Nama</span>
                                            <input type="text" name="product_name" value="{{ $product->name }}" required
                                                   class="mt-0.5 w-full rounded border border-slate-300 px-2 py-1 text-xs">
                                        </label>

                                        <label class="block text-xs">
                                            <span class="text-slate-500">Tipe</span>
                                            <select name="product_type" class="mt-0.5 w-full rounded border border-slate-300 px-2 py-1 text-xs">
                                                @foreach (['wahana','bundle','wahana_tambahan','event','deposit','ticket','voucher'] as $pt)
                                                    <option value="{{ $pt }}" @selected($product->product_type === $pt)>{{ $pt }}</option>
                                                @endforeach
                                            </select>
                                        </label>

                                        <label class="block text-xs">
                                            <span class="text-slate-500">Harga (Rp, bulat)</span>
                                            <input type="number" name="price" value="{{ $product->price }}" min="0" step="1" required
                                                   class="mt-0.5 w-full rounded border border-slate-300 px-2 py-1 text-xs">
                                        </label>

                                        <label class="block text-xs">
                                            <span class="text-slate-500">Durasi (menit)</span>
                                            <input type="number" name="duration_minutes" value="{{ $product->duration_minutes }}" min="0" max="1440"
                                                   class="mt-0.5 w-full rounded border border-slate-300 px-2 py-1 text-xs">
                                        </label>

                                        <label class="block text-xs">
                                            <span class="text-slate-500">Sewa/Deposit (Rp)</span>
                                            <input type="number" name="rental_deposit" value="{{ $product->rental_deposit }}" min="0" step="1"
                                                   class="mt-0.5 w-full rounded border border-slate-300 px-2 py-1 text-xs">
                                        </label>

                                        <label class="flex items-center gap-1 pt-1 text-xs">
                                            <input type="checkbox" name="active" value="1" @checked($product->active)> Aktif
                                        </label>

                                        <button type="submit" class="w-full rounded bg-slate-800 px-3 py-1.5 font-semibold text-white hover:bg-slate-700">
                                            Simpan
                                        </button>
                                    </form>
                                </details>
                            </td>
                        </tr>
                    @empty
                        <tr>
                            <td colspan="9" class="py-6 text-center text-sm text-slate-500">
                                Belum ada wahana. Tambahkan di bawah.
                            </td>
                        </tr>
                    @endforelse
                </tbody>
            </table>
        </div>
    </div>

    {{-- ══ Tambah wahana ══════════════════════════════════════════════ --}}
    <div class="rounded-lg border border-slate-200 bg-white p-5">
        <h2 class="text-base font-semibold text-slate-800">Tambah Wahana</h2>
        <p class="mt-1 text-sm text-slate-500">
            Kode gate dipakai saat redeem di gerbang. Kosongkan kuota bila tak terbatas per sesi.
        </p>

        <form method="POST" action="{{ route('admin.wahana.store') }}" class="mt-4 grid grid-cols-1 gap-3 md:grid-cols-3">
            @csrf

            <label class="block text-sm">
                <span class="text-slate-600">Kode Wahana <span class="text-rose-500">*</span></span>
                <input type="text" name="product_code" value="{{ old('product_code') }}" required placeholder="WHA-002"
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm font-mono">
                @error('product_code')<span class="mt-1 block text-xs text-rose-600">{{ $message }}</span>@enderror
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">Nama Wahana <span class="text-rose-500">*</span></span>
                <input type="text" name="product_name" value="{{ old('product_name') }}" required placeholder="Kombo Ranger"
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm">
                @error('product_name')<span class="mt-1 block text-xs text-rose-600">{{ $message }}</span>@enderror
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">Tipe <span class="text-rose-500">*</span></span>
                <select name="product_type" required class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm">
                    <option value="wahana" selected>wahana</option>
                    <option value="bundle">bundle</option>
                    <option value="wahana_tambahan">wahana_tambahan</option>
                    <option value="event">event</option>
                    <option value="deposit">deposit</option>
                    <option value="ticket">ticket</option>
                    <option value="voucher">voucher</option>
                </select>
                @error('product_type')<span class="mt-1 block text-xs text-rose-600">{{ $message }}</span>@enderror
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">Harga (Rp) <span class="text-rose-500">*</span></span>
                <input type="number" name="price" value="{{ old('price', 25000) }}" min="0" step="1" required
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm">
                @error('price')<span class="mt-1 block text-xs text-rose-600">{{ $message }}</span>@enderror
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">Kode Gate <span class="text-rose-500">*</span></span>
                <input type="number" name="kode_gate" value="{{ old('kode_gate', 1) }}" min="1" max="255" required
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm font-mono">
                @error('kode_gate')<span class="mt-1 block text-xs text-rose-600">{{ $message }}</span>@enderror
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">Nama Sektor <span class="text-rose-500">*</span></span>
                <input type="text" name="sector_name" value="{{ old('sector_name') }}" required placeholder="Sektor Wahana Utama"
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm">
                @error('sector_name')<span class="mt-1 block text-xs text-rose-600">{{ $message }}</span>@enderror
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">Kuota per Redeem</span>
                <input type="number" name="quota_number" value="{{ old('quota_number', 1) }}" min="0"
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm">
                <span class="mt-1 block text-xs text-slate-400">1 = sekali main per redeem</span>
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">Durasi (menit)</span>
                <input type="number" name="duration_minutes" value="{{ old('duration_minutes') }}" min="0" max="1440"
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm">
            </label>

            <label class="block text-sm">
                <span class="text-slate-600">Sewa/Deposit (Rp)</span>
                <input type="number" name="rental_deposit" value="{{ old('rental_deposit', 0) }}" min="0" step="1"
                       class="mt-1 w-full rounded border border-slate-300 px-3 py-2 text-sm">
            </label>

            <div class="md:col-span-3">
                <button type="submit" class="rounded-lg bg-slate-800 px-4 py-2 text-sm font-semibold text-white hover:bg-slate-700">
                    Simpan Wahana
                </button>
            </div>
        </form>
    </div>
</div>
@endsection
