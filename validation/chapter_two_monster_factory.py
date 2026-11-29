"""Read the Chapter Two MOB registry and trace its ID switches in a read-only x86 image.

Only instructions in the monster factory run. Allocation and diagnostic calls are skipped
and no constructor is executed. The trace stops on the first constructor call after allocation.
"""
import argparse
import csv
import hashlib
import struct
import re
from functools import lru_cache
from pathlib import Path

import capstone
import pefile
import unicorn
from unicorn import x86_const as reg

from verify_pvf import Archive

IMAGE_SHA256 = "e78e03195c2871e7b2ae62929650487be302bacc4f9d866a4b9d76a54dae0711"
FACTORY_ID = 0x70DD9A
FACTORY_END = 0x71372F
ALLOCATE = 0x403700
GENERIC = 0x6F9DC0
NO_CONSTRUCTOR = 0x71371C
STACK = 0x2100000
PLACEHOLDER = 0x2800000


class Factory:
    def __init__(self, image):
        if hashlib.sha256(image.read_bytes()).hexdigest() != IMAGE_SHA256:
            raise ValueError("The supplied client image does not match the Chapter Two factory")
        self.pe = pefile.PE(str(image), fast_load=True)
        self.base = self.pe.OPTIONAL_HEADER.ImageBase
        self.cs = capstone.Cs(capstone.CS_ARCH_X86, capstone.CS_MODE_32)
        self.machine = unicorn.Uc(unicorn.UC_ARCH_X86, unicorn.UC_MODE_32)
        image_bytes = self.pe.get_memory_mapped_image()
        self.machine.mem_map(self.base, (len(image_bytes) + 4095) & ~4095)
        self.machine.mem_write(self.base, image_bytes)
        self.machine.mem_map(STACK, 0x10000)
        self.machine.hook_add(unicorn.UC_HOOK_CODE, self._step)
        self.instructions = {}

    def _step(self, machine, addr, size, _):
        if not FACTORY_ID <= addr <= FACTORY_END:
            raise ValueError(f"unexpected instruction outside factory: {addr:#x}")
        self.route.append(addr)
        if addr == NO_CONSTRUCTOR:
            self.result = (0, addr, "unhandled")
            machine.emu_stop()
            return
        if addr not in self.instructions:
            ins = next(self.cs.disasm(bytes(machine.mem_read(addr, size)), addr))
            self.instructions[addr] = (ins.mnemonic, ins.op_str)
        mnemonic, op = self.instructions[addr]
        if mnemonic != "call":
            return
        if op == hex(ALLOCATE):
            self.allocated = True
            machine.reg_write(reg.UC_X86_REG_EAX, PLACEHOLDER)
            machine.reg_write(reg.UC_X86_REG_EIP, addr + size)
        elif op == "dword ptr [0xd4e3b0]":  # diagnostic before generic factory or null return
            machine.reg_write(reg.UC_X86_REG_EIP, addr + size)
        elif self.allocated and op.startswith("0x") and machine.reg_read(reg.UC_X86_REG_ECX) == PLACEHOLDER:
            target = int(op, 16)
            self.result = (target, addr, "generic" if target == GENERIC else "constructor")
            machine.emu_stop()
        else:
            raise ValueError(f"unexpected call {addr:#x}: {op}")

    def selection(self, monster_id):
        frame = STACK + 0x8000
        for register in (reg.UC_X86_REG_EAX, reg.UC_X86_REG_EBX, reg.UC_X86_REG_ECX,
                         reg.UC_X86_REG_EDX, reg.UC_X86_REG_ESI, reg.UC_X86_REG_EDI):
            self.machine.reg_write(register, 0)
        self.machine.reg_write(reg.UC_X86_REG_EFLAGS, 2)
        self.machine.mem_write(frame - 0x60, bytes(0x80))
        self.machine.reg_write(reg.UC_X86_REG_EBP, frame)
        self.machine.reg_write(reg.UC_X86_REG_ESP, frame - 0x30)
        self.machine.mem_write(frame + 8, struct.pack("<4I", monster_id, 0, 0, 0))
        self.allocated = False
        self.route = []
        self.result = None
        self.machine.emu_start(FACTORY_ID, FACTORY_END, count=300)
        if self.result is None:
            raise ValueError(f"no factory decision for {monster_id} after {len(self.route)} instructions")
        return self.result



