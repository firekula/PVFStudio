package studio.pvf.intellij;

import javax.swing.*;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;
import java.awt.Container;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static studio.pvf.intellij.TabWorkbenchSmoke.*;

/** Edits synthetic PVFs through visible production widgets and reopens both drafts and the export. */
final class ResourceDesignSmoke {
    record Case(String panel, String path, String rowSelector, int col, String before, String after, String view) {
        static Case read(String line) {
            String[] fields = line.split("\\t", -1);
            if (fields.length < 6 || fields.length > 7) throw new IllegalArgumentException("Invalid resource panel case: " + line);
            return new Case(fields[0], fields[1], fields[2], Integer.parseInt(fields[3]), fields[4], fields[5],
                    fields.length == 7 ? fields[6] : "");
        }
        int rowIn(JTable table) {
            if (!rowSelector.startsWith("@")) return Integer.parseInt(rowSelector);
            String fieldName = rowSelector.substring(1);
            for (int i = 0; i < table.getRowCount(); i++)
                if (fieldName.equals(table.getValueAt(i, 1))) return i;
            return -1;
        }
        boolean scene() { return !nativeSection() && (panel.equals("map") || panel.equals("dungeon")); }
        boolean nativeSection() { return view.startsWith("原生区段 "); }
    }

    static void run(Path source, Path output) throws Exception {
        var casesFile = Path.of(System.getProperty("pvf.smoke.resourceDesignCases"));
        if (Boolean.getBoolean("pvf.smoke.inspectResourceFields")) {
            CorpusPanelInspection.inspect(source, output, casesFile);
            return;
        }
        List<Case> cases = Files.readAllLines(casesFile, StandardCharsets.UTF_8).stream().map(Case::read).toList();
        check(!cases.isEmpty(), "No resource panel cases supplied");
        Path drafts = output.resolve("source-drafts");
        Path exported = output.resolve("edited.pvf");
        List<String> original = new ArrayList<>(), saved = new ArrayList<>(), reopened = new ArrayList<>();
        boolean checkHistory=Boolean.getBoolean("pvf.smoke.resourceDesignUndo");
        List<String> history=new ArrayList<>(),fieldNames=new ArrayList<>();
        boolean collect=Boolean.getBoolean("pvf.smoke.collectResourceFailures");
        List<Case> accepted=new ArrayList<>();
        var failures=new ArrayList<String>();
        PvfStudioFrame frame = open(source, drafts);
        try {
            for (Case row : cases) {
                try {
                    var oneHistory=new ArrayList<String>();
                    editCase(frame,row,checkHistory,!collect && accepted.isEmpty(),oneHistory,collect);
                    original.add(row.before);history.addAll(oneHistory);accepted.add(row);
                } catch(Exception | AssertionError error) {
                    if(!collect)throw error;
                    failures.add(String.join("\t",row.panel,row.path,row.view,String.valueOf(error).replace('\n',' ').replace('\t',' ')));
                    Files.write(output.resolve("resource-design-failures.tsv"),failures,StandardCharsets.UTF_8);
                    var rejectedFrame=frame;
                    edt(()->{for(var table:components(rejectedFrame,JTable.class))if(table.isEditing())table.getCellEditor().cancelCellEditing();return null;});
                    close(frame);
                    frame=open(source,drafts);
                }
            }
        } finally {
            close(frame);
        }
        cases=accepted;
        PvfStudioFrame draftFrame = open(source, drafts);
        try {
            for (Case row : cases) saved.add(readChanged(draftFrame, row, "recovered draft"));
            export(draftFrame, exported);
        } finally {
            close(draftFrame);
        }

        PvfStudioFrame outputFrame = open(exported, output.resolve("independent-output-drafts"));
        try {
            Path images = Files.createDirectory(output.resolve("reopened-panels"));
            for (int i = 0; i < cases.size(); i++) {
                Case row = cases.get(i);
                reopened.add(readChanged(outputFrame, row, "reopened export"));
                Path image = images.resolve("%02d-%s.png".formatted(i + 1, row.panel));
                edt(() -> {
                    if (!row.scene()) {
                        JTable table = visibleTable(outputFrame, row);
                        int at=row.rowIn(table);
                        String label=table.getColumnName(row.col);
                        for(int col=0;col<row.col;col++){
                            String heading=table.getColumnName(col);
                            if(heading.equals("字段") || heading.equals("原生字段") || heading.equals("序号") || heading.equals("记录"))
                                label=String.valueOf(table.getValueAt(at,col))+" / "+label;
                        }
                        fieldNames.add(label.replace('\t',' ').replace('\r',' ').replace('\n',' '));
                        table.changeSelection(at, row.col, false, false);
                        table.scrollRectToVisible(table.getCellRect(row.rowIn(table), row.col, true));
                    }
                    if(row.scene())fieldNames.add(sceneControl(outputFrame,row).getName());
                    screenshot(outputFrame, image);
                    return null;
                });
            }
        } finally {
            close(outputFrame);
        }
        List<String> report = new ArrayList<>();
        for (int i = 0; i < cases.size(); i++) {
            Case row = cases.get(i);
            report.add(String.join("\t", row.panel, row.path, original.get(i), saved.get(i), reopened.get(i)));
        }
        Files.write(output.resolve("resource-design-reopened.tsv"), report, StandardCharsets.UTF_8);
        Files.write(output.resolve("resource-design-fields.tsv"),fieldNames,StandardCharsets.UTF_8);
        if(checkHistory)Files.write(output.resolve("resource-design-history.tsv"),history,StandardCharsets.UTF_8);
    }

