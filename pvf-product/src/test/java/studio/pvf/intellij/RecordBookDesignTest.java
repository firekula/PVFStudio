package studio.pvf.intellij;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;

class RecordBookDesignTest {
    @Test void editsSecondPartyInItsOwnGroupAndKeepsOpaqueNativeField() throws Exception {
        String text="[group] [name] `forest` [dungeon] 1 `Forest` 1 3 [/group]\r\n"
                +"[group] [name] `sky` [dungeon] 2 `Sky` 18 24 [unknown] @9(22) [/group]";
        var doc=new RecordBookDesignPanel("quick-party",(v,e)->{},true).parse(text);
        var parties=doc.sheets().get("dungeon");
        assertEquals(2,parties.size());
        assertEquals(text.replace("18 24","18 25"),doc.edit(parties.get(1),3,"25").applyTo(text));
        assertTrue(doc.remaining().contains("unknown"));
    }
    @Test void misalignedNativeRowsArePreservedAndOtherSectionsRemainEditable() throws Exception {
        String text="[combo cool] 1 2 3 4 [/combo cool] [combo effect time] 200";
        var doc=new RecordBookDesignPanel("combo",(v,e)->{},false).parse(text);
        assertTrue(doc.sheets().get("combo cool").isEmpty());
        assertEquals(text.replace("200","250"),doc.edit(doc.sheets().get("combo effect time").getFirst(),0,"250").applyTo(text));
    }
}
