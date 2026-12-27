package studio.pvf.intellij;

import javax.swing.*;
import java.awt.Container;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import static studio.pvf.intellij.TabWorkbenchSmoke.*;

/** Enumerates visible, writable controls of a real desktop window so an independent verifier can choose a native field. */
final class CorpusPanelInspection {
    static void inspect(Path archive, Path output, Path requests) throws Exception {
        if (Boolean.getBoolean("pvf.smoke.inspectEveryEntry")) {
            inspectEveryEntry(archive,output,requests);
            return;
        }
        var frame = ResourceDesignSmoke.open(archive,output.resolve("inspection-workspace"));
        var base64 = Base64.getEncoder();
        try (var writer = Files.newBufferedWriter(output.resolve("visible-cells.tsv"),StandardCharsets.UTF_8)) {
            for (String line : Files.readAllLines(requests, StandardCharsets.UTF_8)) {
                var c = ResourceDesignSmoke.Case.read(line);
                ResourceDesignSmoke.openTree(frame,c);
                await(() -> button(frame,"打开 PVF…").isEnabled());
                long until = System.nanoTime() + 1_400_000_000L;
                List<List<String>> cells = List.of();
                while (cells.isEmpty() && System.nanoTime()<until) {
                    cells=edt(()->visible(frame,c));
                    if(cells.isEmpty())Thread.sleep(35);
                }
                if (cells.isEmpty()) {
                    String diagnostic = edt(()-> {
                        var current = components(frame,EditorTabs.class).getFirst().getSelectedComponent();
                        return current instanceof Container tab ? components(tab,JLabel.class).stream()
                                .filter(JComponent::isShowing).map(JLabel::getText).filter(Objects::nonNull)
                                .filter(s->!s.isBlank()).limit(10).reduce((a,b)->a+" / "+b).orElse("") : "";
                    });
                    cells=List.of(List.of("-1","-1","",diagnostic));
                }
                for(var cell:cells) {
                    writer.write(String.join("\t",c.panel(),c.path(),c.view(),cell.get(0),cell.get(1),
                            base64.encodeToString(cell.get(2).getBytes(StandardCharsets.UTF_8)),
                            base64.encodeToString(cell.get(3).getBytes(StandardCharsets.UTF_8))));
                    writer.newLine();
                }
                writer.flush();
            }
        } finally { ResourceDesignSmoke.close(frame); }
    }
    /** Traverse the actual file tree with a bounded number of open editors, including very large indices. */
    private static void inspectEveryEntry(Path archive, Path output, Path requests) throws Exception {
        var frame = ResourceDesignSmoke.open(archive, output.resolve("inspection-workspace"));
        try (var writer = Files.newBufferedWriter(output.resolve("opened-resources.tsv"), StandardCharsets.UTF_8)) {
            writer.write("path\tpanel\tcontrol\trows\tfield\n");
            for (String line : Files.readAllLines(requests, StandardCharsets.UTF_8)) {
                var request = ResourceDesignSmoke.Case.read(line);
                ResourceDesignSmoke.openTree(frame, request);
                await(() -> button(frame, "打开 PVF…").isEnabled());
                long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
                String result;
                do {
                    result = edt(() -> firstWritableControl(frame, request.path()));
                    if (result != null) break;
                    Thread.sleep(40);
                } while (System.nanoTime() < until);
                writer.write(request.path() + "\t" + (result == null ? "MISSING\t\t0\t" : result) + "\n");
                writer.flush();
                edt(() -> {
                    frame.getRootPane().getActionMap().get("pvf-tab-close").actionPerformed(
                            new java.awt.event.ActionEvent(frame, 0, "close"));
                    return null;
                });
            }
        } finally { ResourceDesignSmoke.close(frame); }
    }

    private static String firstWritableControl(PvfStudioFrame frame, String path) {
        var tabs = components(frame, EditorTabs.class).getFirst();
        if (tabs.getSelectedIndex() < 0 || !tabs.getToolTipTextAt(tabs.getSelectedIndex()).startsWith(path + " [")
                || !(tabs.getSelectedComponent() instanceof VisualEditorSurface surface)
                || !(surface.visual() instanceof ResourceDesignPanel<?> panel) || !panel.isShowing()) return null;
        for (JTable table : components(panel, JTable.class)) {
            if (!table.isShowing() || !table.isEnabled()) continue;
            for (int row = 0; row < Math.min(table.getRowCount(), 50); row++) {
                for (int col = 0; col < table.getColumnCount(); col++) {
                    if (table.isCellEditable(row, col))
                        return panel.getName() + "\t" + table.getName() + "\t" + table.getRowCount() + "\t" + table.getColumnName(col);
                }
            }
        }
        return null;
    }
    private static List<List<String>> visible(PvfStudioFrame frame,ResourceDesignSmoke.Case c) {
        var tabs=components(frame,EditorTabs.class).getFirst();
        int index=tabs.getSelectedIndex();
        if(index<0 || !String.valueOf(tabs.getToolTipTextAt(index)).startsWith(c.path()+" ["))return List.of();
        if(c.scene()) {
            var control=ResourceDesignSmoke.sceneControl(frame,c);
            return control==null?List.of():List.of(List.of("0","0",control.getName(),ResourceDesignSmoke.sceneValue(control)));
        }
        var table=ResourceDesignSmoke.visibleTable(frame,c);
        if(table==null)return List.of();
        var found=new ArrayList<List<String>>();
        for(int r=0;r<Math.min(table.getRowCount(),45);r++)for(int col=0;col<table.getColumnCount();col++){
            if(table.isCellEditable(r,col))found.add(List.of(String.valueOf(r),String.valueOf(col),
                    table.getColumnName(col),String.valueOf(table.getValueAt(r,col))));
        }
        return found;
    }
}
