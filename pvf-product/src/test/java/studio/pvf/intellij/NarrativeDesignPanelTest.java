package studio.pvf.intellij;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class NarrativeDesignPanelTest {
    @Test void editsOnlyOneCommandAndPreservesItsNativeSequence() throws Exception {
        String src="[talk name] `battle` [commands] 10 `[wait]` 200 20 `[command disable]` 10 30 `[talk end]` [/commands]";
        var doc=NarrativeDocument.parse("talk",src,true);
        assertEquals(src.replace("200","220"),doc.edit(0,2,"220").applyTo(src));
        assertThrows(IOException.class,()->doc.edit(0,1,"[talk end]"));
    }
    @Test void preservesNestedAndRepeatedWordContextsAndOpaqueReferences() throws Exception {
        String src="[ambient][all] `hi` `hi` [/all][/ambient][trigger][all] @9(16) @10(43) [/all][/trigger]";
        var doc=NarrativeDocument.parse("word",src,true);
        assertEquals(src.replace("`hi` [/all]","`h\\`ello` [/all]"),doc.edit(0,1,"h`ello").applyTo(src));
        assertThrows(IOException.class,()->doc.edit(1,1,"123"));
    }
    @Test void selectsGuidePageAndReplayPositionsUsingNativeTags() throws Exception {
        String guide="[index] 30 [new page] [text] 10 265 310 0 `guide text` [new page] [text] 10 220 116 0 `next`";
        var pages=NarrativeDocument.parse("tutorial-page",guide,true);
        assertEquals(guide.replace("guide text","new text"),pages.edit(0,4,"new text").applyTo(guide));
        String replay="[my position] 468 226 0 1 [apc position] 634 227 0 1 [quick skill] 0 69 1 0 [/quick skill]";
        var stage=NarrativeDocument.parse("practice-replay",replay,true);
        assertEquals(replay.replace("468","480"),stage.edit(0,0,"480").applyTo(replay));
    }
}
