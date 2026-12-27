package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;

/** Common cell transaction for the NPC shop and quest workspaces; the owning panel defines each table and field. */
abstract class CatalogFieldsPanel<M> extends ResourceDesignPanel<M> {
    @FunctionalInterface interface Value { String get(int row, int col); }
    @FunctionalInterface interface Binding { Change at(int row, int col); }
    @FunctionalInterface interface Change { ScriptEdit edit(String value) throws IOException; }
    private final Apply apply;
    private final List<JTable> grids = new ArrayList<>();
    protected final JLabel message = new JLabel(" ");
    protected M model;
    private boolean writable, committing;
    private long stamp;

    CatalogFieldsPanel(String id, Apply apply) {
        this.apply = apply;
        setLayout(new BorderLayout(5,5));
        setName("resource-design-" + id);
        setBorder(BorderFactory.createEmptyBorder(6,8,6,8));
        message.setName("resource-status");
        message.setForeground(EditorStyle.muted());
        add(message, BorderLayout.SOUTH);
    }

    record Option(String value,String label){
        public String toString(){return label;}
    }
    protected List<Option> options(String name,int row,int col){return List.of();}

    protected JTable grid(String name, String[] columns, IntSupplier length, Value value, Binding target) {
        return grid(name, () -> List.of(columns), length, value, target);
    }

    protected JTable grid(String name, java.util.function.Supplier<List<String>> columns,
                          IntSupplier length, Value value, Binding target) {
        var table = new JTable(new AbstractTableModel() {
            @Override public int getRowCount() { return model == null ? 0 : length.getAsInt(); }
            @Override public int getColumnCount() { return columns.get().size(); }
            @Override public String getColumnName(int col) { return columns.get().get(col); }
            @Override public Object getValueAt(int row, int col) { return value.get(row,col); }
            @Override public boolean isCellEditable(int row, int col) { return writable && target.at(row,col) != null; }
        }) {
            @Override public boolean editCellAt(int row,int col,java.util.EventObject event) {
                if (!isEditing() && !finishEditing()) return false;
                return super.editCellAt(row,col,event);
            }
        };
        table.setName(name);
        table.getTableHeader().setReorderingAllowed(false);
        table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setDefaultEditor(Object.class, new FieldTextEditor() {
            private JComboBox<Option> select;
            @Override public Object getCellEditorValue(){
                return select!=null&&select.getSelectedItem() instanceof Option o?o.value():super.getCellEditorValue();
            }
            private M source;
            private long version;
            private String initial;
            private Change change;
            @Override public Component getTableCellEditorComponent(JTable host,Object old,boolean selected,int r,int c) {
                source = model;
                version = stamp;
                initial = String.valueOf(old);
                change = target.at(host.convertRowIndexToModel(r),host.convertColumnIndexToModel(c));
                select=null;
                var choices=options(name,host.convertRowIndexToModel(r),host.convertColumnIndexToModel(c));
                if(!choices.isEmpty()){
                    select=new JComboBox<>(choices.toArray(Option[]::new));
                    var current=choices.stream().filter(o->o.value().equals(initial)).findFirst();
                    if(current.isEmpty())select.insertItemAt(new Option(initial,"原值  "+initial),0);
                    select.setSelectedItem(current.orElse(select.getItemAt(0)));
                    select.addActionListener(e->{if(select==e.getSource()&&host.isEditing())stopCellEditing();});
                    return select;
                }
                return super.getTableCellEditorComponent(host,old,selected,r,c);
            }
            @Override public boolean stopCellEditing() {
                if (committing) return true;
                try {
                    if (!writable || version != stamp || source != model) throw new IOException("当前记录已变化，请重新选择。");
                    String input = getCellEditorValue().toString();
                    if (!input.equals(initial)) {
                        committing = true;
                        apply.apply(version, change.edit(input));
                    }
                    return super.stopCellEditing();
                } catch (IOException failure) {
                    message.setText(failure.getMessage());
                    return false;
                } finally { committing = false; }
            }
        });
        ResourceStyle.values(table,(row,col)->String.valueOf(table.getValueAt(row,col)));
        if(table.getDefaultEditor(Object.class) instanceof DefaultCellEditor editor)editor.setClickCountToStart(1);
        grids.add(table);
        return table;
    }

    @Override final void install(M next, long version, boolean allow, String error) {
        boolean changed = model != next;
        if (!committing && (version != stamp || changed)) {
            for (var grid : grids) if (grid.isEditing()) grid.getCellEditor().cancelCellEditing();
        }
        stamp = version;
        model = next;
        writable = next != null && allow && (error == null || error.isEmpty());
        if (changed) {
            modelChanged();
            for (var grid : grids) refresh(grid);
        }
        message.setText(error != null && !error.isEmpty() ? error : next == null ? "正在读取…" : statusText());
    }

    protected abstract void modelChanged();
    protected abstract String statusText();

    protected final long documentStamp() { return stamp; }
    protected final void submitGesture(M snapshot, long version, ScriptEdit edit) throws IOException {
        if (!writable || model != snapshot || stamp != version) throw new IOException("坐标已变化，请重新选择");
        apply.apply(version,edit);
    }

    protected final boolean isWritable() { return writable; }
    protected final long version() { return stamp; }
    protected final void applyDialogEdit(M baseline,long savedVersion,ScriptEdit edit) throws IOException {
        if (!writable || model != baseline || savedVersion != stamp)
            throw new IOException("内容已变化，请重新选择记录。");
        apply.apply(savedVersion,edit);
    }

    protected static void refresh(JTable grid) { ((AbstractTableModel)grid.getModel()).fireTableDataChanged(); }

    @Override final boolean finishEditing() {
        for (var grid : grids) if (grid.isEditing() && !grid.getCellEditor().stopCellEditing()) return false;
        return true;
    }

    static boolean integer(SourceDocument.Token token) {
        try { Integer.parseInt(token.raw()); return true; }
        catch (NumberFormatException invalid) { return false; }
    }

    static ScriptEdit integerEdit(SourceDocument source, SourceDocument.Token token, String value, int min, int max,
                                  String label) throws IOException {
        int number;
        try { number = Integer.parseInt(value.strip()); }
        catch (NumberFormatException bad) { throw new IOException("请输入 32 位整数。"); }
        if (number < min || number > max) throw new IOException(label + "超出允许范围。");
        return source.replace(label, token.range(), Integer.toString(number));
    }
}
