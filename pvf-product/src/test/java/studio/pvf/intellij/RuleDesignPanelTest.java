package studio.pvf.intellij;

import org.junit.jupiter.api.Test;
import javax.swing.*;
import java.awt.Component;
import java.awt.Container;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

final class RuleDesignPanelTest {
    @Test void savesActiveCellRejectsInvalidInputAndAcceptsUndoSnapshot() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            String source = "[gold limit from level]\n1 100000\n2 200000\n[/gold limit from level]";
            var saved = new AtomicReference<>(source);
            var panel = RuleDesignPanel.create("etc/goldlimitbylevel.etc", (stamp, edit) -> {
                assertEquals(12L, stamp);
                saved.set(edit.applyTo(saved.get()));
            });
            try {
                panel.install(panel.parse(source), 12, true, "");
                JTable table = findTable(panel);
                assertTrue(table.editCellAt(0, 1));
                var input = (JTextField)table.getEditorComponent();
                input.setText("-1");
                assertFalse(panel.finishEditing());
                assertTrue(table.isEditing());
                assertEquals(source, saved.get());
                input.setText("123456");
                assertTrue(panel.finishEditing());
                assertEquals(source.replace("100000", "123456"), saved.get());
                panel.install(panel.parse(saved.get()), 13, true, "");
                assertEquals("123456", table.getValueAt(0, 1).toString());
                panel.install(panel.parse(source), 14, true, "");
                assertEquals("100000", table.getValueAt(0, 1).toString());
            } catch (Exception e) {
                throw new AssertionError(e);
            }
        });
    }

    @Test void routesOnlyKnownVirtualPaths() {
        assertEquals("gold-cap", RuleDesignPanel.kind("ETC\\GOLDLIMITBYLEVEL.ETC"));
        assertEquals("skill-points", RuleDesignPanel.kind("etc/sptable.etc"));
        assertEquals("", RuleDesignPanel.kind("sample/goldlimitbylevel.etc"));
    }

    private static JTable findTable(Container parent) {
        for (Component child : parent.getComponents()) {
            if (child instanceof JTable table && "resource-values".equals(table.getName())) return table;
            if (child instanceof Container container) {
                JTable found = findTable(container);
                if (found != null) return found;
            }
        }
        return null;
    }
}
