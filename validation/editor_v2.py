#!/usr/bin/env python3
"""Generate a small ACT1 test package with original geometric sprites, run the editor and verify its export."""
from pathlib import Path
import argparse
import hashlib
import json
import math
import os
import re
import struct
import subprocess
import time
import zlib

from resource_design_audit import archive_bytes, fixture_root
from verify_pvf import Archive, require

ROOT = Path(__file__).resolve().parents[1]
DGN = "dungeon/harbor.dgn"
MAP = "map/harbor.map"
COPY = "map/harbor_room_1_0_0.map"
EQUIPMENT = "equipment/character/gunner/comet.equ"
SKILL = "skill/gunner/ripple.skl"


def animation(name, frames=8, x=-52, y=-88):
    return "[LOOP] 1\n" + "".join(
        f"[FRAME{i:03d}] [IMAGE] `{name}.img` {i} [IMAGE POS] {x} {y} [DELAY] 110\n" for i in range(frames))


def sources():
    dungeon = """[name] `星港回廊`
[maze info]
[size] 3 1
[greed] `BBFFEE`
[start map] 0 0 [/start map]
[boss map] 2 0 [/boss map]
[map specification] 0 0 10 20 [/map specification]
[map specification] 1 0 10 [/map specification]
[boss map specification] 2 0 30 [/boss map specification]
"""
    room = ("[dungeon] 1 [/dungeon]\r\n[type] `[normal]`\n"
            "[pathgate pos] 48 215 630 215 -1 -1 -1 -1 [/pathgate pos]\r\n"
            "[tile] `west.til` `center.til` `east.til` [/tile]\n"
            "[NPC] 4 `[right]` 166 220 0 [/NPC]\r\n"
            "[monster] 51 1 0 454 204 0 1 1 `[fixed]` `[normal]` [/monster]\n"
            "[animation] `rune.ani` `[normal]` 300 236 8 [/animation]\r\n// preserve mixed newlines\n")
    gear = ("[name] `流星之环`\n[equipment type] `[weapon]` 0\n[minimum level] 25\n[durability] 35\n"
            "[weight] 2700\n[price] 4200\n[equipment physical attack] 108\n[physical attack] 12\n"
            "[layer] 800\n[waiting motion] `halo.ani`\n[move motion] `halo.ani`\n[attack motion] `halo.ani`\n")
    skill = ("[name] `涟漪脉冲`\n[required level] 15\n[maximum level] 30\n"
             "[consume mp] 20 78\n[cool time] 1800\n[casting time] 240\n[animation] `ripple.ani`\n")
    files = {
        "dungeon/dungeon.lst": "1 `harbor.dgn`", DGN: dungeon,
        "map/map.lst": "10 `harbor.map`\n20 `moon.map`\n30 `pier.map`\n",
        MAP: room, "map/moon.map": room.replace("166 220","260 190"),
        "map/pier.map": room.replace("[normal]", "[boss]", 1).replace("454 204","340 145").replace("[fixed]` `[normal]", "[fixed]` `[boss]"),
        "map/rune.ani": animation("rune"),
        "npc/npc.lst": "4 `star.npc`","npc/star.npc": "[name] `引路星`\n[field animation] `star.ani`",
        "npc/star.ani":animation("star"),
        "monster/monster.lst":"51 `warden.mob`","monster/warden.mob":"[name] `守卫`\n[waiting motion] `warden.ani`",
        "monster/warden.ani":animation("warden"),
        "character/gunner/gunner.chr":"[waiting motion] `body.ani` [move motion] `move.ani` [attack motion] `strike.ani`",
        "character/gunner/body.ani":animation("star"),"character/gunner/move.ani":animation("warden"),
        "character/gunner/strike.ani":animation("strike"),
        "equipment/equipment.lst":"71 `character/gunner/comet.equ`", EQUIPMENT:gear,
        "equipment/character/gunner/halo.ani":animation("halo"),
        "skill/gunnerskill.lst":"41 `gunner/ripple.skl`",SKILL:skill,
        "skill/gunner/ripple.ani":animation("ripple",12,-78,-82),
        "skill/gunner/unlinked.skl":skill.replace("[animation] `ripple.ani`","").replace("涟漪脉冲","无关联动画样例"),
    }
    for name in ("west","center","east"):
        files[f"map/{name}.til"] = f"[IMAGE] `{name}.img` 0 [tile type] `[basic]` [pass type] " + "0 " * 420
    return {key:("#PVF_File\n"+value).encode("gbk") for key,value in files.items()}


