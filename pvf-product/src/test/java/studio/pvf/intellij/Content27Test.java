package studio.pvf.intellij;

import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class Content27Test {
    @Test void creatureReferenceStaysInDictionaryAndPreservesSource()throws Exception{
        var files=Map.of("string.lst","16 `Creature/Creature.chn.str`",
                "creature/creature.chn.str","name_01>name_01\nname_02>银猪\nexplain_01>说明",
                "creature/creature.kor.str","name_01>동돼지");
        String raw="[name] <16::name_01> // keep";
        var doc=ActorDesignPanel.parseActor("creature/test.cre",raw,false).withNativeFields();
        var strings=ActorStrings.read(doc,files::get);
        var options=strings.choices().get("<16::name_01>");
        assertEquals(2,options.size());
        assertTrue(options.getFirst().label().contains("동돼지"));
        assertEquals("银猪",options.getLast().label());
        assertEquals("[name] <16::name_02> // keep",doc.edit(0,options.getLast().raw()).applyTo(raw));
    }

    @Test void onlyRelatedQuestsAndShopStock()throws Exception{
        var files=Map.of("npc/npc.lst","2 `a.npc`","quest/quest.lst","1 `a.qst` 2 `b.qst`",
            "quest/a.qst","[npc index] 1 [complete npc index] 2 [name] `回访`","quest/b.qst","[npc index] 3",
            "itemshop/itemshop.lst","1 `a.shp`","itemshop/a.shp","[NPC] 2 [sell item] 10 -1 10",
            "stackable/stackable.lst","10 `a.stk`","stackable/a.stk","[name] `测试`");
        var links=NpcLinks.read("npc/a.npc","[role] `[disjoint item]` 0 [/role]",files::get);
        assertEquals(4,links.size());
        assertTrue(links.getFirst().label().contains("分解"));
        assertEquals("quest/a.qst",links.get(1).path());
        assertEquals("stackable/a.stk",links.getLast().path());
    }
}
