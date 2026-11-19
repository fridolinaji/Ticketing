/**
 * ⭐ F6.12 — Client bridge native (HTTP lokal `127.0.0.1:8xxx`).
 *
 * Bridge adalah "tangan hardware": web app memanggilnya untuk membuka
 * gerbang, baca kartu, atau cetak struk.
 *
 * Aturan penting:
 *  - Timeout **pendek** (default 4 detik) → error JELAS, bukan spinner selamanya.
 *  - Header `X-Bridge-Token` dikirim (bridge WAJIB token).
 *  - Error dikembalikan sebagai nilai (tidak dilempar) → Alpine mudah menampilkan.
 */

/** Ambil konfigurasi bridge dari meta tag (di-set server). */
export function bridgeConfig() {
    const read = (name) => {
        const el = document.querySelector(`meta[name="${name}"]`);
        return el ? el.getAttribute('content') || '' : '';
    };

    return {
        url: (read('bridge-url') || 'http://127.0.0.1:8143').replace(/\/+$/, ''),
        token: read('bridge-token') || '',
    };
}

/**
 * Panggil bridge.
 *
 * @returns {Promise<{ok: boolean, status: number, data: ?object, error?: string, detail?: string}>}
 */
export async function bridgeFetch(path, options = {}) {
    const { method = 'GET', body = null, timeout = 4000 } = options;
    const { url, token } = bridgeConfig();

    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), timeout);

    try {
        const response = await fetch(`${url}${path}`, {
            method,
            signal: controller.signal,
            headers: {
                ...(body ? { 'Content-Type': 'application/json' } : {}),
                ...(token ? { 'X-Bridge-Token': token } : {}),
            },
            body: body ? JSON.stringify(body) : undefined,
        });

        const text = await response.text();
        let data = null;
        try {
            data = text ? JSON.parse(text) : null;
        } catch (e) {
            data = { raw: text };
        }

        if (!response.ok) {
            return {
                ok: false,
                status: response.status,
                data,
                error: data && data.error ? data.error : `Bridge menolak (HTTP ${response.status})`,
            };
        }

        return { ok: true, status: response.status, data };
    } catch (error) {
        const aborted = error && error.name === 'AbortError';

        return {
            ok: false,
            status: 0,
            data: null,
            error: aborted
                ? 'Bridge tidak merespons (timeout). Pastikan aplikasi bridge berjalan.'
                : 'Bridge tidak bisa dihubungi. Pastikan aplikasi bridge berjalan.',
            detail: String((error && error.message) || error),
        };
    } finally {
        clearTimeout(timer);
    }
}

/** Cek status bridge (dipakai untuk badge "online/offline"). */
export async function bridgeHealth() {
    return bridgeFetch('/health', { timeout: 2500 });
}
