package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

class ItemSkillDesignTest {
    @Test void preservesActorOrphanEndsAndNamesNestedSkillLevelsByMode() throws Exception {
        String mob="[level] 5 10\n[/etc attack infp]\n[name] <1::boss>";
        var actor=ActorDesignPanel.parseActor("monster/test.mob",mob,false).withNativeFields();
        assertTrue(actor.cells().stream().anyMatch(c->c.value().equals("10")));
        var text="[dungeon]\n[level info] 2 120 80 240 100\n[/level info]\n[/dungeon]\n[pvp]\n[level info] 1 20\n[/level info]\n[/pvp]";
        var skill=SkillDesignPanel.parseSkill(text,false);
        assertTrue(skill.cells().stream().anyMatch(c->c.group().startsWith("地下城")&&c.label().equals("等级 2 · 参数 2")&&c.value().equals("100")));
        assertTrue(skill.cells().stream().anyMatch(c->c.group().startsWith("决斗场")&&c.value().equals("20")));
    }

    @Test void patchesRecipeMaterialAmountsWithNativeCountPrefixesAndSkillTailIntact() throws Exception {
        String text="[stackable type] `[recipe]` 1\n[int data]\n2 3042 12 0 1000 // fee\n1 12474 1 1 15 2 3\n[/int data]\n[string data] `[weaving]` [/string data]";
        var doc=ItemDesignPanel.parseItem(text,false);
        assertEquals("recipe",doc.kind());
        assertEquals(text.replace("3042 12","3042 16"),doc.edit(field(doc,"材料 1 · 数量"),"16").applyTo(text));
        assertThrows(IOException.class,()->doc.edit(field(doc,"材料 1 · 数量"),"0"));
        assertEquals("15",doc.cells().get(field(doc,"技能 1 · 编号")).value());
        assertEquals("1000",doc.cells().get(field(doc,"金币费用")).value());
    }
    @Test void unsupportedRecipeOrCountMismatchDoesNotExposeGenericIntegers() throws Exception {
        String text="[stackable type] `[recipe]` 1\n[int data]\n8 3042 12\n[/int data]\n[string data] `[weaving]` [/string data]";
        var doc=ItemDesignPanel.parseItem(text,false);
        assertTrue(doc.unhandled().contains("int data"));
        assertFalse(doc.cells().stream().anyMatch(c->c.label().contains("材料")));
    }
    @Test void consumablesExposeStackLimitsAndNativeEffects() throws Exception {
        String text="[stack limit] 100\n[stackable type] `[waste]` 4\n[stat change] `+` 15 `physical attack` [/stat change]\n[stat change duration] 600000 `myself`";
        var doc=ItemDesignPanel.parseItem(text,false);
        assertEquals("consumable",doc.kind());
        assertEquals(text.replace("100","120"),doc.edit(field(doc,"叠放上限"),"120").applyTo(text));
        assertEquals(text.replace("15","20"),doc.edit(field(doc,"属性 1 · 数值"),"20").applyTo(text));
    }
    @Test void skillEndpointsAndPrerequisitePairsRemainNativeFields() throws Exception {
        String text="[required level] 25\n[maximum level] 30\n[consume MP] 35 88\n[pre required skill] 5 2 [/pre required skill]\n[secret] @9(2)";
        var doc=SkillDesignPanel.parseSkill(text,true);
        assertEquals(text.replace("35 88","35 90"),doc.edit(field(doc,"MP 消耗 · 末级"),"90").applyTo(text));
        assertEquals("2",doc.cells().get(field(doc,"前置 1 · 等级")).value());
        assertEquals(35,SkillDesignPanel.mpAt(doc,1));
        assertEquals(88,SkillDesignPanel.mpAt(doc,30));
        assertEquals(61,SkillDesignPanel.mpAt(doc,15));
    }
    private static int field(ScriptPropertyDocument doc,String name) {
        for(int i=0;i<doc.cells().size();i++) if(doc.cells().get(i).label().equals(name)) return i;
        throw new AssertionError(name);
    }
}
