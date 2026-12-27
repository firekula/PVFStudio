"""Compare two read-only ParticleDirectionAudit runs over the same ACT1 copy."""
import argparse
import csv
import hashlib
import json
import re
from collections import Counter, defaultdict
from pathlib import Path

from verify_pvf import Archive, require


def table(directory, name, *key):
    with (directory / (name + ".tsv")).open(encoding="utf8", newline="") as source:
        rows = list(csv.DictReader(source, delimiter="\t"))
    result = {tuple(row[k] for k in key): row for row in rows}
    require(len(result) == len(rows), "Duplicate records in " + name)
    return result


def audit_emitters(source, before, after):
    """Inspect every same-facing group against raw launch axes, independent of Java rotation."""
    entries = {e.path: e for e in source.entries}
    groups = defaultdict(list)
    for key in after:
        groups[key[2].split("@")[0]].append(key)
    result = []
    for path, keys in sorted(groups.items()):
        peak = max(int(after[k]["peak"]) for k in keys)
        old = max(int(before[k]["directions"]) for k in keys)
        new = max(int(after[k]["directions"]) for k in keys)
        script = re.sub(r"//[^\n]*", "", source.plaintext(entries[path]).decode("cp949", "replace")).lower()
        axes = dict(re.findall(r"\[([xyz]) axis]\s*\[move type]\s*`\[([^]]+)]`", script))
        linear = "".join(k for k, v in axes.items() if v == "straight line")
        spread = re.search(r"\[rotation angle variable]\s+([-+.\d]+)\s+([-+.\d]+)", script)
        yaw, pitch = (float(v) for v in spread.groups()) if spread else (0, 0)
        circular = bool(re.search(r"\[rotation angle range type]\s*`\[circle]`", script))
        # A linear launch with angular spread must not collapse to one heading. A pure
        # yaw about a vertical launch does not change its screen direction.
        fan = (yaw != 0 and (circular or "x" in linear or "y" in linear)) or (not circular and pitch != 0)
        if peak > 1 and linear and fan:
            require(new > 1, "Uniform directional burst " + path)
        category = ("no_image" if not peak else "single_particle" if peak == 1 else
                    "multiple_headings" if new > 1 else "single_heading")
        result.append({"ptl": path, "skills": len({k[0] for k in keys}), "peak": peak,
                       "previous": old, "directions": new, "category": category,
                       "axes": ", ".join(k + " " + v for k, v in axes.items()),
                       "spread": ("circle " if circular else "rectangle ") + f"{yaw:g} {pitch:g}",
                       "gravity_tag": int("[gravity]" in script)})
    return result


def compare(archive, before, after):
    source = Archive.read(archive)
    require(source.format == "ACT1", "An ACT1 copy is required")
    skills = {e.path for e in source.entries if e.path.startswith("skill/") and e.path.endswith(".skl")}
    scripts = {e.path for e in source.entries if e.path.endswith((".ptl", ".ptl(diff)"))}
    views = table(after, "views", "skill", "branch")
    require(views == table(before, "views", "skill", "branch"), "Branch coverage, timing or diagnostics changed")
    require({k[0] for k in views} == skills and all(k[1] != "error" for k in views), "Missing or invalid skills")
    raw = table(before, "emitters", "ptl")
    emitters = table(after, "emitters", "ptl")
    require(emitters.keys() == raw.keys() and {k[0] for k in emitters} == scripts, "Missing PTL")
    for key, entry in emitters.items():
        require(all(entry[k] == raw[key][k] for k in entry if k != "directions"), "Changed emission " + str(key))
    first = table(before, "tracks", "skill", "branch", "track")
    second = table(after, "tracks", "skill", "branch", "track")
    require(first.keys() == second.keys(), "Particle attachments differ")
    changes = []
    spread = []
    for k, new in second.items():
        old = first[k]
        require(all(new[f] == old[f] for f in new if f not in ("directions", "matrices")),
                "Particle position, lifetime, opacity or source changed " + str(k))
        angles, previous = int(new["directions"]), int(old["directions"])
        require(angles <= int(new["peak"]), "More headings than particles")
        require(previous <= 1 or angles > 1, "Collapsed to a single heading " + str(k))
        if previous == 1 and angles > 1:
            spread.append(k)
        if new["matrices"] != old["matrices"]:
            changes.append({**new, "previous": previous})
    referenced = {k[2].split("@")[0] for k in second}
    unsupported = {k[0] for k, entry in emitters.items() if entry["type"] == "unsupported"}
    require(referenced <= scripts and not referenced.intersection(unsupported), "Unparsed skill emitter")
    coverage = audit_emitters(source, first, second)
    # Check representative free, vertical, mixed, clipped and direct-IMG launches.
    for suffix, minimum in (("blockbusterpiece", 15), ("throwsandparticle1", 25), ("rx78_boom", 15),
                            ("ez8_boom", 15), ("exs_boom", 10), ("tempesterboom", 10),
                            ("outragebreak_stone_part", 15), ("chaserdefault2", 12),
                            ("flamethrower", 18), ("throwstonedestroy", 8), ("shootingstarexpetc", 4)):
        angles = [int(v["directions"]) for k, v in second.items() if "/" + suffix + ".ptl@" in k[2]]
        require(angles and max(angles) >= minimum, "Unverified particle motion " + suffix)
    return {
        "archive_sha256": hashlib.sha256(archive.read_bytes()).hexdigest(),
        "skills": len(skills), "views": len(views), "views_with_emitters": sum(int(v["tracks"]) > 0 for v in views.values()),
        "no_independent_animation": sum(bool(v["unavailable"]) for v in views.values()),
        "skills_with_emitters": len({k[0] for k in second}),
        "render_samples": sum(int(v["samples"]) for v in views.values()),
        "emitter_instances": sum(int(v["tracks"]) for v in views.values()),
        "direct_img_groups": sum(k[2].endswith("@IMG") for k in second),
        "particle_files": len(scripts), "parsed": len(scripts) - len(unsupported), "unsupported": sorted(unsupported),
        "referenced": len(referenced), "unsupported_in_views": sorted(unsupported & referenced),
        "emitter_coverage": dict(Counter(r["category"] for r in coverage)),
        "unchanged_pose_fingerprints": len(second),
        "modified_matrices": len(changes), "skills_with_matrix_changes": len({v["skill"] for v in changes}),
        "single_to_multiple": {"skills": len({k[0] for k in spread}), "views": len({k[:2] for k in spread}),
                               "emitters": len({k[2].split("@")[0] for k in spread})},
    }, changes, coverage


def main():
    args = argparse.ArgumentParser(description=__doc__)
    for option in ("archive", "before", "after", "output"):
        args.add_argument("--" + option, type=Path, required=True)
    values = args.parse_args()
    report, changes, coverage = compare(values.archive, values.before, values.after)
    values.output.mkdir()
    with (values.output / "changes.tsv").open("x", encoding="utf8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=["skill", "branch", "track", "label", "start", "end", "peak",
                                              "previous", "directions"], extrasaction="ignore", delimiter="\t")
        writer.writeheader()
        writer.writerows(changes)
    with (values.output / "coverage.tsv").open("x", encoding="utf8", newline="") as f:
        writer = csv.DictWriter(f, fieldnames=list(coverage[0]), delimiter="\t")
        writer.writeheader()
        writer.writerows(coverage)
    text = json.dumps(report, ensure_ascii=False, indent=2)
    (values.output / "summary.json").write_text(text + "\n", encoding="utf8")
    print(text)


if __name__ == "__main__":
    main()
