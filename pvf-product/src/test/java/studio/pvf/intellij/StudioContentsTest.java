package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class StudioContentsTest {
    @Test void sampleIsSeparateAndKoreanAuthoringNamesDoNotReplaceTheLocalizedTitle(){
        var data=Map.of("sample/skillsample.skl","[name] `어류겐` [name2] `Big Fish Punch` [icon] `SkillIcon.img` 0",
                "skill/fighter/skill.skl","[name] <12::skill> [name2] `Sense` [icon] `Fighter/SkillIcon.img` 82 `Fighter/SkillIcon.img` 83",
                "string.lst","12 `skill/skill.chn.str`","skill/skill.chn.str","skill>弱点感知",
                "npc/face.npc","[small face] `face.img` 11");
        var index=StudioContents.catalog(data.keySet(),data::get);
        var sample=index.get("sample/skillsample.skl").readName(data::get);
        assertEquals(StudioContents.Kind.SAMPLE,sample.kind());
        assertEquals("Big Fish Punch",sample.title());assertTrue(sample.matches("어류겐"));
        var skill=index.get("skill/fighter/skill.skl").readName(data::get);
        assertEquals("弱点感知",skill.title());
        assertTrue(skill.matches("sense"));
        assertEquals(82,skill.image().index());
        assertEquals("Fighter/SkillIcon.img",skill.image().path());
        assertEquals(11,index.get("npc/face.npc").readName(data::get).image().index());
        assertEquals("中文名称",StudioContents.displayName("中文名称","Alternate","entry.equ"));
    }
    @Test void indexUsesRealListsAndResolvesNamesSeparatelyFromNavigation() {
        var data=Map.of("skill/gunnerskill.lst","41 `gunner/ripple.skl`","skill/gunner/ripple.skl","[name] `涟漪脉冲`",
                "equipment/equipment.lst","71 `equipment/character/comet.equ`","equipment/character/comet.equ","[name] `流星之环`",
                "dungeon/dungeon.lst","1 `harbor.dgn`","dungeon/harbor.dgn","[name] `港口`",
                "map/map.lst","10 `Harbor.MAP`\n20 `absent.map`","map/harbor.map","[dungeon] 1",
                "map/ice/b1401.map","[unknown] 0","other.dat","noise");
        var reads=new HashSet<String>();
        var index=StudioContents.catalog(data.keySet(),path->{reads.add(path);return data.get(path);});
        assertEquals(data.keySet(),index.keySet(),"Content and file views must cover the same paths");
        assertEquals(StudioContents.Kind.OTHER,index.get("other.dat").kind());
        assertEquals(StudioContents.Kind.TEXT,index.get("dungeon/dungeon.lst").kind());
        assertTrue(reads.stream().allMatch(p->p.endsWith(".lst")),"Building the index cannot decode every asset");
        assertFalse(index.containsKey("map/absent.map"));
        var skill=index.get("skill/gunner/ripple.skl");
        assertEquals("ripple",skill.title());assertTrue(skill.matches("神枪手 #41"));
        var named=skill.readName(data::get);
        assertEquals("涟漪脉冲",named.title());assertTrue(named.matches("涟漪"));assertTrue(named.matches("RIPPLE"));
        assertTrue(index.get("equipment/character/comet.equ").matches("#71"));
        assertTrue(index.get("map/harbor.map").matches("#10"));
        assertFalse(index.get("map/harbor.map").matches("#1"));
        assertTrue(index.get("dungeon/harbor.dgn").matches("副本 1"));
        assertEquals("b1401",index.get("map/ice/b1401.map").readName(data::get).title());
    }
    @Test void invalidOrAmbiguousReferencesAreNeverPresentedAsUniqueIds(){
        var data=Map.of("map/map.lst","8 `test.map`\n10 `test.map`","map/test.map","[name] `<html>link`",
                "skill/fighterskill.lst","-1","skill/other.skl","// unknown");
        var index=StudioContents.catalog(data.keySet(),path->{if(path.contains("fighter"))throw new IOException("unknown");return data.get(path);});
        assertTrue(index.get("map/test.map").number().isEmpty());
        assertEquals("test",index.get("map/test.map").readName(data::get).title());
        assertFalse(index.get("skill/other.skl").matches("#88236"));
    }
}