    static void editCase(PvfStudioFrame frame,Case row,boolean checkHistory,boolean first,List<String> history,boolean collect)throws Exception {
        if (row.scene()) {
            JComponent control = enterScene(frame, row);
            String before = edt(() -> sceneValue(control));
            check(row.before.equals(before), row.path + " initial scene value: " + before);
            edt(() -> {
                if (control instanceof JTextField field) {
                    field.setText(row.after);
                    button(frame, "应用属性").doClick();
                } else ((JCheckBox) control).doClick();
                return null;
            });
            await(() -> row.after.equals(sceneValue(sceneControl(frame, row))));
            if(checkHistory)history.add(checkHistory(frame,row));
            edt(() -> { button(frame, "保存草稿").doClick(); return null; });
            await(() -> button(frame, "打开 PVF…").isEnabled());
            return;
        }
        JTable table = enter(frame, row);
        String before = edt(() -> value(table, row));
        check(row.before.equals(before), row.path + " initial cell value: " + before);
        if(row.panel.equals("rar")&&row.view.startsWith("RAR ")){
            StaticAttachmentSmoke.edit(frame,table,row);
            await(()->row.after.equals(observed(frame,row)));
            if(checkHistory)history.add(checkHistory(frame,row));
            edt(()->{button(frame,"保存草稿").doClick();return null;});
            await(()->button(frame,"打开 PVF…").isEnabled());return;
        }
        if(row.panel.equals("animation")&&row.view.startsWith("帧操作 ")){
            String[] action=row.view.split(" ");
            int selected=Integer.parseInt(action[2]);
            edt(()->{
                table.setRowSelectionInterval(selected,selected);
                var button=button(frame,action[1]);
                check(button.isEnabled(),"Frame command disabled: "+action[1]);button.doClick();return null;
            });
            await(()->row.after.equals(observed(frame,row)));
            if(checkHistory)history.add(checkHistory(frame,row));
            edt(()->{button(frame,"保存草稿").doClick();return null;});
            await(()->button(frame,"打开 PVF…").isEnabled());
            return;
        }
        edt(() -> {
            check(table.editCellAt(row.rowIn(table), row.col), "Uneditable cell in " + row.path);
            var control=table.getEditorComponent();
            if(control instanceof JComboBox<?> choices && choices.isEditable())control=choices.getEditor().getEditorComponent();
            check(control instanceof JTextField, "Expected an editable text or choice cell in " + row.path);
            var input = (JTextField) control;
            input.requestFocusInWindow();
            input.setText(row.after);
            if (first) {
                // The save action must commit an active cell even when the user hasn't pressed Enter.
                check(table.isEditing(), "No pending cell to exercise Save");
                button(frame, "保存草稿").doClick();
            } else {
                // JTextField's Enter action calls postActionEvent() on the global focus owner.
                // Send the same event to this actual cell editor without relying on OS focus timing.
                input.postActionEvent();
                if (collect && table.isEditing()) throw new AssertionError("字段拒绝输入 " + row.path);
            }
            return null;
        });
        try {
            await(() -> !table.isEditing() && button(frame, "打开 PVF…").isEnabled());
        } catch (AssertionError failure) {
            throw new AssertionError("Cell editor did not commit " + row.path + " / " + row.panel + " "
                    + edt(() -> "editing=" + table.isEditing() + " value=" + value(table, row)), failure);
        }
        if(checkHistory)history.add(checkHistory(frame,row));
        if (checkHistory || !first) {
            edt(() -> { button(frame, "保存草稿").doClick(); return null; });
            await(() -> button(frame, "打开 PVF…").isEnabled());
        }
    }

