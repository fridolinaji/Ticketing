#!/usr/bin/env python3
"""
Oracle native: emulasi fungsi ARM dari .so vendor memakai Unicorn Engine.

Tujuan: mendapat perilaku byte-per-byte dari implementasi kripto kartu
(CRC/MAC) TANPA kartu fisik, sehingga algoritmanya bisa diimplementasikan ulang
dan diverifikasi.

Cara kerja:
  1. Parse ELF (lief), map semua PT_LOAD ke memori Unicorn.
  2. Patch slot GOT tiap import R_ARM_JUMP_SLOT ke alamat "magic" unik.
  3. Hook CODE di alamat magic -> jalankan implementasi Python, kembalikan
     hasil di r0, dan lompat balik ke alamat return (tumpukan dibalik).
  4. Panggil fungsi target (alamat Thumb -> set bit0 + CPSR.T).

Pakai:
  from native_emu import ArmElf
  emu = ArmElf(path)
  emu.call("mddTicketingGenerateCrc", [ptr, length])
"""
from __future__ import annotations

import struct
from pathlib import Path

import lief
import unicorn
from unicorn import UC_ARCH_ARM, UC_MODE_ARM, UC_MODE_THUMB, Uc
from unicorn.arm_const import UC_ARM_REG_CPSR, UC_ARM_REG_LR, UC_ARM_REG_PC, UC_ARM_REG_R0, UC_ARM_REG_SP

BASE = 0x0000_0000
# ⭐ PENTING: stub PLT Android memakai trik "r0 >> 24" untuk menghitung
#   alamat GOT relatif thd PC. Trik itu HANYA benar bila .so dimuat di
#   vaddr aslinya (base 0). Memuat di base lain membuat PLT lompat ke
#   alamat salah -> "Invalid memory fetch".
#   Konsekuensi: relokasi R_ARM_RELATIVE ditulis apa adanya (addend),
#   karena base = 0 -> *(addr) = base + addend = addend.
# ── area scratch untuk stack, heap, dan stub import
STACK_BASE = 0x7F00_0000
STACK_SIZE = 0x0010_0000
HEAP_BASE = 0x2000_0000
HEAP_SIZE = 0x0010_0000
STUB_BASE = 0x3000_0000
DATA_BASE = 0x4000_0000
DATA_SIZE = 0x0010_0000

MAGIC = 0x0000_5000  # alamat "magic" import handler
MAGIC_SPAN = 0x10000


