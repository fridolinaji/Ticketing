#!/usr/bin/env python3
"""
Oracle harness — rujukan implementasi card engine MDD (kartu MIFARE).

Tujuan: menjadi ORACLE yang bisa dibandingkan dengan device asli (tablet gate).
Semua operasi WAJIB bisa dijalankan TANPA device, supaya device hanya dipakai
untuk VERIFIKASI — bukan untuk mencari tahu algoritma.

⚠️ KEAMANAN
  - Nilai kunci TIDAK pernah dicetak; hanya sha256[:16] + entropy.
  - File material TIDAK boleh masuk version control.

Perintah:
  extract --out <file> [--data <hex>]   # ambil kunci 3DES dari libnative-lib.so
  cert    --material <file>             # generate debug_response (mode server)
  decode  --material <file> --hex ...   # decode debug_response
  probe   --host <ip> --port <p> ...    # bandingkan server lokal vs device
"""
import argparse, hashlib, json, math, os, pathlib, secrets, struct, subprocess, sys

SO_CANDIDATES = [
    "/home/hype_amd/workspace/ticketing-wahana/device-apps/card-reader-vendor/src/main/jniLibs/armeabi-v7a/libnative-lib.so",
    "/home/hype_amd/.hermes/profiles/ticketing/cache/scratch/apk/so/lib/armeabi-v7a/libnative-lib.so",
    "/home/hype_amd/.hermes/profiles/ticketing/cache/scratch/apk/x/lib/armeabi-v7a/libnative-lib.so",
]
# ⭐ DIVERIFIKASI dari disassembly getKeyJNI (27 Nov 2026):
#   movs r1, #0x18          -> panjang = 24 byte (kunci 3DES)
#   ldr  r0,[pc,#0x24]      -> literal pool 0x3f74e
#   add  r0,pc              -> PC-relative. Thumb-2: PC = insn + 4 (TIDAK align!)
#                              0x3f74e + 0x3d8ea = 0x7d038   ← alamat data
#   vld1.8 {d16,d17},[r0]! -> 16 byte ; vldr d18,[r0] -> +8 byte = 24 byte
#
# ⚠️ SEBELUMNYA 0x7D036 — OFF-BY-2 (salah hitung PC sebagai insn+2).
#   0x7d036 → byte NON-ASCII (sampah), 0x7d038 → 24 byte ASCII valid.
KEY_ADDR = 0x7D038
KEY_LEN  = 24
CIPHER   = "des-ede3-cbc"


def _segments(path):
    d = pathlib.Path(path).read_bytes()
    e_phoff = struct.unpack_from("<I", d, 0x1C)[0]
    e_phentsize = struct.unpack_from("<H", d, 0x2A)[0]
    e_phnum = struct.unpack_from("<H", d, 0x2C)[0]
    segs = []
    for i in range(e_phnum):
        off = e_phoff + i * e_phentsize
        p_type, p_offset, p_vaddr, _pp, p_filesz, p_memsz = struct.unpack_from("<IIIIII", d, off)
        if p_type == 1:
            segs.append((p_vaddr, p_memsz, p_offset, p_filesz))
    return d, segs


def elf_read(path, vaddr, size):
    d, segs = _segments(path)
    for v, mem, off, fsz in segs:
        if v <= vaddr < v + fsz:
            fo = off + (vaddr - v)
            return d[fo:fo + size]
    return b""


def entropy(x):
    c = {}
    for b in x:
        c[b] = c.get(b, 0) + 1
    n = len(x) or 1
    return -sum((v / n) * math.log2(v / n) for v in c.values())


def des3_cbc_encrypt(key, iv, data):
    """3DES-CBC tanpa padding — lewat openssl CLI (pycryptodome tidak tersedia).
    Input harus kelipatan 8 byte; output = panjang input."""
    if len(data) % 8:
        raise RuntimeError(f"panjang data harus kelipatan 8 (no-padding), dapat {len(data)}")
    p = subprocess.run(
        ["openssl", "enc", "-{}".format(CIPHER), "-K", key.hex(), "-iv", iv.hex(),
         "-nopad", "-nosalt"],
        input=data, capture_output=True)
    if p.returncode != 0:
        raise RuntimeError("openssl gagal: " + p.stderr.decode()[:200])
    return p.stdout


def des3_cbc_decrypt(key, iv, data):
    p = subprocess.run(
        ["openssl", "enc", "-d", "-{}".format(CIPHER), "-K", key.hex(), "-iv", iv.hex(),
         "-nopad", "-nosalt"],
        input=data, capture_output=True)
    if p.returncode != 0:
        raise RuntimeError("openssl decrypt gagal: " + p.stderr.decode()[:200])
    return p.stdout


