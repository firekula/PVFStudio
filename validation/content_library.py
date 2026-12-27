"""Read-only native desktop regression for the Chinese ACT1 content library and preview tabs."""
from pathlib import Path
import argparse
import csv
import hashlib
import json
import math
import os
import posixpath
import re
import subprocess
import time

from editor_v2 import ROOT, check_launch
from verify_pvf import Archive, require


def audit_particle_directions(plaintext, output):
    """Validate independently captured transforms, including a radial burst with no spawn spread."""
    cases = {
        "throwsandparticle1": ("skill/fighter/throwsand.skl", 400, 30),
        "rx78_boom": ("skill/gunner/robotrx78.skl", 1508, 20),
        "outragebreak_stone_part": ("skill/swordman/outragebreak.skl", 1460, 18),
        "chaserdefault2": ("skill/mage/chaserlaunch.skl", 750, 15),
    }
    with (output / "particle-directions.tsv").open(encoding="utf8", newline="") as source:
        samples = list(csv.DictReader(source, delimiter="\t"))
    result = {}
    for emitter, (skill, time, maximum) in cases.items():
        rows = [r for r in samples if r["emitter"] == emitter]
        require(rows and len({r["seq"] for r in rows}) == len(rows), "Missing or duplicate draws " + skill)
        require((output / ("burst-" + emitter + ".png")).is_file(), "Missing screenshot " + skill)
        ptl = rows[0]["seq"].split("@")[0]
        script = re.sub(r"//[^\n]*", "", plaintext(ptl))
        require(ptl.endswith("/" + emitter + ".ptl") and "[straight line]" in script
                and "[rotation angle variable]" in script, "No directional source " + ptl)
        vectors = []
        for row in rows:
            require(row["skill"] == skill and int(row["time"]) == time and row["seq"].startswith(ptl + "@"),
                    "Wrong emission " + skill)
            x, y, dx, dy = (float(row[key]) for key in ("x", "y", "dx", "dy"))
            scale = math.hypot(dx, dy)
            require(scale > 0 and all(math.isfinite(v) for v in (x, y, dx, dy)), "Invalid transform " + skill)
            vectors.append((x, y, dx / scale, dy / scale))
        angles = {(round(dx, 4), round(dy, 4)) for _, _, dx, dy in vectors}
        require(maximum >= len(vectors) >= len(angles) >= maximum - 1, "Repeated heading " + skill)
        result[skill] = {"time_ms": time, "draws": len(vectors), "directions": len(angles)}
        if emitter == "rx78_boom":
            # Fit the common origin from independent rays. The stock PTL has no gravity
            # or spawn area, so every transformed local X must point back there.
            require("[gravity]" not in script and "[create area size]" not in script, "Non-radial reference")
            # All pieces are born together at 1250 ms. Remove their authored ANI spin
            # before testing the trajectory. This catches missing as well as doubled spins.
            clips = re.findall(r"`([^`]+\.ani)`\s+-1", script, re.I)
            spins = set()
            for clip in clips:
                ani = plaintext(posixpath.normpath(posixpath.join(posixpath.dirname(ptl), clip.lower().replace("\\", "/"))))
                angles = [float(s) for s in re.findall(r"\[IMAGE ROTATE]\s+([0-9.-]+)", ani)]
                delays = [int(s) for s in re.findall(r"\[DELAY]\s+(\d+)", ani)]
                require(len(angles) == 2 and delays == [500, 0] and re.search(r"\[INTERPOLATION]\s+1", ani),
                        "Expected the two-pose spinning debris ANI")
                spins.add(angles[0] + (angles[1] - angles[0]) * (time - 1250) / delays[0])
            require(len(clips) == 6 and len(spins) == 1, "Unexpected rotation set")
            spin = spins.pop()
            cosine, sine = math.cos(spin), math.sin(spin)
            vectors = [(x, y, dx * cosine + dy * sine, dy * cosine - dx * sine) for x, y, dx, dy in vectors]
            result[skill]["ani_spin_rad"] = spin
            a = b = c = u = v = 0.0
            for x, y, dx, dy in vectors:
                a += dy * dy
                b -= dx * dy
                c += dx * dx
                u += dy * (dy * x - dx * y)
                v += dx * (dx * y - dy * x)
            det = a * c - b * b
            require(det > 1e-6, "Degenerate rays")
            cx, cy = (c * u - b * v) / det, (a * v - b * u) / det
            for x, y, dx, dy in vectors:
                require(abs((cx - x) * dy - (cy - y) * dx) < 1e-5
                        and (cx - x) * dx + (cy - y) * dy > 0, "Fragment does not follow its trajectory")
            result[skill]["fitted_origin"] = [round(cx, 5), round(cy, 5)]
    return result


