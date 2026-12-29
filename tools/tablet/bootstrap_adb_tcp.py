#!/usr/bin/env python3
"""
Bootstrap adb-over-TCP pada tablet T2mini (Windows host, WSL shell).

Tujuan: setelah SATU sesi USB berhasil, tablet **tidak pernah** perlu
dicolok lagi — `persist.adb.tcp.port=5555` bertahan reboot dan akses
berpindah ke Wi-Fi.

Usage:
  python3 tools/tablet/bootstrap_adb_tcp.py            #>&1: grab USB → set tcpip 5555 → connect Wi-Fi
  python3 tools/tablet/bootstrap_adb_tcp.py --check    #>&1: hanya status
"""
import pathlib
import subprocess
import sys
import time

CMD = '/mnt/c/Windows/System32/cmd.exe'
WORK = pathlib.Path('/mnt/c/bstools')
ADB_DIR = r'C:\bstools\platform-tools'
SERIAL = 'TN03201E40006'


def win(cmd: str, timeout: int = 120) -> str:
    body = f'@echo off\r\ncd /d "{ADB_DIR}"\r\n' + cmd.replace('\n', '\r\n') + '\r\n'
    (WORK / 'boot.cmd').write_text(body, encoding='ascii', errors='replace')
    try:
        out = subprocess.run([CMD, '/c', r'C:\bstools\boot.cmd'],
                             capture_output=True, text=True, timeout=timeout)
        return out.stdout.replace('\r', '')
    except subprocess.TimeoutExpired:
        return '(timeout)'


def adb_devices() -> str:
    return win('adb.exe devices -l')


def main() -> int:
    if '--check' in sys.argv:
        print(adb_devices())
        return 0

    # ⭐ WAJIB: tepat SATU server adb (pemegang bus USB). Server lain
    # (mis. port 5039/5040) akan "menyerap" perangkat ⇒ devices kosong.
    win('adb.exe kill-server')
    time.sleep(2)
    win('adb.exe start-server')
    time.sleep(6)

    devs = adb_devices()
    print('--- devices ---')
    print(devs)
    if SERIAL not in devs:
        print('❌ tablet belum grabbed (lihat pesan ke Aji)')
        return 1

    print('--- bootstrap TCP 5555 ---')
    print(win(f'''adb.exe -s {SERIAL} shell setprop service.adb.tcp.port 5555
adb.exe -s {SERIAL} shell setprop persist.adb.tcp.port 5555
adb.exe -s {SERIAL} shell stop adbd
adb.exe -s {SERIAL} shell start adbd
timeout /t 5 /nobreak >nul
adb.exe -s {SERIAL} shell getprop persist.adb.tcp.port'''))

    ip = win('adb.exe shell ip route | findstr "default"').strip()
    print('--- connect via Wi-Fi ---')
    for host in ('192.168.1.31',):
        print(win(f'adb.exe connect {host}:5555'))
    print(adb_devices())
    print('ℹ️  Cable boleh dicabut dari sini — akses lewat Wi-Fi.')
    return 0


if __name__ == '__main__':
    sys.exit(main())
