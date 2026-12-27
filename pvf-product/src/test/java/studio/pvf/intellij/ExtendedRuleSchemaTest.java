package studio.pvf.intellij;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class ExtendedRuleSchemaTest {
    private static void oneEdit(String path,String panel,String source,int row,int col,String initial,String replacement) throws Exception {
        assertEquals(panel,EtcRulesDesignPanel.kind(path));
        for(boolean binary:new boolean[]{false,true}) {
            var doc=EtcRuleDocument.parse(panel,source,binary);
            assertFalse(doc.sheets().isEmpty(),path+" "+doc.notes());
            var token=doc.sheets().getFirst().rows().get(row).get(col);
            assertEquals(initial,doc.display(token));
            String raw=token.raw().replace(initial,replacement);
            String expected=source.substring(0,token.range().start())+raw+source.substring(token.range().end());
            assertEquals(expected,doc.change(0,row,col,replacement).applyTo(source));
        }
    }
    @Test void dropTowerAndExperienceTablesKeepAllUnrelatedFields() throws Exception {
        oneEdit("etc/itemdropinfo_monster_hell.etc","drop","[item drop ref table] 1 0 3 2 1 3 [/item drop ref table]",1,2,"3","4");
        oneEdit("etc/deathtower.etc","death-tower","[reward card num] 1 2 3 [/reward card num]",1,0,"2","3");
        oneEdit("etc/serverparameter.etc","exp-rules","[party user number exp bonusrate] 1 2 3 4",1,0,"2","3");
        oneEdit("etc/towerofdespair.etc","tower-floors","[each layer matching dungeon] 1 11008 2 11009",1,1,"11009","11019");
    }
    @Test void structuredRuleGroupsExposeMemberLinksIngredientsAndPremiumRewards() throws Exception {
        oneEdit("etc/hellparty.etc","hell-group","[hellparty monster group] [group index] 3 [group] `B` 412 0 730 1",0,0,"412","416");
        oneEdit("etc/compoundavatar_swordman.etc","avatar-compose","[material] 2 21 1 22 3",1,1,"3","5");
        oneEdit("etc/disjoint.etc","dismantle","[cube index] `[no element]` 3037 3038 [/cube index]",1,0,"3038","3041");
        oneEdit("etc/premiumlist.etc","premium-rules","[type] 8 [items] 14 2 15 3",1,1,"3","4");
    }
    @Test void sensitiveWordsCharacterCodesNpcNamesAndAffixParameters() throws Exception {
        oneEdit("etc/slangname.etc","word-filter","[slang] `example` `entry` [/slang]",1,0,"entry","new");
        oneEdit("etc/invalidname.etc","name-constraints","[one byte range] 0 32 [/one byte range]",0,1,"32","31");
        oneEdit("etc/materialitemwithnpc.tbl","npc-materials","[npc] 1 `fixture` 2 `target` [/npc]",1,1,"target","other");
        oneEdit("etc/randomoption/options/rule.etc","random-affix","[level] 1 [item aura] `magical attack` `+` 4 100 `magical attack` `+` 20 302",1,2,"20","25");
    }
    @Test void invalidRecordBoundariesAndByteRangesCannotWrite() throws Exception {
        var malformed=EtcRuleDocument.parse("avatar-compose","[material] 2 21 1 22",true);
        assertTrue(malformed.sheets().isEmpty());
        var doc=EtcRuleDocument.parse("name-constraints","[one byte range] 0x00 0x20",false);
        assertEquals("[one byte range] 0x00 0x1F",doc.change(0,0,1,"0x1F").applyTo("[one byte range] 0x00 0x20"));
        assertThrows(IOException.class,()->doc.change(0,0,1,"0x100"));
        assertThrows(IOException.class,()->doc.change(0,0,0,"0x30"));
        assertEquals("sample-dismantle",EtcRulesDesignPanel.kind("sample/disjointsample.etc"));
        assertEquals("",EtcRulesDesignPanel.kind("other/disjointsample.etc"));
    }
    @Test void randomAffixScopesAndCountedSkillGroupsKeepNativeRecordBoundaries() throws Exception {
        var stats=EtcRuleDocument.parse("random-affix","[dungeon][option] 144 [level] 2 [HP MAX] 61 104 [/level][/option][/dungeon]"
                +"[pvp][option] 144 [level] 2 [if][probability] 1 2 [/if][/level][/option][/pvp]",true);
        assertEquals(2,stats.sheets().size());
        assertTrue(stats.sheets().getFirst().title().contains("副本"));
        assertTrue(stats.sheets().getLast().title().contains("决斗场"));
        assertTrue(stats.sheets().getLast().title().contains("条件"));
        String skills="[option] 180 [level] 1 [skill levelup] 1 3 2 `[swordman]` 5 46 `[demonic swordman]` 5 46 [/skill levelup]";
        var group=EtcRuleDocument.parse("random-affix",skills,true);
        assertEquals(skills.replace("`[demonic swordman]` 5 46","`[demonic swordman]` 5 49"),group.change(0,3,1,"49").applyTo(skills));
        assertTrue(EtcRuleDocument.parse("random-affix",skills.replace("1 3 2","1 3 5"),true).sheets().isEmpty());
        String mage="[level] 5 [skill levelup] 1 3 5 `[mage]` 11 4 15 17 25 [/skill levelup]";
        var oneJob=EtcRuleDocument.parse("random-affix",mage,true);
        assertEquals(5,oneJob.sheets().getFirst().rows().size());
        assertEquals(mage.replace("17 25","17 29"),oneJob.change(0,4,1,"29").applyTo(mage));
    }
}
