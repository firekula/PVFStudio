package studio.pvf.intellij;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;

/** Typed native fields grouped by editing task. */
abstract class PropertySheetPanel extends ResourceDesignPanel<ScriptPropertyDocument> {
    private static final String ALL = "全部字段";
    private final Apply apply;
    final boolean binary;
    private final JComboBox<String> group = new JComboBox<>();
    private final JLabel title = new JLabel();
    final JPanel overview = new JPanel(new BorderLayout());
    private final JLabel status = new JLabel();
    private final JTextArea remaining = new JTextArea(2, 26);
    private final Fields fields = new Fields();
    private final JTable table = new JTable(fields);
    private final TableRowSorter<Fields> sorter = new TableRowSorter<>(fields);
    private String currentKind;
    private boolean writable, committing;
    private long stamp;
    private ScriptPropertyDocument document;
    private Map<Integer,String> commerceRoles = Map.of();
    private final CommerceCells commerceCells;

    PropertySheetPanel(String kind, Apply apply, boolean binaryScript) {
        this.apply=apply; this.binary=binaryScript; currentKind=kind;
        setName("resource-design-"+kind);
        setLayout(new BorderLayout(4,5)); setBorder(BorderFactory.createEmptyBorder(6,6,6,6));
        var toolbar=new JPanel(new BorderLayout(5, 0));
        title.setText(designTitle());
        toolbar.add(title, BorderLayout.WEST);
        group.setName("resource-field-group");
        group.addItem(ALL);
        group.addActionListener(e -> filterGroup());
        toolbar.add(group, BorderLayout.CENTER);
        var top=new JPanel(new BorderLayout(0,4)); top.add(toolbar,BorderLayout.NORTH); top.add(overview,BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);

        table.setName("resource-values");
        table.setRowSorter(sorter); table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setDefaultEditor(String.class, new Editor());
        commerceCells = switch(kind) {
            case "equip","avatar","recipe","consumable" -> new CommerceCells(table,2,commerceRolesKey -> commerceRoles.get(commerceRolesKey),String.class);
            default -> null;
        };
        table.getTableHeader().setReorderingAllowed(false);
        table.getColumnModel().getColumn(0).setPreferredWidth(70);
        table.getColumnModel().getColumn(1).setPreferredWidth(115);
        table.getColumnModel().getColumn(2).setPreferredWidth(180);
        add(new JScrollPane(table),BorderLayout.CENTER);
        remaining.setEditable(false); remaining.setLineWrap(true); remaining.setWrapStyleWord(true);
        remaining.setName("resource-unmapped"); remaining.setBackground(getBackground());
        var footer=new JPanel(new BorderLayout(0,2));
        footer.add(status,BorderLayout.NORTH); footer.add(new JScrollPane(remaining),BorderLayout.CENTER);
        add(footer,BorderLayout.SOUTH);
    }
    JTable values() { return table; }
    boolean hasCommerceFields(){return commerceCells!=null;}
    java.util.Set<String> commerceFields(){return java.util.Set.copyOf(commerceRoles.values());}
    void commerceData(Map<String,Map<String,CommerceCatalog.Option>> data){commerceCells.update(data);}
    final void applyDocumentEdit(ScriptPropertyDocument expected, studio.pvf.sceneedit.ScriptEdit edit) throws IOException {
        if(!writable || document!=expected)throw new IOException("文档已变化，请重新选择记录");
        apply.apply(stamp,edit);
    }
    final void report(String message) { status.setText(message); }
    @Override String designTitle() {
        return switch(currentKind) {
            case "avatar" -> "装扮属性"; case "equip" -> "装备属性"; case "recipe" -> "制作配方";
            case "skill" -> "技能配置"; case "character" -> "角色与成长"; case "layers" -> "穿戴图层";
            case "monster" -> "怪物配置"; case "npc" -> "城镇 NPC"; case "creature" -> "宠物成长";
            case "pet" -> "宠物动作"; case "object" -> "被动对象"; case "ai-character" -> "电脑角色";
            case "action" -> "动作编排"; case "attack" -> "攻击定义"; case "ai" -> "行为条件";
            case "animation-layers" -> "动画合成";
            default -> "物品属性";
        };
    }
    void refreshOverview(ScriptPropertyDocument model) {}