def star_pixel(name,x,y,index):
    # Different silhouettes and colors make frame order and equipment visibility unambiguous.
    t=math.pi*index/4
    x-=52
    y-=49+int(5*math.sin(t))
    if name=="halo":
        length=math.hypot(x,y*2)
        if 41<length<44 and abs(x)>22:return (237,182,84,245)
        for turn in (1,-1):
            if abs(x-42*math.cos(t)*turn)+abs(y-21*math.sin(t)*turn)<6:return (255,239,173,255)
        return (0,0,0,0)
    if name=="rune":
        if 28<math.hypot(x,y*3)<31:return (102,213,250,215)
        if (abs(x)+abs(y*0.75))<10+2*math.sin(t):return (201,249,255,255)
        return (0,0,0,0)
    if name=="ripple":
        x-=26
        radius=math.hypot(x,y)
        if radius<18:return (202,255,240,255)
        for phase in range(3):
            r=20+((index+phase*4)%12)*4
            if r-4<radius<r:
                return (82+phase*50,234,247,250-int((r-20)*3))
        angle=math.atan2(y,x)+t/4
        if abs(math.sin(6*angle))<0.065 and radius<68:return (243,226,136,255)
        return (0,0,0,0)
    gold=name=="warden"
    if name=="strike":x-=int(10*math.sin(t))
    if abs(y)<9 and 24<abs(x)<39 and abs(x)<39-abs(y):return (255,198,104,255)
    r=abs(x)*1.4+abs(y)
    if r>34:return (0,0,0,0)
    if r>30:return (236,251,255,255)
    if r<8:return (255,254,222,255)
    if y<0:return (255,181,102,255) if gold else ((104,231,218,255) if x>0 else (152,250,230,255))
    return (184,67,64,255) if gold else ((25,98,135,255) if x>0 else (49,145,174,255))


def tile_pixel(x,y):
    # One continuous three-column tile scene, with grid seams to make dragging verifiable.
    d=math.hypot(x-335,y-112)
    light=max(0,1-d/240)
    rgb=(int(13+y*.11+35*light),int(30+y*.2+52*light),int(59+y*.25+60*light))
    if d<44:rgb=(186,226,238) if d<42 else (95,161,202)
    elif (x*431+y*71+x*y)%2017<3:rgb=(159,203,229)
    if y>195+30*math.sin(x*.02)+16*math.cos(x*.045):rgb=(29,65,96)
    if y>220+20*math.sin(x*.036)+x%43/4:rgb=(20,48,76)
    if y>264:
        row=(y-264)//27
        rgb=(37+row,65+row,93+row)
        if (y-264)%27==0 or (x+row%2*44)%88==0:rgb=(17,39,66)
        elif (y-264)%27==1:rgb=(66,101,126)
    if x<90 or x>=582:
        edge=x if x<90 else 671-x
        if (18<=edge<58 and y<294) or (9<=edge<68 and 276<=y<304):
            rgb=(21,42,68) if edge%12>1 else (37,66,88)
        if 27<edge<49 and 172<y<201:rgb=(255,207,122)
    if y<14 or y<100 and (x-336)**2>(310+y*.7)**2:rgb=(11,27,45)
    return *rgb,255


def image_bytes(name):
    tile=name in ("west","center","east")
    size=(224,480) if tile else (156,136) if name=="ripple" else (104,94)
    count=1 if tile else 12 if name=="ripple" else 8
    raw=bytearray(b"Neople Image File".ljust(24,b"\0")+struct.pack("<II",1,count))
    for i in range(count):
        pixels=bytearray()
        for y in range(size[1]):
            for x in range(size[0]):
                r,g,b,a=(tile_pixel(x+224*("west","center","east").index(name),y) if tile else star_pixel(name,x,y,i))
                pixels.extend((b,g,r,a))
        data=zlib.compress(pixels)
        raw.extend(struct.pack("<9I",16,6,*size,len(data),0,0,*size))
        raw.extend(data)
    return bytes(raw)