class ArmElf:
    def __init__(self, path: str | Path, verbose: bool = False):
        self.path = Path(path)
        self.verbose = verbose
        self.elf = lief.parse(str(self.path))
        if self.elf is None:
            raise RuntimeError(f"Gagal parse ELF: {self.path}")

        self.uc = Uc(UC_ARCH_ARM, UC_MODE_ARM)
        self.uc.mem_map(STACK_BASE, STACK_SIZE)
        self.uc.mem_map(HEAP_BASE, HEAP_SIZE)
        self.uc.mem_map(STUB_BASE, 0x10000)
        self.uc.mem_map(DATA_BASE, DATA_SIZE)

        self.heap_ptr = HEAP_BASE
        self.data_ptr = DATA_BASE
        self._imports: dict[int, str] = {}
        self._handlers: dict[str, object] = {}
        self._log_buf: list[str] = []

        self._load_segments()
        self._apply_relocations()

        uc = self.uc
        uc.hook_add(unicorn.UC_HOOK_CODE, self._on_code)

    # ── muat segment
    def _load_segments(self):
        for seg in self.elf.segments:
            if seg.type == lief.ELF.Segment.TYPE.LOAD:
                vaddr = BASE + seg.virtual_address
                memsz = seg.virtual_size
                data = bytes(seg.content)
                if memsz > len(data):
                    data = data + b"\x00" * (memsz - len(data))
                # page-align
                page = 0x1000
                start = vaddr & ~(page - 1)
                end = (vaddr + memsz + page - 1) & ~(page - 1)
                try:
                    self.uc.mem_map(start, end - start)
                except Exception:
                    pass  # sudah ter-map
                self.uc.mem_write(vaddr, data)
                if self.verbose:
                    print(f"  map {vaddr:#x} +{memsz:#x}")

    # ── terapkan relokasi (R_ARM_RELATIVE wajib; tanpa ini global pointer salah)
    def _apply_relocations(self):
        n_rel = n_imp = 0
        magic_idx = 0
        for reloc in self.elf.relocations:
            addr = BASE + reloc.address
            rtype = str(reloc.type)
            try:
                if "RELATIVE" in rtype:
                    self.uc.mem_write(addr, struct.pack("<I", (BASE + reloc.addend) & 0xFFFFFFFF))
                    n_rel += 1
                elif "GLOB_DAT" in rtype or "JUMP_SLOT" in rtype:
                    sym = reloc.symbol
                    if sym is None or not sym.name:
                        continue
                    # Object (mis. __stack_chk_guard) -> arahkan ke sel scratch
                    # berisi 0, BUKAN handler fungsi.
                    if "OBJECT" in str(sym.type):
                        slot = self.alloc(4, b"\x00\x00\x00\x00")
                        self.uc.mem_write(addr, struct.pack("<I", slot))
                        continue
                    magic = MAGIC + magic_idx * 4
                    self._imports[magic] = sym.name
                    self.uc.mem_write(addr, struct.pack("<I", magic))
                    magic_idx += 1
                    n_imp += 1
            except Exception as exc:  # noqa: BLE001
                if self.verbose:
                    print(f"  reloc {rtype} @0x{reloc.address:x} gagal: {exc}")
        if self.verbose:
            print(f"  relokasi: {n_rel} RELATIVE, {n_imp} import")

    # ── patch GOT import -> alamat magic
    def _resolve_imports(self):
        idx = 0
        for reloc in self.elf.pltgot_relocations:
            sym = reloc.symbol
            if sym is None or not sym.name:
                continue
            magic = MAGIC + idx * 4
            self._imports[magic] = sym.name
            try:
                self.uc.mem_write(BASE + reloc.address, struct.pack("<I", magic))
            except Exception as exc:  # noqa: BLE001
                if self.verbose:
                    print(f"  GAGAL patch {sym.name} @ {reloc.address:#x}: {exc}")
                continue
            idx += 1
        if self.verbose:
            print(f"  import dipatch: {idx}")

    # ── handler kustom
    def register(self, name: str, fn):
        self._handlers[name] = fn

    def _on_code(self, uc, address, size, _user):
        if not (MAGIC <= address < MAGIC + 0x10000):
            return
        name = self._imports.get(address)
        if name is None:
            return

        handler = self._handlers.get(name)
        if handler is None:
            # default: Return 0 untuk fungsi tak dikenal
            uc.reg_write(UC_ARM_REG_R0, 0)
        else:
            ret = handler(self, uc)
            if ret is not None:
                uc.reg_write(UC_ARM_REG_R0, ret & 0xFFFFFFFF)

        # PLT: return address ada di stack
        sp = uc.reg_read(UC_ARM_REG_SP)
        lr = struct.unpack("<I", bytes(uc.mem_read(sp, 4)))[0]
        uc.reg_write(UC_ARM_REG_SP, sp + 4)
        uc.reg_write(UC_ARM_REG_PC, lr)

    # ── helper memori
    def alloc(self, size: int, data: bytes | None = None) -> int:
        ptr = self.heap_ptr
        self.heap_ptr += (size + 0x10) & ~0xF
        if data is not None:
            self.uc.mem_write(ptr, data)
        return ptr

    def write(self, ptr: int, data: bytes) -> None:
        self.uc.mem_write(ptr, data)

    def read(self, ptr: int, size: int) -> bytes:
        return bytes(self.uc.mem_read(ptr, size))

    def symbol_addr(self, name: str) -> int:
        for sym in self.elf.symbols:
            if sym.name == name:
                return BASE + sym.value
        raise KeyError(f"Symbol {name} tidak ada di {self.path.name}")

    # ── panggil fungsi C
    def call(self, name: str, args: list[int], thumb: bool | None = None) -> int:
        addr = self.symbol_addr(name)
        if thumb is None:
            thumb = bool(addr & 1)
        base = addr & ~1

        # taruh argumen di stack (cdecl-ish, ARM AAPCS: argumen di r0..r3, sisa di stack)
        reg_args = args[:4]
        stack_args = args[4:]

        sp = STACK_BASE + STACK_SIZE - 0x2000
        # AAPCS: argumen stack naik dari sp; return address ditekan callee (lr).
        for i, a in enumerate(stack_args):
            self.uc.mem_write(sp + i * 4, struct.pack("<I", a & 0xFFFFFFFF))

        sentinel = STUB_BASE + 0x8000
        self.uc.mem_write(sentinel, b"\x00\xbf")  # nop (thumb)

        self.uc.reg_write(UC_ARM_REG_SP, sp)
        for i, a in enumerate(reg_args):
            self.uc.reg_write(UC_ARM_REG_R0 + i, a & 0xFFFFFFFF)

        cpsr = self.uc.reg_read(UC_ARM_REG_CPSR)
        self.uc.reg_write(UC_ARM_REG_CPSR, (cpsr | (1 << 5)) if thumb else (cpsr & ~(1 << 5)))
        self.uc.reg_write(UC_ARM_REG_LR, sentinel)
        self.uc.reg_write(UC_ARM_REG_PC, base | (1 if thumb else 0))

        try:
            self.uc.emu_start(base | (1 if thumb else 0), sentinel, timeout=10 * 1000 * 1000)
        except Exception as exc:  # noqa: BLE001
            if self.verbose:
                print(f"  emu error: {exc}")
        return self.uc.reg_read(UC_ARM_REG_R0)
