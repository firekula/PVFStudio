package studio.pvf.intellij;

import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
import studio.pvf.sceneedit.CashShopDocument;
import studio.pvf.sceneedit.SourceDocument;

class OriginalEmptyRecordsTest {
    @Test void emptyNativeFieldFollowsPvfHeaderAndComments() throws Exception {
        var p=new NativeSectionsPanel((v,e)->{},true);
        String header="#PVF_File\n// empty";
        var m=p.parse(header);
        assertEquals(header+"\n13\n",m.insert(m.groups().getFirst(),"13").applyTo(header));
    }
    @Test void multilineEditorRetainsMixedSeparatorsEvenOnNoOp() throws Exception {
        javax.swing.SwingUtilities.invokeAndWait(()->{
            String before="a\r\nb\nc\rd";var e=new FieldTextEditor();var t=new javax.swing.JTable(1,1);
            var scroll=(javax.swing.JScrollPane)e.getTableCellEditorComponent(t,before,true,0,0);
            assertEquals(before,e.getCellEditorValue());
            var area=(javax.swing.JTextArea)scroll.getViewport().getView();area.insert("x",2);
            assertEquals("a\rx\nb\nc\rd",e.getCellEditorValue());
            e.cancelCellEditing();
        });
    }
    @Test void regionalCashshopSeedsNationalItemAndRetainsComments() throws Exception {
        String text="// [national item]\r\n";
        String changed=CashShopDocument.parse(text,false).firstItem(true,10000,"3").applyTo(text);
        assertEquals(text+"[national item]\r\n10000 3 1 0 0 0 `` 0 0\r\n[/national item]\r\n",changed);
        var doc=CashShopDocument.parse(changed,false);
        assertEquals("national item",doc.rows().getFirst().section());
        assertEquals("3",doc.value(0,1));
    }
    @Test void localeIndexValidatesFirstPathAndPreservesTheHeader() throws Exception {
        String text="// locale list\r\n";
        var doc=IndexDocument.parse("locale-index",text,false);
        assertThrows(java.io.IOException.class,()->doc.firstMapping("12","../escape.equ"));
        String changed=doc.firstMapping("12","weapon/example.equ").applyTo(text);
        assertEquals(text+"12\t`weapon/example.equ`\r\n",changed);
        assertEquals("weapon/example.equ",IndexDocument.parse("locale-index",changed,false).rows().getFirst().value());
    }
    @Test void createGiftPreservesRootAndMakesMissingDatesEditable() throws Exception {
        String text="[create character gift]\r\n[/create character gift]";
        String changed=EventGiftSeed.add(SourceDocument.parse(text),true,"item","690000293").applyTo(text);
        var doc=SourceDocument.parse(changed);
        assertEquals("`common`",doc.sections("apply job").getFirst().values().getFirst().raw());
        assertEquals("690000293",doc.sections("item").getFirst().values().getFirst().raw());
        String dated=EventGiftSeed.add(doc,true,"new account event end time","2030-07-25 06:00:00").applyTo(changed);
        assertTrue(dated.indexOf("[new account event end time]")<dated.indexOf("[/apply job]"));
    }
}
