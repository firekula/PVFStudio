package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import java.io.IOException;
import static org.junit.jupiter.api.Assertions.*;

final class ShopAndQuestDesignTest {
    @Test void editsEmptySlotAndKeepsOtherTabsAndComments() throws Exception {
        String s = "[NPC] 25\r\n[type] `[weapon shop]`\r\n[sell item]\r\n27664  -1 // empty\r\n[/sell item]\r\n"
                + "[sell info] [tab] `Consumables` [item list] 123 -1 [/item list] [/tab]";
        var shop = ShopDesignPanel.read(s, false);
        assertEquals(2, shop.shelves().size());
        assertEquals("Consumables", shop.shelves().get(1).name());
        assertEquals(s.replace(" -1 //", " 27669 //"), shop.slotChange(0,1,"27669").applyTo(s));
        assertEquals(s.replace("[NPC] 25", "[NPC] 31"), shop.npcChange("31").applyTo(s));
        assertThrows(IOException.class, () -> shop.slotChange(0, 1, "-2"));
        assertEquals("",ShopDesignPanel.kind("cashshop/arad_cashshop.shp"));
    }

    @Test void bindsRewardsToNativeSlotsAndNamesTheMeetNpcTarget() throws Exception {
        String s = "[npc index] 12 [level] 8 99 [type] `[meet npc]` [int data] 2 [/int data]\n"
                + "[reward type] `[item]` [reward int data] 0 100 3171 2 [/reward int data]\n"
                + "[reward selection int data] 7001 `[job]` 3 2 1 [/reward selection int data]";
        var q = QuestDesignPanel.read(s, true);
        assertEquals(3,q.rewards().size());
        assertEquals("NPC 编号",q.conditions().get(0).label());
        assertEquals(s.replace("3171 2","3171 3"),q.editReward(1,2,"3").applyTo(s));
        assertEquals(s.replace("3 2 1","4 2 1"),q.editReward(2,3,"4").applyTo(s));
        assertThrows(IOException.class, () -> q.editReward(1,2,"-1"));
    }

    @Test void unknownQuestRewardsStayIntactAndShopSlotsRejectUnprovenStructure() throws Exception {
        String s="[reward type] `[creature evolution]` [reward int data] 3 5 [/reward int data]";
        assertTrue(QuestDesignPanel.read(s,true).rewards().isEmpty());
        var bad=ShopDesignPanel.read("[NPC] 1 [sell item] 2 @10(123) [/sell item]",true);
        assertTrue(bad.shelves().isEmpty());
        assertFalse(bad.notes().isEmpty());
    }
}