class Constructors:
    """Read direct calls and primary-vptr initialization from reachable native instructions."""
    def __init__(self, factory):
        self.image = factory.pe.get_memory_mapped_image()
        self.base = factory.base
        self.cs = factory.cs
        self.text = next(s for s in factory.pe.sections if s.Name.rstrip(b"\0") == b".text")
        self.text_start = self.base + self.text.VirtualAddress
        self.text_end = self.text_start + self.text.Misc_VirtualSize

    def word(self, addr):
        if not self.base <= addr <= self.base + len(self.image) - 4:
            return 0
        return struct.unpack_from("<I", self.image, addr - self.base)[0]

    def class_name(self, descriptor):
        start = descriptor + 8 - self.base
        if not 0 <= start < len(self.image) or self.image[start:start + 4] != b".?AV":
            return None
        end = self.image.find(b"\0", start, start + 180)
        if end < 0 or self.image[end-2:end] != b"@@":
            return None
        return self.image[start + 4:end-2].decode("ascii")

    @lru_cache(maxsize=None)
    def hierarchy(self, table):
        locator = self.word(table - 4)
        if not locator or self.word(locator) or self.word(locator + 4):
            return ()
        native_type = self.class_name(self.word(locator + 12))
        if native_type is None:
            return ()
        hierarchy = self.word(locator + 16)
        bases = self.word(hierarchy + 12)
        count = self.word(hierarchy + 8)
        if not 0 < count <= 128:
            raise ValueError(f"invalid RTTI for {table:x}")
        names = tuple(self.class_name(self.word(self.word(bases + i*4))) for i in range(count))
        if names[0] != native_type or None in names:
            raise ValueError(f"inconsistent RTTI for {table:x}")
        return names

    @lru_cache(maxsize=None)
    def scan(self, start):
        # Follow branch targets, never direct calls. Only consider branches within the body;
        # skip external tail jumps and unknown indirect destinations.
        pending = [start]
        visited = {}
        while pending:
            pc = pending.pop()
            while start <= pc < min(self.text_end, start + 0x4000) and pc not in visited:
                code = self.image[pc-self.base:pc-self.base+15]
                decoded = next(self.cs.disasm_lite(code, pc, count=1), None)
                if not decoded:
                    raise ValueError(f"cannot decode at {pc:x}")
                _, length, mnemonic, operand = decoded
                visited[pc] = (mnemonic, operand)
                if mnemonic.startswith("j") or mnemonic.startswith("loop"):
                    if operand.startswith("0x"):
                        pending.append(int(operand, 16))
                    if mnemonic == "jmp":
                        break
                if mnemonic in {"ret", "retf", "int3", "ud2"}:
                    break
                pc += length
        return sorted(visited.items())

    @lru_cache(maxsize=None)
    def vtables(self, address):
        tables = []
        for site, (mnemonic, operand) in self.scan(address):
            if mnemonic == "mov" and (match := re.fullmatch(r"dword ptr \[e[a-z]{2}\], (0x[0-9a-f]+)", operand)):
                table = int(match[1], 16)
                if self.hierarchy(table):
                    tables.append((site, table))
        return tables

    def export(self, directory, constructors):
        pending = list(constructors)
        visited = set()
        roster = []
        edges = []
        while pending:
            address = pending.pop()
            if address in visited:
                continue
            visited.add(address)
            tables = self.vtables(address)
            if not tables:
                raise ValueError(f"no primary-vtable assignment in {address:x}")
            last_store, table = tables[-1]
            inheritance = self.hierarchy(table)
            parents = []
            for site, (mnemonic, operand) in self.scan(address):
                if mnemonic != "call":
                    continue
                role = "direct" if operand.startswith("0x") else "indirect"
                if role == "direct" and site < last_store:
                    target = int(operand, 16)
                    if self.text_start <= target < self.text_end:
                        target_tables = self.vtables(target)
                        if target_tables and self.hierarchy(target_tables[-1][1])[0] in inheritance[1:]:
                            role = "base-constructor"
                            pending.append(target)
                            parents.append(f"{target:08x}")
                edges.append((f"{address:08x}", inheritance[0], f"{site:08x}", operand, role))
            roster.append((f"{address:08x}", inheritance[0], f"{table:08x}", ">".join(inheritance),
                           " ".join(parents), " ".join(f"{site:x}:{self.hierarchy(v)[0]}" for site, v in tables),
                           "factory" if address in constructors else "base"))
        for name, header, rows in [
            ("constructors", ["constructor","class","vtable","rtti_hierarchy","base_constructors","primary_vptr_stores","role"], roster),
            ("initializer-calls", ["constructor","class","call_site","target","role"], edges),
        ]:
            with (directory / (name + ".tsv")).open("w", encoding="utf-8", newline="") as stream:
                writer = csv.writer(stream, delimiter="\t", lineterminator="\n")
                writer.writerow(header)
                writer.writerows(sorted(rows))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("image", type=Path)
    parser.add_argument("pvf", type=Path)
    parser.add_argument("output", type=Path)
    args = parser.parse_args()
    factory = Factory(args.image)
    pvf = Archive.read(args.pvf)
    registry = next(entry for entry in pvf.entries if entry.path == "monster/monster.lst")
    text = pvf.plaintext(registry).decode("cp949")
    entries = re.findall(r"(?m)^\s*(\d+)\s+`([^`]+)`", text)
    if len({int(i) for i, _ in entries}) != len(entries) or not entries:
        raise ValueError("duplicate or missing monster registry")
    args.output.mkdir(exist_ok=True, parents=True)
    constructors = set()
    with (args.output / "factory.tsv").open("w", encoding="utf-8", newline="") as file:
        writer = csv.writer(file, delimiter="\t", lineterminator="\n")
        writer.writerow(["id", "mob", "factory_call", "constructor", "kind", "route"])
        for raw, path in sorted(entries, key=lambda row: int(row[0])):
            monster_id = int(raw)
            ctor, site, kind = factory.selection(monster_id)
            if ctor:
                constructors.add(ctor)
            writer.writerow([monster_id, "monster/"+path.replace("\\","/").lower(), f"{site:08x}",
                             f"{ctor:08x}", kind, " ".join(f"{pc:x}" for pc in factory.route)])
    Constructors(factory).export(args.output, constructors)
    print(f"{len(entries)} monster IDs and {len(constructors)} selected constructors traced")


if __name__ == "__main__":
    main()
