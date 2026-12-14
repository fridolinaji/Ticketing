"""Tahan koneksi ADB-over-TCP ke tablet dan laporkan balasan handshake.

adbd di tablet menerima koneksi TCP tetapi tidak memproses CNXN (state
`offline`). Skrip ini menahan satu sesi CNXN terbuka agar:
  * bila adbd sebenarnya hanya lambat, balasan tetap tertangkap; dan
  * bila adbd|maxclients|其实 masih ada sesi basi, sesi basi itu terlihat.

Dipakai sebagai diagnosis, read-only terhadap tablet.
"""
import socket
import struct
import binascii
import sys
import time

HOST = sys.argv[1] if len(sys.argv) > 1 else "192.168.1.22"
PORT = int(sys.argv[2]) if len(sys.argv) > 2 else 5555
HOLD_SECONDS = int(sys.argv[3]) if len(sys.argv) > 3 else 300

CNXN = 0x4E584E43
NAMES = {0x4E584E43: "CNXN", 0x48545541: "AUTH", 0x59414B4F: "OKAY",
         0x45534C43: "CLSE", 0x4E45504F: "OPEN"}


def build_cnxn():
    payload = b"host::features=shell_v2,cmd,stat_v2\x00"
    header = struct.pack("<6I", CNXN, 0x01000000, 4096, len(payload),
                         binascii.crc32(payload) & 0xFFFFFFFF, 0xFFFFFFFF)
    return header + payload


def main():
    deadline = time.time() + HOLD_SECONDS
    attempt = 0
    while time.time() < deadline:
        attempt += 1
        try:
            s = socket.create_connection((HOST, PORT), timeout=10)
        except Exception as exc:
            print(f"[{time.strftime('%H:%M:%S')}] attempt#{attempt} connect gagal: "
                  f"{type(exc).__name__}: {exc}", flush=True)
            time.sleep(5)
            continue
        s.settimeout(20)
        try:
            s.sendall(build_cnxn())
            print(f"[{time.strftime('%H:%M:%S')}] attempt#{attempt} CNXN dikirim, "
                  f"menunggu balasan adbd ...", flush=True)
            header = s.recv(24)
            if len(header) >= 8:
                cmd = struct.unpack("<I", header[:4])[0]
                arg0 = struct.unpack("<I", header[4:8])[0]
                print(f"[{time.strftime('%H:%M:%S')}] BALASAN: "
                      f"{NAMES.get(cmd, hex(cmd))} arg0={hex(arg0)}", flush=True)
                s.close()
                return 0
            print(f"[{time.strftime('%H:%M:%S')}] attempt#{attempt} "
                  f"recv kosong (len={len(header)})", flush=True)
        except socket.timeout:
            print(f"[{time.strftime('%H:%M:%S')}] attempt#{attempt} "
                  f"timeout 20s - adbd diam", flush=True)
        except Exception as exc:
            print(f"[{time.strftime('%H:%M:%S')}] attempt#{attempt} "
                  f"{type(exc).__name__}: {exc}", flush=True)
        finally:
            try:
                s.close()
            except Exception:
                pass
        time.sleep(5)
    print("[selesai] tidak ada balasan handshake dalam batas waktu", flush=True)
    return 1


if __name__ == "__main__":
    raise SystemExit(main())
