#!/usr/bin/env python3
"""⭐⭐⭐ Helper provisioning device via UI (form Setup Gate/Loket).

Kenapa butuh helper:
- ROM SUNMI D2 Mini **mengkorup** `adb shell input text` kalau teks dikirim
  sekaligus (huruf hilang/tertukar). Workaround: ketik per karakter.
- Form provisioning punya BANYAK field (base URL, mid, tid, token, SN,
  shared key, device id) ⇒ butuh targeting field ke-N, bukan "field pertama".
- Keyboard virtual bisa **menutupi** field bawah ⇒ perlu scroll dulu.
- `clear_field()` tidak boleh jalan kalau fokus bukan di field target ⇒
  field sebelumnya bisa terhapus (bug yang pernah terjadi).

Perintah:
  list              → daftar EditText di layar (index, isi, bounds) + tombol
  get               → dump isi semua EditText
  focus             → index EditText yang sedang fokus
  set <i> <teks>    → ketik teks (literal) ke EditText ke-i, lalu verifikasi
  setfile <i> <f>   → ketik isi file ke EditText ke-i (RAHASIA, tidak dicetak)
  tab               → pindah fokus ke field berikutnya (KEYCODE_TAB)
  tap "<teks>"      → ketuk elemen yang teksnya persis sama
  save              → ketuk tombol "Simpan & Mulai"

Keluar: 0 = isi persis sama, 2 = tidak cocok, 1 = tidak bisa verifikasi.
"""
import os
import re
import subprocess
import sys
import time
from html import unescape

ADB = os.environ.get("ADB", "/mnt/c/bstools/platform-tools/adb.exe")
SERIAL = os.environ.get("SERIAL", "TN03201E40006")
XML_LOCAL = "/tmp/_adb_prov_ui.xml"

KEYCODE_DEL = "KEYCODE_DEL"
KEYCODE_MOVE_END = "KEYCODE_MOVE_END"
KEYCODE_TAB = "KEYCODE_TAB"

# Batas aman vertikal: field target harus berada di area ini supaya tidak
# tertutup keyboard virtual dan tidak keluar layar.
SAFE_TOP, SAFE_BOTTOM = 110, 520


def sh(*args, timeout=120):
    return subprocess.run([ADB, "-s", SERIAL, *args],
                          capture_output=True, text=True, timeout=timeout)


def dump_ui():
    sh("shell", "uiautomator", "dump", "/sdcard/_adb_prov_ui.xml")
    p = subprocess.run([ADB, "-s", SERIAL, "pull", "/sdcard/_adb_prov_ui.xml", XML_LOCAL],
                       capture_output=True, text=True, timeout=120)
    if p.returncode != 0 or not os.path.exists(XML_LOCAL) or os.path.getsize(XML_LOCAL) == 0:
        return None
    return open(XML_LOCAL, encoding="utf-8", errors="replace").read()


def nodes(xml, cls):
    out = []
    for m in re.finditer(r"<node ([^>]*?)>", xml):
        a = m.group(1)
        if f'class="{cls}"' in a:
            t = re.search(r'text="([^"]*)"', a)
            b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', a)
            fo = re.search(r'focused="([^"]*)"', a)
            out.append({
                "text": unescape(t.group(1)) if t else "",
                "focused": fo.group(1) == "true" if fo else False,
                "bounds": tuple(map(int, b.groups())) if b else None,
            })
    return out


def edits(xml):
    return nodes(xml, "android.widget.EditText")


def focused_index(xml):
    for i, e in enumerate(edits(xml)):
        if e["focused"]:
            return i
    return -1


