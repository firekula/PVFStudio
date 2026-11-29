package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import javax.swing.*;
import java.awt.Container;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class AttachmentStructureEditingTest {
    @Test void renamesOnlySelectedMatchingTagsAndKeepsCommentBoundaries() throws Exception {
        String source="<x q='>'>\r\n<!-- keep <x/> --> <x><x/></x><x/></x>";
        var doc=AttachmentDocument.parse("xml",source);
        var tags=doc.rows().stream().filter(r->r.label().equals("元素")).toList();
        int nested=doc.rows().indexOf(tags.get(1)), leaf=doc.rows().indexOf(tags.get(2));
        assertEquals(source.replace("<x><x/></x>","<y><x/></y>"), doc.edit(nested,"y").applyTo(source));
        assertEquals(source.replace("<x><x/></x>","<x><leaf/></x>"), doc.edit(leaf,"leaf").applyTo(source));
        assertThrows(java.io.IOException.class,()->doc.edit(nested,"x extra='1'"));
        var comment=doc.rows().stream().filter(r->r.label().equals("注释")).findFirst().orElseThrow();
        int i=doc.rows().indexOf(comment);
        assertEquals(source.replace(" keep <x/> ","OK"),doc.edit(i,"OK").applyTo(source));
        assertThrows(java.io.IOException.class,()->doc.edit(i,"invalid--comment"));
    }

    @Test void editsAttributeNamesAndLeavesQuotedValuesUntouched() throws Exception {
        String raw="<settings><option value='value' width = \"20\"/></settings>";
        assertEquals(raw.replace("width =","gridwidth ="),throughTable("test.xml",raw,3,1,"@gridwidth",true));
        assertEquals(raw,throughTable("test.xml",raw,3,1,"@value",false));
    }

    @Test void changesIndividualNativeLineEndingsAndAllowsFinalTerminator() throws Exception {
        String raw="alpha\r\nbeta\ngamma\rlast";
        assertEquals("alpha\rbeta\ngamma\rlast",throughTable("test.txt",raw,0,1,"CR",true));
        assertEquals("alpha\r\nbeta\r\ngamma\rlast",throughTable("test.txt",raw,1,1,"CRLF",true));
        assertEquals(raw+"\n",throughTable("test.txt",raw,3,1,"LF",true));
        assertEquals("alpha",throughTable("test.txt","alpha\r\n",0,1,"末行",true));
        assertEquals(raw,throughTable("test.txt",raw,1,1,"末行",false));
        assertEquals("a\n\nb",throughTable("test.txt","a\n\nb",0,1,"CR",false));
    }

    private static String throughTable(String path,String raw,int row,int col,String input,boolean accepted) throws Exception {
        var output=new AtomicReference<>(raw);
        SwingUtilities.invokeAndWait(()->{
            try {
                var panel=new AttachmentDesignPanel(path,(stamp,edit)->output.set(edit.applyTo(output.get())));
                panel.install(panel.parse(raw),9L,true,"");
                var table=table(panel);
                assertTrue(table.editCellAt(row,col),"field at "+row+","+col);
                ((JTextField)table.getEditorComponent()).setText(input);
                assertEquals(accepted,table.getCellEditor().stopCellEditing());
            } catch(java.io.IOException e) {throw new AssertionError(e);}
        });
        return output.get();
    }

    private static JTable table(Container parent) {
        for(var part:parent.getComponents()) {
            if(part instanceof JTable table) return table;
            if(part instanceof Container child) {
                JTable result=table(child);
                if(result!=null)return result;
            }
        }
        return null;
    }
}
