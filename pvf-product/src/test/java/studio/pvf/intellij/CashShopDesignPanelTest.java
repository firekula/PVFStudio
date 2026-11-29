package studio.pvf.intellij;

import java.awt.Component;
import java.awt.Container;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CashShopDesignPanelTest {
    @Test void displaysDuplicateRowsAndCommitsActiveQuantityBeforeSaving() throws Exception {
        var source = new AtomicReference<>("[item]\n100001 7274 1 0 0 100 `ticket` 0 0\n100001 7274 3 0 0 280 `pack` 0 1\n[/item]");
        SwingUtilities.invokeAndWait(() -> {
            var panel = CashShopDesignPanel.create("etc/newcashshop.etc", (version, edit) -> {
                assertEquals(7L, version);
                source.set(edit.applyTo(source.get()));
            }, false);
            try {
                panel.install(panel.parse(source.get()), 7, true, "");
                var table = (JTable)find(panel, "resource-values");
                assertNotNull(table);
                assertEquals(2, table.getRowCount());
                assertNotEquals(table.getValueAt(0, 6), table.getValueAt(1, 6));
                assertTrue(table.editCellAt(0, 3));
                ((JTextField)table.getEditorComponent()).setText("no");
                assertFalse(panel.finishEditing());
                var shelves = (JComboBox<?>)find(panel, "cashshop-shelves");
                shelves.setSelectedIndex(1);
                assertEquals(0,shelves.getSelectedIndex());
                assertTrue(table.isEditing());
                var details = (JTable)find(panel, "cashshop-native-fields");
                assertFalse(details.editCellAt(0,2));
                assertTrue(table.isEditing());
                ((JTextField)table.getEditorComponent()).setText("2");
                assertTrue(panel.finishEditing());
                assertTrue(source.get().contains("7274 2 0 0 100"));
                panel.install(panel.parse(source.get()), 8, true, "");
                assertEquals("2", table.getValueAt(0, 3));
                assertNotNull(find(panel, "cashshop-native-fields"));
            } catch (Exception e) { throw new AssertionError(e); }
        });
    }

    private static Component find(Container root, String name) {
        for (var child : root.getComponents()) {
            if (name.equals(child.getName())) return child;
            if (child instanceof Container container) {
                var result = find(container, name);
                if (result != null) return result;
            }
        }
        return null;
    }
}
