#!/usr/bin/env python3
"""
⭐ DEMO BRIDGE STUB — TKL Ecopark (bukan bridge produksi!)

Untuk apa file ini
------------------
Bridge **asli** adalah aplikasi Kotlin (device-apps/bridge) yang jalan di tablet
dan bicara ke hardware (kartu, gerbang, printer). Di PC/dev tidak ada tablet
dan tidak ada printer ⇒ test E2E & demo web app butuh sesuatu yang menjawab
dengan protokol yang sama.

Stub ini hanya weakening **demosi/otomatis test**:
  - endpoint & bentuk JSON sama persis dengan bridge asli
  - TIDAK ada hardware: gerbang = log saja, kartu = dummy, printer = log saja
  - token & binding loopback tetap ditaati (supaya tidak mengendalkaneti!”

⚠️ JANGAN dipakai di produksi. Di lapangan, bridge asli (Kotlin) yang dipakai.

Jalankan:
    python3 backend/tools/bridge-demo-stub.py --port 8143
"""

import argparse
import json
import os
import pathlib
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

VERSION = "demo-stub-1.0"
def _bridge_token() -> str:
    """Token bridge: env var lebih dulu, lalu .env. Tidak ada secret di supervisor."""
    token = os.environ.get("BRIDGE_TOKEN", "")
    if token:
        return token
    env_path = pathlib.Path(__file__).resolve().parent.parent / ".env"
    if env_path.exists():
        for line in env_path.read_text(encoding="utf-8").splitlines():
            if line.startswith("BRIDGE_TOKEN="):
                return line.split("=", 1)[1].strip().strip('"').strip("'")
    return ""


# Token bridge WAJIB sama dengan BRIDGE_TOKEN di .env (web app mengirim header ini).
BRIDGE_TOKEN = _bridge_token()


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    # ── CORS + Private Network Access (sama seperti bridge asli) ──────
    def _cors(self):
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type, X-Bridge-Token")
        self.send_header("Access-Control-Allow-Private-Network", "true")
        self.send_header("Access-Control-Max-Age", "600")

    def _send(self, code: int, payload: dict):
        body = json.dumps(payload).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self._cors()
        self.end_headers()
        self.wfile.write(body)

    def log_message(self, format, *args):
        print(f"[{time.strftime('%H:%M:%S')}] {self.address_string()} {format % args}", flush=True)

    def do_OPTIONS(self):
        self.send_response(204)
        self._cors()
        self.send_header("Content-Length", "0")
        self.end_headers()

    def do_GET(self):
        if self.path.startswith("/health"):
            self._send(200, {
                "ok": True,
                "mode": "loket",
                "version": VERSION,
                "demo": True,
                "reader_ok": True,
                "barrier_ok": True,
                "printer_ok": True,
                "uptime_s": int(time.time() - START),
            })
        elif self.path.startswith("/"):
            self._send(200, {
                "service": "tkl-demo-bridge-stub",
                "version": VERSION,
                "demo": True,
                "endpoints": ["/health", "/card/read", "/barrier/open", "/barrier/close", "/print/receipt"],
            })
        else:
            self._send(404, {"error": "not_found"})

    def do_POST(self):
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b""
        try:
            body = json.loads(raw.decode("utf-8")) if raw else {}
        except Exception:
            body = {}

        # ⭐ Kalau token tidak dikonfigurasi (dev), bridge mengizinkan — sama seperti
        #   bridge asli yang auth-nya dimatikan kalau BRIDGE_TOKEN kosong.
        if BRIDGE_TOKEN:
            token = self.headers.get("X-Bridge-Token", "")
            if token != BRIDGE_TOKEN:
                self._send(401, {"error": "unauthorized"})
                return

        path = self.path.split("?")[0]
        print(f"  → POST {path} {json.dumps(body)[:300]}", flush=True)

        if path == "/barrier/open":
            self._send(200, {"ok": True, "state": "OPEN", "channel": body.get("channel", 1)})
        elif path == "/barrier/close":
            self._send(200, {"ok": True, "state": "CLOSED"})
        elif path == "/card/read":
            self._send(200, {
                "ok": True,
                "uid": "04A1B2C3D4E5F6",
                "value": "DEMO-VALUE-001",
                "counter": 1,
            })
        elif path == "/print/receipt":
            lines = body.get("lines") or []
            self._send(200, {"printed": True, "bytes": len(lines) * 32, "lines": len(lines)})
        else:
            self._send(404, {"error": "not_found"})


START = time.time()

if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8143)
    parser.add_argument("--host", default="127.0.0.1")
    args = parser.parse_args()

    print(f"⭐ DEMO bridge stub listening on http://{args.host}:{args.port}", flush=True)
    ThreadingHTTPServer((args.host, args.port), Handler).serve_forever()
