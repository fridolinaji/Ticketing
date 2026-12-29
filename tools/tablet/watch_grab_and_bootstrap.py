#!/usr/bin/env python3
"""
Watcher: begitu tablet T2mini grabbed lewat adb Windows, LANGSUNG bootstrap
adb-over-TCP 5555 (persist) ⇒ akses berikutnya lewat Wi-Fi, kabel tak perlu lagi.

Jalankan di background:
  python3 tools/tablet/watch_grab_and_bootstrap.py

Log: /home/hype_amd/.hermes/profiles/ticketing/cache/scratch/tab/adb-watch.log
"""
import pathlib
import subprocess
import time

CMD = '/mnt/c/Windows/System32/cmd.exe'
WORK = pathlib.Path('/mnt/c/bstools')
LOG = pathlib.Path('/home/hype_amd/.hermes/profiles/ticketing/cache/scratch/tab/adb-watch.log')
SERIAL = 'TN03201E40006'
ADB_DIR = r'C:\bstools\platform-tools'


def log(msg: str) -> None:
    LOG.parent.mkdir(parents=True, exist_ok=True)
    with LOG.open('a', encoding='utf-8') as f:
        f.write(f"{time.strftime('%H:%M:%S')} | {msg}\n")


def win(cmd: str, timeout: int = 120) -> str:
    body = f'@echo off\r\ncd /d "{ADB_DIR}"\r\n' + cmd.replace('\n', '\r\n') + '\r\n'
    (WORK / 'watch.cmd').write_text(body, encoding='ascii', errors='replace')
    try:
        out = subprocess.run([CMD, '/c', r'C:\bstools\watch.cmd'],
                             capture_output=True, text=True, timeout=timeout)
        return out.stdout.replace('\r', '')
    except subprocess.TimeoutExpired:
        return '(timeout)'


def main() -> None:
    log('=== watcher mulai ===')
    # ⭐ tepat SATU server adb (pemegang bus USB)
    win('adb.exe kill-server')
    time.sleep(2)
    win('adb.exe start-server')
    log('server adb Windows (port 5037) dinyalakan')
    deadline = time.time() + 3600
    while time.time() < deadline:
        devs = win('adb.exe devices')
        if SERIAL in devs:
            log('TABLET TERGRAB ✅')
            break
        time.sleep(5)
    else:
        log('timeout: tablet tidak grabbed dalam 1 jam')
        return

    log('bootstrap persist.adb.tcp.port=5555 ...')
    out = win(f'''adb.exe -s {SERIAL} shell setprop service.adb.tcp.port 5555
adb.exe -s {SERIAL} shell setprop persist.adb.tcp.port 5555
adb.exe -s {SERIAL} shell stop adbd
adb.exe -s {SERIAL} shell start adbd
timeout /t 5 /nobreak >nul
adb.exe -s {SERIAL} shell getprop persist.adb.tcp.port''')
    log('hasil bootstrap: ' + out.strip().replace('\n', ' / '))
    for host in ('192.168.1.31',):
        c = win(f'adb.exe connect {host}:5555')
        log(f'connect {host}:5555 -> ' + c.strip().replace('\n', ' / '))
    log('=== selesai: tablet bisa diakses via Wi-Fi (5555) ===')


if __name__ == '__main__':
    main()
