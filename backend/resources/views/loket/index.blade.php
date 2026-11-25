@extends('layouts.pwa')

@section('title', 'Loket · Ticketing Wahana')

@section('content')
<div x-data="loketApp" x-init="cashierName = @js($userName)" class="flex min-h-screen flex-col">

    <header class="flex flex-wrap items-center gap-3 border-b border-slate-800 bg-slate-900/60 px-4 py-3">
        <span class="rounded-lg bg-sky-500/15 px-3 py-1.5 text-sm font-bold tracking-widest text-sky-300 ring-1 ring-sky-500/40">
            LOKET
        </span>

        <label class="flex items-center gap-2 text-sm">
            <span class="text-slate-400">Terminal</span>
            <select x-model="terminal"
                    class="rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100 focus:border-sky-500 focus:outline-none">
                <option value="">— pilih —</option>
                @foreach ($terminals as $terminal)
                    <option value="{{ $terminal->terminal_code }}">
                        {{ $terminal->terminal_code }}{{ $terminal->name ? ' · '.$terminal->name : '' }}
                    </option>
                @endforeach
            </select>
        </label>

        {{-- ⭐ Status shift kasir --}}
        <span class="rounded-full px-3 py-1 text-xs font-medium ring-1"
              :class="shift && shift.status === 'open'
                  ? 'bg-emerald-500/10 text-emerald-300 ring-emerald-500/40'
                  : 'bg-amber-500/10 text-amber-300 ring-amber-500/40'"
              x-text="shift && shift.status === 'open' ? 'Shift: terbuka' : 'Shift: belum dibuka'"></span>

        <span class="rounded-full px-3 py-1 text-xs font-medium ring-1"
              :class="bridge.online ? 'bg-emerald-500/10 text-emerald-300 ring-emerald-500/40' : 'bg-rose-500/10 text-rose-300 ring-rose-500/40'"
              x-text="bridge.label"></span>

        {{-- ⭐ F8.4 — link ke layar kartu (registrasi & top-up) --}}
        <a href="/loket/kartu/registrasi"
           class="rounded-lg border border-sky-500/40 px-3 py-1.5 text-xs font-semibold text-sky-300 hover:bg-sky-500/10">
            Registrasi Kartu
        </a>
        <a href="/loket/kartu/topup"
           class="rounded-lg border border-sky-500/40 px-3 py-1.5 text-xs font-semibold text-sky-300 hover:bg-sky-500/10">
            Top-up Kartu
        </a>

        <span class="ml-auto text-xs text-slate-500">{{ $userName }}</span>
    </header>

    <main class="grid flex-1 gap-4 p-4 lg:grid-cols-[2fr_1fr]">

        {{-- ══ PRODUK ═════════════════════════════════════════════════ --}}
        <section class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
            <div class="mb-3 flex items-center justify-between">
                <h1 class="text-sm font-semibold uppercase tracking-wider text-slate-500">Produk</h1>
                <button type="button"
                        @click="loadCatalog()"
                        class="rounded-lg border border-slate-700 px-3 py-1 text-xs text-slate-300 hover:border-sky-500">
                    Muat ulang
                </button>
            </div>

            <div x-show="loadingCatalog" class="rounded-xl border border-dashed border-slate-700 px-4 py-8 text-center text-sm text-slate-400">
                Memuat katalog…
            </div>

            <div x-show="!loadingCatalog && products.length === 0"
                 class="rounded-xl border border-dashed border-slate-700 px-4 py-8 text-center">
                <p class="text-sm font-medium text-slate-300">Belum ada produk aktif</p>
                <p class="mt-1 text-xs text-slate-500">
                    Produk diimpor dari menu Master Produk (CSV) — belum ada yang aktif untuk tenant ini.
                </p>
            </div>

            <div class="grid grid-cols-2 gap-3 sm:grid-cols-3">
                <template x-for="product in products" :key="product.id">
                    <button type="button"
                            @click="addToCart(product)"
                            class="rounded-xl border border-slate-800 bg-slate-950 p-3 text-left transition hover:border-sky-500/60">
                        <p class="text-xs uppercase tracking-wider text-slate-500" x-text="categoryName(product.category_id)"></p>
                        <p class="mt-1 text-sm font-semibold text-slate-100" x-text="product.name"></p>
                        <p class="mt-1 text-xs text-slate-500" x-text="product.code"></p>
                        <p class="mt-2 text-sm font-bold text-sky-300" x-text="formatRupiah(product.price)"></p>
                        <p class="text-[11px] text-slate-500"
                           x-show="product.duration_minutes"
                           x-text="product.duration_minutes + ' menit'"></p>
                    </button>
                </template>
            </div>
        </section>

        {{-- ══ KERANJANG & SHIFT ═════════════════════════════════════════ --}}
        <section class="flex flex-col gap-4">
            <div class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
                <h1 class="mb-3 text-sm font-semibold uppercase tracking-wider text-slate-500">Keranjang</h1>

                <p x-show="cart.length === 0" class="rounded-xl border border-dashed border-slate-700 px-3 py-6 text-center text-sm text-slate-500">
                    Keranjang kosong — pilih produk di sebelah.
                </p>

                <ul class="space-y-2">
                    <template x-for="(item, index) in cart" :key="item.product_id">
                        <li class="flex items-center gap-2 rounded-lg border border-slate-800 bg-slate-950 px-3 py-2">
                            <div class="min-w-0 flex-1">
                                <p class="truncate text-sm font-medium text-slate-100" x-text="item.name"></p>
                                <p class="text-xs text-slate-500" x-text="formatRupiah(item.unit_price) + ' × ' + item.quantity"></p>
                            </div>
                            <button type="button" @click="setQuantity(index, -1)"
                                    class="h-7 w-7 rounded border border-slate-700 text-slate-300">−</button>
                            <span class="w-6 text-center text-sm text-slate-100" x-text="item.quantity"></span>
                            <button type="button" @click="setQuantity(index, 1)"
                                    class="h-7 w-7 rounded border border-slate-700 text-slate-300">+</button>
                            <button type="button" @click="removeFromCart(index)"
                                    class="text-xs text-rose-300">✕</button>
                        </li>
                    </template>
                </ul>

                <div class="mt-3 flex items-center justify-between border-t border-slate-800 pt-3">
                    <span class="text-sm text-slate-400">Total</span>
                    <span class="text-lg font-bold text-sky-300" x-text="formatRupiah(cartTotal)"></span>
                </div>

                <label class="mt-3 block text-sm">
                    <span class="text-slate-400">Metode pembayaran</span>
                    <select x-model="paymentMethod"
                            class="mt-1 w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100">
                        <option value="cash">Tunai</option>
                        <option value="qris">QRIS</option>
                        <option value="card">Kartu</option>
                        <option value="transfer">Transfer</option>
                    </select>
                </label>

                <button type="button"
                        @click="checkout()"
                        :disabled="busy"
                        class="mt-3 w-full rounded-xl bg-sky-500 px-4 py-3 text-sm font-bold text-slate-950 disabled:opacity-50">
                    <span x-show="!busy">Bayar &amp; Terbitkan Tiket</span>
                    <span x-show="busy" x-cloak>Memproses…</span>
                </button>
            </div>

            <div class="rounded-2xl border border-slate-800 bg-slate-900 p-4">
                <h1 class="mb-3 text-sm font-semibold uppercase tracking-wider text-slate-500">Shift Kasir</h1>

                <div x-show="!shift || shift.status !== 'open'">
                    <label class="block text-sm">
                        <span class="text-slate-400">Modal awal (Rp)</span>
                        <input type="number" x-model="openingCash" min="0" step="1000"
                               class="mt-1 w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100">
                    </label>
                    <button type="button" @click="openShift()" :disabled="busy"
                            class="mt-2 w-full rounded-xl border border-emerald-500/40 px-4 py-2 text-sm font-semibold text-emerald-300 disabled:opacity-50">
                        Buka Shift
                    </button>
                </div>

                <div x-show="shift && shift.status === 'open'">
                    <p class="text-sm text-slate-300">
                        Modal awal <span class="font-bold" x-text="shift ? formatRupiah(shift.opening_cash) : ''"></span>
                    </p>
                    <label class="mt-2 block text-sm">
                        <span class="text-slate-400">Modal akhir (Rp)</span>
                        <input type="number" x-model="closingCash" min="0" step="1000"
                               class="mt-1 w-full rounded-lg border border-slate-700 bg-slate-900 px-3 py-2 text-sm text-slate-100">
                    </label>
                    <button type="button" @click="closeShift()" :disabled="busy"
                            class="mt-2 w-full rounded-xl border border-rose-500/40 px-4 py-2 text-sm font-semibold text-rose-300 disabled:opacity-50">
                        Tutup Shift
                    </button>
                </div>
            </div>
        </section>
    </main>

    {{-- ══ PESAN ═════════════════════════════════════════════════════ --}}
    <div x-show="message"
         x-cloak
         class="mb-3 px-4"
         :class="{
            'rounded-xl bg-emerald-500/10 px-3 py-2 text-sm font-medium text-emerald-200 ring-1 ring-emerald-500/40': tone === 'ok',
            'rounded-xl bg-rose-500/10 px-3 py-2 text-sm font-medium text-rose-200 ring-1 ring-rose-500/40': tone === 'error',
            'rounded-xl bg-sky-500/10 px-3 py-2 text-sm font-medium text-sky-200 ring-1 ring-sky-500/40': tone === 'info',
            'rounded-xl bg-amber-500/10 px-3 py-2 text-sm font-medium text-amber-200 ring-1 ring-amber-500/40': tone === 'warn'
         }"
         x-text="message"></div>

    {{-- ══ TIKET TERBIT ══════════════════════════════════════════════ --}}
    <section x-show="ticketQr.length > 0" x-cloak class="border-t border-slate-800 bg-slate-950 p-4">
        <div class="mb-3 flex items-center justify-between">
            <h1 class="text-sm font-semibold uppercase tracking-wider text-slate-500">
                Tiket Terbit — <span x-text="lastSale?.invoice_no ?? ''"></span>
                · <span x-text="lastSale ? formatRupiah(lastSale.grand_total) : ''"></span>
            </h1>
            <div class="flex items-center gap-2">
                {{-- ⭐ F6.15 — cetak struk lewat bridge (satu-satunya yang boleh bicara printer) --}}
                <button type="button"
                        @click="printReceipt()"
                        :disabled="busy"
                        class="rounded-lg bg-sky-500 px-4 py-1.5 text-xs font-bold text-slate-950 disabled:opacity-50">
                    Cetak Struk
                </button>
                <button type="button" @click="ticketQr = []"
                        class="rounded-lg border border-slate-700 px-3 py-1 text-xs text-slate-300">Tutup</button>
            </div>
        </div>

        <div class="grid grid-cols-2 gap-4 sm:grid-cols-4">
            <template x-for="ticket in ticketQr" :key="ticket.ticket_no">
                <div class="rounded-xl border border-slate-800 bg-white p-2 text-center">
                    <img :src="ticket.url" :alt="'QR ' + ticket.ticket_no" class="mx-auto h-40 w-40">
                    <p class="mt-1 text-xs font-bold text-slate-900" x-text="ticket.ticket_no"></p>
                    <p class="text-[11px] text-slate-500" x-text="formatRupiah(ticket.amount)"></p>
                </div>
            </template>
        </div>
    </section>

</div>
@endsection
