package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import studio.pvf.sceneedit.ScriptEdit;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class IndexDesignPanelTest {
    @Test void preservesTranslationRowsWithNativeSpacesAndCanSeedEmptyDictionaries() throws Exception {
        String original="condition message_21791>说明\n原文残行\nname>名称\n";
        var d=IndexDocument.parse("strings",original,false);
        assertEquals(3,d.rows().size());assertEquals("原文行",d.rows().get(1).key());
        assertEquals(original.replace("说明","新说明"),d.edit(0,1,"新说明").applyTo(original));
        String empty="//原文件中的说明\r\n";
        var first=IndexDocument.parse("strings",empty,false).firstMapping("name_1","名称").applyTo(empty);
        assertEquals(empty+"name_1>名称\r\n",first);
    }

    @Test void editsOneDuplicateInPlacePreservingEscapesWhitespaceCommentsAndLineEndings() throws Exception {
        String text = "\uFEFF// note\r\n001  \t" + BT + "sub\\a.equ" + BT + "   // first\n1 " + BT + "sub/b.equ" + BT + "\r";
        var doc = IndexDocument.parse("index", text, false);
        assertEquals(2, doc.rows().size());
        assertEquals("sub\\a.equ", doc.rows().get(0).value());
        assertEquals(text.replace("sub/b.equ", "craft/锈剑.equ"), doc.edit(1, 1, "craft/锈剑.equ").applyTo(text));
        assertEquals(text.replace("001", "005"), doc.edit(0, 0, "005").applyTo(text));
        assertThrows(IOException.class, () -> doc.edit(1, 1, "../outside"));
        assertThrows(IOException.class, () -> doc.edit(1, 0, "2147483648"));
    }
    @Test void binaryListReadsFlattenedTokenPairsAndOnlyReplacesTheSelectedWord() throws Exception {
        String text = "#PVF_File\n2\t" + BT + "a\\\\x.equ" + BT + "\t2\t" + BT + "b.equ" + BT + "\t\n";
        var doc = IndexDocument.parse("index", text, true);
        assertEquals("a\\x.equ", doc.rows().getFirst().value());
        assertEquals(text.replace("b.equ", "p\\\\y.equ"), doc.edit(1, 1, "p\\y.equ").applyTo(text));
        assertThrows(IOException.class, () -> IndexDocument.parse("index", text + "@6(9)", true));
        assertThrows(IOException.class, () -> IndexDocument.parse("strings", text, true));
        assertThrows(IOException.class, () -> IndexDocument.parse("index", "[equipment]\n1 " + BT + "x" + BT, false));
        assertThrows(IOException.class, () -> IndexDocument.parse("index", "1 " + BT + "x" + BT + " 2 " + BT + "y" + BT, false));
    }
    @Test void localizationUsesFirstSeparatorAndRetainsLiteralSpacingAndDuplicateKeys() throws Exception {
        String text = "// key>comment\r\n name \t> 你好>世界 // literal \nname>old\r\nempty>\r\n";
        var doc = IndexDocument.parse("strings", text, false);
        assertEquals(" 你好>世界 // literal ", doc.rows().getFirst().value());
        assertEquals(text.replace("name>old", "name>新\\n译文"), doc.edit(1, 1, "新\\n译文").applyTo(text));
        assertEquals(text.replace(" name \t", " item \t"), doc.edit(0, 0, "item").applyTo(text));
        assertThrows(IOException.class, () -> doc.edit(0, 0, "//oops"));
        assertThrows(IOException.class, () -> doc.edit(0, 1, "two\nlines"));
        assertThrows(IOException.class, () -> IndexDocument.parse("strings", "[name]\ntext", false));
    }
    @Test void reservedMapChoiceDoesNotDisableNeighboringFileRows() throws Exception {
        String text = "50000 " + BT + "RANDOM - 特殊选图" + BT + "\n50018 " + BT + "town/arena.map" + BT;
        var doc = IndexDocument.parse("index", text, false);
        assertEquals(text.replace("特殊选图","联赛随机地图"),doc.edit(0,1,"RANDOM - 联赛随机地图").applyTo(text));
        assertEquals(text.replace("50000","50001"),doc.edit(0,0,"50001").applyTo(text));
        assertEquals(text.replace("town/arena.map", "test.map"), doc.edit(1, 1, "test.map").applyTo(text));
    }
    @Test void randomMapDescriptionsKeepTheirNativeStringBoundaries() throws Exception {
        String text = "50000 " + BT + "RANDOM - arena" + BT;
        var plain = IndexDocument.parse("index",text,false);
        assertThrows(IOException.class, () -> plain.edit(0,1,"RANDOM - A"+BT+"B"));
        assertThrows(IOException.class, () -> plain.edit(0,1,"RANDOM - A\u2028B"));
        assertThrows(IOException.class, () -> plain.edit(0,1,"RANDOM - "));
        var binary = IndexDocument.parse("index",text,true);
        String raw = binary.edit(0,1,"RANDOM - A"+BT+"B").applyTo(text);
        assertEquals("RANDOM - A"+BT+"B",IndexDocument.parse("index",raw,true).rows().getFirst().value());
    }

    @Test void routesOnlyRecognizedExtensions() {
        assertEquals("index", IndexDesignPanel.kind("npc/NPC.LST.JPN"));
        assertEquals("index", IndexDesignPanel.kind("equipment/equipment.lst.chi"));
        assertEquals("strings", IndexDesignPanel.kind("npc/npc.chn.str"));
        assertEquals("", IndexDesignPanel.kind("skills/list.lst.bak"));
        assertEquals("", IndexDesignPanel.kind("some/unknown.kor"));
        var preceding=LocaleIndexDesignPanel.region("worldmap/worldmap.jpn.lst");
        assertEquals("worldmap/worldmap.lst",preceding.base());
        assertEquals("jpn",preceding.locale());
        assertEquals("worldmap/worldmap.lst",LocaleIndexDesignPanel.region("worldmap/worldmap.lst.jpn").base());
        assertEquals("locale-index",ResourcePanelRegistry.forPath("npc/npc.jpn.lst",true));
        assertEquals("locale-index",ResourcePanelRegistry.forPath("itemshop/itemshop.lst.jpn",false));
    }
    @Test void inactiveBlockMappingsAndLegacyRangeCaptionStayOutsideEditableRows() throws Exception {
        String text="/*\r\n1 "+BT+"inactive.aic"+BT+"\r\n*/\r\n/ 05001~10000 : 怪物\r\n5001 "+BT+"active.aic"+BT;
        var doc=IndexDocument.parse("index",text,false);
        assertEquals(1,doc.rows().size());
        assertEquals(text.replace("5001 "+BT,"5002 "+BT),doc.edit(0,0,"5002").applyTo(text));
    }
    @Test void namedAndStructuredListsWriteOnlyTheOriginalNativeField() throws Exception {
        String pair="#PVF_File\n@7(83)\t2\t"+BT+"fire"+BT+"\t0\t\n";
        var names=NativeListPanel.read("skillname0.lst",pair,true);
        assertEquals(4,names.fieldCount());
        assertEquals(pair.replace("@7(83)",BT+"other"+BT),names.edit(0,0,"other").applyTo(pair));
        assertEquals(pair.replace("@7(83)","@7(73)"),names.edit(0,0,"@7(73)").applyTo(pair));
        String shop="#PVF_File\n1\t"+BT+"a.shp"+BT+"\t2\t"+BT+"b.shp"+BT+"\t"+BT+"label"+BT+"\t\n";
        var catalog=NativeListPanel.read("cashshop/cashshop.lst",shop,true);
        assertEquals(5,catalog.fieldCount());
        assertEquals(shop.replace("label","note"),catalog.edit(1,2,"note").applyTo(shop));
        var header="#PVF_File\n[list]\n";
        var seed=NativeListPanel.read("etc/globaltutorialinfo/characterlist.lst",header,true);
        assertEquals(header+BT+"swordman.etc"+BT+"\n",seed.edit(0,2,"swordman.etc").applyTo(header));
    }
    @Test void committingAFilteredCellUsesItsModelRowAndKeepsInvalidInputActive() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                String text = "10 " + BT + "one.equ" + BT + "\n20 " + BT + "two.equ" + BT;
                AtomicReference<ScriptEdit> result = new AtomicReference<>();
                var p = new IndexDesignPanel("index", (stamp, edit) -> { assertEquals(7, stamp); result.set(edit); }, false);
                p.install(p.parse(text), 7, true, "");
                var filter = (JTextField)find(p, "resource-filter");
                var table = (JTable)find(p, "resource-values");
                filter.setText("two");
                assertEquals(1, table.getRowCount());
                assertTrue(table.editCellAt(0, 1));
                var input = (JTextField)table.getEditorComponent();
                input.setText("../bad"); assertFalse(p.finishEditing()); assertTrue(table.isEditing()); assertNull(result.get());
                input.setText("three.equ"); assertTrue(p.finishEditing());
                assertEquals(text.replace("two", "three"), result.get().applyTo(text));
            } catch (Exception e) { throw new AssertionError(e); }
        });
    }
    private static Component find(Container parent, String name) {
        for (Component child : parent.getComponents()) {
            if (name.equals(child.getName())) return child;
            if (child instanceof Container container) {
                Component found = find(container, name);
                if (found != null) return found;
            }
        }
        return null;
    }
    private static final String BT = "\u0060";
}
