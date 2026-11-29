package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import javax.swing.*;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

class ScalarDataDesignPanelTest {
    private final String original = "// settings\r\n[int]\r\n`rankx` 25  `ranky` 19 // anchor\r\n[/int]\r\n"
            + "[float]\n`scale` -0.0\n[/float]\n[string]\n`title` `old title`\n[/string]";

    @Test void honorsResourcePathAndCompleteTypedSections() throws Exception {
        assertEquals("skill-data", ScalarDataDesignPanel.kind("data/skill/mage.sd"));
        assertEquals("ui-data", ScalarDataDesignPanel.kind("data/ui/jap replace/option.sd"));
        assertEquals("", ScalarDataDesignPanel.kind("data/extern.sd"));
        var model=ScalarDataDesignPanel.Scalars.parse(original,false);
        assertEquals(4,model.rows().size());
        assertEquals(original.replace("25 ","37 "),model.edit(0,2,"37").applyTo(original));
        assertEquals(original.replace("`ranky`","`anchory`"),model.edit(1,1,"anchory").applyTo(original));
        assertThrows(IOException.class,()->model.edit(1,1,"rankx"));
        assertThrows(IOException.class,()->model.edit(1,2,"2147483648"));
        assertThrows(IOException.class,()->model.edit(2,2,"NaN"));
        assertThrows(IOException.class,()->ScalarDataDesignPanel.Scalars.parse("[int] `a` 7",false));
        assertThrows(IOException.class,()->ScalarDataDesignPanel.Scalars.parse("[int] `a` [/int]",false));
        assertThrows(IOException.class,()->ScalarDataDesignPanel.Scalars.parse("[unknown] `a` 1 [/unknown]",false));
    }

    @Test void preservesBinaryTokenTypesAndEscapes() throws Exception {
        String binary="#PVF_File\n[float]\n`scale` 1.0f\n[/float]\n[string]\n`texture` `a\\\\b`\n[/string]";
        var model=ScalarDataDesignPanel.Scalars.parse(binary,true);
        assertEquals(binary.replace("1.0f","2.5f"),model.edit(0,2,"2.5").applyTo(binary));
        assertEquals("a\\b",model.rows().get(1).value());
        assertEquals(binary.replace("`a\\\\b`","`c\\\\d\\`e`"),model.edit(1,2,"c\\d`e").applyTo(binary));
        assertThrows(IOException.class,()->ScalarDataDesignPanel.Scalars.parse("[float] `key` 5 [/float]",true));
    }

    @Test void editsVisibleTableAndReportsInvalidEdits() throws Exception {
        SwingUtilities.invokeAndWait(()->{
            try {
                var result=new AtomicReference<String>();
                var panel=new ScalarDataDesignPanel("data/ui/newresult.sd",(v,e)->result.set(e.applyTo(original)),false);
                panel.install(panel.parse(original),3,true,"");
                var table=panel.values();
                assertEquals("resource-values",table.getName());
                assertTrue(table.editCellAt(0,2));
                JTextField field=(JTextField)table.getEditorComponent(); field.setText("3.5");
                assertFalse(panel.finishEditing());assertNull(result.get());
                field.setText("40");field.postActionEvent();
                assertEquals(original.replace("25 ","40 "),result.get());
            } catch (IOException ex) {throw new AssertionError(ex);}
        });
    }
}
