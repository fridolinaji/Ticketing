#!/usr/bin/env python3
"""Update Base URL APK debug di tablet (DataStore protobuf, binary-safe).

Dipakai setiap kali IP PC dev berubah (ganti WiFi / router).

Contoh:
  python3 device-apps/tools/patch_loket_base_url.py 192.168.0.111:8010
  python3 device-apps/tools/patch_loket_base_url.py 127.0.0.1:8010

CATATAN PENTING:
- Base URL HANYA berlaku kalau IP tersebut ada di
  `device-apps/loket/src/debug/res/xml/network_security_config.xml`
  (whitelist cleartext). Kalau tidak, HTTP ditolak Android (targetSdk 35).
- Value rahasia TIDAK pernah dicetak — hanya nama key + panjang.
"""
import hashlib
import os
import subprocess
import sys

ADB = "/mnt/c/bstools/platform-tools/adb.exe"
PORT = "5045"
PKG = "id.mdd.ticketing.loket.debug"
REMOTE = "files/datastore/ticketing_device_config.preferences_pb"
SCRATCH = "/home/hype_amd/.hermes/profiles/ticketing/cache/scratch"
LOCAL_OLD = f"{SCRATCH}/ds_old.bin"
LOCAL_NEW = f"{SCRATCH}/ds_new.bin"


def env_clean():
    e = dict(os.environ)
    for k in ("ANDROID_VENDOR_KEYS", "ADB_VENDOR_KEYS", "ANDROID_SERIAL"):
        e.pop(k, None)
    return e


def adb(args, **kw):
    return subprocess.run([ADB, "-P", PORT] + args, env=env_clean(),
                          capture_output=True, timeout=kw.get("t", 90))


# ---------- protobuf mini-codec ----------
def read_varint(b, i):
    r = s = 0
    while True:
        x = b[i]
        i += 1
        r |= (x & 0x7F) << s
        if not (x & 0x80):
            return r, i
        s += 7


def write_varint(n):
    out = bytearray()
    while True:
        x = n & 0x7F
        n >>= 7
        if n:
            out.append(x | 0x80)
        else:
            out.append(x)
            break
    return bytes(out)


def parse_fields(b):
    out, i = [], 0
    while i < len(b):
        key, i = read_varint(b, i)
        fn, wt = key >> 3, key & 7
        if wt == 0:
            v, i = read_varint(b, i)
            out.append((fn, wt, v))
        elif wt == 2:
            ln, i = read_varint(b, i)
            out.append((fn, wt, b[i:i + ln]))
            i += ln
        elif wt == 5:
            out.append((fn, wt, b[i:i + 4]))
            i += 4
        elif wt == 1:
            out.append((fn, wt, b[i:i + 8]))
            i += 8
        else:
            raise ValueError(f"wiretype {wt} tidak didukung")
    return out


def emit_fields(fields):
    out = bytearray()
    for fn, wt, v in fields:
        out += write_varint((fn << 3) | wt)
        if wt == 0:
            out += write_varint(v)
        elif wt == 2:
            out += write_varint(len(v)) + v
        else:
            out += v
    return bytes(out)


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        sys.exit(1)

    target = sys.argv[1].strip().rstrip("/")
    if ":" not in target:
        print("ERROR: format harus <host>:<port>, contoh 192.168.0.111:8010")
        sys.exit(1)
    new_url = f"http://{target}/"

    # device selector: pakai USB kalau ada, else TCP
    devs = adb(["devices"], t=30).stdout.decode(errors="replace")
    sel = None
    for line in devs.splitlines():
        if line.startswith("TN") and "\tdevice" in line:
            sel = line.split("\t")[0]
            break
    if sel is None:
        for line in devs.splitlines():
            if "192.168." in line and "\tdevice" in line:
                sel = line.split("\t")[0]
                break
    if sel is None:
        print("ERROR: tablet tidak ditemukan via ADB (USB atau TCP).")
        print("  devices yang terlihat:")
        for line in devs.splitlines():
            print("   ", line)
        sys.exit(2)
    print(f"[0] tablet: {sel}")

    print("[1] ambil DataStore (exec-out, binary-safe)")
    p = adb(["-s", sel, "exec-out", f"run-as {PKG} cat {REMOTE}"], t=90)
    data = p.stdout
    if not data:
        print("   GAGAL: file kosong. stderr:", p.stderr.decode(errors="replace")[:200])
        sys.exit(1)
    print(f"   ukuran={len(data)} sha256={hashlib.sha256(data).hexdigest()[:16]}")

    print("[2] parse protobuf & ganti base_url")
    old_url = None
    for fn, wt, v in parse_fields(data):
        if fn != 1 or wt != 2:
            continue
        for efn, ewt, ev in parse_fields(v):
            if efn == 1 and ewt == 2:
                print(f"   key: {ev.decode(errors='replace')}")
            elif efn == 2 and ewt == 2:
                for vfn, vwt, vv in parse_fields(ev):
                    if vwt == 2 and isinstance(vv, (bytes, bytearray)):
                        if vv.startswith(b"http"):
                            old_url = vv.decode(errors="replace")

    if old_url is None:
        print("   base_url tidak ditemukan")
        sys.exit(3)
    print(f"   base_url lama: {old_url}")
    print(f"   base_url baru: {new_url}")

    old_b = old_url.encode()
    new_b = new_url.encode()
    new_top = []
    for fn, wt, v in parse_fields(data):
        if fn != 1 or wt != 2:
            new_top.append((fn, wt, v))
            continue
        new_entry = []
        for efn, ewt, ev in parse_fields(v):
            if efn == 2 and ewt == 2:
                new_val = []
                for vfn, vwt, vv in parse_fields(ev):
                    if vwt == 2 and isinstance(vv, (bytes, bytearray)) and old_b in vv:
                        vv = vv.replace(old_b, new_b)
                    new_val.append((vfn, vwt, vv))
                new_entry.append((efn, ewt, emit_fields(new_val)))
            else:
                new_entry.append((efn, ewt, ev))
        new_top.append((fn, wt, emit_fields(new_entry)))

    newdata = emit_fields(new_top)
    print(f"   file baru: {len(newdata)} byte sha256={hashlib.sha256(newdata).hexdigest()[:16]}")

    print("[3] tulis balik (stdin, tanpa shell redirect)")
    proc = subprocess.Popen(
        [ADB, "-P", PORT, "-s", sel, "shell", f"run-as {PKG} sh -c 'cat > {REMOTE}'"],
        env=env_clean(), stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
    so, se = proc.communicate(input=newdata, timeout=90)
    print(f"   stdout={so.decode(errors='replace').strip()[:100]!r} "
          f"stderr={se.decode(errors='replace').strip()[:100]!r}")

    print("[4] verifikasi baca balik")
    back = adb(["-s", sel, "exec-out", f"run-as {PKG} cat {REMOTE}"], t=90).stdout
    ok = back == newdata
    print(f"   ukuran={len(back)} identik={'YA ✅' if ok else 'TIDAK ❌'}")
    print(f"   ada URL baru?   {'YA' if new_b in back else 'TIDAK'}")
    print(f"   masih URL lama? {'YA (perlu dibersihkan)' if old_b in back else 'TIDAK (bagus)'}")

    # bersihkan file scratch berisi secret
    for f in (LOCAL_OLD, LOCAL_NEW):
        try:
            os.remove(f)
        except OSError:
            pass

    if not ok:
        sys.exit(4)
    print("\n✅ Base URL APK sekarang:", new_url)


if __name__ == "__main__":
    main()
