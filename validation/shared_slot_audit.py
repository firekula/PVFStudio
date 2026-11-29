"""Independently verify the live cross-tab B0 string-slot smoke using the fixed UUID fixture."""
import hashlib
import json
from pathlib import Path
import struct

from resource_design_audit import identify, string_table
from verify_pvf import Archive, verify


def check_source(path):
    binary, version, _, content, digest = identify(path)
    if not binary or version != 9:
        raise ValueError("Shared-slot smoke requires the synthetic UUID v9 resource-panel fixture")
    return content, digest


def audit(path, root):
    content, digest = check_source(path)
    slot = 4
    raw = content["stringtable.bin"]
    count = struct.unpack_from("<I", raw)[0]
    offsets = struct.unpack_from(f"<{count + 1}I", raw, 4)
    names = [raw[4 + a:4 + b].decode("big5") for a, b in zip(offsets, offsets[1:])]
    if names[slot] != "iron.equ":
        raise ValueError("The reference fixture no longer exercises this slot")
    names[slot] = "steel.equ"
    index = bytearray(content["equipment/equipment.lst"])
    if index[:3] != bytes.fromhex("B0 D0 02") or struct.unpack_from("<i", index, 3)[0] != 1001:
        raise ValueError("Unexpected index fixture")
    if index[7] != 7 or struct.unpack_from("<i", index, 8)[0] != slot:
        raise ValueError("This test must refer to the same shared slot after writing the index")
    struct.pack_into("<i", index, 3, 1011)
    expected = {"stringtable.bin": string_table(names, "big5"), "equipment/equipment.lst": bytes(index)}
    exported = Archive.read(root / "edited.pvf")
    verification = verify(Archive.read(path), exported, expected)
    outcome = (root / "shared-slot-result.txt").read_text(encoding="utf-8").strip()
    if outcome not in ("blocked-and-reopened", "merged"):
        raise ValueError("No completed conflict/merge observation")
    images = ["draft-index.png","draft-string-slot.png","reopened-index.png","reopened-string-slot.png"]
    if outcome == "blocked-and-reopened":
        images.append("conflict-dialog.png")
    for image in images:
        if (root / image).read_bytes()[:8] != b"\x89PNG\r\n\x1a\n":
            raise ValueError(f"Missing genuine panel/dialog image: {image}")
    report = dict(source_sha256=digest, output_sha256=hashlib.sha256(exported.data).hexdigest(),
                  resolution=outcome, slot=slot, before_name="iron.equ", after_name="steel.equ",
                  before_id=1001, after_id=1011, changed_entries=sorted(expected),
                  unchanged_slot_count=count-1, screenshots=images, container_verification=verification)
    (root / "shared-slot-verified.json").write_text(json.dumps(report,ensure_ascii=False,indent=2),encoding="utf-8")
    print(f"Shared slot {slot}: {outcome}; independent output contains ID 1011 and steel.equ, {count} total slots")