def tap_text(xml, text):
    for n in nodes(xml, "android.widget.TextView") + nodes(xml, "android.widget.Button"):
        if n["text"] == text and n["bounds"]:
            x1, y1, x2, y2 = n["bounds"]
            sh("shell", "input", "tap", str((x1 + x2) // 2), str((y1 + y2) // 2))
            return True
    return False


def swipe_up():
    sh("shell", "input", "swipe", "683", "620", "683", "300", "250")


def swipe_down():
    sh("shell", "input", "swipe", "683", "300", "683", "620", "250")


def ime_shown():
    """Deteksi keyboard virtual lewat a11y dump (paling andal).

    ⭐ `dumpsys input_method | grep mInputShown` TIDAK andal di ROM ini
    (nilainya false padahal keyboard terlihat) ⇒ tap lalu mendarat di
    tombol keyboard dan mengetik huruf liar ke field yang sedang fokus
    (terbukti: "yy" nyangkut di field shared key).
    """
    xml = dump_ui()
    if not xml:
        return False
    pkgs = set(re.findall(r'package="([^"]+)"', xml))
    return any(
        ("inputmethod" in p.lower()) or ("latin" in p.lower()) or ("idvime" in p.lower())
        for p in pkgs
    )


def dismiss_ime():
    """Tutup keyboard virtual.

    WAJIB: tanpa ini, `input tap` ke field yang tertutup keyboard bisa
    mengenai tombol huruf dan menyisipkan karakter liar ke field yang
    sedang fokus (bug: "GATE01" -> "GATE01y").
    """
    for _ in range(4):
        if not ime_shown():
            return
        sh("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(1.0)
    # kalau BACK malah menutup aplikasi, tekan BACK lagi untuk buka
    for _ in range(3):
        r = sh("shell", "dumpsys window | grep -E 'mCurrentFocus'")
        if "ticketing" in (r.stdout or ""):
            break
        sh("shell", "input", "keyevent", "KEYCODE_BACK")
        time.sleep(0.8)


def scroll_to(index):
    """Pastikan EditText ke-`index` terlihat di area aman (di atas keyboard)."""
    for _ in range(8):
        xml = dump_ui()
        if xml is None:
            return False
        es = edits(xml)
        if index >= len(es):
            return False
        b = es[index]["bounds"]
        if not b:
            return False
        cy = (b[1] + b[3]) // 2
        if SAFE_TOP < cy < SAFE_BOTTOM:
            return True
        if cy >= SAFE_BOTTOM:
            swipe_up()
        else:
            swipe_down()
        time.sleep(0.9)
    return False


def focus_field(index):
    """Tap field ke-`index` sampai field itu yang fokus. Return index fokus."""
    for attempt in range(6):
        xml = dump_ui()
        if xml is None:
            return -1
        es = edits(xml)
        if index >= len(es):
            return -1
        b = es[index]["bounds"]
        if not b:
            return -1
        dismiss_ime()  # ⛔ tanpa ini tap bisa mengenai tombol keyboard
        xml = dump_ui()
        es = edits(xml)
        if index >= len(es):
            return -1
        b = es[index]["bounds"]
        if not b:
            return -1
        cx, cy = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
        sh("shell", "input", "tap", str(cx), str(cy))
        time.sleep(0.7)
        xml2 = dump_ui()
        if xml2 is None:
            return -1
        fi = focused_index(xml2)
        if fi == index:
            return fi
        # fokus di field lain → coba TAB untuk maju/mundur
        if fi >= 0:
            for _ in range(abs(index - fi)):
                sh("shell", "input", "keyevent", KEYCODE_TAB)
                time.sleep(0.35)
            xml3 = dump_ui()
            if xml3 and focused_index(xml3) == index:
                return index
        # belum tepat → geser tampilan lalu coba lagi
        if attempt % 2 == 0:
            swipe_up()
        else:
            swipe_down()
        time.sleep(0.8)
    return -1


def clear_field():
    """Hapus isi field yang sedang fokus (MOVE_END + DEL)."""
    sh("shell", "input", "keyevent", KEYCODE_MOVE_END)
    time.sleep(0.25)
    for _ in range(70):
        sh("shell", "input", "keyevent", KEYCODE_DEL)
        time.sleep(0.04)
    time.sleep(0.4)


def type_whole(text):
    sh("shell", f"input text '{text}'")
    time.sleep(1.4)


def type_per_char(text, delay=1.0):
    for ch in text:
        if ch == "-":
            sh("shell", "input", "keyevent", "KEYCODE_MINUS")
        elif ch == " ":
            sh("shell", "input", "text", "%s")
        else:
            sh("shell", f"input text '{ch}'")
        time.sleep(delay)


def verify(index):
    xml = dump_ui()
    if xml is None:
        return None
    es = edits(xml)
    if index >= len(es):
        return None
    return es[index]["text"]


def on_setup_screen(xml):
    """True kalau layar ini benar-benar form Setup (ada tombol Simpan / Pairing).

    ⭐ GUARDRAIL PENTING: tanpa ini, `set` bisa mengetik ke field yang
    salah (mis. field nomor kartu di layar utama) dan verifikasi "PERSIS
    COCOK" jadi tidak bermakna.

    Form Gate memakai tombol "Pairing & Mulai", form Loket "Simpan & Mulai".
    """
    labels = {n["text"] for n in nodes(xml, "android.widget.TextView")} | \
             {n["text"] for n in nodes(xml, "android.widget.Button")}
    return any(("Simpan" in t) or ("Pairing" in t and "Mulai" in t) for t in labels)


def do_set(index, text, secret=False):
    label = f"len={len(text)}" if secret else f"'{text}'"
    xml0 = dump_ui()
    if xml0 is not None and not on_setup_screen(xml0):
        print(f"  ⛔ field[{index}] dibatalkan: layar ini BUKAN form Setup "
              f"(tombol 'Simpan' tidak ada) — mengetik di sini bisa merusak form lain")
        return 1
    if not scroll_to(index):
        print(f"  ⚠ field[{index}] tidak bisa di-scroll ke area aman")
    fi = focus_field(index)
    if fi != index:
        print(f"  ❌ field[{index}] tidak bisa difokuskan (fokus di {fi})")
        return 1
    # hanya perlu bersihkan kalau field sudah berisi (hemat ~20 detik/field)
    if (verify(index) or "") != "":
        clear_field()
    type_whole(text)
    got = verify(index)
    if got == text:
        print(f"  ✅ field[{index}] PERSIS COCOK ({label})")
        return 0
    print(f"  ⚠ field[{index}] 'text sekaligus' tidak cocok "
          f"(panjang {len(got or '')} vs {len(text)}) → ketik per karakter")
    if focus_field(index) != index:
        print(f"  ❌ field[{index}] fokus hilang")
        return 1
    clear_field()
    type_per_char(text)
    got = verify(index)
    if got == text:
        print(f"  ✅ field[{index}] PERSIS COCOK via ketik per karakter ({label})")
        return 0
    print(f"  ❌ field[{index}] TIDAK COCOK (panjang {len(got or '')} vs {len(text)})")
    return 2


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 1
    cmd = sys.argv[1]
    if cmd == "list":
        xml = dump_ui()
        if xml is None:
            print("GAGAL dump")
            return 1
        for i, e in enumerate(edits(xml)):
            t = e["text"]
            shown = t if len(t) < 24 else t[:10] + f"...len{len(t)}"
            print(f"  [{i}] bounds={e['bounds']} focused={e['focused']} text='{shown}'")
        print("  -- tombol/label:")
        for n in nodes(xml, "android.widget.TextView") + nodes(xml, "android.widget.Button"):
            if n["text"]:
                print(f"     '{n['text']}' bounds={n['bounds']}")
        return 0
    if cmd == "get":
        xml = dump_ui()
        if xml is None:
            print("GAGAL dump")
            return 1
        for i, e in enumerate(edits(xml)):
            t = e["text"]
            shown = t if len(t) < 24 else t[:10] + f"...len{len(t)}"
            print(f"  [{i}] '{shown}'")
        return 0
    if cmd == "focus":
        xml = dump_ui()
        print("  fokus di index:", focused_index(xml) if xml else "GAGAL dump")
        return 0
    if cmd == "set" and len(sys.argv) >= 4:
        return do_set(int(sys.argv[2]), sys.argv[3])
    if cmd == "setfile" and len(sys.argv) >= 4:
        p = sys.argv[3]
        if not os.path.exists(p):
            print(f"GAGAL: file {p} tidak ada")
            return 1
        return do_set(int(sys.argv[2]), open(p).read().strip(), secret=True)
    if cmd == "tab":
        sh("shell", "input", "keyevent", KEYCODE_TAB)
        time.sleep(0.5)
        xml = dump_ui()
        print("  fokus sekarang:", focused_index(xml) if xml else "GAGAL")
        return 0
    if cmd == "tap" and len(sys.argv) >= 3:
        dismiss_ime()  # ⛔ tanpa ini koordinat basi → tap mendarat di field lain
        xml = dump_ui()
        if xml is None:
            print("GAGAL dump")
            return 1
        ok = tap_text(xml, sys.argv[2])
        print("  ✅ ketuk" if ok else f"  ❌ tidak ketemu: {sys.argv[2]}")
        return 0 if ok else 1
    if cmd == "save":
        # ⭐⭐ KOREKSI PENTIK: keyboard virtual yang masih terbuka membuat form
        #   ter-scroll ⇒ koordinat dari dump jadi BASAI dan tap mendarat di
        #   field lain (terbukti: tap x=683 y=452 mendarat di field SN).
        #   Karena itu: tutup IME → dump ULANG → tap → VERIFIKASI.
        for attempt in range(4):
            dismiss_ime()
            time.sleep(0.6)
            xml = dump_ui()
            if xml is None:
                print("GAGAL dump")
                return 1
            target = None
            for n in nodes(xml, "android.widget.TextView") + nodes(xml, "android.widget.Button"):
                if n["text"] and "Simpan" in n["text"] and n["bounds"]:
                    target = n
                    break
            if target is None:
                print("  ❌ tombol simpan tidak ketemu")
                return 1
            b = target["bounds"]
            cx, cy = (b[0] + b[2]) // 2, (b[1] + b[3]) // 2
            # ⭐⭐ DIAGNOSA KEYBOARD DARI POSISI TOMBOL (andal, tanpa deteksi IME):
            #   - IME TERBUKA  → form ter-scroll → label "Simpan" di y ≈ 450
            #   - IME TERTUTUP → label "Simpan" di y ≈ 690
            #   Kalau y < 600 ⇒ keyboard masih menutupi layar ⇒ tutup dulu
            #   dengan BACK (BACK menutup IME, bukan keluar app selama IME ada).
            if cy < 600:
                print(f"  ⌨ keyboard masih terbuka (tombol y={cy}) → tutup (BACK) & ulangi")
                sh("shell", "input", "keyevent", "KEYCODE_BACK")
                time.sleep(1.4)
                continue
            # ⭐ Tombol terlalu rendah (y >= 600) → bisa tertutup system nav bar
            #   di bagian bawah layar ⇒ tap mendarat di navigasi, bukan tombol.
            #   Solusi: scroll form ke atas (IME sudah tertutup ⇒ swipe aman).
            if cy >= 600:
                print(f"  ↕ tombol terlalu rendah (y={cy}) → scroll form ke atas")
                for _ in range(5):
                    sh("shell", "input", "swipe", "683", "520", "683", "240", "300")
                    time.sleep(1.0)
                    x2 = dump_ui()
                    t2 = None
                    for n in nodes(x2 or "", "android.widget.TextView") + nodes(x2 or "", "android.widget.Button"):
                        if n["text"] and "Simpan" in n["text"] and n["bounds"]:
                            t2 = n
                            break
                    if t2:
                        b2 = t2["bounds"]
                        cy2 = (b2[1] + b2[3]) // 2
                        if cy2 < 600:
                            b = b2
                            cx, cy = (b[0] + b[2]) // 2, cy2
                            break
                if cy >= 600:
                    print("  ⚠ tombol tetap di bawah — ulangi")
                    continue
            sh("shell", "input", "tap", str(cx), str(cy))
            time.sleep(2.5)
            # ⭐ verifikasi: tombolnya masih ada? (artinya tap belum kena)
            xml2 = dump_ui()
            masih = False
            if xml2:
                for n in nodes(xml2, "android.widget.TextView"):
                    if n["text"] and "Simpan" in n["text"]:
                        masih = True
                        break
            if not masih:
                print(f"  ✅ ketuk 'Simpan' di ({cx},{cy}) — layar sudah pindah ✅")
                return 0
            print(f"  ⚠ tap di ({cx},{cy}) belum efek — ulangi (percobaan {attempt + 1})")
            swipe_up()
            time.sleep(0.8)
        print("  ❌ tombol simpan tidak bisa diketuk")
        return 1
    print(__doc__)
    return 1


if __name__ == "__main__":
    sys.exit(main())
