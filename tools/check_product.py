#!/usr/bin/env python3
"""Check a built product without error dialogs; optionally run editor/PVF recovery integration."""
from pathlib import Path
import argparse
import datetime
import hashlib
import json
import re
import subprocess
import sys
import uuid

ROOT = Path(__file__).resolve().parent.parent


def verify_player_export(source: Path, output: Path):
    sys.path.insert(0, str(ROOT / "validation"))
    from verify_pvf import Archive, verify

    path = "character/fighter/fighter.chr"
    original = Archive.read(source)
    entry = next(item for item in original.entries if item.path == path)
    before = original.plaintext(entry)
    after, count = re.subn(rb"(\[width\]\s*)40\b", rb"\g<1>41", before, flags=re.IGNORECASE)
    if count != 1 or not (output / "verified.tsv").is_file():
        raise ValueError("Expected the Chapter Two fighter width and completed desktop checks")
    result = verify(original, Archive.read(output / "edited.pvf"), {path: after})
    (output / "writeback-audit.json").write_text(json.dumps(result, indent=2), encoding="utf8")


def verify_layer_export(source: Path, output: Path):
    sys.path.insert(0, str(ROOT / "validation"))
    from verify_pvf import Archive, verify

    archive = Archive.read(source)
    entries = {entry.path: entry for entry in archive.entries}
    expected = {}
    # Zero-based original ANI ordinal, previous and new X, independent of the GUI result.
    for path, index, old, new in (
        ("equipment/monster/headlessknight/headlessknightani/move.ani", 3, -197, -177),
        ("character/fighter/animation/jumpattack.ani", 2, -248, -230),
        ("character/fighter/effect/animation/blockbusterglow.ani", 5, -64, -37),
    ):
        body = archive.plaintext(entries[path])
        frames = list(re.finditer(rb"\[FRAME\d+\]", body, re.IGNORECASE))
        start = frames[index].end()
        end = frames[index+1].start() if index+1 < len(frames) else len(body)
        match = re.search(rb"\[IMAGE POS\]\s+([-+]?\d+)", body[start:end], re.IGNORECASE)
        if match is None or int(match.group(1)) != old:
            raise ValueError(f"Unexpected original position in {path} at frame {index+1}")
        expected[path] = body[:start+match.start(1)] + str(new).encode("ascii") + body[start+match.end(1):]
    result = verify(archive, Archive.read(output / "edited.pvf"), expected)
    (output / "writeback-audit.json").write_text(json.dumps(result, indent=2), encoding="utf8")


