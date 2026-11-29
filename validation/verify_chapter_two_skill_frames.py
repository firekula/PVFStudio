"""Check registered Chapter Two attachment slots, native priority, source frame clocks and sprite origins.

Run ChapterTwoSkillPoseAudit on the mounted client first. Usage:
python validation/verify_chapter_two_skill_frames.py Script.pvf audit-directory [--baseline]
"""
from __future__ import annotations

import argparse
import bisect
import csv
import math
import re
from collections import defaultdict
from functools import lru_cache
from itertools import accumulate
from pathlib import Path

from verify_pvf import Archive


# Each entry is a client state, with the public SKL branch first. Layers with negative priority
# are submitted behind the whole actor. The gunner switch is attached inside the outfit tree.
BINDINGS = {
    ("swordman", 5): (1, [("hardattack1", 1), ("hardattack2", 2)]),
    ("swordman", 64): (25, [("gorecross/slash1", 1), ("gorecross/slash2", 2)]),
    ("fighter", 52): (35, [("throwweblineardodge", 1), ("throwwebnormal", 2)]),
    ("fighter", 60): (19, [("blockbusterblock2", -1), ("blockbusterblock1", 1), ("blockbusterglow", 2)]),
    ("fighter", 75): (36, [("hiddenstingpin", 1)]),
    ("gunner", 67): (41, [("gaebolgpunch", 0x867), ("gaebolgpunchclick", 1)]),
    ("mage", 4): (1, [("thrustunder", -1), ("thrustover", 1)]),
    ("mage", 12): (2, [("upperswing", 1)]),
    ("mage", 20): (5, [("whiptomonsterswing", 1)]),
    ("priest", 31): (19, [("gorgeouscombination", 1)]),
    ("priest", 33): (20, [("choppinghammer", 1)]),
    ("priest", 43): (25, [("bladeofpurewhite/cast1", 1), ("bladeofpurewhite/cast2", 2)]),
}


def table(path):
    with path.open(encoding="utf-8-sig", newline="") as f:
        return list(csv.DictReader(f, delimiter="\t"))


def parse_fields(block):
    return {name.lower(): value.strip() for name, value in re.findall(r"\[([^]]+)]([^\[]*)", block)}


