#!/usr/bin/env python3
"""Generate migration Laravel dari DDL yang sudah di-ACC (Skema-Database.md §2).

Fidelity: SQL mentah apa adanya -> tidak ada re-transkripsi manual.
Perbaikan: topologically sort CREATE TABLE berdasarkan dependensi FK
(ACCed DDL punya bug urutan: `users` -> `roles` dibuat sebelum `roles`).
"""
import pathlib, re

VAULT = pathlib.Path("/mnt/d/Obsidian-Hermes/Projects/Ticketing Wahana")
OUT = pathlib.Path("/home/hype_amd/workspace/ticketing-wahana/backend/database/migrations")
OUT.mkdir(parents=True, exist_ok=True)

doc = (VAULT / "Skema-Database.md").read_text(encoding="utf-8")
sec = doc.split("## 2. DDL", 1)[1].split("## 3. ERD", 1)[0]

MODULES = [
    ("M1", "Tenancy & Identitas",      "0001_01_01_000001_create_tenancy"),
    ("M2", "Master Produk & Wahana",   "0001_01_01_000002_create_master_product"),
    ("M3", "Terminal & Gate",          "0001_01_01_000003_create_terminal"),
    ("M4", "Kartu & Saldo (inti)",     "0001_01_01_000004_create_card"),
    ("M5", "Top-up 2 Fase & Refund",   "0001_01_01_000005_create_topup_refund"),
    ("M6", "Akuntansi",                "0001_01_01_000006_create_accounting"),
    ("M7", "Member",                   "0001_01_01_000007_create_member"),
    ("M8", "Lisensi (ours)",           "0001_01_01_000008_create_license"),
    ("M9", "Pengaturan, Audit & Sync", "0001_01_01_000009_create_settings_audit_sync"),
]

# ---------- pisahkan per modul ----------
parts = re.split(r"^### (M\d) — (.+)$", sec, flags=re.M)
blocks = {}
for i in range(1, len(parts), 3):
    code, title, body = parts[i], parts[i+1].strip(), parts[i+2]
    blocks[code] = (title, "\n\n".join(s.strip() for s in re.findall(r"```sql\n(.*?)```", body, flags=re.S)))

# ---------- kumpulkan SEMUA statement per modul, pecah per statement ----------
def split_statements(sql: str):
    """Pecah SQL menjadi statement; hormati tanda kutip & line comment."""
    out, buf, i, n = [], [], 0, len(sql)
    in_s = in_d = False
    while i < n:
        c = sql[i]
        nxt = sql[i+1] if i + 1 < n else ""
        if in_s:
            buf.append(c)
            if c == "'":
                if nxt == "'":
                    buf.append(nxt); i += 1
                else:
                    in_s = False
        elif in_d:
            buf.append(c)
            if c == '"':
                in_d = False
        else:
            if c == "'":
                in_s = True; buf.append(c)
            elif c == '"':
                in_d = True; buf.append(c)
            elif c == "-" and nxt == "-":
                while i < n and sql[i] != "\n":
                    buf.append(sql[i]); i += 1
                continue
            elif c == ";":
                st = "".join(buf).strip()
                if st: out.append(st)
                buf = []
            else:
                buf.append(c)
        i += 1
    st = "".join(buf).strip()
    if st: out.append(st)
    return out


def strip_leading_comments(stmt: str) -> str:
    """Buang baris komentar `--` di awal statement.
    DDL di Skema-Database.md kadang diawali komentar sebelum CREATE TABLE,
    sehingga pola ^CREATE TABLE tidak match.
    """
    lines = stmt.split("\n")
    i = 0
    while i < len(lines):
        s = lines[i].strip()
        if s == "" or s.startswith("--"):
            i += 1
            continue
        break
    return "\n".join(lines[i:]).strip()

def classify(stmts):
    tables, deferred = [], []
    for st in stmts:
        clean = strip_leading_comments(st)
        if re.match(r"^CREATE\s+TABLE\b", clean, re.I):
            tables.append(clean)
        else:
            deferred.append(clean)
    return tables, deferred

def table_name(stmt):
    m = re.search(r"CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?([a-z_][a-z0-9_]*)", stmt, re.I)
    return m.group(1).lower() if m else None

def deps_of(stmt):
    """Tabel yang direferensikan sebagai FK di statement CREATE TABLE ini."""
    out = set()
    for m in re.finditer(r"REFERENCES\s+([a-z_][a-z0-9_]*)\s*\(", stmt, re.I):
        out.add(m.group(1).lower())
    return out

def toposort(tables):
    """Urutkan CREATE TABLE agar dependensi FK dibuat lebih dulu."""
    names = [table_name(t) for t in tables]
    info = {table_name(t): deps_of(t) for t in tables}
    # hanya dependensi yang juga tabel di modul ini
    own = set(names)
    result, placed, guard = [], set(), 0
    pending = list(zip(names, tables))
    while pending and guard < 1000:
        guard += 1
        progressed = False
        rest = []
        for name, stmt in pending:
            need = info[name] & own
            if need <= placed:
                result.append(stmt); placed.add(name); progressed = True
            else:
                rest.append((name, stmt))
        pending = rest
        if not progressed:
            # deps silang antar modul / cycle -> tetap emit berurutan aslinya
            for name, stmt in pending:
                result.append(stmt); placed.add(name)
            break
    return result

total = 0
for code, title, fname in MODULES:
    if code not in blocks:
        print(f"❌ {code} tidak ditemukan"); continue
    mtitle, sql = blocks[code]
    stmts = split_statements(sql)
    tables, deferred = classify(stmts)
    ordered = toposort(tables)
    names = [table_name(t) for t in ordered]
    total += len(tables)
    drops = ",\n                ".join(f'"{t}"' for t in reversed(names))

    body_parts = []
    for t in ordered:
        body_parts.append(t.rstrip().rstrip(";") + ";")
    for d in deferred:
        body_parts.append(d.rstrip().rstrip(";") + ";")
    sql_final = "\n\n".join(body_parts)

    php = f"""<?php

use Illuminate\\Database\\Migrations\\Migration;
use Illuminate\\Support\\Facades\\DB;

/**
 * {code} — {mtitle}
 *
 * SUMBER: `Skema-Database.md` §2 (DDL yang sudah di-ACC Aji, Sesi 24).
 * Validasi: 69/69 statement valid, 105 FK bersih, 22 index, 28 UNIQUE, 12 CHECK, 10/10 aturan bisnis lolos.
 *
 * SQL dipakai mentah (bukan re-transkripsi) agar tidak ada drift dari skema yang disetujui.
 * CREATE TABLE diurutkan ulang secara topologis berdasarkan dependensi FK
 * (ACCed DDL membuat `users` sebelum `roles` — bug urutan, bukan bug skema).
 */
return new class extends Migration
{{
    public function up(): void
    {{
        DB::unprepared(<<<'SQL'
{sql_final}
SQL);
    }}

    public function down(): void
    {{
        DB::statement('DROP TABLE IF EXISTS {drops} CASCADE');
    }}
}};
"""
    (OUT / f"{fname}.php").write_text(php, encoding="utf-8")
    moved = [n for n in names if names.index(n) != [table_name(t) for t in tables].index(n)]
    print(f"✅ {code} {mtitle:30s} {len(tables):2d} tabel | urutan: {', '.join(names[:6])}{'...' if len(names)>6 else ''}")

print(f"\nTOTAL {total} tabel")