def prepare(directory):
    archive=directory/"test.pvf"
    archive.write_bytes(archive_bytes(sources(),False))
    sprites=directory/"client"/"Sprite"
    sprites.mkdir(parents=True)
    for name in ("west","center","east","star","warden","halo","ripple","strike","rune"):
        (sprites/f"{name}.img").write_bytes(image_bytes(name))
    return archive

def verify(directory):
    source=directory/"test.pvf"
    output=directory/"results"/"edited.pvf"
    original=sources()
    require(archive_bytes(original,False)==source.read_bytes(),"fixture or source PVF changed")
    batch=(directory/"results"/"room-before-undo.map").read_bytes()
    npc=re.search(rb"\[NPC] 4 `\[left]` (\d+) (\d+) 0",batch)
    monster=re.search(rb"\[monster] 51 1 17 (\d+) (\d+) 0",batch)
    require(npc and monster and int(npc[1])>260 and int(npc[2])>190
            and int(monster[1])<454 and int(monster[2])<204,"missing two independent drags")
    expected=original["map/moon.map"].replace(b"[dungeon] 1 [/dungeon]",b"  ")
    expected=expected.replace(b"48 215 630",b"63 215 630").replace(b"`[right]`",b"`[left]`").replace(b"51 1 0 454",b"51 1 17 454")
    require(batch==expected.replace(b"260 190",b" ".join(npc.groups())).replace(b"454 204",b" ".join(monster.groups())),
            "unexpected edit to the copied room before undo")
    archive=Archive.read(output)
    actual={entry.path:archive.plaintext(entry) for entry in archive.entries}
    require(actual.keys()==original.keys()|{COPY},"unexpected path changes")
    for path,payload in original.items():
        if path not in (DGN,MAP,"map/map.lst"):
            require(actual[path]==payload,"unexpected change in "+path)
    require(actual[MAP]==original[MAP].replace(b"166 220",b"191 220"),"shared edit or original line endings")
    private=actual[MAP].replace(b"[dungeon] 1 [/dungeon]",b"  ").replace(b"191 220",b"238 220")
    require(actual[COPY]==private,"private map payload or mixed line endings")
    index=actual["map/map.lst"]
    require(index.startswith(original["map/map.lst"]),"map list was regenerated")
    new_id=re.search(rb"(\d+)\s+`harbor_room_1_0_0.map`",index)
    require(new_id is not None,"missing local registration")
    require(actual[DGN]==original[DGN].replace(b"0 0 10 20",b"0 0 "+new_id.group(1)+b" 20"),"other candidates or room bindings changed")
    report={"original_sha256":hashlib.sha256(source.read_bytes()).hexdigest(),"output_sha256":hashlib.sha256(output.read_bytes()).hexdigest(),
            "verified_entries":len(actual),"new_map_id":int(new_id.group(1)),"checked":sorted([DGN,MAP,"map/map.lst",COPY])}
    (directory/"audit.json").write_text(json.dumps(report,indent=2),encoding="utf8")
    print(json.dumps(report))


def check_launch(app):
    metadata=json.loads((app/"product-info.json").read_text(encoding="utf8"))
    launches=metadata.get("launch",[])
    require(len(launches)==1,"Missing standalone launch metadata")
    launch=launches[0]
    require(launch["os"]=="Windows" and launch["arch"]=="amd64","Wrong platform")
    for key in ("launcherPath","javaExecutablePath","vmOptionsFilePath"):
        require((app/launch[key]).is_file(),f"Missing product component {key}")
    require(launch["mainClass"]==metadata["mainClass"],"Inconsistent product entry point")
    options = (app / launch["vmOptionsFilePath"]).read_text(encoding="utf8").splitlines()
    require("-Didea.paths.selector=PVFStudioEditorV2.10-2025.2" in options, "Expected isolated V2.10 instance")
    launcher = (app / launch["launcherPath"]).read_bytes()
    require("PVF Studio V2.10".encode("utf-16-le") in launcher, "Wrong Windows executable identity")
    require(launch["bootClassPathJarNames"]==["platform-loader.jar","pvf-studio.jar"],"Wrong boot class path")


