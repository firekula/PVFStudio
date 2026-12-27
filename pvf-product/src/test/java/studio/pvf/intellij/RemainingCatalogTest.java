package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class RemainingCatalogTest {
    @Test void boardCellsAndQuestMappingsKeepNativeSeparatorsAndNeighbours() throws Exception {
        var b=RemainingCatalog.read("event/bluemarble/map/1.bm","[tile]\r\n1 4   7 -2 // spare\r\n[/tile]",false);
        var sheet=b.pages().getFirst();
        assertEquals(2,sheet.width());
        assertEquals("格子类型",sheet.columns().getFirst());
        assertEquals("[tile]\r\n1 4   7 3 // spare\r\n[/tile]",b.edit(sheet,1,1,"3").applyTo(b.source().text()));
        var q=RemainingCatalog.read("quest/questmappingtable.tbl","[quest mapping table] 102 `->` 5 203 `->` 6",false);
        assertEquals(3,q.pages().getFirst().width());
        assertThrows(java.io.IOException.class,()->q.edit(q.pages().getFirst(),0,1,"x"));
    }
    @Test void typedEventAndProjectionKeepUnknownWordAndExplicitStringField() throws Exception {
        String src="[id] 1 [condition reward] 3 1200 1 0 0 [extension] @9(10) -1";
        var m=RemainingCatalog.read("event/conditionevent.evt",src,true);
        assertEquals(5,m.pages().get(1).width());
        assertEquals(src.replace("1200","1500"),m.edit(m.pages().get(1),0,1,"1500").applyTo(src));
        assertEquals(src.replace("@9(10)","@9(-12)"),m.edit(m.pages().get(2),0,0,"-12").applyTo(src));
        assertEquals("",RemainingCatalog.kind("other/conditionevent.evt"));
    }
}
