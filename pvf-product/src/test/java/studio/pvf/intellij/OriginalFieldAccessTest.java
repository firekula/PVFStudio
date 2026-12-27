package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class OriginalFieldAccessTest {
    @Test void equipmentSheetOffersCustomValuesInSourceOrderAlongsideTheTypedSchema() throws Exception {
        String text="17 // header\n[minimum level] 8\n[custom rates] 12 34 // keep\n[if]\n[nested] 41\n[/if]\n";
        var document=EquipmentDocument.parse(text,false).withNativeFields();
        var field=document.cells().stream().filter(c->c.label().contains("custom rates") && c.value().equals("34")).findFirst().orElseThrow();
        assertEquals(text.replace("12 34","12 39"),document.edit(document.cells().indexOf(field),"39").applyTo(text));
        assertTrue(document.cells().stream().anyMatch(c->c.label().contains("nested") && c.value().equals("41")));
        var header=document.cells().stream().filter(c->c.label().equals("文件头 / 1")).findFirst().orElseThrow();
        assertEquals(text.replace("17","18"),document.edit(document.cells().indexOf(header),"18").applyTo(text));
        assertEquals(1,document.cells().stream().filter(c->c.token().raw().equals("8")).count());
    }
    @Test void commentOnlyAndEmptyLanguagesHaveAnEditableSourceRange()throws Exception {
        var blank=LanguageSourceDocument.parse("",false,true);
        assertEquals("return 1;",blank.editStatement(blank.statements().getFirst(),"return 1;").applyTo(""));
        var text="// comment\r\nlocal num=4; // tail\r\n";
        var model=LanguageSourceDocument.parse(text,false,true);
        var tail=model.statements().getLast();
        assertEquals("文件注释",tail.role());
        assertEquals(text.replace("// tail","// next"),model.editStatement(tail,"// next").applyTo(text));
    }
    @Test void aBrokenTrailingTokenDoesNotPreventEditingAnEarlierIntactGroup() throws Exception {
        var panel=new NativeSectionsPanel((stamp,edit)->{},false);
        var doc=panel.parse("[good] 3\n[bad] \u0060unfinished");
        var token=doc.groups().getFirst().tokens().getFirst();
        assertEquals("[good] 4\n[bad] \u0060unfinished",doc.edit(token,"4").applyTo(doc.source().text()));
    }
}
