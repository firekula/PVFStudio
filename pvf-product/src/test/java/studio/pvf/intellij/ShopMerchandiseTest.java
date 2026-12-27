package studio.pvf.intellij;

import java.nio.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import studio.pvf.workspace.PvfWorkspace;
import studio.pvf.core.PvfArchive;
import studio.pvf.core.PvfWriter;
import static org.junit.jupiter.api.Assertions.*;

class ShopMerchandiseTest {
    @TempDir Path temp;
    @Test void separatesNamedTabsAndScheduledStockWithoutEditingDelimiters() throws Exception{
        String text="[npc] 2 [sell item] 100 -1 -2 200 [/sell item] [tab name] `武器` `其他` [/tab name] [one a day item] 333 -1 [/one a day item]";
        var shop=ShopDesignPanel.read(text,true);
        assertEquals(List.of("武器","其他","每日货单 1"),shop.shelves().stream().map(ShopDesignPanel.Shelf::name).toList());
        assertEquals(text.replace("-2 200","-2 201"),shop.slotChange(1,0,"201").applyTo(text));
        String log="[log item] [npc] 15 [item] 2 123 456 [/log item]";
        assertEquals(log.replace("123","124"),ShopDesignPanel.read(log,true).slotChange(0,0,"124").applyTo(log));
        String oldShop="[NPC] 6 [sell item] 29011 29013 -1 [message] `欢迎`";
        assertEquals(oldShop.replace("29013","29052"),ShopDesignPanel.read(oldShop,true).slotChange(0,1,"29052").applyTo(oldShop));
    }
    @Test void joinsTheMountedShopToItsItemsAndTownPlacements() throws Exception {
        var source=temp.resolve("empty.pvf");
        Files.write(source,ByteBuffer.allocate(31).order(ByteOrder.LITTLE_ENDIAN)
                .put("DNF_SCRIPT_PACK".getBytes(StandardCharsets.US_ASCII)).putInt(4).putInt(0x2144df1c).putInt(0).putInt(0x2144df1c).array());
        var fixture=temp.resolve("shop.pvf");
        try(var empty=PvfArchive.open(source)){
            var files=Map.ofEntries(
                Map.entry("string.lst","13 `stackable/a.chn.str`"),
                Map.entry("stackable/a.chn.str","name_1>药剂\nname_2>草莓\nexplain_1>恢复生命"),
                Map.entry("stackable/stackable.lst","1 `potion.stk`"),
                Map.entry("stackable/potion.stk","[name] <13::name_1> [price] 120 [explain] <13::explain_1> [icon] `item/a.img` 9 [need material] 1 5 [/need material]"),
                Map.entry("npc/npc.lst","4 `trader.npc`"),Map.entry("npc/trader.npc","[name] `商人`"),
                Map.entry("town/town.lst","5 `square.twn`"),Map.entry("town/square.twn","[name] `城镇` [area] 0 `square.map` [/area]"),
                Map.entry("map/square.map","[map name] `广场` [NPC] 4 `[left]` 10 20 0 [/NPC]"),
                Map.entry("map/wild.map","[NPC] 4 `[left]` 37 81 0 [/NPC]"));
            var origins=new LinkedHashMap<String,String>();var payload=new LinkedHashMap<String,byte[]>();
            files.forEach((p,t)->{origins.put(p,"");payload.put(p,t.getBytes(Charset.forName("GBK")));});
            PvfWriter.exportStructure(empty,origins,payload,fixture);
        }
        try(var ws=PvfWorkspace.open(fixture,temp.resolve("draft"))){
            var book=new CommerceCatalog(ws,Map.of());
            assertEquals("药剂",book.item("1").name());
            assertEquals("120 金币 + 药剂/1 × 5",book.item("1").price());
            assertTrue(book.item("1").effects().contains("恢复生命"));
            assertEquals("item/a.img",book.item("1").image());assertEquals(9,book.item("1").frame());
            assertEquals("商人/4",book.npcs().get("4").toString());
            assertTrue(book.locations("4").contains("城镇"));assertTrue(book.locations("4").contains("广场"));
            assertTrue(book.locations("4").contains("map/wild.map (37, 81)"));
            var choices=book.strings(13,false);
            assertEquals("药剂/<13::name_1>",choices.get("<13::name_1>").toString());
            assertEquals("草莓/<13::name_2>",choices.get("<13::name_2>").toString());
            assertEquals("空位/-1",book.items().get("-1").toString());
        }
    }
}