def audit_resource_views(plaintext, output):
    """Read the ACT1 source tokens independently of the editor and its particle sampler."""
    npc = plaintext("npc/birken.npc")
    catalog = plaintext("npc/npc.chn.str", "gbk")
    name = re.search(r"\[name]\s+<8::([^>]+)>", npc)[1]
    line = re.search(r"\[dialog][\s\S]*?<8::([^>]+)>", npc)[1]
    faces = re.findall(r"\[(?:small|big|popup) face]\s+`([^`]+)`\s+(\d+)", npc)
    require(name + ">博肯" in catalog and line + "><npc::18>我不会轻易透露" in catalog,
            "NPC or dialogue source mismatch")
    require([int(frame) for path, frame in faces if path.lower() == "map/npc/npcface02.img"] == [27, 26, 28],
            "Unexpected portrait atlas or frame")
    animation = plaintext("npc/animation/automat.ani")
    delays = [int(t) for t in re.findall(r"\[DELAY]\s+(\d+)", animation)]
    require(delays == [120] * 4 and re.findall(r"\[IMAGE]\s+`[^`]+`\s+(\d+)", animation) == list("0123"),
            "Unexpected ANI frame definitions")
    burst = plaintext("passiveobject/character/fighter/particle/blockbusterpiece.ptl")
    require(re.search(r"\[creation frequency]\s+-1\b", burst) and re.search(r"\[life time]\s+235\b", burst)
            and re.search(r"\[rotation angle variable]\s+360\s+0\b", burst), "Expected a short radial burst")
    if output:
        evidence = (output / "verified.txt").read_text(encoding="utf8")
        for exercise in ("NPC source text selected", f"{len(delays)} frames, {sum(delays)} ms",
                         "Particle view at 75 ms, active 7", "PTL two-way seek, end stop and replay",
                         "Brick frame 17,", "Name and ID search, original verified, no staged entries"):
            require(exercise in evidence, "Missing exercise " + exercise)
        rows = (output / "brick-trails.tsv").read_text(encoding="utf8").splitlines()[1:]
        require(8 <= len(rows) <= 20, "Expected individual fragment and glow pairs")
        headings = set()
        for row in rows:
            x, y, dx, dy, gx, gy, gdx, gdy = map(float, row.split("\t"))
            require((x, y, dx, dy) == (gx, gy, gdx, gdy), "Fragment and glow diverged")
            # The right-facing preview's impact anchor is (51, -58) and the artwork trails along local +X.
            # The tiny spread in the source emission box displaces the initial point by up to two pixels.
            vx, vy = x - 51, y + 58
            length = math.hypot(vx, vy) * math.hypot(dx, dy)
            require(length > 0 and (vx * dx + vy * dy) < -0.95 * length, "Trail is not behind its flight")
            headings.add(round(math.atan2(dy, dx), 3))
        require(len(headings) >= 8 and f"pairs {len(rows)}, trail directions {len(headings)}," in evidence,
                "Parallel trails or report mismatch")
    return {"npc": "博肯", "portrait_frames": [int(v) for _, v in faces], "frame_delays_ms": delays,
            "burst_ms": 235}