def load_material(path):
    m = json.loads(pathlib.Path(path).read_text())
    key = bytes.fromhex(m["key_3des_hex"])
    data = bytes.fromhex(m["data_hex"])
    if len(key) != KEY_LEN:
        raise RuntimeError(f"kunci harus {KEY_LEN} byte, dapat {len(key)}")
    return key, data


def build_debug_response(key, data, iv=None):
    """Replika generateDebugCert() dari MifareTicketing:
         hex( 3DES-CBC(no-padding, key=getKeyJNI(), data=getDataJNI()) )
    Panjang data harus kelipatan 8; kalau tidak, di-zero-pad ke kelipatan 8
    (perilaku native perlu dikonfirmasi dengan device — lihat README)."""
    iv = iv or secrets.token_bytes(8)
    if len(data) % 8:
        data = data + b"\x00" * (8 - len(data) % 8)
    enc = des3_cbc_encrypt(key, iv, data)
    plain = des3_cbc_decrypt(key, iv, enc)
    return {"debug_response": enc.hex(), "iv_hex": iv.hex(),
            "plain_len": len(plain),
            "plain_sha256": hashlib.sha256(plain).hexdigest()}


def cmd_extract(a):
    so = next((p for p in SO_CANDIDATES if os.path.exists(p)), None)
    if not so:
        print("ERROR: libnative-lib.so tidak ditemukan", file=sys.stderr)
        return 2
    key = elf_read(so, KEY_ADDR, KEY_LEN)
    if len(key) != KEY_LEN:
        print(f"ERROR: kunci terbaca {len(key)} byte (virus {KEY_LEN})", file=sys.stderr)
        return 2
    data = bytes.fromhex(a.data) if a.data else b"\x00" * 16
    mat = {
        "source_so": so,
        "key_3des_hex": key.hex(),
        "key_sha256": hashlib.sha256(key).hexdigest(),
        "key_entropy": round(entropy(key), 3),
        "data_hex": data.hex(),
        "note": "RAHASIA. Jangan commit. Simpan di lokasi secret mode 600.",
    }
    out = pathlib.Path(a.out)
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_text(json.dumps(mat, indent=2))
    os.chmod(out, 0o600)
    print(f"OK material -> {out} (mode 600)")
    print(f"   key  : {KEY_LEN} byte, entropy={mat['key_entropy']}, sha256={mat['key_sha256'][:16]}...")
    print(f"   data : {len(data)} byte")
    return 0


def cmd_cert(a):
    key, data = load_material(a.material)
    r = build_debug_response(key, data)
    print(f"debug_response : {r['debug_response']}")
    print(f"iv_hex         : {r['iv_hex']}")
    print(f"plain_len      : {r['plain_len']}  sha256={r['plain_sha256'][:16]}...")
    return 0


def cmd_decode(a):
    key, _ = load_material(a.material)
    raw = bytes.fromhex(a.hex)
    out = des3_cbc_decrypt(key, bytes.fromhex(a.iv), raw)
    print(f"len={len(out)} sha256={hashlib.sha256(out).hexdigest()[:16]}")
    if a.show:
        print(repr(out))
    return 0


def cmd_probe(a):
    import urllib.request
    body = json.dumps({"debug_token": a.token, "sn": a.sn,
                        "enable_mdd_card": 1}).encode()
    req = urllib.request.Request(
        f"http://{a.host}:{a.port}/dolan/v1/key-ceremony", data=body,
        headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=15) as r:
        out = json.loads(r.read())
    d = out.get("data") or {}
    print(json.dumps({"http": r.status,
                      "code": (out.get("response") or {}).get("code"),
                      "state": d.get("state"),
                      "debug_response_len": len(d.get("debug_response") or ""),
                      "created_at": d.get("created_at"),
                      "expired_at": d.get("expired_at")}, indent=2))
    return 0


def main():
    ap = argparse.ArgumentParser(description=__doc__,
                                 formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    e = sub.add_parser("extract"); e.add_argument("--out", required=True)
    e.add_argument("--data", default=""); e.set_defaults(fn=cmd_extract)
    c = sub.add_parser("cert"); c.add_argument("--material", required=True); c.set_defaults(fn=cmd_cert)
    d = sub.add_parser("decode"); d.add_argument("--material", required=True)
    d.add_argument("--hex", required=True); d.add_argument("--iv", required=True)
    d.add_argument("--show", action="store_true"); d.set_defaults(fn=cmd_decode)
    p = sub.add_parser("probe"); p.add_argument("--host", required=True)
    p.add_argument("--port", default="80"); p.add_argument("--token", default="")
    p.add_argument("--sn", default=""); p.set_defaults(fn=cmd_probe)
    a = ap.parse_args()
    return a.fn(a)


if __name__ == "__main__":
    sys.exit(main())
