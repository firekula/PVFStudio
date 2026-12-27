package studio.pvf.intellij;

import javax.swing.*;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EquipmentDesignPanelTest {
    @Test void editsOnlySelectedNativeValueAndLeavesConditionBodiesAndOpaqueFieldsAlone() throws Exception {
        String text = "[minimum level] 15 // original\r\n[equipment type] `[weapon]` 22\n"
                + "[equipment physical attack] +108 +96\r\n[icon] `Item/Sword.img` 4\r\n"
                + "[unknown] @9(72)\r\n[if]\n[minimum level] 30\n[/if]\n";
        var model = EquipmentDocument.parse(text, false);
        assertFalse(model.avatar());
        assertEquals(1, model.cells().stream().filter(c -> c.label().equals("需求等级")).count());
        assertEquals(text.replace("15", "18"), model.edit(0, "18").applyTo(text));
        int attack = cell(model, "+96");
        assertEquals(text.replace("+96", "+99"), model.edit(attack, "+99").applyTo(text));
        assertThrows(IOException.class, () -> model.edit(0, "-3"));
        assertThrows(IOException.class, () -> model.edit(cell(model, "Item/Sword.img"), "../x"));
        assertTrue(model.unhandled().contains("unknown"));
    }
    @Test void avatarDistinguishesLayerIncludesAndThreePartSelectableAbilities() throws Exception {
        String text = "[equipment type] `[waist avatar]` 0\n[usable job]\n`[fighter]`\n[/usable job]\n"
                + "[variation] 8 2\n[layer variation] 1950 `belt_c`\n<include> `equipment/fighter.lay`\n"
                + "[avatar select ability]\n`[FIRE]` `+` 25\n`[WATER]` `+` 30\n[/avatar select ability]";
        var model = EquipmentDocument.parse(text, false);
        assertTrue(model.avatar());
        assertEquals(text.replace("1950", "1700"), model.edit(cell(model,"1950"), "1700").applyTo(text));
        assertEquals(text.replace("belt_c", "belt_d"), model.edit(cell(model,"belt_c"), "belt_d").applyTo(text));
        assertEquals(text.replace("30", "35"), model.edit(cell(model,"30"), "35").applyTo(text));
        assertEquals(text.replace("[fighter]", "[gunner]"),
                model.edit(cell(model,"[fighter]"), "[gunner]").applyTo(text));
    }
    @Test void refusesGuessingShapesAndKeepsBoundStringReferencesDistinctFromLiteralNames() throws Exception {
        String text = "#PVF_File\n[equipment type] `[weapon]` 0\n[icon] `dir\\\\x.img` 4\n"
                + "[unknown] @12(3)\n[minimum level] 5 @10(3)\n[name] @9(4)";
        var model = EquipmentDocument.parse(text, true);
        assertEquals(text.replace("dir\\\\x.img","other\\\\y.img"),
                model.edit(cell(model,"dir\\x.img"), "other\\y.img").applyTo(text));
        assertTrue(model.unhandled().contains("name"));
        assertTrue(model.unhandled().contains("minimum level"));
        assertThrows(IOException.class, () -> EquipmentDocument.parse("[if]\n[minimum level] 5", false));
    }
    @Test void actualCellCommitAndInvalidInput() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            try {
                var saved = new AtomicReference<String>();
                String text = "[minimum level] 15\n[equipment type] `[weapon]` 0";
                var p = new EquipmentDesignPanel("equipment/sword.equ",(stamp,edit)->saved.set(edit.applyTo(text)),false);
                p.install(p.parse(text), 2, true, "");
                JTable grid = p.values();
                assertTrue(grid.editCellAt(0,2));
                var options=(JComboBox<?>)grid.getEditorComponent();assertTrue(options.isEditable());
                var editor=(JTextField)options.getEditor().getEditorComponent();
                editor.setText("-2"); assertFalse(p.finishEditing()); assertNull(saved.get());
                editor.setText("19"); assertTrue(p.finishEditing()); assertEquals(text.replace("15","19"),saved.get());
            } catch (Exception e) { throw new AssertionError(e); }
        });
    }
    private static int cell(ScriptPropertyDocument model, String value) {
        for (int i=0;i<model.cells().size();i++) if (model.cells().get(i).value().equals(value)) return i;
        throw new AssertionError(value);
    }
}