def audit_equipment_room(paths, plaintext, output):
    # Read ACT1 source fields directly, without calling the application's parser or color helper.
    palette = ("ffffff", "68d5ed", "b36bff", "ff00f0", "ffb100", "ff6666")
    expected = {}
    for path in paths:
        if not path.startswith("equipment/") or not path.endswith(".equ"):
            continue
        source = re.sub(r"//[^\n]*|/\*[\s\S]*?\*/", "", plaintext(path)).lower()
        rarity = re.search(r"\[rarity]\s+([+-]?\d+)", source)
        grade = int(rarity[1]) if rarity else 0
        master = re.search(r"\[set item master]\s+([+-]?\d+)", source)
        members = re.search(r"\[set item]\s+((?:[+-]?\d+\s*)+)", source)
        in_set = (master and int(master[1]) != -1) or (members and any(int(n) >= 0 for n in members[1].split()))
        if re.search(r"\[equipment type]\s+`\[(?:[^]\n]+ avatar|creature)]`", source):
            color = "b36bff" if grade == 2 else "ffb100"
        elif in_set:
            color = "78ff1e"
        else:
            color = palette[grade] if 0 <= grade < len(palette) else palette[0]
        expected[path] = color
    with (output / "equipment-colors.tsv").open(encoding="utf8", newline="") as f:
        rows = list(csv.DictReader(f, delimiter="\t"))
    actual = {r["path"]: r["rgb"] for r in rows}
    require(len(rows) == len(expected) and actual.keys() == expected.keys(), "Equipment coverage mismatch")
    mismatches = [(p, rgb, actual[p]) for p, rgb in expected.items() if actual[p] != rgb]
    require(not mismatches, f"Equipment colors differ for {len(mismatches)} items: {mismatches[:8]}")
    with (output / "room-placement.tsv").open(encoding="utf8", newline="") as f:
        row, = csv.DictReader(f, delimiter="\t")
    for listing, identifier, path in (("map", 1003, row["map"]), ("passiveobject", 249, row["resource"])):
        ref = re.search(rf"(?m)^\s*{identifier}\s+`([^`]+)`", plaintext(f"{listing}/{listing}.lst"))[1]
        require(listing + "/" + ref.lower().replace("\\", "/") == path, f"Wrong {listing} reference")
    key = re.search(r"\[name]\s+<9::([^>]+)>", plaintext(row["resource"]))[1]
    chinese = plaintext("passiveobject/passiveobject.chn.str", "gbk").splitlines()
    require(key + ">" + row["name"] in chinese and row["name"] == "大型草", "Unresolved object name")
    positions = [(int(x), int(y)) for x, y in re.findall(r"(?m)^\s*249\s+(\d+)\s+(\d+)\s+0\b", plaintext(row["map"]))]
    old, moved, other = ((int(row[k + "X"]), int(row[k + "Y"])) for k in ("old", "new", "other"))
    require(row["id"] == "249" and old in positions and other in positions and old != other, "Wrong same-ID placement")
    require(abs(moved[0] - 412) <= 2 and abs(moved[1] - 234) <= 2 and moved not in positions, "Did not move as requested")
    return {"equipment": len(actual), "colors": {k: list(actual.values()).count(k) for k in sorted(set(actual.values()))},
            "room": row, "instances": len(positions)}


