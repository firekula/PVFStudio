"""Native script and classic-animation copy/diff names used by the desktop round-trip cases."""


def variant_layouts(case, edited):
    action = case("action", "monster/test/action/variant.act(diff)", 0, 2,
                  "../animation/body.ani", "../animation/idle.ani")
    obj = case("object", "passiveobject/test/variant.obj(diff)", 0, 2, "1000", "900")
    replay = case("practice-replay", "etc/linksystem/striker/test/combo9.rep", 0, 1, "468", "480")
    return [action, obj, replay], {
        action.path: [["[MOTION]"], ["[BASE ANI]", "`" + (action.after if edited else action.before) + "`"], ["[/MOTION]"]],
        obj.path: [["[piercing power]", int(obj.after if edited else obj.before)], ["[layer]", "`[normal]`"]],
        replay.path: [["[my position]", int(replay.after if edited else replay.before), 226, 0, 1],
                      ["[apc position]", 634, 227, 0, 1]],
    }


def variant_binary(case, edited, classic_ani):
    cases = [case("animation", "character/test/animation/variant.ani(" + suffix + ")", 0, 3, "80", "110")
             for suffix in ("diff", "copy")]
    data = {test.path: classic_ani(int(test.after if edited else test.before)) for test in cases}
    data["character/test/animation/marker.ani(copy)"] = bytes([0x1d])
    return cases, data


def variant_v9_layouts(case, edited):
    ai = case("ai", "monster/test/ai/variant.ai(diff)", "@失败返回值", 2, "-1", "2")
    atk = case("attack", "monster/test/attack/variant.atk(diff)", 0, 2, "20", "25")
    ptl = case("particle", "passiveobject/test/variant.ptl(diff)", 0, 2, "20", "25")
    als = case("animation-layers", "character/test/animation/variant.ani.als(diff)", "@叠加层号", 2, "-10", "-20")
    mob = case("monster", "monster/test/variant.mob(diff)", 0, 2, "46", "47")
    region = case("region-minimap", "region/minimap/demo.mm", "@地图帧号", 2, "0", "3")

    def value(c):
        return int(c.after if edited else c.before)

    return [ai, atk, ptl, als, mob, region], {
        ai.path: [["[ai pattern]"], ["`[think]`", "`[event]`", "`==`", 1], ["`[true]`", "`[return]`", 0],
                  ["`[false]`", "`[return]`", value(ai)], ["[/ai pattern]"]],
        atk.path: [["[damage bonus]", value(atk)], ["[attack type]", "`[physic]`"], ["[attack enemy]", 1]],
        ptl.path: [["[gravity]", value(ptl)], ["[x axis]"], ["[move type]", "`[straight line]`"],
                   ["[move variable 1]", 10, 20], ["[life time]", 1000], ["[object]", "`demo.ani`", -1], ["[/object]"]],
        als.path: [["[use animation]", "`Aura.ani`", "`a`"], ["[add]", 0, value(als), "`a`"]],
        mob.path: [["[level]", value(mob), 46]],
        region.path: [["[image]"], ["[map]", "`Map/Arad.img`", value(region)], ["[background]", "`Map/Bg.img`", 2],
                      ["[/image]"], ["[town]"], ["[index]", 7], ["[area]"], ["[index]", 0],
                      ["[real rect]", 10, 12, 30, 35], ["[project rect]", 2, 3, 5, 9], ["[/area]"], ["[/town]"]],
    }
