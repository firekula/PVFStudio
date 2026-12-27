"""Read-only ACT1 phase-callback audit and table projection.

Usage:
  python -B -X utf8 validation/act1_phases.py <evidence-dir> <Script.pvf>
  python -B -X utf8 validation/act1_phases.py <evidence-dir> <Script.pvf> --check <act1-phase-events.tsv>

The image and PVF are hash-pinned. Only the documented callbacks and constants are
interpreted. Print the canonical TSV projection; --check compares it byte-for-byte.
"""
import hashlib
import re
import struct
import sys
from pathlib import Path

import capstone
import pefile

sys.path.insert(0, str(Path(__file__).resolve().parent))
from verify_pvf import Archive

IMAGE_SHA256 = "6b4850beaf67ec61adb04ae17f119f16278dd05e97b8ffca871a9bdb547de0d5"
PVF_SHA256 = "bc397d1463f1f0f749bbd169400b640d0c8a5d1f6e6e97cfda797099f995ac27"


def require(condition, message):
    if not condition:
        raise ValueError(message)


def sha256(path):
    with path.open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def instructions(memory, start, end):
    decoder = capstone.Cs(capstone.CS_ARCH_X86, capstone.CS_MODE_32)
    decoder.skipdata = True
    return [(item.address, item.mnemonic, item.op_str.replace(" ", "").lower())
            for item in decoder.disasm(memory[start - 0x400000:end - 0x400000], start)
            if item.id != 0]


def verify_native_callback(memory):
    jump = instructions(memory, 0x6FC850, 0x6FCEBC)
    text = {mnemonic + " " + opcode for _, mnemonic, opcode in jump if mnemonic in ("push", "cmp", "mov")}
    for expected in ("push 0x3e8", "push 0x320", "cmp eax,0x258", "push 0xbb8",
                     "push 0x7720", "push 0x771f", "cmp eax,0x32"):
        require(expected in text, "jump callback lost native instruction " + expected)
    require(sum(1 for _, mnemonic, opcode in jump if mnemonic == "push" and opcode == "0x3e8") >= 2,
            "jump callback lost its 1000 ms timer constant")
    require(any(mnemonic == "cmp" and opcode == "edi,2" for _, mnemonic, opcode in jump),
            "jump callback no longer gates launch at ANI frame index 2")
    calls = {opcode for _, mnemonic, opcode in jump if mnemonic == "call"}
    for target in ("0x6fa940", "0x4ca2f0", "0x431170", "0x6fc260"):
        require(target in calls, "jump callback lost call " + target)
    for literal in (b"Particle/FallingSteel.ptl\0", b"MATEO_DESTROY\0"):
        require(literal in memory, "missing callback literal " + literal.decode())

    steel = instructions(memory, 0x5CE0C0, 0x5CE230)
    ops = {mnemonic + " " + opcode for _, mnemonic, opcode in steel}
    require("mov al,byteptr[esi+0x7a0]" in ops and "mov byteptr[esi+0x7a0],1" in ops,
            "steel landing callback lost its one-shot ground guard")
    require(any(mnemonic == "call" and opcode == "dwordptr[eax+0x8c]" for _, mnemonic, opcode in steel),
            "steel landing callback no longer reads height")
    require(any(mnemonic == "call" and opcode == "dwordptr[edx+0x278]" for _, mnemonic, opcode in steel),
            "steel landing callback lost its ground switch call")
    require(any(mnemonic == "call" and opcode == "0x4e49e0" for _, mnemonic, opcode in steel),
            "steel landing callback lost its timer handoff")

    recovery = instructions(memory, 0x489D80, 0x489EF0)
    text = {mnemonic + " " + opcode for _, mnemonic, opcode in recovery}
    for expected in ("mov ecx,0x7d0", "mov esi,0x96", "mov esi,0x1e", "mov dwordptr[eax],0x320",
                     "mov dwordptr[eax],0x190"):
        require(expected in text, "hit timing callback lost native immediate " + expected)
    require(sum(1 for _, mnemonic, opcode in recovery if mnemonic == "mov" and opcode == "ecx,0x7d0") == 2,
            "hit timing callback lost a 2000 recovery clamp")

    velocity = instructions(memory, 0x4CA2F0, 0x4CA336)
    require(any(mnemonic == "mov" and opcode == "eax,dwordptr[eax+0x24]" for _, mnemonic, opcode in velocity),
            "jump velocity no longer reads the native gravity coefficient")
    require(any(mnemonic == "call" and opcode == "0x4c9e00" for _, mnemonic, opcode in velocity),
            "jump velocity no longer writes the controller vector")


