/**
 * ⭐ F6.12 — Scan QR tiket via kamera (jsQR).
 *
 * Kenapa jsQR (bukan `BarcodeDetector`):
 *  - `BarcodeDetector` tidak ada di Firefox & Safari (hanya sebagian Chromium).
 *  - jsQR ≈ 40 KB, tanpa dependency, jalan di semua browser modern.
 *
 * ⭐ Scan QR Butuh **secure context** (`https://` atau `localhost`):
 *   `getUserMedia` ditolak di http:// biasa → inilah alasan TLS + CA
 *   internal di 24 tablet itu WAJIB (bukan formalitas).
 */

import jsQR from 'jsqr';

/**
 * @param {object} options
 * @param {HTMLVideoElement} options.video
 * @param {HTMLCanvasElement} options.canvas
 * @param {(value: string) => void} options.onResult
 * @param {(message: string) => void} [options.onError]
 */
export function createScanner({ video, canvas, onResult, onError = () => {} }) {
    let stream = null;
    let frame = null;
    let running = false;

    const context = canvas.getContext('2d', { willReadFrequently: true });

    function scanFrame() {
        if (!running || !stream) return;

        if (video.readyState === video.HAVE_ENOUGH_DATA) {
            canvas.width = video.videoWidth || 640;
            canvas.height = video.videoHeight || 480;

            context.drawImage(video, 0, 0, canvas.width, canvas.height);

            const image = context.getImageData(0, 0, canvas.width, canvas.height);
            const code = jsQR(image.data, image.width, image.height, {
                inversionAttempts: 'dontInvert',
            });

            if (code && code.data) {
                const value = code.data.trim();
                stop();
                onResult(value);
                return;
            }
        }

        frame = requestAnimationFrame(scanFrame);
    }

    async function start() {
        if (running) return;

        if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia) {
            onError('Kamera tidak tersedia di browser ini.');
            return;
        }

        if (!window.isSecureContext) {
            onError('Kamera butuh koneksi HTTPS (atau localhost). Tanpa itu kamera dinonaktifkan browser.');
            return;
        }

        try {
            stream = await navigator.mediaDevices.getUserMedia({
                video: { facingMode: 'environment' },
                audio: false,
            });

            video.srcObject = stream;
            video.setAttribute('playsinline', 'true');
            video.muted = true;

            await video.play();

            running = true;
            scanFrame();
        } catch (error) {
            const name = error && error.name;
            if (name === 'NotAllowedError') {
                onError('Izin kamera ditolak. Izinkan kamera di pengaturan browser.');
            } else if (name === 'NotFoundError') {
                onError('Tidak ada kamera yang terdeteksi pada perangkat ini.');
            } else {
                onError('Kamera tidak bisa dibuka: ' + String((error && error.message) || error));
            }
        }
    }

    function stop() {
        running = false;

        if (frame) {
            cancelAnimationFrame(frame);
            frame = null;
        }

        if (stream) {
            stream.getTracks().forEach((track) => track.stop());
            stream = null;
        }

        if (video) {
            video.srcObject = null;
        }
    }

    return { start, stop, isRunning: () => running };
}

/**
 * Ambil kode tiket dari QR.
 *
 * Format QR tiket yang dipakai: `TKL-2026-000123` (atau URL yang memuatnya).
 */
export function extractTicketCode(raw) {
    if (!raw) return '';

    const value = String(raw).trim();

    // QR berisi URL → ambil bagian terakhir (kode tiket).
    if (/^https?:\/\//i.test(value)) {
        try {
            const url = new URL(value);
            const last = url.pathname.replace(/\/+$/, '').split('/').pop();
            if (last) return decodeURIComponent(last);
        } catch (e) {
            /* bukan URL valid → pakai apa adanya */
        }
    }

    return value;
}