def audit(archive, output, directions=None, editor=None):
    package = Archive.read(archive)
    require(package.format == "ACT1", "This check is specific to ACT1")
    paths = {e.path: e for e in package.entries}
    source = package.plaintext(paths["skill/fighter/aimvitalpoint.skl"]).decode("cp949")
    sample = package.plaintext(paths["sample/skillsample.skl"]).decode("cp949")
    table = package.plaintext(paths["skill/skill.chn.str"]).decode("gbk", errors="replace")
    key = re.search(r"\[name]\s+<12::([^>]+)>", source)[1]
    localized = next(line.split(">", 1)[1].strip() for line in table.splitlines() if line.startswith(key + ">"))
    image, number = re.search(
        r"\[icon]\s+`([^`]+)`\s+(\d+)", source).groups()
    require(localized == "弱点感知" and number == "82" and "Big Fish Punch" in sample and "어류겐" in sample,
            "Unexpected ACT1 skill definitions")
    result = {"source_sha256": hashlib.sha256(package.data).hexdigest(), "entries": len(paths),
              "localized": localized, "sprite": image, "index": int(number)}
    def plaintext(path, encoding="cp949"):
        return package.plaintext(paths[path]).decode(encoding, errors="replace")

    # ACT1 compares the current zero-based frame strictly against the MOB threshold.
    mob = plaintext("monster/bantu/bantuamazones.mob")
    record = re.search(r"(?s)\[throw attack\](.*?)\[/throw attack\]", mob)[1]
    def integer(key):
        return int(re.search(re.escape("`["+key+"]`")+r"\s+(-?\d+)",record)[1])
    motion = re.search(r"(?s)\[attack motion\](.*?)\[/attack motion\]", mob)[1]
    ani = re.findall(r"`([^`]+)`", motion)[integer("attack index")].lower()
    delays = [int(x) for x in re.findall(r"\[DELAY\]\s+(\d+)",plaintext("monster/bantu/"+ani))]
    threshold = integer("throw frame")
    release = sum(delays[:threshold+1])
    origin = [integer("passive object start "+axis+" cood") for axis in "xyz"]
    require(release==340 and origin==[60,0,70] and integer("passive object index")==30413,
            "Unexpected ACT1 release record")
    result["ice_release_ms"]=release
    quest=re.sub(r"//[^\r\n]*","",plaintext("quest/epic job/ms-2.qst"))
    require(re.search(r"\[int data\]\s+-1\s+-1\s+711\s+5\s+\[/int data\]",quest)
            and re.search(r"\[reward int data\]\s+1089\s+10",quest),"Unexpected hunt/reward")
    result.update(audit_resource_views(plaintext, output / "results" if output else None))
    portraits = [re.search(r"\[face image\]\s+`([^`]+)`\s+(\d+)", plaintext("monster/cosmofiend/"+mob+".mob")).groups()
                 for mob in ("darksteel", "braze", "vapor", "overgrowth")]
    require(set(portraits) == {("Monster/MonsterFace.img", "155")}, "Unexpected demon face references")
    require("name_0022>name_0022" in plaintext("creature/creature.chn.str", "gbk") and
            "name_0022>동돼지" in plaintext("creature/creature.kor.str"), "Creature dictionary mismatch")
    require(re.search(r"\[field image\]\s+`Item/FieldImage.img`\s+32", plaintext("stackable/ade_mana.stk")), "Unexpected field image")
    result["shared_monster_face"] = portraits[0]
    if output:
        placements = audit_equipment_room(paths, plaintext, output / "results")
        if editor is not None:
            editor.update(placements)
        captured = audit_particle_directions(plaintext, output / "results")
        if directions is not None:
            directions.update(captured)
        evidence = (output / "results/verified.txt").read_text(encoding="utf8")
        require(f"All entries {len(paths)}\n" in evidence, "Library count mismatch")
        require(f"{localized}  {image} #{number}" in evidence, "Wrong localized title or sprite")
        require("PVF_STUDIO_CONTENT_OK" in evidence, "Incomplete desktop exercise")
        require("Workspace quest/epic/1-6.qst 邪恶气息的原因" in evidence and
                "Workspace passiveobject/character/fighter/blockbustersub.obj 砖袭的砖片" in evidence,
                "Missing localized quest or object header")
        for name in ("library", "skill", "skill-info", "skill-pan", "skill-zoom", "layers", "source-frame",
                     "files", "icon", "item-info", "item-files", "sample-info", "sample-small", "sample-files", "exact-search",
                     "item-grade-set", "item-grade-unique", "room-grass", "room-moved", "room-reselect",
                     "room-return", "room-playback", "room-cancelled", "room-monster", "room-side-0", "room-side-1", "room-linked-resource", "room-narrow", "npc", "npc-face", "npc-lines", "npc-text", "npc-motion", "monster",
                     "ani", "ani-attributes", "ani-expanded", "ani-global", "ani-small", "particles", "brick-17",
                     "monster-settings", "other-obj-attack", "other-obj", "other-qst", "other-atk", "other-shp", "other-til", "other-twn", "character", "character-body", "town-fit", "backbone", "pet-name", "npc-services", "monster-projectile", "monster-summon", "monster-fireball", "monster-cloud", "monster-battle", "monster-battle-hover", "monster-battle-landing", "quest-reward", "quest-target", "quest-options", "flame", "item-drop", "item-heal", "item-throw", "room-fit"):
            require((output / "results" / (name + ".png")).stat().st_size > 1000, "Missing capture " + name)
        for line in ("Battle extra guards=2", "Battle hover Z=600 frame=2 ", "Battle landing time=",
                     "impact=30495 fallers cleared", "Battle guard counter time=", "Battle hero reattack time="):
            require(line in evidence, "Missing desktop battle phase evidence: " + line)
        log = (output / "log/idea.log").read_text(encoding="utf8", errors="replace")
        require(not re.search(r"\b(?:ERROR|SEVERE)\s+-", log), "Platform error in log/idea.log")
    return result


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--product", type=Path, required=True)
    parser.add_argument("--archive", type=Path, required=True, help="Independent ACT1 copy")
    parser.add_argument("--npk", type=Path, required=True, help="Matching ImagePacks2 directory")
    parser.add_argument("--output", type=Path, default=ROOT / "build/v2-checks" / time.strftime("library-%Y%m%d-%H%M%S"))
    args = parser.parse_args()
    product, output = args.product.resolve(), args.output.resolve()
    archive, npk = args.archive.resolve(), args.npk.resolve()
    require(npk.is_dir() and archive.is_file(), "Supply a PVF file and a matching NPK directory")
    check_launch(product / "app")
    before = audit(archive, None)
    output.mkdir(parents=True, exist_ok=False)
    for name in ["config", "profile"]:
        (output / name).mkdir()
    options = ["-Dpvf.smoke.contentLibrary=true", "-Didea.is.integration.test=true",
               f"-Dpvf.preview.npk={npk}", f"-Duser.home={output / 'profile'}"]
    options.extend(f"-Didea.{name}.path={output/name}" for name in ["config", "system", "log", "plugins"])
    env = os.environ.copy()
    env["JAVA_TOOL_OPTIONS"] = " ".join('"' + s + '"' for s in options)
    with (output / "native.log").open("wb") as log:
        result = subprocess.run([str(product / "PVFStudio.exe"), "--smoke", str(archive), str(output / "results")],
                                cwd=output, env=env, stdout=log, stderr=subprocess.STDOUT, timeout=180, check=False)
    if (output / "results/failure.txt").exists():
        raise RuntimeError((output / "results/failure.txt").read_text(encoding="utf8"))
    require(result.returncode == 0, f"Launcher failure, check {output}")
    directions = {}
    editor = {}
    after = audit(archive, output, directions, editor)
    require(before == after, "Input changed")
    (output / "equipment-room.json").write_text(json.dumps(editor, ensure_ascii=False, indent=2), encoding="utf8")
    (output / "directions.json").write_text(json.dumps(directions, ensure_ascii=False, indent=2), encoding="utf8")
    (output / "audit.json").write_text(json.dumps(after, ensure_ascii=False, indent=2), encoding="utf8")
    print("PASS", after)


if __name__ == "__main__":
    main()
