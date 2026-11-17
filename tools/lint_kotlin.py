#!/usr/bin/env python3
"""
Lint ringan untuk source Kotlin di device-apps.

⭐ Tujuannya: menangkap kelas bug yang SUDAH pernah terjadi saat
menghasilkan file Kotlin secara programatis, SEBELUM Gradle BUILD lambat
menelusurinya.

Cek yang dilakukan:
  1. Baris non-komentar yang diawali emoji/marker → Kotlin error
     (contoh: `⭐ Layar setup ...` di luar `//`).
  2. String literal yang terpotong di tengah baris (jumlah kutip ganjil
     DAN baris itu berisi template `$`).
  3. Import `id.mdd.ticketing.shared.*` yang tidak ada deklarasinya di
     modul shared (kelas bisa分布在 beberapa file, jadi dicek lewat
     regex deklarasi, bukan lewat nama file).
  4. Pemanggilan kelas bersarang tanpa prefiks (mis. `TicketFound(` di
     dalam `object GateFlow` yang Tener `GateState.TicketFound`).
  5. Karakter CJK — dokumenasi repo ini berbahasa Indonesia.

Keluar: 0 = bersih, 1 = ada masalah (exit non-zero).

Pakai:
    python3 tools/lint_kotlin.py
"""

from __future__ import annotations

import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
APPS = ROOT / "device-apps"

EMOJI_START = re.compile(r"^[⭐✅❌🔓🔒📦📱📸🔧⚠️🎯📌🚀🧪]")
CJK = re.compile(r"[一-鿿]")
# ⭐ leading whitespace WAJIB diizinkan — deklarasi Kotlin di dalam
#   class/object selalu berindentasi.
# ⭐⭐ PENTING: flag `re.M` harus saat COMPILE, bukan saat findall.
#    Untuk *compiled pattern*, argumen ke-2 findall/finditer adalah `pos`
#    (bukan flags!) — jadi `findall(text, re.M)` berarti "cari mulai offset 8".
DECL = re.compile(
    r"^[ \t]*(?:@\w+\s+)*(?:data\s+|sealed\s+|value\s+|enum\s+|abstract\s+)*"
    r"(?:class|object|interface|fun)\s+(\w+)",
    re.M,
)


def kotlin_files() -> list[Path]:
    return sorted(APPS.rglob("*.kt"))


def check_bare_marker_lines(files: list[Path]) -> list[str]:
    problems = []
    for f in files:
        for i, line in enumerate(f.read_text(encoding="utf-8").split("\n"), 1):
            s = line.strip()
            if not s:
                continue
            if s.startswith(("/", "*", "@", ")")):
                continue
            if EMOJI_START.match(s):
                problems.append(f"{f.relative_to(ROOT)}:{i}: baris di luar komentar diawali marker: {s[:60]}")
    return problems


def check_broken_strings(files: list[Path]) -> list[str]:
    problems = []
    for f in files:
        for i, line in enumerate(f.read_text(encoding="utf-8").split("\n"), 1):
            s = line.strip()
            if s.count('"') % 2 == 1 and "$" in s:
                problems.append(f"{f.relative_to(ROOT)}:{i}: string literal terpotong di tengah baris: {s[:70]}")
    return problems


def shared_declarations() -> set[str]:
    decls: set[str] = set()
    for f in (APPS / "shared" / "src" / "main").rglob("*.kt"):
        text = f.read_text(encoding="utf-8")
        pkg = re.search(r"^package\s+([\w.]+)", text, re.M)
        if not pkg:
            continue
        for m in DECL.finditer(text):
            decls.add(f"{pkg.group(1)}.{m.group(1)}")
    return decls


def check_shared_imports(files: list[Path], decls: set[str]) -> list[str]:
    problems = []
    for f in files:
        text = f.read_text(encoding="utf-8")
        for m in re.finditer(r"^import\s+(id\.mdd\.ticketing\.[\w.]+)", text, re.M):
            imp = m.group(1)
            if imp.startswith("id.mdd.ticketing.shared") and imp not in decls:
                problems.append(f"{f.relative_to(ROOT)}: import tak resolvable: {imp}")
    return problems


def check_nested_prefix(files: list[Path]) -> list[str]:
    """Deteksi kelas bersarang yang dipanggil tanpa prefiks di file yang sama."""
    problems = []
    for f in files:
        text = f.read_text(encoding="utf-8")
        pkg = re.search(r"^package\s+([\w.]+)", text, re.M)
        if not pkg:
            continue
        # interface sealed dengan data class di dalamnya
        sealed = re.search(r"sealed interface (\w+)", text)
        if not sealed:
            continue
        outer = sealed.group(1)
        nested = set(re.findall(r"^\s{4}data (?:class|object) (\w+)", text, re.M))
        nested |= set(re.findall(r"^\s{4}object (\w+)", text, re.M))
        for n in nested:
            # pemakaian tanpa prefiks (dan bukan deklarasinya)
            for m in re.finditer(r"(?<![.\w])" + n + r"\(", text):
                line_no = text[: m.start()].count("\n") + 1
                line = text.split("\n")[line_no - 1]
                if "data class" in line or "data object" in line:
                    continue
                if f"{outer}.{n}(" in text:
                    problems.append(
                        f"{f.relative_to(ROOT)}:{line_no}: '{n}(' tanpa prefiks '{outer}.'"
                    )
                    break
    return problems


def check_cjk(files: list[Path]) -> list[str]:
    problems = []
    for f in files:
        for i, line in enumerate(f.read_text(encoding="utf-8").split("\n"), 1):
            if CJK.search(line):
                problems.append(f"{f.relative_to(ROOT)}:{i}: karakter CJK: {line.strip()[:50]}")
    return problems


def main() -> int:
    files = kotlin_files()
    if not files:
        print("Tidak ada file .kt ditemukan.")
        return 0

    decls = shared_declarations()

    checks = [
        ("marker di luar komentar", check_bare_marker_lines(files)),
        ("string literal terpotong", check_broken_strings(files)),
        ("import shared tak resolvable", check_shared_imports(files, decls)),
        ("kelas bersarang tanpa prefiks", check_nested_prefix(files)),
        ("karakter CJK", check_cjk(files)),
    ]

    total = 0
    for name, problems in checks:
        mark = "OK " if not problems else "FAIL"
        print(f"[{mark}] {name}: {len(problems)}")
        for p in problems[:10]:
            print(f"       - {p}")
        if len(problems) > 10:
            print(f"       ... +{len(problems) - 10} lagi")
        total += len(problems)

    print()
    print(f"{len(files)} file .kt diperiksa, {total} masalah.")
    return 1 if total else 0


if __name__ == "__main__":
    sys.exit(main())