def value(memory, address, kind):
    raw = memory[address - 0x400000:address - 0x400000 + struct.calcsize(kind)]
    return struct.unpack("<" + kind, raw)[0]


def check_constants(memory):
    require(value(memory, 0xB0E9E8, "i") == 500, "native gravity constant changed")
    require(abs(value(memory, 0x99E080, "f") - 0.25) < 1e-6, "native recovery scaling constant changed")
    require(abs(value(memory, 0x99E08C, "f") - 333.0) < 1e-3, "native airborne timing constant changed")
    require(value(memory, 0x99C340, "f") == -1.0, "native default recovery coefficient changed")


def catalog(archive, path):
    entries = {entry.path: entry for entry in archive.entries}
    require(path in entries, "PVF missing " + path)
    text = archive.plaintext(entries[path]).decode("cp949", "replace")
    return dict((int(number), name.replace("\\", "/").lower())
                for number, name in re.findall(r"(\d+)\s+`([^`]+)`", text))


def main(argv):
    require(len(argv) in (3, 5), __doc__)
    evidence, pvf = Path(argv[1]), Path(argv[2])
    exe = evidence / "DNF.exe"
    require(sha256(exe) == IMAGE_SHA256, "ACT1 executable mismatch")
    require(sha256(pvf) == PVF_SHA256, "ACT1 PVF mismatch")
    memory = pefile.PE(str(exe), fast_load=True).get_memory_mapped_image()
    verify_native_callback(memory)
    check_constants(memory)

    archive = Archive.read(pvf)
    passive = catalog(archive, "passiveobject/passiveobject.lst")
    require(passive.get(30496) == "monster/cosmofiend/darksteelsteel.obj", "30496 is not the audited steel passive")
    require(passive.get(30495) == "monster/cosmofiend/darksteelshootingstarexp.obj", "30495 is not the audited landing passive")
    rows = "\n".join([
        "# Pinned ACT1 client 0x6FC850, 0x5CE0C0, 0x489D80. Regenerate/check with validation/act1_phases.py.",
        "PHASE\t1053\tmonster/cosmofiend/darksteel.mob\t2\tAnimation_DarkSteel/Jump.ani\t0x6fc850\tlift\t2\t800",
        "PHASE\t1053\tmonster/cosmofiend/darksteel.mob\t2\tAnimation_DarkSteel/Jump.ani\t0x6fc850\thover\t600\t3000",
        "PHASE\t1053\tmonster/cosmofiend/darksteel.mob\t2\tAnimation_DarkSteel/Jump.ani\t0x6fc850\train\t30496\t8\tparticle/fallingsteel.ptl\t240\t60\t240",
        "PHASE\t1053\tmonster/cosmofiend/darksteel.mob\t2\tAnimation_DarkSteel/Jump.ani\t0x6fc850\tfall\t0\t1\t2",
        "PHASE\t1053\tmonster/cosmofiend/darksteel.mob\t2\tAnimation_DarkSteel/Jump.ani\t0x6fc850\tland\t30495\t50",
        "",
    ]).encode("utf-8")
    if len(argv) == 5:
        require(argv[3] == "--check", "unknown option " + argv[3])
        actual = Path(argv[4]).read_bytes()
        require(actual == rows, "phase table differs from the audited callback projection")
        print("PASS: pinned image/PVF, jump callback, landing callback, hit timing and phase table")
    else:
        sys.stdout.buffer.write(rows)


if __name__ == "__main__":
    try:
        main(sys.argv)
    except Exception as error:
        print("FAIL: " + str(error), file=sys.stderr)
        raise SystemExit(1)
