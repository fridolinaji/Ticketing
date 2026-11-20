/* =============================================================================
 * ⭐ F6.12 — Service worker: shell gate/loket ter-cache.
 *
 * Tujuan: PWA gate & loket tetap TERBUKA saat server lokal mati, sehingga
 * operator masih bisa scan QR + validasi tiket (scope offline yang disepakati).
 *
 * Aturan:
 *  - Hanya GET, hanya same-origin (bridge `127.0.0.1:8xxx` & CDN luar TIDAK
 *    menyentuh cache).
 *  - `/api/*` TIDAK PERNAH di-cache (data dinamis; cache = data basi).
 *  - Navigasi: network-first → fallback cache (offline).
 *  - Aset statis: cache-first.
 * ============================================================================= */

const VERSION = 'ticketing-shell-v2';
const PRECACHE = ['/manifest.webmanifest', '/icons/icon-192.png', '/icons/icon-512.png'];

self.addEventListener('install', (event) => {
    event.waitUntil(
        caches
            .open(VERSION)
            .then((cache) => cache.addAll(PRECACHE))
            .then(() => self.skipWaiting())
            .catch(() => self.skipWaiting())
    );
});

self.addEventListener('activate', (event) => {
    event.waitUntil(
        caches
            .keys()
            .then((keys) => Promise.all(keys.filter((key) => key !== VERSION).map((key) => caches.delete(key))))
            .then(() => self.clients.claim())
    );
});

self.addEventListener('fetch', (event) => {
    const request = event.request;

    if (request.method !== 'GET') return;

    let url;
    try {
        url = new URL(request.url);
    } catch (e) {
        return;
    }

    // ⭐ Hanya same-origin. Bridge (127.0.0.1:8xxx) & asset CDN luar dilewati.
    if (url.origin !== self.location.origin) return;

    // ⭐ API tidak pernah di-cache (data dinamis).
    if (url.pathname.startsWith('/api/')) return;

    // Navigasi: network-first, fallback ke cache (offline).
    if (request.mode === 'navigate') {
        event.respondWith(
            fetch(request)
                .then((response) => {
                    const copy = response.clone();
                    caches.open(VERSION).then((cache) => cache.put(request, copy)).catch(() => {});
                    return response;
                })
                .catch(() =>
                    caches
                        .match(request)
                        .then((cached) => cached || caches.match('/gate'))
                        .then((cached) => cached || new Response('Offline', { status: 503 }))
                )
        );
        return;
    }

    // Aset statis: cache-first.
    event.respondWith(
        caches.match(request).then((cached) => {
            if (cached) return cached;

            return fetch(request)
                .then((response) => {
                    if (response && response.ok && response.type === 'basic') {
                        const copy = response.clone();
                        caches.open(VERSION).then((cache) => cache.put(request, copy)).catch(() => {});
                    }
                    return response;
                })
                .catch(() => new Response('', { status: 504 }));
        })
    );
});


/* =============================================================================
 * ⭐ F6.13 — Background sync antrean offline.
 *
 * Saat browser mendukung Background Sync (`sync` event), browser memberi tahu
 * SW saat koneksi kembali. SW lalu meminta halaman yang terbuka untuk
 * mengirim antrean.
 *
 * ⚠️ Kenapa tidak POST langsung dari SW? Karena endpoint sinkron butuh
 *   **sesi staf + CSRF token** — SW tidak memegang sesi itu. Yang punya sesi
 *   adalah halaman → jadi SW hanya "menyiapkan" halaman ✓.
 *
 * Fallback: event `online` di halaman + flush saat halaman dibuka ✓
 * (selalu ada, tidak bergantung dukungan browser).
 * ============================================================================= */

self.addEventListener('sync', (event) => {
    if (event.tag !== 'ticketing-offline-queue') return;

    event.waitUntil(
        self.clients
            .matchAll({ type: 'window', includeUncontrolled: true })
            .then((clients) => {
                clients.forEach((client) => client.postMessage({ type: 'flush-offline-queue' }));
            })
            .catch(() => {})
    );
});
