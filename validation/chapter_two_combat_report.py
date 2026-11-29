"""Generate the offline Chapter Two combat report from completed desktop acceptance runs."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from html import escape
from pathlib import Path
from urllib.parse import quote

from PIL import Image, ImageStat


STYLE = """
:root{color-scheme:dark;font:16px/1.62 "Microsoft YaHei UI","Microsoft YaHei",sans-serif;background:#15181c;color:#e9edf2}
*{box-sizing:border-box}body{max-width:1320px;margin:auto;padding:clamp(16px,4vw,54px)}
h1{font-size:clamp(29px,4vw,48px);line-height:1.18;margin:0 0 .4em}h2{font-size:clamp(22px,2.6vw,31px);margin:0 0 .45em}
h3{font-size:19px;margin:1.5em 0 .5em}p{margin:.35em 0 1em;color:#c8d1dc}nav{display:flex;gap:18px;flex-wrap:wrap;padding:12px 0}
nav,section{border-top:1px solid #39434c}section{padding:30px 0 10px}a{color:#9edbff;text-underline-offset:3px}
a:focus-visible{outline:3px solid #ffd071;outline-offset:2px}code{color:#d0d9e2;font: .87em Consolas,monospace;overflow-wrap:anywhere}
.grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(min(100%,380px),1fr));gap:12px;margin:.65em 0 1em}
.strip{display:grid;grid-auto-columns:minmax(0,1fr);grid-auto-flow:column;gap:10px;margin:.65em 0 1em}
figure{margin:0;background:#20262d;border:1px solid #3e4850;border-radius:6px;overflow:hidden}
figure> a{display:block;background:#14181d;}figure img{display:block;width:100%;height:auto}figcaption{padding:8px 12px;color:#bfcad4;font-size:14px}
figcaption b{display:block;color:#eff2f5;font-size:15px}.crop{position:relative;aspect-ratio:1.22;overflow:hidden}
.crop img{max-width:none;position:absolute}.stage img{width:300%;left:-193%;top:-95%}.player img{width:370%;left:-125%;top:-120%}
.dark img{max-height:280px;object-fit:contain;background:#000}details{margin:14px 0}summary{cursor:pointer;color:#a9dcff}
table{border-collapse:collapse;width:100%;font-size:15px}td,th{padding:8px 10px;text-align:left;vertical-align:top;border-bottom:1px solid #36414a}
th{color:#b7c8d6}small{color:#a5b5c2}footer{margin:18px 0;color:#a8b8c4}
@media(max-width:800px){.strip{grid-template-columns:repeat(2,minmax(0,1fr));grid-auto-flow:row}.grid{grid-template-columns:1fr}}
"""


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ("jar", "boxes", "stages", "player", "composed", "comparison", "out"):
        parser.add_argument("--" + name, type=Path, required=True)
    parser.add_argument("--chapter-check", type=Path, help="Read-only registration and state checks across client chapters")
    parser.add_argument("--priest", type=Path, help="Directory with CHR and SKL armor frames, defaults to --composed")
    args = parser.parse_args()
    output = args.out.resolve()
    priest = args.priest or args.composed
    with args.jar.open("rb") as product:
        sha = hashlib.file_digest(product, "sha256").hexdigest()
    for artifact in (args.stages/"program-sha256.txt",args.player.parent/"build-sha256.txt"):
        if artifact.read_text("utf-8-sig").strip().lower() != sha:
            raise ValueError(f"Evidence belongs to another build: {artifact}")
    assets: set[Path] = set()

    def href(path):
        path = path.resolve(strict=True)
        return quote(os.path.relpath(path, output.parent).replace(os.sep, "/"), safe="/.")

    def link(path, title):
        return f'<a href="{href(path)}">{escape(title)}</a>'

    def card(path, title, note="", mode=""):
        with Image.open(path) as image:
            image.load()
            if image.width < 100 or image.height < 80 or max(ImageStat.Stat(image.convert("RGB").resize((96,96))).stddev) < 4:
                raise ValueError(f"Screenshot contains too little visible detail: {path}")
        assets.add(path.resolve())
        url = href(path)
        kind = f' class="crop {mode}"' if mode in {"stage","player"} else (f' class="{mode}"' if mode else "")
        return (f'<figure><a href="{url}"{kind}><img src="{url}" alt="{escape(title)}" loading="lazy"></a>'
                f'<figcaption><b>{escape(title)}</b>{escape(note)}</figcaption></figure>')

    def gallery(cards, layout="grid"):
        return f'<div class="{layout}">' + "".join(cards) + "</div>"

    def group(title, content, target):
        return f'<section id="{target}"><h2>{title}</h2>{content}</section>'

    def read(path):
        return path.read_text(encoding="utf-8-sig")

    def require_record(path, values):
        actual = read(path)
        if any(value not in actual for value in values):
            raise ValueError(f"Incomplete desktop verification: {path}")
        return actual

    records = args.boxes/"verified.txt", args.stages/"monster-states.tsv", args.player/"verified.tsv", args.composed/"verified.txt"
    require_record(records[0], ("tau ", "ani ", "chr-left ", "skl-brick ", "restored=0"))
    require_record(records[1], ("FULL", "HEAD", "ARM", "LEGS", "icebreath-460", "knight-ready"))
    require_record(records[2], ("gunner", "mage", "priest", "swordman", "fighter", "40 -> 41"))
    require_record(records[3], ("headless-hit-80ms", "headless-hit-ended", "headless-hit-replayed", "town-edited-reopened"))
    audit_path = args.composed/"writeback-audit.json"
    audit = json.loads(read(audit_path))
    if (audit["status"], audit["entries_checked"], audit["changed_entries"]) != ("passed", 69399, 2):
        raise ValueError(f"Unexpected export audit: {audit_path}")
    character_audit_path = args.player/"writeback-audit.json"
    character_audit = json.loads(read(character_audit_path))
    if (character_audit["input_sha256"], character_audit["entries_checked"], character_audit["changed_entries"], character_audit["status"]) != (audit["input_sha256"], 69399, 1, "passed"):
        raise ValueError(f"Unexpected character export audit: {character_audit_path}")

    parts = ['<!doctype html><html lang="zh-CN"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">',
             "<title>第二章战斗预览 · PVFStudio 桌面验收</title><style>",STYLE,"</style></head><body>",
             "<header><h1>第二章战斗预览</h1><p>在 PVFStudio 桌面打开第二章原版资源，逐帧核对判定框、怪物外观、受击表现和角色穿戴。点击截图可打开原始分辨率。</p>",
             f"<p><small>桌面 JAR SHA-256</small> <code>{sha}</code><br><small>源包</small> <code>F:/DNFS1C2/Script.pvf</code>　<small>贴图</small> <code>F:/DNFS1C2/ImagePacks2</code></p></header>",
             '<nav aria-label="章节"><a href="#monsters">判定与怪物动作</a><a href="#armor">霸体与受击</a><a href="#players">角色与技能</a><a href="#checks">验收记录</a></nav>']

    content = "<h3>牛头兵 / 11</h3><p>牛头兵第二段攻击进行到 1,190 ms 时，身体 ANI 第 4 帧有 1 个攻击框和 3 个受击框。两个开关可分别显示碰撞体。关闭后画布像素复原。</p>"
    content += gallery([card(args.boxes/f"tau-{key}.png", title) for key,title in (
        ("off","原画面"),("attack","攻击框"),("hurt","受击框"),("both","同时显示"))],"strip")
    content += gallery([card(args.boxes/"ani-desktop.png","直接打开攻击 ANI","帧和判定框处于同一时间点。"),
                        card(args.boxes/"skl-brick-desktop.png","格斗家 · 砖袭","215 ms，技能动作和可开关的判定框。")])
    content += "<h3>斧之驱逐者</h3><p>六个驱逐者 MOB 支持伤残阶段。图中是斧之驱逐者。切换阶段后主体和左臂保留，头、右臂、腿按体力阈值依次脱落。</p>"
    content += gallery([card(args.stages/(key+".png"), title, mode="stage") for key,title in (
        ("FULL","完整"),("HEAD","体力 ≤75% · 掉头"),("ARM","体力 ≤50% · 再掉右臂"),("LEGS","体力 ≤20% · 再掉腿"))],"strip")
    content += "<h3>班图女战士与无头骑士</h3><p>本次演示班图女战士冰息的单发分支。240 ms 尚未发出，460 ms 可在角色前方看见投射物。无头骑士的旋风准备动作由 ACT 指向身体与效果 ANI。</p>"
    content += gallery([card(args.stages/"icebreath-240.png","冰息准备 · 240 ms"),card(args.stages/"icebreath-460.png","冰息已释放 · 460 ms"),
                        card(args.stages/"knight-ready.png","无头骑士 · 旋风准备")])
    parts.append(group("判定与怪物动作",content,"monsters"))

    content = "<p>轮廓读取当前身体与穿戴层的姿态。身体进入 SUPERARMOR 帧时按 200 ms 的脉冲放大回落。运行时霸体按资源状态控制。无头骑士移动时可以在同一动作上触发、结束和重新播放受击。</p>"
    content += gallery([card(args.composed/(key+"-sprite.png"),title,note,"dark") for key,title,note in (
        ("headless-video-700","移动中的常驻霸体","当前身体与枪、骑手、马匹的轮廓同帧。"),
        ("headless-hit-80ms","受击后 80 ms","原生闪光 ANI、6 个粒子和受击抖动。"),
        ("headless-hit-ended","受击后 601 ms","闪光和粒子已结束，恢复常规描边。"),
        ("headless-hit-replayed","再次触发","受击事件重新从头播放。"))],"strip")
    content += "<p>" + link(args.composed/"headless-hit-80ms.png","打开受击操作全窗") + "　" + link(args.comparison/"mounted-armor-comparison.png","打开用户录像与桌面六帧对照") + "</p>"
    content += "<p>圣职者的「破碎之锤 / 33」（ChoppingHammer）在 0–100 ms 标记霸体。分别从 CHR 选择动作、直接打开 SKL，50 ms 可见身体与装备的描边，220 ms 已结束。</p>"
    content += gallery([card(priest/("priest-"+ext+"-armor-"+str(t)+".png"),f"{name} · {t} ms") for ext,name,t in (
        ("chr","角色动作",50),("chr","角色动作",220),("skl","技能",50),("skl","技能",220))],"strip")
    parts.append(group("霸体与受击",content,"armor"))

    content = "<h3>五个职业的默认穿戴</h3><p>从第二章职业和装备槽选择默认物品号，再通过挂载 PVF 的装备登记表找到 EQU。下面的角色使用实际 NPK 贴图，打开原图可查看穿戴清单。</p>"
    content += gallery([card(args.player/f"default-{job}.png",title,mode="player") for job,title in (
        ("swordman","鬼剑士"),("fighter","格斗家"),("gunner","神枪手"),("mage","魔法师"),("priest","圣职者"))],"strip")
    content += "<h3>从角色动作跳到技能</h3><p>在格斗家 CHR 选择砖袭动作，220 ms 时同时可见身体、武器和砖袭效果。「打开关联技能」进入同一资源包里的 <code>skill/fighter/blockbuster.skl</code>，在相同时间点核对画面。</p>"
    content += gallery([card(args.player/"bound-action.png","格斗家 CHR 内的砖袭"),card(args.player/"bound-skill.png","从动作打开的 SKL")])
    content += "<p>在格斗家 CHR 的字段表把范围 X 从 40 改为 41，另存新 PVF，并在全新工作区读取字段和穿戴。</p>"
    content += gallery([card(args.player/"reopened-character.png","新 PVF 中的格斗家","复核范围 X 与默认穿戴。"),
                        card(args.player/"gunner-switch.png","神枪手 · 技能 67","核对手中的开关贴图。")])
    content += "<p>格斗家「天罗地网 / 52」已有原生动作与投网特效的映射。以上截图记录逐项执行过的桌面样本。</p>"
    parts.append(group("角色与技能",content,"players"))

    content = "<table><thead><tr><th>项目</th><th>桌面核对</th><th>原始记录</th></tr></thead><tbody>"
    for title, description, record in (
        ("判定框","分别切换攻击框、受击框；检查各自的像素变化和全部关闭后的复原。",records[0]),
        ("怪物动作","四个驱逐者阶段、冰息的释放帧与取景、无头骑士准备动作。",records[1]),
        ("角色与技能","五职业穿戴、砖袭跳转、CHR 字段导出后重新打开。",records[2]),
        ("霸体与受击","真实怪物当前动作、受击开始、结束和重播。",records[3]),
        ("角色写回","桌面将格斗家范围 X 从 40 改到 41。新包重开后角色可见，69,399 个条目中只有该 CHR 改变。",character_audit_path),
        ("归档比对","综合用例独立核对 69,399 个条目，只有测试 UI 坐标和赫顿玛尔区域引用两处发生变更。",audit_path)):
        content+=f"<tr><td>{title}</td><td>{description}</td><td>{link(record, '查看记录')}</td></tr>"
    content += "</tbody></table><h3>核验边界</h3><p>以上场景使用已确认的第二章动作、技能和资源关系。此次未运行游戏客户端。受击粒子与抖动采用可重复的随机序列，粒子发射高度由受击框估算。参考录像可核对怪物外观，其录制环境与游戏内部时钟尚未认证。</p>"
    content += f"<details><summary>源 PVF 和综合用例导出摘要</summary><p>输入 SHA-256 <code>{audit['input_sha256']}</code><br>导出 SHA-256 <code>{audit['output_sha256']}</code></p></details>"
    if args.chapter_check:
        content += "<p>同名斧之驱逐者在第一章、第二章和第三章都登记为 701。已核对只有第二章启用四档状态。第一章核对了活动 ANI，第二章和第三章另核对了实际像素层。"+link(args.chapter_check,"查看跨章节记录")+"</p>"
    parts.append(group("验收记录",content,"checks"))
    parts.append("</body></html>")
    output.parent.mkdir(parents=True,exist_ok=True)
    output.write_text("".join(parts),encoding="utf-8")
    print(f"{output} · {len(assets)} screenshots checked")


if __name__ == "__main__":
    main()
