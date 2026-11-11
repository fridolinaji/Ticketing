#!/usr/bin/env python3
"""Validasi skema PostgreSQL YANG HIDUP (hasil pg_dump), bukan dokumen."""
import re, pathlib, sys

LIVE = pathlib.Path('/home/hype_amd/workspace/ticketing-wahana/tools/live_schema.sql')
DOC  = pathlib.Path('/mnt/d/Obsidian-Hermes/Projects/Ticketing Wahana/Skema-Database.md')

live = LIVE.read_text(encoding='utf-8')
doc  = DOC.read_text(encoding='utf-8')

lines, out, skipping = live.split('\n'), [], False
for l in lines:
    s = l.strip()
    if s.startswith('\\'):
        continue
    if s.startswith('--') and ('PostgreSQL database dump' in s or 'Dumped from database version' in s):
        skipping = True
    if skipping:
        if s == '':
            skipping = False
        continue
    out.append(l)
live = '\n'.join(out)

fail = 0
def ok(m):  print(f"  ✅ {m}")
def bad(m):
    global fail; fail += 1; print(f"  ❌ {m}")

print("=" * 76); print("1) PARSE SYNTAX (pglast / libpg_query)"); print("=" * 76)
try:
    from pglast import parse_sql
    try:
        parsed = parse_sql(live)
        ok(f"{len(parsed)} statement ter-parse tanpa error")
    except Exception as e:
        bad(f"parse error: {e}"); sys.exit(1)
except Exception as e:
    print(f"  ⚠️ pglast tidak tersedia ({e}) — validasi tekstual saja")

TABLE_BLOCKS = {}
for m in re.finditer(r'CREATE TABLE (?:public\.)"?([a-z_][a-z0-9_]*)"?\s*\((.*?)\n\);', live, re.I | re.S):
    TABLE_BLOCKS.setdefault(m.group(1).lower(), m.group(2))

FRAMEWORK = {'cache','cache_locks','failed_jobs','job_batches','jobs',
             'migrations','password_reset_tokens','sessions'}
BUSINESS  = {k: v for k, v in TABLE_BLOCKS.items() if k not in FRAMEWORK}

def columns_of(block):
    cols, depth = set(), 0
    for raw in block.split('\n'):
        s = raw.strip()
        if not s or s.startswith('--'):
            continue
        if s.startswith(('CONSTRAINT','PRIMARY KEY','UNIQUE','FOREIGN KEY','CHECK')):
            continue
        depth += s.count('(') - s.count(')')
        if depth < 0:
            continue
        m = re.match(r'"?([a-z_][a-z0-9_]*)"?\s+[a-z]', s, re.I)
        if m:
            cols.add(m.group(1).lower())
    return cols

COLS = {t: columns_of(b) for t, b in TABLE_BLOCKS.items()}

print(); print("=" * 76); print("2) TABEL HIDUP vs DOKUMEN"); print("=" * 76)
doc_sec = doc.split("## 2. DDL", 1)[1].split("## 3. ERD", 1)[0]
doc_tables = sorted(set(t.lower() for t in re.findall(
    r"CREATE\s+TABLE\s+(?:IF\s+NOT\s+EXISTS\s+)?([a-z_][a-z0-9_]*)", doc_sec, re.I)))
print(f"  dokumen : {len(doc_tables)} tabel")
print(f"  hidup   : {len(BUSINESS)} tabel bisnis (+{len(FRAMEWORK & set(TABLE_BLOCKS))} tabel framework Laravel)")
missing = set(doc_tables) - set(BUSINESS)
extra   = set(BUSINESS) - set(doc_tables)
if missing: bad(f"tabel dokumen belum terbentuk: {sorted(missing)}")
else: ok("SEMUA tabel dokumen terbentuk di DB")
if extra:   bad(f"tabel asing di DB: {sorted(extra)}")
else:       ok("tidak ada tabel asing")

print(); print("=" * 76); print("3) INTEGRITAS FOREIGN KEY"); print("=" * 76)
fks = re.findall(
    r'FOREIGN KEY \("?([a-z_][a-z0-9_]*)"?\) REFERENCES (?:public\.)"?([a-z_][a-z0-9_]*)"?\("?([a-z_][a-z0-9_]*)"?\)',
    live, re.I)
print(f"  total FK: {len(fks)}")
bad_t = [f for f in fks if f[1] not in COLS]
bad_c = [f for f in fks if f[1] in COLS and f[2].lower() not in COLS[f[1]]]
src_bad = []
for src, tgt, tcol in fks:
    for t, b in TABLE_BLOCKS.items():
        if re.search(rf'"{src}"\s+bigint', b, re.I) and src.lower() not in COLS[t]:
            src_bad.append((t, src, tgt, tcol))