    @Override void install(ScriptPropertyDocument next,long version,boolean canWrite,String error) {
        if (table.isEditing() && !committing && (stamp!=version || !canWrite)) table.getCellEditor().cancelCellEditing();
        stamp=version; writable=canWrite && next!=null;
        if (document!=next) {
            document=next;
            if(commerceCells!=null)commerceRoles=next==null?Map.of():CommerceChoices.roles(next);
            fields.fireTableDataChanged();
            if (next!=null) {
                currentKind=next.kind(); title.setText(designTitle());
                setName("resource-design-"+currentKind);
                refreshOverview(next);
                refreshGroups();
                remaining.setText(next.unhandled().isEmpty() ? "" : "含原生字段的区段：" + String.join("、",next.unhandled()));
                remaining.setCaretPosition(0);
            }
        }
        status.setText(error!=null && !error.isBlank() ? error : "字段数：" + fields.getRowCount());
    }
    boolean showsGroup(String category) { return true; }
    final void refreshGroups() {
        if (document == null) return;
        var groups=new LinkedHashSet<String>();
        groups.add(ALL);
        for(var field:document.cells()) if(showsGroup(field.group())) groups.add(field.group());
        Object last=group.getSelectedItem();
        group.setModel(new DefaultComboBoxModel<>(groups.toArray(String[]::new)));
        if(groups.contains(last)) group.setSelectedItem(last);
        filterGroup();
    }
    private void filterGroup() {
        Object selected=group.getSelectedItem();
        sorter.setRowFilter(new RowFilter<>() {
            @Override public boolean include(Entry<? extends Fields,? extends Integer> entry) {
                String category=entry.getStringValue(0);
                return showsGroup(category) && (selected==null || ALL.equals(selected) || selected.equals(category));
            }
        });
    }
    @Override boolean finishEditing() {return !table.isEditing() || table.getCellEditor().stopCellEditing();}

    private final class Fields extends AbstractTableModel {
        @Override public int getRowCount() { return document==null ? 0 : document.cells().size(); }
        @Override public int getColumnCount() { return 3; }
        @Override public Class<?> getColumnClass(int c) { return String.class; }
        @Override public String getColumnName(int c) { return switch(c){case 0 -> "分组"; case 1 -> "字段"; default -> "配置值";}; }
        @Override public Object getValueAt(int row,int column) {
            var field=document.cells().get(row);
            return switch(column) {case 0 -> field.group(); case 1 -> field.label(); default -> field.value();};
        }
        @Override public boolean isCellEditable(int row,int column) {return writable&&column==2;}
    }
    private final class Editor extends FieldTextEditor {
        private long version;
        private ScriptPropertyDocument snapshot;
        private int row;
        @Override public Component getTableCellEditorComponent(JTable source,Object value,boolean selected,int viewRow,int col){
            version=stamp; snapshot=document; row=source.convertRowIndexToModel(viewRow);
            return super.getTableCellEditorComponent(source,value,selected,viewRow,col);
        }
        @Override public boolean stopCellEditing(){
            try {
                if(!writable || version!=stamp || snapshot!=document)throw new IOException("文档已变化，请重新选择字段");
                String value=getCellEditorValue().toString();
                if(!snapshot.cells().get(row).value().equals(value)){
                    var edit=snapshot.edit(row,value);
                    committing=true; apply.apply(version,edit);
                }
                return super.stopCellEditing();
            } catch(IOException invalid){status.setText(invalid.getMessage());return false;}
            finally {committing=false;}
        }
    }
}