def verify(pvf, folder):
    archive = Archive.read(pvf)
    entries = {e.path: e for e in archive.entries}
    registry = table(folder / "skill-entries.tsv")
    frames = table(folder / "skill-frames.tsv")
    layers = defaultdict(list)
    for layer in table(folder / "skill-layers.tsv"):
        layers[layer["skill"], layer["branch"], layer["frame"]].append(layer)
    branches = {(r["job"], int(r["id"]), r["branch"]): r for r in registry}
    snapshots = defaultdict(list)
    for f in frames:
        snapshots[f["skill"], f["branch"]].append(f)

    def read(path):
        return archive.plaintext(entries[path]).decode("cp949", errors="replace")

    @lru_cache(None)
    def ani(path):
        blocks = re.split(r"\[FRAME\s*\d+]", read(path), flags=re.I)
        header = parse_fields(blocks[0])
        result = []
        for block in blocks[1:]:
            fields = parse_fields(block)
            image = re.fullmatch(r"`([^`]*)`\s+(-?\d+)", fields.get("image", ""))
            result.append(dict(
                image=image[1].lower().replace("\\", "/") if image else "",
                index=int(image[2]) if image else 0,
                delay=int(fields.get("delay", 0)), pos=tuple(map(float, fields.get("image pos", "0 0").split())),
                scale=tuple(map(float, fields.get("image rate", "1 1").split())),
                rotation=float(fields.get("image rotate", 0)), interpolation=fields.get("interpolation", "0") == "1",
                attack=[tuple(map(float, box.split())) for box in re.findall(r"\[attack box]\s*([^\r\n]+)", block, re.I)]
            ))
        return header.get("loop", "0") == "1", result

    errors = 0
    with (folder / "native-skill-checks.tsv").open("w", encoding="utf8", newline="") as f:
        writer = csv.writer(f, delimiter="\t")
        writer.writerow(("job", "id", "branch", "scene_frame", "ms", "effect", "expected_ANI_frame", "actual_ANI_frame", "result"))
        for (job, skill_id), (slot, effects) in BINDINGS.items():
            cases = [("auto", slot)]
            if job == "mage" and skill_id in (4, 12):
                extra = 29 if skill_id == 4 else 28
                cases.extend([(f"CHR/etc motion:{extra}", extra), (f"clock/etc motion:{extra}", extra)])
            for branch, motion in cases:
                entry = branches.get((job, skill_id, branch), {})
                path = entry.get("skill", "")
                scene_frames = snapshots[path, branch]
                if entry.get("action") != f"etc motion:{motion}" or not scene_frames:
                    writer.writerow((job, skill_id, branch, "", "", "", "", "", "missing registered motion"))
                    errors += 1
                    continue
                body_paths = {r["ani"] for f in scene_frames for r in layers[path, branch, f["frame"]] if r["layer"] == "body"}
                if len(body_paths) != 1:
                    raise ValueError(f"Expected one body for {path} {branch}, got {body_paths}")
                body = ani(body_paths.pop())[1]
                actor_paths = {r["ani"] for f in scene_frames for r in layers[path, branch, f["frame"]]
                               if r["ani"].startswith("equipment/") or r["layer"] == "body"}
                tip = 0
                if job == "mage" and skill_id == 4:
                    reach = [0]
                    for actor in actor_paths:
                        pose = ani(actor)[1]
                        if len(pose) > 5:
                            reach.extend(box[0] + box[3] for box in pose[5]["attack"])
                    tip = int(max(reach)) - 5
                for frame in scene_frames:
                    ms = int(frame["ms"])
                    draws = layers[path, branch, frame["frame"]]
                    actor_positions = [i for i, r in enumerate(draws) if r["ani"] in actor_paths]
                    submitted = []
                    for name, priority in effects:
                        clip = f"character/{job}/effect/animation/{name}.ani"
                        loop, source = ani(clip)
                        times = [x["delay"] for x in source]
                        local = ms
                        running = ms < sum(b["delay"] for b in body)
                        if name == "gaebolgpunch":
                            for idx in range(min(len(body), len(times))):
                                times[idx] = body[idx]["delay"]
                        if name == "gaebolgpunchclick":
                            local -= sum(b["delay"] for b in body[:4])
                            running = 0 <= local < sum(times)
                        end = list(accumulate(times))
                        # Pausing exposes authored zero-delay frames, including the terminal
                        # Pure White cast2 frame at exactly the end of the actor's action.
                        if times[-1] == 0 and local == end[-1]:
                            running = True
                        time = max(0, local)
                        if loop and end[-1]: time %= end[-1]
                        ordinal = min(len(source)-1, bisect.bisect_right(end, time))
                        actual = [(i, r) for i, r in enumerate(draws) if r["ani"] == clip]
                        record = actual[0][1] if actual else None
                        src = source[ordinal]
                        visible = running and bool(src["image"])
                        reasons = []
                        if bool(actual) != visible or len(actual)>1:
                            reasons.append("missing" if visible else "unexpected")
                        if record and visible:
                            if (int(record["sourceFrame"]), record["img"].removeprefix("sprite/"), int(record["imgIndex"])) != (ordinal+1, src["image"], src["index"]):
                                reasons.append("ANI/IMG/index")
                            x, y = (tip, -41) if skill_id == 4 and job == "mage" else (0, 0)
                            if (float(record["x"]), float(record["y"])) != (x, y):
                                reasons.append("world origin")
                            pos, scale, rotation = src["pos"], src["scale"], src["rotation"]
                            start = end[ordinal] - times[ordinal]
                            if src["interpolation"] and times[ordinal] and (ordinal+1 < len(source) or loop):
                                nxt = source[(ordinal+1) % len(source)]
                                fraction = min(1, max(0, (time-start)/times[ordinal]))
                                pos = tuple(a+(b-a)*fraction for a,b in zip(pos,nxt["pos"]))
                                scale = tuple(a+(b-a)*fraction for a,b in zip(scale,nxt["scale"]))
                                rotation += (nxt["rotation"]-rotation)*fraction
                            xx = (pos[0]+int(record["trimX"]))*scale[0]
                            yy = (pos[1]+int(record["trimY"]))*scale[1]
                            tx = math.cos(rotation)*xx-math.sin(rotation)*yy
                            ty = math.sin(rotation)*xx+math.cos(rotation)*yy
                            if max(abs(tx-float(record["translateX"])), abs(ty-float(record["translateY"])))>1e-4:
                                reasons.append("ANI origin + NPK trim")
                            if name != "gaebolgpunch":
                                draw_order = actual[0][0]
                                if actor_positions and ((priority<0 and draw_order>min(actor_positions)) or (priority>=0 and draw_order<max(actor_positions))):
                                    reasons.append("actor/effect order")
                                if any(p<priority and i>draw_order for p,i in submitted):
                                    reasons.append("effect order")
                                submitted.append((priority,draw_order))
                        if reasons: errors += 1
                        writer.writerow((job,skill_id,branch,frame["frame"],ms,name,ordinal+1 if visible else "",
                                         record["sourceFrame"] if record else "",", ".join(reasons) if reasons else "ok"))
    # For an SKL whose only known connection is the unique same-name CHR motion, the
    # composed body must occur once. A raw copy drawn over it also bypasses the outfit.
    with (folder / "matched-skill-checks.tsv").open("w", encoding="utf8", newline="") as f:
        writer = csv.writer(f, delimiter="\t")
        writer.writerow(("skill", "branch", "ms", "scene_frame", "body_ANI", "source_frame", "body_draws", "result"))
        for entry in registry:
            if entry["category"] != "actor": continue
            path, branch = entry["skill"], entry["branch"]
            for frame in snapshots[path, branch]:
                draws = layers[path, branch, frame["frame"]]
                body = next((r for r in draws if r["layer"] == "body"), None)
                if body is None: continue
                matches = [r for r in draws if r["ani"] == body["ani"]]
                loop, src = ani(body["ani"])
                ends = list(accumulate(s["delay"] for s in src))
                ms = int(frame["ms"])
                actual = int(body["sourceFrame"])-1
                local = ms%ends[-1] if loop and ends[-1] else ms
                expected = min(len(src)-1, bisect.bisect_right(ends, local))
                pinned_zero = src[actual]["delay"]==0 and (ends[actual]==ms or ends[actual]==local)
                reasons = []
                if len(matches) != 1: reasons.append("body drawn multiple times")
                if actual != expected and not pinned_zero: reasons.append("authored clock")
                if reasons: errors += 1
                writer.writerow((path,branch,ms,frame["frame"],body["ani"],actual+1,len(matches),
                                 ", ".join(reasons) if reasons else "ok"))
    # An empty mounted draw list can be an intentionally blank source frame. In particular
    # the Desperado bullet is just one attack box and five sampled clips start on a blank
    # zero-delay frame that is only reachable through frame-by-frame navigation.
    with (folder / "empty-frame-sources.tsv").open("w", encoding="utf8", newline="") as f:
        writer = csv.writer(f, delimiter="\t")
        writer.writerow(("skill", "branch", "frame", "ms", "loaded_ANI", "source_has_no_image"))
        for frame in (r for r in frames if r["empty"] == "true"):
            path, branch, ms = frame["skill"], frame["branch"], int(frame["ms"])
            parts = {r["ani"] for t in snapshots[path,branch] for r in layers[path,branch,t["frame"]]}
            if not parts:
                selected = branch if branch.startswith("clip:") else next((r["branch"] for r in registry
                    if r["skill"]==path and r["branch"].startswith("clip:")), "")
                if selected: parts.add(selected.removeprefix("clip:"))
            blank = bool(parts)
            for part in parts:
                _, src = ani(part)
                ends = list(accumulate(s["delay"] for s in src))
                idx = min(len(src)-1, bisect.bisect_right(ends,ms))
                blank = blank and (not src[idx]["image"] or any(s["delay"]==0 and not s["image"] and stop==ms for s,stop in zip(src,ends)))
            if not blank: errors += 1
            writer.writerow((path,branch,frame["frame"],ms,",".join(sorted(parts)),blank))
    return errors


if __name__ == "__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("pvf", type=Path)
    parser.add_argument("folder", type=Path)
    parser.add_argument("--baseline", action="store_true", help="Write known failures without a failing exit code")
    opts=parser.parse_args()
    mismatches=verify(opts.pvf, opts.folder)
    print(f"{mismatches} differing attachment or body checks")
    raise SystemExit(int(bool(mismatches) and not opts.baseline))
