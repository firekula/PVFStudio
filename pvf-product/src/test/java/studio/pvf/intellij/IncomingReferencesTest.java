package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class IncomingReferencesTest {
    @Test void resolvesPathsWithFolderPrecedenceAndTypedIdsWithoutMatchingCoordinatesOrComments() throws Exception {
        var texts = Map.of(
            "monster/monster.lst", "40 `alpha.mob`\n3 `other.mob`",
            "monster/alpha.mob", "[waiting motion] `motion/wait.ani`",
            "monster/other.mob", "// alpha.mob\n[name] `Someone`",
            "map/map.lst","9 `a.map`",
            "map/a.map","[monster] 40 1 0 20 80 0 1 1 `[fixed]` `[normal]`\n40 1 0 1 0 0 1 1 `[fixed]` `[normal]`\n3 1 0 40 0 0 1 1 `[fixed]` `[normal]`",
            "other/alpha.mob","", "other/example.txt", "`alpha.mob`",
            "monster/motion/wait.ani","","monster/gear/a.act","[animation] `../motion/wait.ani`");
        var hits = scan(texts, "monster/alpha.mob");
        assertEquals(List.of("map/a.map","map/a.map","monster/monster.lst"), hits.stream().map(IncomingReferences.Hit::source).sorted().toList());
        assertEquals(List.of(1,2), hits.stream().filter(h->h.source().equals("map/a.map")).map(IncomingReferences.Hit::line).toList());
        assertEquals(2,scan(texts,"monster/motion/wait.ani").size());
    }
    @Test void includesStringTableLinksAndRegisteredWorldMapQuestButIgnoresSameNumberInOtherRoles() throws Exception {
        var texts=Map.of("string.lst","13 `locale/items.str`","locale/items.str","name_a>Test",
            "stackable/a.stk","[name] <13::name_a>","quest/quest.lst","7 `find.qst`","quest/find.qst","",
            "worldmap/a.wdm","[dungeon] 7 99 8 7\n[hell quest] 7");
        assertEquals(2,scan(texts,"locale/items.str").size());
        assertEquals(3,scan(texts,"quest/find.qst").size());
    }
    @Test void distinguishesShopOwnersQuestRewardsAndMarkupReferences() throws Exception {
        var text=Map.of("itemshop/itemshop.lst","15 `a.shp`","itemshop/a.shp","[sell item] 42 [/sell item]",
            "stackable/stackable.lst","42 `a.stk`","stackable/a.stk","",
            "npc/a.npc","[role] `[item shop]` 15 `[sera shop]` 15",
            "quest/r.qst","[reward type] `[item]`\n[reward int data]\n42 42\n[/reward int data]",
            "ui/btn.ui","","ui/b.xml","<doc src=\"btn.ui\"/> <!-- <doc src=\"btn.ui\"/> -->",
            "ui/c.nut","play(\"btn.ui\"); // play(\"btn.ui\");");
        assertEquals(2,scan(text,"itemshop/a.shp").size());
        assertEquals(3,scan(text,"stackable/a.stk").size());
        assertEquals(2,scan(text,"ui/btn.ui").size());
    }
    @Test void includesConfirmedDailyShelfAndQuestRowRolesOnly() throws Exception {
        var text=new HashMap<String,String>();
        for(var names:List.of(List.of("monster/monster.lst","monster/m.mob"),List.of("dungeon/dungeon.lst","dungeon/d.dgn"),List.of("stackable/stackable.lst","stackable/i.stk"))) {
            String target=names.get(1);text.put(names.get(0),"42 `"+target.substring(target.indexOf('/')+1)+"`");text.put(target,"");
        }
        text.put("quest/example.qst","[monster reward item]\n42 42 42 42 42 42 42\n[/monster reward item]\n[depend give item]\n42 42\n[/depend give item]");
        text.put("itemshop/example.shp","[one a day item] 42 [/one a day item]\n[sell item] 42");
        assertEquals(1,scan(text,"monster/m.mob").stream().filter(h->h.source().endsWith(".qst")).count());
        assertEquals(1,scan(text,"dungeon/d.dgn").stream().filter(h->h.source().endsWith(".qst")).count());
        var hits=scan(text,"stackable/i.stk");
        assertEquals(2,hits.stream().filter(h->h.source().endsWith(".qst")).count());
        assertEquals(1,hits.stream().filter(h->h.source().endsWith(".shp")).count());
    }
    @Test void townAreaUsesMapRootAndLuaSkipsShortAndLongComments() throws Exception {
        var text=Map.of("map/a.map","","town/a.map","","town/a.twn","[area] 1 `a.map` 0 0 2 3",
                "ui/a.ui","","ui/scripts.lua","-- open(\"a.ui\")\n--[=[\nopen(\"a.ui\")\n]=]\nopen(\"a.ui\")\nopen([==[a.ui]==])");
        assertEquals(1,scan(text,"map/a.map").size());
        assertTrue(scan(text,"town/a.map").isEmpty());
        assertEquals(List.of(5,6),scan(text,"ui/a.ui").stream().map(IncomingReferences.Hit::line).toList());
    }
    @Test void brokenRegistryDoesNotHideAvailableFilePathHits() throws Exception {
        var files=Map.of("monster/a.mob","","monster/monster.lst","","monster/ref.act","`a.mob`");
        var result=IncomingReferences.scan("monster/a.mob",files.keySet(),p->{
            if(p.endsWith(".lst"))throw new java.io.IOException("unreadable original");
            return files.get(p);
        },()->false,n->{});
        assertTrue(result.incompleteIds());
        assertEquals(List.of("monster/ref.act"),result.hits().stream().map(IncomingReferences.Hit::source).toList());
    }

    @Test void skillIdsUseRegisteredJobAndOnlyMatchIdColumns() throws Exception {
        var files = Map.ofEntries(
                Map.entry("skill/skilllist.lst", "1 `fighterskill.lst`\n2 `gunnerskill.lst`"),
                Map.entry("skill/fighterskill.lst", "39 `fighter/aim.skl`\n20 `shared/cancel.skl`"),
                Map.entry("skill/gunnerskill.lst", "39 `gunner/other.skl`\n20 `gunner/cancel.skl`"),
                Map.entry("skill/fighter/aim.skl", ""), Map.entry("skill/gunner/other.skl", ""),
                Map.entry("skill/shared/cancel.skl", "[pre required skill] 39 1 20 39"),
                Map.entry("skill/gunner/cancel.skl", "[pre required skill] 39 1"),
                Map.entry("equipment/weapon.equ", "[skill levelup] `[gunner]` 39 2 `[fighter]` 39 1 `[fighter]` 20 39"),
                Map.entry("character/fighter.chr", "[job] `[fighter]`\n[skill] 39 1 20 39"),
                Map.entry("aicharacter/test.aic", "[minimum info] `name` 1 0 0 1 35 0 0 11 0 0 0 `no creature` 0 0 0\n[quick skill] 39 2"),
                Map.entry("character/other.chr", "[job] `[gunner]`\n[skill] 39 1"));
        var hits = scan(files, "skill/fighter/aim.skl");
        assertEquals(List.of("aicharacter/test.aic", "character/fighter.chr", "equipment/weapon.equ",
                        "skill/fighterskill.lst", "skill/shared/cancel.skl"),
                hits.stream().map(IncomingReferences.Hit::source).sorted().toList());
    }

    @Test void disposingAQueuedSearchAvoidsOpeningItsRegistry() throws Exception {
        var r=IncomingReferences.scan("monster/a.mob",Set.of("monster/a.mob","monster/monster.lst"),p->{
            throw new AssertionError("Read after disposal: "+p);
        },()->true,n->{});
        assertTrue(r.hits().isEmpty());assertEquals(0,r.scanned());
    }

    private static List<IncomingReferences.Hit> scan(Map<String,String> text,String target)throws Exception{
        return IncomingReferences.scan(target,text.keySet(),text::get,()->false,n->{}).hits();
    }
}
