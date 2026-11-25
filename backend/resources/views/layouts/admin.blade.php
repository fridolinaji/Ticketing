<!DOCTYPE html>
<html lang="id" class="h-full">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1">
    <meta name="csrf-token" content="{{ csrf_token() }}">
    <title>@yield('title', 'Ticketing Wahana')</title>
    @vite(['resources/css/app.css', 'resources/js/app.js'])
</head>
<body class="h-full bg-slate-100 text-slate-800 antialiased">
<div class="min-h-full flex">
    {{-- Sidebar --}}
    <aside class="w-64 shrink-0 bg-slate-900 text-slate-200 flex flex-col">
        <div class="h-16 flex items-center px-5 border-b border-slate-800">
            <span class="text-lg font-semibold tracking-tight">Ticketing Wahana</span>
        </div>
        <nav class="flex-1 overflow-y-auto py-4 text-sm">
            <p class="px-5 pb-2 text-xs uppercase tracking-wider text-slate-500">Menu</p>
            <ul class="space-y-1 px-3">
                <li>
                    <a href="{{ route('dashboard') }}"
                       class="block rounded px-3 py-2 hover:bg-slate-800 {{ request()->routeIs('dashboard') ? 'bg-slate-800 text-white' : '' }}">
                        Dashboard
                    </a>
                </li>
                @php
                    // ⭐ F8.5 — pemetaan menu → route. SEBELUMNYA href memakai
                    //   ternary yang hanya punya 2 cabang (Produk & Lisensi);
                    //   sisanya jatuh ke '#' ⇒ klik tidak navigate apa pun.
                    //   Sekarang setiap menu punya route + route-pattern untuk
                    //   penanda "menu aktif".
                    $menu = [
                        'Master Data' => [
                            'master.product'   => ['Produk',    'admin.products.import.page',  'admin.products.import.*'],
                            'master.sector'    => ['Wahana',    'admin.wahana.index',           'admin.wahana.*'],
                            'master.terminal'  => ['Terminal',  'admin.terminal.index',         'admin.terminal.*'],
                            'master.gate'      => ['Gate',      'admin.gate.index',             'admin.gate.*'],
                        ],
                        'Transaksi' => [
                            'transaction.topup'  => ['Top-up',  'admin.topup.index',  'admin.topup.*'],
                            'transaction.refund' => ['Refund',  'admin.refund.index', 'admin.refund.*'],
                        ],
                        'Sistem' => [
                            'license.view'  => ['Lisensi',    'admin.license.index', 'admin.license.*'],
                            'device.view'   => ['Device',     'admin.device.index',  'admin.device.*'],
                            'settings.view' => ['Pengaturan', 'admin.settings',      'admin.settings'],
                        ],
                    ];
                    $user = auth()->user();

                    // ⭐ F4.7 — daftar halaman laporan, dikelompokkan & difilter permission.
                    $reports = \App\Support\Report\ReportRegistry::visibleTo($user);
                    $reportGroups = \App\Support\Report\ReportRegistry::groups();
                @endphp

                {{-- ⭐ F4.7 — Laporan (dibangun dari registry, permission = fail-closed) --}}
                @foreach ($reportGroups as $group)
                    @php $items = collect($reports)->where('group', $group); @endphp
                    @if ($items->isNotEmpty())
                        <li class="mt-4 px-3 text-xs uppercase tracking-wider text-slate-500">{{ $group }}</li>
                        @foreach ($items as $slug => $report)
                            <li>
                                <a href="{{ route('admin.reports.show', $slug) }}"
                                   class="block rounded px-3 py-2 hover:bg-slate-800 text-slate-300 {{ request()->route('slug') === $slug ? 'bg-slate-800 text-white' : '' }}">
                                    {{ $report['title'] }}
                                </a>
                            </li>
                        @endforeach
                    @endif
                @endforeach

                @foreach ($menu as $group => $items)
                    <li class="mt-4 px-3 text-xs uppercase tracking-wider text-slate-500">{{ $group }}</li>
                    @foreach ($items as $perm => $meta)
                        @php [$label, $routeName, $activePattern] = $meta; @endphp
                        @if ($user?->role_name === 'SuperAdmin' || $user?->hasPermission($perm))
                            <li>
                                <a href="{{ route($routeName) }}"
                                   class="block rounded px-3 py-2 hover:bg-slate-800 text-slate-300 {{ request()->routeIs($activePattern) ? 'bg-slate-800 text-white' : '' }}">
                                    {{ $label }}
                                </a>
                            </li>
                        @endif
                    @endforeach
                @endforeach
            </ul>
        </nav>
        <div class="border-t border-slate-800 p-4 text-sm">
            <p class="font-medium text-white">{{ $userName ?? auth()->user()?->full_name }}</p>
            <p class="text-xs text-slate-400">{{ $roleName ?? auth()->user()?->role_name }}</p>
            <form method="POST" action="{{ route('logout') }}" class="mt-3">
                @csrf
                <button class="text-xs text-slate-400 hover:text-white">Keluar</button>
            </form>
        </div>
    </aside>

    {{-- Konten --}}
    <div class="flex-1 flex flex-col">
        <header class="h-16 bg-white border-b border-slate-200 flex items-center justify-between px-6">
            <h1 class="text-base font-semibold">@yield('heading', 'Dashboard')</h1>
            <div class="text-xs text-slate-500">WIB · {{ now()->format('d M Y H:i') }}</div>
        </header>

        <main class="flex-1 p-6">
            @if (session('license_error'))
                <div class="mb-4 rounded-lg border border-amber-300 bg-amber-50 px-4 py-3 text-sm text-amber-900">
                    {{ session('license_error') }}
                </div>
            @endif
            @if (session('status'))
                <div class="mb-4 rounded-lg border border-emerald-300 bg-emerald-50 px-4 py-3 text-sm text-emerald-900">
                    {{ session('status') }}
                </div>
            @endif
            @if ($errors->any())
                <div class="mb-4 rounded-lg border border-rose-300 bg-rose-50 px-4 py-3 text-sm text-rose-900">
                    <ul class="list-disc pl-4">
                        @foreach ($errors->all() as $e)<li>{{ $e }}</li>@endforeach
                    </ul>
                </div>
            @endif

            @yield('content')
        </main>
    </div>
</div>

@stack('scripts')
</body>
</html>