    private static String observed(PvfStudioFrame frame,Case row) {
        if(row.scene())return sceneValue(sceneControl(frame,row));
        JTable table=visibleTable(frame,row);
        return table==null?null:value(table,row);
    }
    private static String checkHistory(PvfStudioFrame frame,Case row)throws Exception{
        List<String> states=new ArrayList<>(List.of(row.panel,row.path));
        await(()->row.after.equals(observed(frame,row)));
        for(boolean redo:List.of(false,true)) {
            String command=redo?"重做":"撤销", expected=redo?row.after:row.before;
            if(row.nativeSection() && edt(()->{
                var tab=(Container)components(frame,EditorTabs.class).getFirst().getSelectedComponent();
                return components(tab,JButton.class).stream().anyMatch(b->"专用面板".equals(b.getText()) && b.isShowing());
            })){
                // Exercise history from the purpose-specific view, then inspect its unrecognized native section again.
                edt(()->{
                    var tab=(Container)components(frame,EditorTabs.class).getFirst().getSelectedComponent();
                    button(tab,"专用面板").doClick();return null;
                });
                await(()->{
                    var tab=(Container)components(frame,EditorTabs.class).getFirst().getSelectedComponent();
                    return components(tab,JButton.class).stream().anyMatch(b->"resource-native-fields".equals(b.getName()) && "原生区段".equals(b.getText()) && b.isShowing());
                });
            }
            try{
                // Opening the ordinary Edit menu refreshes UndoManager availability after each completed command.
                edt(()->{((JMenu)button(frame,"编辑(E)")).doClick(0);return null;});
                await(()->button(frame,command).isEnabled());
                edt(()->{button(frame,command).doClick(0);MenuSelectionManager.defaultManager().clearSelectedPath();return null;});
                await(()->expected.equals(observed(frame,row)));
            }catch(AssertionError ex){
                throw new AssertionError(row.path+" / "+row.view+" "+command+" expected "+expected+", read "+edt(()->observed(frame,row)),ex);
            }
            states.add(edt(()->observed(frame,row)));
        }
        return String.join("\t",states);
    }

    private static String readChanged(PvfStudioFrame frame, Case row, String stage) throws Exception {
        String result;
        if (row.scene()) {
            JComponent control = enterScene(frame, row);
            result = edt(() -> sceneValue(control));
        } else {
            JTable table = enter(frame, row);
            result = edt(() -> value(table, row));
        }
        check(row.after.equals(result), row.path + " " + stage + ": expected " + row.after + ", got " + result);
        return result;
    }

    private static String value(JTable table, Case row) {
        return String.valueOf(table.getValueAt(row.rowIn(table), row.col));
    }

    static PvfStudioFrame open(Path path, Path drafts) throws Exception {
        PvfStudioFrame frame = edt(() -> {
            var window = new PvfStudioFrame(drafts, false);
            window.setSize(1100, 780);
            if(Boolean.getBoolean("pvf.smoke.offscreen")){
                window.setAutoRequestFocus(false);
                window.setLocation(-4800,0);
            }
            window.setVisible(true);
            window.openArchive(path);
            return window;
        });
        await(() -> button(frame, "打开 PVF…").isEnabled() && components(frame, JTree.class).getFirst().getRowCount() > 1);
        return frame;
    }