def run(app: Path, root: Path, mode: str, archive: Path | None, npk: Path | None = None, progress_only: bool = False, binary_ani: bool = False, map_files: bool = False, dungeon_86: bool = False, entities_86: bool = False, dungeon_100: bool = False, visual_dungeon: bool = False, visual_map: bool = False, visual_scene: bool = False, dungeon_usability: bool = False, export_save: bool = False, game_preview: bool = False, resource_design: bool = False, resource_suite=None, shared_slot=False, combat_boxes=False, chapter_two_character=False, frame_playback=False, layer_edit=False):
    jar = app / "lib/pvf-studio.jar"
    jar_digest = hashlib.sha256(jar.read_bytes()).hexdigest() if resource_design or layer_edit else None
    config = root / mode / "config"
    config.mkdir(parents=True)
    command = [
        str(app / "jbr/bin/java.exe"), f"@{app / 'bin/pvf-studio.vmoptions'}",
        f"-Xbootclasspath/a:{app / 'lib/nio-fs.jar'}", f"-Dpvf.studio.home={app}",
        f"-Didea.config.path={config}", f"-Didea.system.path={root / mode / 'system'}",
        f"-Didea.log.path={root / mode / 'log'}", f"-Didea.plugins.path={root / mode / 'plugins'}",
        "-Didea.is.integration.test=true",
    ]
    if mode == "check":
        command.append("-Djava.awt.headless=true")
    if npk is not None:
        command.append(f"-Dpvf.preview.npk={npk}")
    if progress_only:
        command.append("-Dpvf.smoke.progressOnly=true")
    if binary_ani:
        command.append("-Dpvf.smoke.binaryAni=true")
    if map_files:
        command.append("-Dpvf.smoke.mapFiles=true")
    if dungeon_86:
        command.append("-Dpvf.smoke.dungeon86=true")
    if entities_86:
        command.append("-Dpvf.smoke.entities86=true")
    if dungeon_100:
        command.append("-Dpvf.smoke.dungeon100=true")
    if visual_dungeon:
        command.append("-Dpvf.smoke.visualDungeon=true")
    command += ["-cp", f"{app / 'lib/platform-loader.jar'};{app / 'lib/pvf-studio.jar'}", "studio.pvf.product.PvfStudioMain"]
    if mode == "check":
        command += ["--check", str(root / "check.properties")]
    else:
        command += ["--smoke", str(archive), str(root / "smoke-results")]
    if export_save:
        command.insert(1,"-Dpvf.smoke.exportSave=true")
    if dungeon_usability:
        command.insert(1,"-Dpvf.smoke.dungeonUsability=true")
    if visual_scene:
        command.insert(1,"-Dpvf.smoke.visualScene=true")
    if visual_map:
        command.insert(1, "-Dpvf.smoke.visualMap=true")
    if layer_edit:
        command.insert(1, "-Dpvf.smoke.layerEdit=true")
    if frame_playback:
        command.insert(1, "-Dpvf.smoke.framePlayback=true")
    if combat_boxes:
        command.insert(1, "-Dpvf.smoke.combatBoxes=true")
    if chapter_two_character:
        command.insert(1, "-Dpvf.smoke.chapterTwoCharacter=true")
    if game_preview or chapter_two_character:
        command.insert(1, "-Dpvf.smoke.gamePreview=true")
    if shared_slot:
        sys.path.insert(0, str(ROOT / "validation"))
        from shared_slot_audit import check_source, audit as audit_shared_slot
        check_source(archive)
        command.insert(1, "-Dpvf.smoke.sharedSlot=true")
    if resource_design:
        sys.path.insert(0, str(ROOT / "validation"))
        if resource_suite is None:
            from resource_design_audit import audit, write_cases
        else:
            write_cases, audit = resource_suite
        case_file = root / "resource-design-cases.tsv"
        version = write_cases(archive, case_file)
        command[1:1] = ["-Dpvf.smoke.resourceDesign=true", f"-Dpvf.smoke.resourceDesignCases={case_file}"]
        if version >= 8:
            command.insert(1, "-Dpvf.smoke.resourceDesignUndo=true")
        if version == 10:
            command.insert(1, "-Dpvf.smoke.collectResourceFailures=true")
        if version in (-1, -2):
            command.insert(1, "-Dpvf.smoke.inspectResourceFields=true")
        if version == -2:
            command.insert(1, "-Dpvf.smoke.inspectEveryEntry=true")
    log = root / f"{mode}.log"
    timeout=300 if any((progress_only,binary_ani,map_files,dungeon_86,entities_86,dungeon_100,
                        visual_dungeon,visual_map,visual_scene,dungeon_usability,export_save,game_preview,combat_boxes,chapter_two_character,frame_playback,layer_edit)) else 120
    if resource_design:
        case_count=len(case_file.read_text(encoding="utf8").splitlines())
        timeout=1800 if version==10 else max(300,120+8*case_count)
    with log.open("w", encoding="utf-8") as output:
        result = subprocess.run(command, stdout=output, stderr=subprocess.STDOUT, timeout=timeout)
    if result.returncode:
        print(log.read_text(encoding="utf-8", errors="replace")[-10000:])
        raise RuntimeError(f"Product {mode} failed ({result.returncode}); logs: {root}")
    if layer_edit:
        if "PVF_STUDIO_LAYER_EDIT_OK" not in log.read_text(encoding="utf-8", errors="replace").splitlines():
            raise RuntimeError(f"Layer editing desktop checks did not finish: {log}")
        verify_layer_export(archive, root / "smoke-results")
    if chapter_two_character:
        verify_player_export(archive, root / "smoke-results")
    if frame_playback and "PVF_STUDIO_FRAME_PLAYBACK_OK" not in log.read_text(encoding="utf-8", errors="replace").splitlines():
        raise RuntimeError(f"Frame playback desktop checks did not finish: {log}")
    if combat_boxes and "PVF_STUDIO_COMBAT_BOXES_OK" not in log.read_text(encoding="utf-8", errors="replace").splitlines():
        raise RuntimeError(f"Combat volume desktop checks did not finish: {log}")
    if resource_design:
        if "PVF_STUDIO_RESOURCE_DESIGN_SMOKE_OK" not in log.read_text(encoding="utf-8", errors="replace").splitlines():
            raise RuntimeError(f"The product did not complete its resource editor smoke: {log}")
        audit(archive, root / "smoke-results")
    if jar_digest:
        if hashlib.sha256(jar.read_bytes()).hexdigest() != jar_digest:
            raise RuntimeError("The desktop program changed during this run")
        (root/"smoke-results/program.json").write_text(
            json.dumps(dict(jar=str(jar.resolve()), sha256=jar_digest), indent=2), encoding="utf8")
    if shared_slot:
        if "PVF_STUDIO_SHARED_SLOT_SMOKE_OK" not in log.read_text(encoding="utf-8", errors="replace").splitlines():
            raise RuntimeError(f"The product did not complete its shared-slot smoke: {log}")
        audit_shared_slot(archive, root / "smoke-results")
    print(f"Product {mode}: PASS; logs={root}")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--product", required=True, type=Path)
    parser.add_argument("--archive", type=Path, help="Also run the real editor, export, backup and recovery smoke")
    parser.add_argument("--npk", type=Path, help="With --archive, also verify resource preview against this NPK directory")
    parser.add_argument("--progress-only", action="store_true", help="With --archive, verify real loading progress instead of editing/export smoke")
    parser.add_argument("--binary-ani", action="store_true", help="With --archive, verify 86 binary ANI editor/playback/save/export")
    parser.add_argument("--map-files", action="store_true", help="With 86 --archive/--npk, verify background/viewport and file tree operations")
    parser.add_argument("--dungeon-86", action="store_true", help="With 86 --archive/--npk, verify DGN layouts, room/Boss switching and rendered scenes")
    parser.add_argument("--entities-86", action="store_true", help="With 86 --archive/--npk, verify flat MAP placements and ACT entity sprite rendering")
    parser.add_argument("--dungeon-100", action="store_true", help="With 100 --archive/--npk, verify explicit room choices and original gate coordinates")
    parser.add_argument("--visual-dungeon", action="store_true", help="Verify design surface, native rooms and atomic clone undo/redo")
    parser.add_argument("--visual-map", action="store_true", help="Verify actual MAP gestures and native resource placement")
    parser.add_argument("--visual-scene",action="store_true",help="Verify native scene document lifecycle and cross-file undo after tab reopening")
    parser.add_argument("--dungeon-usability",action="store_true",help="Verify mixed-newline Lorien editing, automatic choices and one preview layout")
    parser.add_argument("--export-save", action="store_true", help="Verify actual export chooser, metadata-only source changes and backups")
    parser.add_argument("--chapter-two-character", action="store_true", help="Verify the five default outfits, bound actions and reopened fighter CHR edit")
    parser.add_argument("--layer-edit", action="store_true", help="Edit paused MOB, CHR and SKL layers at the correct ANI frame, reopen and verify the exported PVF")
    parser.add_argument("--frame-playback", action="store_true", help="Verify animation frame seeking, stepping, autoplay and looping in the Chapter Two desktop")
    parser.add_argument("--combat-boxes", action="store_true", help="Verify Chapter Two MOB, ANI, CHR and SKL attack/hurt overlays in the desktop")
    parser.add_argument("--game-preview",action="store_true",help="Verify real player equipment, preview/code/split and live skill/item UI")
    parser.add_argument("--resource-design", action="store_true",
                        help="With a synthetic panel fixture, edit using the desktop panels, export and independently verify every entry")
    parser.add_argument("--shared-slot",action="store_true",
                        help="Exercise a stale B0 index across a shared string-slot edit using the UUID v9 fixture")
    args = parser.parse_args()
    if args.shared_slot and (not args.archive or args.npk or any(v is True for k,v in vars(args).items() if k != "shared_slot")):
        parser.error("--shared-slot requires its own synthetic UUID --archive")
    if args.resource_design and (not args.archive or args.npk or any(value is True for key, value in vars(args).items() if key != "resource_design")):
        parser.error("--resource-design requires its own synthetic --archive and cannot combine with other smoke modes")
    if args.chapter_two_character and (not args.archive or not args.npk or any(v is True for k,v in vars(args).items() if k != "chapter_two_character")):
        parser.error("--chapter-two-character requires its own Chapter Two --archive and --npk")
    if args.layer_edit and (not args.archive or not args.npk or any(v is True for k,v in vars(args).items() if k != "layer_edit")):
        parser.error("--layer-edit requires its own Chapter Two --archive and --npk")
    if args.frame_playback and (not args.archive or not args.npk or any(v is True for k,v in vars(args).items() if k != "frame_playback")):
        parser.error("--frame-playback requires its own Chapter Two --archive and --npk")
    if args.combat_boxes and (not args.archive or not args.npk or any(v is True for k,v in vars(args).items() if k != "combat_boxes")):
        parser.error("--combat-boxes requires its own Chapter Two --archive and --npk")
    if args.game_preview and (not args.archive or not args.npk):
        parser.error("--game-preview requires --archive/--npk")
    if args.visual_map and (not args.archive or not args.npk):
        parser.error("--visual-map requires --archive/--npk")
    if args.visual_dungeon and (not args.archive or not args.npk):
        parser.error("--visual-dungeon requires --archive/--npk")
    if args.npk and not args.archive:
        parser.error("--npk requires --archive")
    if args.progress_only and not args.archive:
        parser.error("--progress-only requires --archive")
    if args.binary_ani and (not args.archive or args.progress_only):
        parser.error("--binary-ani requires --archive and cannot combine with --progress-only")
    if args.map_files and (not args.archive or not args.npk or args.progress_only or args.binary_ani):
        parser.error("--map-files requires --archive/--npk and cannot combine with other smoke modes")
    if args.dungeon_86 and (not args.archive or not args.npk or args.progress_only or args.binary_ani or args.map_files):
        parser.error("--dungeon-86 requires --archive/--npk and cannot combine with other smoke modes")
    if args.entities_86 and (not args.archive or not args.npk or args.progress_only or args.binary_ani or args.map_files or args.dungeon_86):
        parser.error("--entities-86 requires --archive/--npk and cannot combine with other smoke modes")
    if args.dungeon_100 and (not args.archive or not args.npk or args.progress_only or args.binary_ani or args.map_files or args.dungeon_86 or args.entities_86):
        parser.error("--dungeon-100 requires --archive/--npk and cannot combine with other smoke modes")
    product = args.product.resolve()
    root = ROOT / "build/product-checks" / (datetime.datetime.now().strftime("%Y%m%d-%H%M%S-") + uuid.uuid4().hex[:8])
    root.mkdir(parents=True)
    run(product / "app", root, "check", None)
    if args.archive:
        run(product / "app", root, "smoke", args.archive.resolve(), args.npk.resolve() if args.npk else None, args.progress_only, args.binary_ani, args.map_files, args.dungeon_86, args.entities_86, args.dungeon_100, args.visual_dungeon, args.visual_map, args.visual_scene, args.dungeon_usability, args.export_save,args.game_preview,args.resource_design,shared_slot=args.shared_slot,combat_boxes=args.combat_boxes,chapter_two_character=args.chapter_two_character,frame_playback=args.frame_playback,layer_edit=args.layer_edit)


if __name__ == "__main__":
    main()
