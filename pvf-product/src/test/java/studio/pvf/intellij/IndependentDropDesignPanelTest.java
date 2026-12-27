package studio.pvf.intellij;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class IndependentDropDesignPanelTest {
    @Test void keepsRepeatedItemsCommentsAndPackedRows() throws Exception {
        String raw="[list] 410067 1 /* keep */ 410067 2 410068 10 [/list]";
        var doc=IndependentDropDesignPanel.read(raw);
        assertEquals(3,doc.rows().size());
        assertEquals(raw.replace("410067 2","410067 4"),doc.cell(1,1,"4").applyTo(raw));
        assertEquals(raw.replace("410067 2"," "),doc.remove(1).applyTo(raw));
        assertThrows(IOException.class,()->doc.cell(1,0,"-1"));
        assertThrows(IOException.class,()->IndependentDropDesignPanel.read("[list] 42 1"));
        assertThrows(IOException.class,()->IndependentDropDesignPanel.read("[list] 42 [/list]"));
    }
    @Test void blankResourceHasARealFirstCellAndCanInitializeAList() throws Exception {
        var doc=IndependentDropDesignPanel.read("");
        assertEquals("[list]\n7001 1\n[/list]\n",doc.cell(0,0,"7001").applyTo(""));
        assertEquals("independent-drop",IndependentDropDesignPanel.kind("ETC\\IndependentDrop\\67_GLIG_master.etc"));
        assertEquals("",IndependentDropDesignPanel.kind("etc/itemdictionary/(r)independentdropinfo.etc"));
    }
}