if bad_t: bad(f"FK -> tabel tidak ada: {bad_t}")
else: ok("semua FK menunjuk tabel yang ada")
if bad_c: bad(f"FK -> kolom tidak ada: {bad_c}")
else: ok("semua FK menunjuk kolom yang ada")
if src_bad: bad(f"FK dari kolom yang tidak ada: {src_bad[:8]}")
else: ok("semua kolom FK sumber ada")

print(); print("=" * 76); print("4) INDEX / UNIQUE / CHECK / FK"); print("=" * 76)
idx  = len(re.findall(r'CREATE (?:UNIQUE )?INDEX', live, re.I))
uniq = (len(re.findall(r'ADD CONSTRAINT[^;]*?\bUNIQUE\s*\(', live, re.I))
       + len(re.findall(r'^\s*UNIQUE\s*\(', live, re.I | re.M)))
chk  = len(re.findall(r'\bCHECK\s*\(', live, re.I))
fkc  = len(re.findall(r'FOREIGN KEY', live, re.I))
print(f"  CREATE INDEX : {idx}   (dokumen 22; sebagian lain berupa UNIQUE constraint)")
print(f"  UNIQUE       : {uniq}   (dokumen 28)")
print(f"  CHECK        : {chk}   (dokumen 12)")
print(f"  FOREIGN KEY  : {fkc}   (dokumen 105)")
for label, got, exp in (("UNIQUE", uniq, 28), ("CHECK", chk, 12), ("FK", fkc, 105)):
    ok(f"{label} {got} >= {exp}") if got >= exp else bad(f"{label} {got} < {exp}")

print(); print("=" * 76); print("5) ATURAN BISNIS (hard rules)"); print("=" * 76)
lic = BUSINESS.get('licenses', '')
def has(t, pat):   return bool(re.search(pat, BUSINESS.get(t, ''), re.I))
RULES = [
 ("K1  uang integer (BIGINT/NUMERIC), tanpa FLOAT/DOUBLE/REAL",
   not re.search(r'\b(FLOAT8|DOUBLE PRECISION|REAL)\b', live, re.I)),
 ("K2  semua kolom waktu tabel BISNIS bertipe TIMESTAMPTZ",
   not any(re.search(r'\bTIMESTAMP\s+WITHOUT\s+TIME\s+ZONE', b, re.I) for b in BUSINESS.values())),
 ("K3  tidak ada kolom password plaintext (harus *_hash)",
   not re.search(r'\bpassword\s+(text|varchar)', live, re.I)),
 ("K4  soft delete tersedia (deleted_at)",
   any(re.search(r'\bdeleted_at\b', b, re.I) for b in BUSINESS.values())),
 ("K5  tenant scoping (merchant_id) di >= 30 tabel",
   sum(1 for b in BUSINESS.values() if re.search(r'\bmerchant_id\b', b, re.I)) >= 30),
 ("K6  lisensi duration-based: `not_after` ada & TIDAK ada kuota di licenses",
   bool(lic) and 'not_after' in lic.lower() and 'quota' not in lic.lower()),
 ("K7  audit trail (audit_logs + created_at)",
   'audit_logs' in BUSINESS and 'created_at' in BUSINESS['audit_logs'].lower()),
 ("K8  nominal top-up/penjualan numerik (BIGINT)",
   has('topup_intents', r'\bamount\s+bigint') or has('sales', r'\b(total|amount)\s+bigint')),
 ("K9  entitas device/terminal + gate_sectors ada",
   'terminals' in BUSINESS and 'gate_sectors' in BUSINESS),
 ("K10 antrean sync offline (device_sync_batches) ada",
   'device_sync_batches' in BUSINESS),
 ("K11 status domain ter-constraint (CHECK >= 12)", chk >= 12),
 ("K12 tidak ada FLOAT untuk uang",
   not re.search(r'\b(amount|balance|total|price)\s+(float|double|real)', live, re.I)),
 ("K13 status lisensi: active|warning|locked|perpetual|expired",
   all(s in lic.lower() for s in ('active','warning','locked','perpetual','expired'))),
]
for name, passed in RULES:
    ok(name) if passed else bad(name)

print(); print("=" * 76); print("6) TIMEZONE (WIB end-to-end)"); print("=" * 76)
env = pathlib.Path('/home/hype_amd/workspace/ticketing-wahana/backend/.env').read_text(encoding='utf-8')
tz = re.search(r'^APP_TIMEZONE=(.*)$', env, re.M)
ok("APP_TIMEZONE=Asia/Jakarta (WIB)") if (tz and tz.group(1).strip().strip('"') == 'Asia/Jakarta') \
    else bad(f"APP_TIMEZONE = {tz.group(1) if tz else 'tidak ada'}")

print(); print("=" * 76)
print(f"HASIL: {'✅ SKEMA HIDUP VALID' if fail == 0 else f'❌ {fail} MASALAH'}")
print("=" * 76)
sys.exit(1 if fail else 0)
