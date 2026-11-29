"""Independent edited/native records for the role-specific catalog editors."""

def act1_rules(case, edited):
    variants = [
        ("guild", "etc/guild.etc", "guild levelup cost", [1,1350,300000,2,4894,500000], 2, 310000),
        ("war-area", "etc/wararea.etc", "time table", [1,3,5,7,9,11,13,15,17,19,21,23], 0, 2),
        ("status-rules", "etc/activestatustable.etc", "active status duration", [20,0,7,0,20], 0, 25),
        ("pvp-exp", "etc/pvp_ref.etc", "pvp experience", [1,2000,2,8000,3,19000], 1, 2100),
        ("reseal", "etc/reseal.etc", "rarity weight", [1,2,3,4,8], 0, 2),
        ("tutorial-tip", "etc/tutorialtip.etc", "level", [1], 0, 2),
        ("client-settings", "etc/etcparameter.etc", "script version", [20070829], 0, 20070830),
        ("chaos-shop", "etc/chaosfpshop.etc", "consume items", [1015,1,5000,1001,1,5000], 1, 2),
    ]
    cases, layouts = [], {}
    for panel, path, tag, values, index, after in variants:
        cases.append(case(panel, path, 0, index + 1, str(values[index]), str(after)))
        if edited:
            values[index] = after
        layouts[path] = [["[" + tag + "]", *values]]
    return cases, layouts

def record_books(case, edited):
    entries = [
        ("marble", "event/bluemarble/test.blu", "dice value", [1, 6], 1, 5, [["[enter level]", 41]]),
        ("chat-emote", "chatemoticon/test.emo", "type", ["`LEVEL`", 1], 1, 2, [["[ani]", "`ChatEmoticon/000_hi.ani`"]]),
        ("expert-job", "character/expertjob/test.exj", "expertness exp", [1, 0, "`Apprentice`"], 1, 12, [["[/expertness exp]"]]),
        ("guide-index", "etc/guide/test.glist", "entry", ["`Basics`", "`New`", 2, -1, "``", -1], 2, 3, [["[cart]", "`New`", "``"]]),
        ("pvp-missions", "pvp_mission/test.msn", "rank range", [9, 30], 0, 10, [["[target character]", "`[gunner]`"]]),
        ("equipment-aura", "aura/equipmentaura/test.ora", "event time", ["`first`", 500, "`repeat`", 1000], 1, 550, [["[/event time]"], ["[range]", 250]]),
        ("region-towns", "region/demo.rgn", "towns", [7], 0, 8, [["[/towns]"], ["[minimap]", "`MiniMap/Warfare.mm`"]]),
        ("event-gift", "event/createcharactergift.evt", "item", [690000293], 0, 690000294, [["[/apply job]"], ["[/create character gift]"]]),
        ("appendage", "appendage/equipment/demo.apd", "duration", [8000], 0, 8100, [["[max overlap]", 1]]),
        ("combo", "skill/demo.cmb", "combo cool", [5, -600, 2000, 64, -1000, 2000], 1, -700, [["[/combo cool]"]]),
        ("quick-party", "ui/rapidparty/dungeonlist.dl", "dungeon", [1, "`Forest`", 1, 19], 3, 20, [["[/group]"]]),
        ("event-button", "ui/event/informationbuttoninfo.evn", "imageStartIndex", [4], 0, 5, [["[tooltip]", "`enable`", "`New quest`"], ["[/info]"]]),
        ("raid-settings", "event/dualraid/dualraid.info", "basic reward exp", [60, 136000], 1, 136100, [["[/basic reward exp]"], ["[team count]", 2]]),
        ("material-output", "etc/pcroom3.vm", "output", [690000183, 1, 1, 0, 690000184, 50, 1, 0], 1, 2, [["[/output]"], ["[/item group]"]]),
    ]
    headers = {"event-gift": [["[create character gift]"], ["[apply job]", "`common`"]],
               "quick-party": [["[group]"], ["[name]", "`Forest`"]],
               "event-button": [["[info]"], ["[id]", 1]],
               "material-output": [["[item group]"], ["[group num]", 1], ["[material]", 690000176, 1]]}
    cases, layouts = [], {}
    for panel, path, tag, row, column, after, tail in entries:
        cases.append(case(panel, path, 0, column + 1, str(row[column]), str(after)))
        if edited:
            row[column] = after
        layouts[path] = headers.get(panel, []) + [["[" + tag + "]", *row]] + tail
    return cases, layouts


def spatial_layouts(case, edited):
    cases, layouts = [], {}
    spatial = [
        ("ui", "ui/expertjob/test.ui", "210", "218", lambda x: [["[ui controls]", "`[button]`", "`close button`", x, 22, 1, "`common.img`", 4, 65, 66, 67, 67], ["[/ui controls]"]]),
        ("skill-layout", "clientonly/skilltree/test.co", "141", "150", lambda x: [["[character job]", "`[swordman]`", "`none`"], ["[skill info]"], ["[index]", 5], ["[icon pos]", x, 0], ["[/skill info]"], ["[/character job]"]]),
        ("stage-map", "stagemap/test.stm", "97", "105", lambda x: [["[area]", 0], ["[district]", 1], ["[stage]", 3511, x, 398, 0], ["[/stage]"], ["[/area]"]]),
        ("ui-position", "ui/japan/test.pos", "180", "185", lambda x: [["[MAIN]"], ["[TILETYPE]", "`COMMON`"], ["[POS]", x, 200], ["[UNITNUMBER]", 19, 8], ["[/MAIN]"]]),
    ]
    for panel, path, before, after, native in spatial:
        cases.append(case(panel, path, "@X", 2, before, after))
        layouts[path] = native(int(after if edited else before))
    path = "character/effect/test.cam"
    cases.append(case("camera",path,0,3,"-60","-55"))
    layouts[path] = [["[move camera]"],["[move]",-55 if edited else -60,40,180],["[pause]",3390],["[/move camera]"],
                     ["[zoom camera]"],["[zoom]",150,540],["[/zoom camera]"]]
    path = "character/effect/test.hsp"
    cases.append(case("effect-points",path,2,3,"220","230"))
    layouts[path] = [["[point count]",2],["[is loop]",0],["[point datas]",230 if edited else 220,88,42,0.0,-1.0,0,-9,63,-600.0,5.0]]
    path = "monster/chaosmonsterbaseparameter.tbl"
    cases.append(case("parameter-table",path,0,1,"24","25"))
    layouts[path] = [[3000,25 if edited else 24,226,24,226,4306,2153,414,3000,414,3000]]
    path = "equipment/demo.equ.bak"
    cases.append(case("backup-compare",path,0,2,"20","21"))
    layouts[path] = [["[minimum level]",21 if edited else 20],["[grade]",24]]
    layouts["equipment/demo.equ"] = [["[minimum level]",18],["[grade]",24]]
    return cases, layouts