def record_players(results):
    # These native player frames are captured from the synthetic 110 ms ANI sequences above.
    for name, count in (("equipment", 8), ("skill", 12)):
        frames = results / (name + "-frames")
        require(len(list(frames.glob("*.png"))) == count, f"Incomplete {name} frame sequence")
        subprocess.run(["ffmpeg", "-nostdin", "-v", "error", "-n", "-framerate", "100/11",
                        "-i", str(frames/"%02d.png"), "-filter_complex",
                        "split[a][b];[a]palettegen=stats_mode=diff[p];[b][p]paletteuse=dither=bayer",
                        "-loop", "0", str(results/(name+".gif"))], check=True, timeout=60)


def run(product,directory,record=False,native=False):
    app=product.resolve()/"app"
    check_launch(app)
    archive=prepare(directory)
    (directory/"config").mkdir()
    command=[str(app/"jbr/bin/java.exe"),f"@{app/'bin/pvf-studio.vmoptions'}",
             f"-Xbootclasspath/a:{app/'lib/nio-fs.jar'}",f"-Dpvf.studio.home={app}",
             "-Dpvf.smoke.editorV2=true","-Didea.is.integration.test=true",
             "-Dpvf.smoke.recordFrames="+str(record).lower(),
             f"-Dpvf.preview.npk={directory/'client'}"]
    command.extend(f"-Didea.{name}.path={directory/name}" for name in ["config","system","log","plugins"])
    command.extend(["-cp",f"{app/'lib/platform-loader.jar'};{app/'lib/pvf-studio.jar'}",
                    "studio.pvf.product.PvfStudioMain","--smoke",str(archive),str(directory/"results")])
    env=None
    if native:
        # Exercise the exact GUI launcher and its own vmoptions, using an isolated platform profile.
        marker=command.index("-Dpvf.smoke.editorV2=true")
        options=command[marker:command.index("-cp")]
        (directory/"profile").mkdir()
        options.append("-Duser.home="+str(directory/"profile"))
        env=os.environ.copy()
        env["JAVA_TOOL_OPTIONS"]=" ".join('"'+s+'"' for s in options)
        command=[str(product.resolve()/"PVFStudio.exe"),"--smoke",str(archive),str(directory/"results")]
    log=directory/"editor.log"
    with log.open("wb") as stream:
        result=subprocess.run(command,stdout=stream,stderr=subprocess.STDOUT,cwd=directory,timeout=155,check=False,env=env)
    proof=directory/"results"/"verified.txt" if native else log
    if result.returncode or not proof.is_file() or "PVF_STUDIO_EDITOR_V2_OK" not in proof.read_text(encoding="utf8",errors="replace"):
        raise RuntimeError(f"Desktop check failed. See {log}")
    for name in ("start","library","room","room-drag-release","room-two-moves","equipment-change","skill-change","map-files-wide","map-small","review","map-reopened"):
        require((directory/"results"/(name+".png")).is_file(),f"Missing desktop check {name}")
    verify(directory)
    if record:
        record_players(directory/"results")


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--product",type=Path,default=ROOT/"pvf-product/build/product/PVFStudio-0.15.27-EditorV2.10")
    parser.add_argument("--native",action="store_true",help="Run the GUI through the packaged PVFStudio.exe on Windows")
    parser.add_argument("--output",type=Path,default=ROOT/"build/v2-checks"/time.strftime("desktop-%Y%m%d-%H%M%S"))
    parser.add_argument("--verify-only",action="store_true")
    parser.add_argument("--record",action="store_true",help="Capture the player frame sequences and assemble GIFs using ffmpeg")
    args=parser.parse_args()
    root=fixture_root(args.output)
    print(root,flush=True)
    if args.verify_only:
        verify(root)
    else:
        root.mkdir(parents=True,exist_ok=False)
        run(args.product,root,args.record,args.native)
