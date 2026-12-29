#!/usr/bin/env python3
"""
⛔ Uji P4 di perangkat T2mini — bukti palang benar-benar terbuka (28 Des 2026).

Dijalankan dari WSL. Butuh:
  · tablet terhubung via adb (Windows adb server, port 5037)
  · simulator palang hidup di 127.0.0.1:19911 (proses palang_sim.py)
  · profil GATE01 di DB lokal ⇒ barrier TCP 192.168.1.33:19911

Langkah:
  1. jalankan app Gate (pairing harus sudah ada)
  2. tap "Tes Palang" → konfirmasi "Buka"
  3. periksa jejak simulator: harus ada *OUT1ON# lalu *OUT1OFF#
  4. skenario fail-closed: matikan simulator → tes lagi → harus GAGAL
"""
import json
import pathlib
import re
import subprocess
import sys
import time

WORK = pathlib.Path('/mnt/c/bstools')
SIMLOG = pathlib.Path('/home/hype_amd/.hermes/profiles/ticketing/cache/scratch/tab/sim.log')
SERIAL = 'TN03201E40006'


def adb(lines, timeout=200):
    body = '@echo off\r\ncd /d C:\\bstools\\platform-tools\r\n' + '\r\n'.join(lines) + '\r\n'
    (WORK / 't.cmd').write_text(body, encoding='ascii', errors='replace')
    out = subprocess.run(['/mnt/c/Windows/System32/cmd.exe', '/c', 'C:\\bstools\\t.cmd'],
                         capture_output=True, text=True, timeout=timeout)
    return out.stdout.replace('\r', '')


def ui():
    adb([f'adb.exe -s {SERIAL} shell uiautomator dump /sdcard/ui.xml',
         f'adb.exe -s {SERIAL} pull /sdcard/ui.xml C:\\bstools\\ui.xml'])
    x = (WORK / 'ui.xml').read_text(encoding='utf-8', errors='replace')
    out = []
    for m in re.finditer(r'<node[^>]*>', x):
        tag = m.group(0)
        t = re.search(r'text="([^"]*)"', tag)
        b = re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"', tag)
        if t and t.group(1) and b:
            X1, Y1, X2, Y2 = map(int, b.groups())
            out.append((t.group(1), (X1 + X2) // 2, (Y1 + Y2) // 2))
    return out


def find(label: str) -> tuple[int, int] | None:
    for t, x, y in ui():
        if label.lower() in t.lower():
            return x, y
    return None


def tap(x, y):
    adb([f'adb.exe -s {SERIAL} shell input tap {x} {y}'])


def sim_events(new_from):
    lines = SIMLOG.read_text().splitlines()[new_from:]
    ev = []
    for l in lines:
        try:
            ev.append(json.loads(l))
        except Exception:
            pass
    return ev


def main():
    step = sys.argv[1] if len(sys.argv) > 1 else 'test'
    adb([f'adb.exe -s {SERIAL} logcat -c',
         f'adb.exe -s {SERIAL} shell am force-stop id.mdd.ticketing.gate.debug',
         f'adb.exe -s {SERIAL} shell am start -n id.mdd.ticketing.gate.debug/id.mdd.ticketing.gate.MainActivity'])
    time.sleep(9)

    pos = find('Tes Palang')
    if not pos:
        print('TOMBOL "Tes Palang" TIDAK MUNCUL')
        print('UI:', ui())
        return 1
    print(f'tombol Tes Palang di {pos}')
    before = len(SIMLOG.read_text().splitlines())
    tap(*pos)
    time.sleep(3)
    pos = find('Buka')
    if not pos:
        print('DIALOG KONFIRMASI TIDAK MUNCUL')
        return 1
    print(f'konfirmasi Buka di {pos}')
    tap(*pos)
    time.sleep(9)

    ev = sim_events(before)
    print('--- JEJAK SIMULATOR ---')
    for d in ev:
        print(' ', d.get('ts'), d.get('event'), d.get('command', ''), d.get('response', ''), d.get('peer', ''))

    opened = [d for d in ev if d.get('command', '').endswith('ON#')]
    closed = [d for d in ev if d.get('command', '').endswith('OFF#')]
    if opened:
        print(f'✅ PALANG TERBUKA: {opened[0]["command"]} -> {opened[0].get("response")}')
    else:
        print('❌ tidak ada perintah ON# di jejak simulator')

    out = adb([f'adb.exe -s {SERIAL} logcat -d -v brief'])
    for l in out.split('\n'):
        if 'GateBarrier' in l:
            print('  app:', l.strip())

    if step == 'failclosed':
        print('--- SKENARIO FAIL-CLOSED: matikan simulator ---')
        subprocess.run(['bash', '-lc', "pkill -f palang_sim.py || true"], capture_output=True)
        time.sleep(3)
        pos_tes = find('Tes Palang')
        if pos_tes:
            tap(*pos_tes)
        time.sleep(3)
        pos = find('Buka')
        if pos:
            tap(*pos)
        time.sleep(10)
        out2 = adb([f'adb.exe -s {SERIAL} logcat -d -v brief'])
        print('  --- logcat setelah simulator dimatikan ---')
        for l in out2.split('\n'):
            if 'GateBarrier' in l:
                print('   app:', l.strip())
        for t, x, y in ui():
            if 'Tes' in t or 'GAGAL' in t or 'berhasil' in t:
                print('   ui:', t)
    return 0


if __name__ == '__main__':
    sys.exit(main())
