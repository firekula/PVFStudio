"""Read the intact, ownerless Chapter Two monsters' native equipment from the offline PE.

Run after chapter_two_monster_factory.py using the same --output directory.
The result does not read any Studio equipment tables. Inherited equipment is in install
order. The caller can merge with MOB-declared EQU and resolve slots using the real PVF.
"""

import argparse
import csv
import hashlib
import re
import struct
from functools import lru_cache
from pathlib import Path

import capstone
import pefile
from capstone.x86_const import X86_OP_IMM, X86_OP_MEM

from chapter_two_monster_factory import IMAGE_SHA256
from verify_pvf import Archive


def read_rows(path):
    with path.open(encoding="utf8", newline="") as file:
        return list(csv.DictReader(file, delimiter="\t"))


class EquipmentTrace:
    def __init__(self, image, constructors):
        if hashlib.sha256(image.read_bytes()).hexdigest() != IMAGE_SHA256:
            raise ValueError("Expected the same offline PE as the monster factory trace")
        pe = pefile.PE(str(image), fast_load=True)
        self.base = pe.OPTIONAL_HEADER.ImageBase
        self.data = pe.get_memory_mapped_image()
        self.disassembler = capstone.Cs(capstone.CS_ARCH_X86, capstone.CS_MODE_32)
        self.disassembler.detail = True
        self.vtables = {int(row["constructor"], 16): int(row["vtable"], 16)
                        for row in constructors if row["vtable"]}
        self.primary_tables = set(self.vtables.values())

    def pointer(self, address):
        return struct.unpack_from("<I", self.data, address - self.base)[0]

    @lru_cache(None)
    def equipment(self, address):
        if not 0xAF0000 <= address < 0xD00000:
            return None
        offset = address - self.base
        end = self.data.find(b"\0", offset, offset + 256)
        if end < 0:
            return None
        name = self.data[offset:end].lower().replace(b"\\", b"/")
        if name.startswith(b"monster/") and name.endswith(b".equ"):
            return "equipment/" + name.decode("ascii")
        return None

    @lru_cache(None)
    def instructions(self, start):
        pending = [start]
        found = {}
        while pending:
            address = pending.pop()
            while start <= address < start + 0x4800 and address not in found:
                offset = address - self.base
                ins = next(self.disassembler.disasm(self.data[offset:offset + 15], address, count=1), None)
                if ins is None:
                    break
                found[address] = ins
                if ins.mnemonic in ("ret", "int3", "iretd"):
                    break
                if ins.mnemonic.startswith("j") and ins.operands[0].type == X86_OP_IMM:
                    pending.append(ins.operands[0].imm)
                if ins.mnemonic == "jmp":
                    break
                address += ins.size
        return tuple(found[key] for key in sorted(found))

    def trace(self, root):
        visited = set()
        seen_sites = set()
        items = []
        sites = []

        def visit(function, table):
            # Shared script/base construction has no per-monster literal EQU selectors.
            if (function, table) in visited or function in (0x6F9DC0, 0x6FA9F0, 0x6F4120, 0x75A590):
                return
            visited.add((function, table))
            for ins in self.instructions(function):
                ops = ins.operands
                if (ins.mnemonic == "mov" and ops[0].type == X86_OP_MEM and ops[0].mem.disp == 0
                        and ops[1].type == X86_OP_IMM and ops[1].imm in self.primary_tables):
                    table = ops[1].imm
                for operand in ops:
                    if operand.type == X86_OP_IMM:
                        path = self.equipment(operand.imm)
                        if path and ins.address not in seen_sites:
                            items.append(path)
                            sites.append(ins.address)
                            seen_sites.add(ins.address)
                if ins.mnemonic not in ("call", "jmp"):
                    continue
                if ops[0].type == X86_OP_IMM:
                    target = ops[0].imm
                    if ins.mnemonic == "jmp" and function <= target < function + 0x4800:
                        continue
                elif ops[0].type == X86_OP_MEM and table and ops[0].mem.disp == 0x6AC:
                    target = self.pointer(table + 0x6AC)
                else:
                    continue
                if 0x6F0000 <= target < 0x805500:
                    visit(target, table)
        if root:
            visit(root, 0)
        return items, sites

    def defaults(self, monster, root, script):
        paths, sites = self.trace(root)
        if monster in (34, 50008):
            # Parent ST compares [this+1D8] to 32, parent SG explicitly skips 50008.
            return [], [0x74CFFE if monster == 34 else 0x74CE6E]
        if monster in (42001, 43002):
            # Derived ctor clears +2680. First update dispatches appearance at 78F3F6.
            selector = self.pointer(self.vtables[root] + 0x6AC)
            paths, sites = self.trace(selector)
            sites.insert(0, 0x78F3F6)
        if monster in (11, 16):
            data = re.search(r"(?is)\[int data\](.*?)\[/int data\]", script)
            values = re.findall(r"(?<!\w)-?\d+", re.sub(r"//[^\n]*", "", data[1])) if data else []
            if not values or int(values[0]) == 0:
                paths = [path for path in paths if not path.endswith("/hair01.equ")]
            sites.append(0x78193D)
        if monster in (5006, 50070, 60101):
            second_bomb = monster == 50070
            paths = [path + (f"@{i},{int(second_bomb)}" if i < 4 else "")
                     for i, path in enumerate(paths) if i != 3 or second_bomb]
            sites.extend([0x78D9EE, 0x78DB1C])
        guard = {50064: 0, 50065: 4, 50066: 2, 50067: 1, 50068: 3, 60109: 2}
        if monster in guard:
            # Static pointer array shared by the guard virtual initializers, followed by
            # optional fixed-variation handle, then two null spare entries.
            shared = [self.equipment(self.pointer(entry)) for entry in range(0xCDBE84, 0xCDBE9C, 4)]
            paths = [f"{path}@0,{guard[monster]}" for path in shared] + [path + "@0,0" for path in paths]
            sites.append(self.pointer(self.vtables[root] + 0x6AC))
        if monster == 1086:
            # Constructor explicitly passes zero (Black). Blue and Gold are later phases.
            paths = [path for path in paths if path.endswith("runeblack.equ")]
            sites.append(0x727BF5)
        if root:
            callback = self.pointer(self.vtables[root] + 0x158)
            if callback in (0x770CE0, 0x770E70):
                # On self-creation, Dark installs its glow. Light tests the owner (v+34C)
                # and picks Light1Glow when absent. Water/fire require an owner for theirs.
                options, callback_sites = self.trace(callback)
                paths.append(options[0])
                sites.extend(callback_sites[:1])
        return list(dict.fromkeys(paths)), list(dict.fromkeys(sites))


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--image", type=Path, required=True)
    parser.add_argument("--pvf", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True, help="factory.tsv and constructors.tsv directory")
    args = parser.parse_args()
    trace = EquipmentTrace(args.image, read_rows(args.output / "constructors.tsv"))
    archive = Archive.read(args.pvf)
    entries = {entry.path.lower(): entry for entry in archive.entries}
    output = args.output / "equipment-oracle.tsv"
    with output.open("w", encoding="utf8", newline="") as file:
        writer = csv.writer(file, delimiter="\t", lineterminator="\n")
        writer.writerow(["id", "status", "paths", "native_sites"])
        for row in read_rows(args.output / "factory.tsv"):
            monster = int(row["id"])
            root = int(row["constructor"], 16)
            script = archive.plaintext(entries[row["mob"]]).decode("cp949", "replace")
            paths, sites = trace.defaults(monster, root, script)
            for path in paths:
                if path.partition("@")[0] not in entries:
                    raise ValueError(f"{monster}: missing native equipment asset {path}")
            status = "verified" if root else "factory-unhandled"
            writer.writerow([monster, status, ";".join(paths), ",".join(f"{site:08X}" for site in sites)])
    print(output)


if __name__ == "__main__":
    main()
