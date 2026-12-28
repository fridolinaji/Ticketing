#!/usr/bin/env python3
"""
Simulator Palang Gerbang (controller relay 4 channel) — untuk **membuktikan**
bahwa APK Gate benar-benar membuka palang **tanpa perangkat Gate asli**.

28 Des 2026 — Aji: "kita tidak bisa uji palangnya apakah benar-benar terbuka
oleh APK Gate" ⇒ tool ini menutup celah itu.

Protokol controller relay4 (dari `docs/device/Kontrak-Device.md` §5,
hasil decompile APK Gate vendor `GP18Q_1.56`):

    buka   : *OUT{n}ON#    -> OUTPUT ON OK
    tutup  : *OUT{n}OFF#   -> OUTPUT OFF OK
    trigger: *TRIG{n}#     -> TRIGGER OK

Mode:
  * `--tcp-port N`   ⇒ TCP server (dipakai Gate di tablet ⇒ uji end-to-end).
  * `--pty`          ⇒ buat pty lokal (untuk uji jalur serial di mesin dev).

Opsi skenario:
  * `--no-response`  ⇒ diamkan respons (simulasi palang mati ⇒ harus refund).
  * `--delay-ms N`  ⇒ tunda respons (simulasi palang lambat).
  * `--log FILE`     ⇒ jejak JSONL (bukti pembuka/tutup).

Tidak ada secret di sini — simulator cuma meniru protokol publik.
"""
from __future__ import annotations

import argparse
import json
import os
import pty
import socket
import sys
import threading
import time
from datetime import datetime, timezone

CHANNEL_COUNT = 4


def now_iso() -> str:
    return datetime.now(timezone.utc).astimezone().isoformat(timespec="seconds")


class BarrierSim:
    """Inti simulator: olah perintah, balas sesuai protokol relay4."""

    def __init__(self, log_path: str | None = None, no_response: bool = False,
                 delay_ms: int = 0):
        self.log_path = log_path
        self.no_response = no_response
        self.delay_ms = delay_ms
        self.state: dict[int, bool] = {n: False for n in range(1, CHANNEL_COUNT + 1)}
        self.lock = threading.Lock()
        self._log_fh = None
        if log_path:
            parent = os.path.dirname(os.path.abspath(log_path))
            if parent:
                os.makedirs(parent, exist_ok=True)
            self._log_fh = open(log_path, "a", encoding="utf-8")

    # ---------------------------------------------------------------- log
    def log(self, kind: str, **fields):
        row = {"ts": now_iso(), "event": kind, **fields}
        line = json.dumps(row, ensure_ascii=False)
        print(line, flush=True)
        if self._log_fh:
            self._log_fh.write(line + "\n")
            self._log_fh.flush()

    # ------------------------------------------------------------ process
    def handle(self, raw: str) -> str | None:
        """Terima satu perintah, kembalikan respons (atau None = diam)."""
        cmd = raw.strip()
        if not cmd:
            return None
        if self.delay_ms:
            time.sleep(self.delay_ms / 1000.0)
        if self.no_response:
            self.log("ignored", command=cmd)
            return None

        response = None
        with self.lock:
            if cmd.startswith("*OUT") and cmd.endswith("ON#"):
                ch = self._channel_of(cmd)
                if ch:
                    self.state[ch] = True
                    response = "OUTPUT ON OK"
            elif cmd.startswith("*OUT") and cmd.endswith("OFF#"):
                ch = self._channel_of(cmd)
                if ch:
                    self.state[ch] = False
                    response = "OUTPUT OFF OK"
            elif cmd.startswith("*TRIG") and cmd.endswith("#"):
                response = "TRIGGER OK"

        if response:
            self.log("command", command=cmd, response=response,
                     channels={str(k): v for k, v in sorted(self.state.items())})
        else:
            self.log("unknown", command=cmd)
        return response

    @staticmethod
    def _channel_of(cmd: str) -> int | None:
        digits = "".join(ch for ch in cmd if ch.isdigit())
        if not digits:
            return None
        ch = int(digits)
        return ch if 1 <= ch <= CHANNEL_COUNT else None

    # --------------------------------------------------------------- tcp
    def serve_tcp(self, port: int, host: str = "0.0.0.0"):
        srv = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        srv.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        srv.bind((host, port))
        srv.listen(8)
        self.log("listening", transport="tcp", host=host, port=port)
        while True:
            conn, addr = srv.accept()
            threading.Thread(target=self._client, args=(conn, addr), daemon=True).start()

    def _client(self, conn: socket.socket, addr):
        peer = f"{addr[0]}:{addr[1]}"
        self.log("client_connected", peer=peer)
        conn.settimeout(30)
        buf = ""
        try:
            while True:
                chunk = conn.recv(256)
                if not chunk:
                    break
                buf += chunk.decode("utf-8", errors="replace")
                # pemisah respons '#' atau newline; perintah juga diakhiri '#'
                while "#" in buf:
                    line, buf = buf.split("#", 1)
                    cmd = line + "#"
                    resp = self.handle(cmd)
                    if resp:
                        conn.sendall((resp + "\n").encode("utf-8"))
                if "\n" in buf:
                    line, buf = buf.split("\n", 1)
                    resp = self.handle(line)
                    if resp:
                        conn.sendall((resp + "\n").encode("utf-8"))
        except (socket.timeout, OSError):
            pass
        finally:
            try:
                conn.close()
            except OSError:
                pass
            self.log("client_disconnected", peer=peer)

    # --------------------------------------------------------------- pty
    def serve_pty(self):
        master, slave = pty.openpty()
        path = os.ttyname(slave)
        self.log("listening", transport="pty", path=path)
        self.log("hint", message=f"hubungkan device uji ke {path}")
        buf = ""
        while True:
            try:
                data = os.read(master, 256)
            except OSError:
                break
            buf += data.decode("utf-8", errors="replace")
            while "#" in buf:
                line, buf = buf.split("#", 1)
                resp = self.handle(line + "#")
                if resp:
                    os.write(master, (resp + "\n").encode("utf-8"))


def main() -> int:
    ap = argparse.ArgumentParser(description="Simulator palang gerbang (relay4)")
    ap.add_argument("--tcp-port", type=int, help="port TCP server")
    ap.add_argument("--pty", action="store_true", help="buat pty lokal")
    ap.add_argument("--host", default="0.0.0.0")
    ap.add_argument("--log", help="file jejak JSONL")
    ap.add_argument("--no-response", action="store_true", help="diamkan (simulasi palang mati)")
    ap.add_argument("--delay-ms", type=int, default=0, help="tunda respons")
    args = ap.parse_args()

    if not args.tcp_port and not args.pty:
        ap.error("harus pilih --tcp-port atau --pty")

    sim = BarrierSim(log_path=args.log, no_response=args.no_response, delay_ms=args.delay_ms)
    try:
        if args.pty:
            sim.serve_pty()
        else:
            sim.serve_tcp(args.tcp_port, args.host)
    except KeyboardInterrupt:
        sim.log("stopped")
    return 0


if __name__ == "__main__":
    sys.exit(main())