    static void close(PvfStudioFrame frame) throws Exception {
        edt(() -> {
            respond("放弃未保存编辑");
            frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING));
            return null;
        });
        await(() -> !frame.isDisplayable());
    }

    static void openTree(PvfStudioFrame frame, Case row) throws Exception {
        edt(() -> {
            JTree tree = components(frame, JTree.class).getFirst();
            var node = (DefaultMutableTreeNode) tree.getModel().getRoot();
            for (String part : row.path.split("/")) {
                tree.expandPath(new TreePath(node.getPath()));
                DefaultMutableTreeNode next = null;
                for (int i = 0; i < node.getChildCount(); i++) {
                    var child = (DefaultMutableTreeNode) node.getChildAt(i);
                    if (part.equals(child.toString())) { next = child; break; }
                }
                check(next != null, "Missing tree entry: " + row.path + " / " + part);
                node = next;
            }
            TreePath target = new TreePath(node.getPath());
            tree.setSelectionPath(target);
            tree.scrollPathToVisible(target);
            KeyStroke enter = KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0);
            tree.getActionMap().get(tree.getInputMap().get(enter)).actionPerformed(new ActionEvent(tree, 0, "open"));
            return null;
        });
    }

    private static JTable enter(PvfStudioFrame frame, Case row) throws Exception {
        if(row.panel.equals("string-table") && row.view.startsWith("名称引用 ")){
            String[] parts=row.view.split(" ");
            int sourceRow=Integer.parseInt(parts[2]);
            JTable names=enterPanel(frame,NativeListPanel.kind(parts[1]),parts[1],sourceRow);
            edt(()->{
                check(names.getValueAt(sourceRow,0).equals("@7("+parts[3]+")"),"Expected the original undecodable name's slot reference");
                names.setRowSelectionInterval(sourceRow,sourceRow);
                var action=button(frame,"查看原始槽位");
                check(action.isEnabled(),"Original slot navigation is disabled");action.doClick();return null;
            });
        }else openTree(frame, row);
        try {
            await(() -> button(frame, "打开 PVF…").isEnabled() && visibleTable(frame, row) != null);
        } catch (AssertionError failure) {
            throw new AssertionError("File tree did not produce a visible " + row.panel + " table for " + row.path, failure);
        }
        return edt(() -> visibleTable(frame, row));
    }
    static JTable enterPanel(PvfStudioFrame frame,String panel,String path,int requiredRow)throws Exception{
        return enter(frame,new Case(panel,path,Integer.toString(requiredRow),0,"","",""));
    }

    private static JComponent enterScene(PvfStudioFrame frame, Case row) throws Exception {
        openTree(frame, row);
        try {
            await(() -> button(frame, "打开 PVF…").isEnabled() && sceneControl(frame, row) != null);
        } catch (AssertionError timeout) {
            throw new AssertionError("Missing editable scene control in " + row.path, timeout);
        }
        return edt(() -> sceneControl(frame, row));
    }

    static JComponent sceneControl(PvfStudioFrame frame, Case row) {
        var tabs = components(frame, EditorTabs.class).getFirst();
        if (!(tabs.getSelectedComponent() instanceof VisualEditorSurface surface)) return null;
        boolean map = row.panel.equals("map");
        var panel = surface.visual();
        if (map ? !(panel instanceof MapEditorPanel) : !(panel instanceof DungeonEditorPanel)) return null;
        if (!panel.isShowing()) button(surface, "设计").doClick();
        for (var inspector : components(panel, JTabbedPane.class)) {
            int index = inspector.indexOfTab(map ? "对象" : "起终点");
            if (index >= 0 && index != inspector.getSelectedIndex()) inspector.setSelectedIndex(index);
        }
        String name = map ? "map-prop-x" : "dgn-boss";
        if(map)for(var list:components(panel,JList.class)){
            if(!"map-object-list".equals(list.getName()))continue;
            for(int i=0;i<list.getModel().getSize();i++){
                if(list.getSelectedIndex()!=i)list.setSelectedIndex(i);
                if(components(panel,JTextField.class).stream().anyMatch(f->name.equals(f.getName()) && f.isShowing() && f.isEditable()))break;
            }
        }
        return components(panel, JComponent.class).stream()
                .filter(c -> name.equals(c.getName()) && c.isShowing() && c.isEnabled()).findFirst().orElse(null);
    }

    static String sceneValue(JComponent control) {
        if (control instanceof JTextField field) return field.getText();
        if (control instanceof JCheckBox box) return Boolean.toString(box.isSelected());
        return "";
    }

    static JTable visibleTable(PvfStudioFrame frame, Case expected) {
        var tabs = components(frame, EditorTabs.class).getFirst();
        if (!(tabs.getSelectedComponent() instanceof Container tab)) return null;
        if(expected.nativeSection()){
            var nativePanel=components(tab,NativeSectionsPanel.class).stream().filter(JComponent::isShowing).findFirst();
            if(nativePanel.isEmpty()) {
                for(JButton b:components(tab,JButton.class))
                    if("resource-native-fields".equals(b.getName())&&b.getText().equals("原生区段")){b.doClick();break;}
                return null;
            }
            String group=expected.view.substring("原生区段 ".length());
            for(var list:components(nativePanel.get(),JList.class)){
                var items=list.getModel();
                for(int i=0;i<items.getSize();i++)if(items.getElementAt(i).toString().equals(group)){
                    if(i!=list.getSelectedIndex())list.setSelectedIndex(i);
                    break;
                }
                if(list.getSelectedValue()==null||!group.equals(list.getSelectedValue().toString()))return null;
            }
        }
        if (!expected.view.isEmpty() && !expected.panel.equals("character"))
            for (var views : components(tab, JTabbedPane.class)) {
                if (!"attachment-inspection-view".equals(views.getName()) && !expected.view.equals("其他原生字段")) continue;
                int page=views.indexOfTab(expected.view);
                if(page>=0 && page!=views.getSelectedIndex())views.setSelectedIndex(page);
            }
        for (JPanel panel : components(tab, JPanel.class)) {
            if (!("resource-design-" + (expected.nativeSection()?"native-fields":expected.panel)).equals(panel.getName())) continue;
            int requestedSlot=-1;
            if(expected.panel.equals("string-table") && expected.view.startsWith("名称引用 "))
                requestedSlot=Integer.parseInt(expected.view.split(" ")[3]);
            if(expected.panel.equals("string-table") && expected.view.startsWith("槽位 ")){
                requestedSlot=Integer.parseInt(expected.view.substring(3).trim());
                var spinner=components(panel,JSpinner.class).stream().filter(s->"binary-slot-index".equals(s.getName())).findFirst().orElseThrow();
                if(((Number)spinner.getValue()).intValue()!=requestedSlot){
                    spinner.setValue(requestedSlot);button(panel,"定位").doClick();return null;
                }
            }
            if (!expected.view.isEmpty() && expected.panel.equals("character")) {
                var views = components(panel, JComboBox.class).stream()
                        .filter(combo -> "actor-role-view".equals(combo.getName())).findFirst();
                if (views.isEmpty()) continue;
                if (!expected.view.equals(views.get().getSelectedItem())) views.get().setSelectedItem(expected.view);
            }
            if(!expected.view.isBlank() && (expected.panel.startsWith("catalog-") || expected.panel.startsWith("etc-"))) {
                for(var combo:components(panel,JComboBox.class)){
                    if(!"catalog-rule-record".equals(combo.getName()) && !"etc-purpose-section".equals(combo.getName()))continue;
                    int i=0;
                    while(i<combo.getItemCount() && !expected.view.equals(String.valueOf(combo.getItemAt(i))))i++;
                    if(i==combo.getItemCount())return null;
                    if(i!=combo.getSelectedIndex())combo.setSelectedIndex(i);
                }
            }
            for (JTable table : components(panel, JTable.class)) {
                String expectedTable=expected.view().startsWith("控件 ")?expected.view().substring(3):"resource-values";
                if(expectedTable.equals("animation-global-fields")){
                    for(var option:components(panel,JCheckBox.class))
                        if("animation-global-fields".equals(option.getName()) && !option.isSelected())option.doClick();
                    expectedTable="animation-frame-fields";
                }
                if (!expectedTable.equals(table.getName()) || !table.isShowing()) continue;
                int row = expected.rowIn(table);
                if (row >= 0 && row < table.getRowCount() && (requestedSlot<0 || Integer.toString(requestedSlot).equals(table.getValueAt(row,0)))) return table;
            }
        }
        return null;
    }

    static void export(PvfStudioFrame frame, Path target) throws Exception {
        List<String> outcome = new CopyOnWriteArrayList<>();
        var driver = new Timer(50, e -> {
            for (Window window : Window.getWindows()) {
                if (!(window instanceof JDialog dialog) || !dialog.isShowing()) continue;
                var choosers = components(dialog, JFileChooser.class);
                if (!choosers.isEmpty()) {
                    var chooser = choosers.getFirst();
                    chooser.setSelectedFile(target.toFile());
                    chooser.approveSelection();
                } else {
                    var panes = components(dialog, JOptionPane.class);
                    if (panes.isEmpty()) continue;
                    outcome.add("导出完成".equals(dialog.getTitle()) ? "ok" : dialog.getTitle() + ": " + panes.getFirst().getMessage());
                    panes.getFirst().setValue(JOptionPane.OK_OPTION);
                }
            }
        });
        try {
            edt(() -> {
                ((JCheckBoxMenuItem) button(frame, "导出前自动备份")).setSelected(false);
                driver.start();
                button(frame, "导出新 PVF…").doClick();
                return null;
            });
            await(() -> !outcome.isEmpty() && button(frame, "打开 PVF…").isEnabled());
            check(outcome.equals(List.of("ok")) && Files.isRegularFile(target), "Export failed: " + outcome);
        } finally {
            edt(() -> { driver.stop(); return null; });
        }
    }
}
