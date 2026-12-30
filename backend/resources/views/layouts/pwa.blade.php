<!DOCTYPE html>
<html lang="id">
<head>
    <meta charset="utf-8">
    <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
    <meta name="csrf-token" content="{{ csrf_token() }}">

    {{-- ⭐ Konfigurasi bridge (HTTP lokal 127.0.0.1:8xxx) --}}
    <meta name="bridge-url" content="{{ $bridgeUrl ?? '' }}">
    <meta name="bridge-token" content="{{ $bridgeToken ?? '' }}">

    <title>@yield('title', 'Ticketing Wahana')</title>

    {{-- ⭐ PWA: manifest + service worker (gate/loket bisa di-install & offline) --}}
    <link rel="manifest" href="/manifest.webmanifest">
    <meta name="theme-color" content="#0f172a">
    <meta name="mobile-web-app-capable" content="yes">
    <meta name="apple-mobile-web-app-capable" content="yes">
    <meta name="apple-mobile-web-app-status-bar-style" content="black-translucent">

    @vite(['resources/css/app.css', 'resources/js/pwa.js'])
</head>
<body class="min-h-screen bg-slate-950 text-slate-100 antialiased">
    @yield('content')

    <script nonce="{{ $cspNonce ?? '' }}">
        // ⭐ Daftarkan service worker (shell gate/loket ter-cache → bisa dibuka
        //   saat server lokal mati).
        if ('serviceWorker' in navigator) {
            window.addEventListener('load', function () {
                navigator.serviceWorker.register('/sw.js').catch(function () {});
            });
        }
    </script>
</body>
</html>
