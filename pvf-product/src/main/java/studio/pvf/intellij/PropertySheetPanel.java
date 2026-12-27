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
    private static final String COMMON = "常用属性";
    private static final String NATIVE = "原生字段";
    private final Apply apply;
    final boolean binary;
    private final JComboBox<String> group = new JComboBox<>();
    private final JLabel title = new JLabel();
    final JPanel overview = new JPanel(new BorderLayout());
    private final JPanel top=new JPanel(new BorderLayout(0,4));
    private final JScrollPane unmapped=new JScrollPane();
    private final JToggleButton rawDetails=new JToggleButton("区段说明");
    private final JLabel status = new JLabel();
    private final JTextArea remaining = new JTextArea(2, 26);
    private final Fields fields = new Fields();
    private final JTable table = new JTable(fields){
        @Override public void doLayout(){
            if(getColumnCount()==4){
                var group=getColumnModel().getColumn(0);
                boolean small=getWidth()<545;
                if(small&&group.getMaxWidth()!=0){
                    group.setMinWidth(0);group.setMaxWidth(0);group.setPreferredWidth(0);
                }else if(!small&&group.getMaxWidth()==0){
                    group.setMaxWidth(150);group.setMinWidth(82);group.setPreferredWidth(96);
                }
            }
            super.doLayout();
        }
    };
    private final TableRowSorter<Fields> sorter = new TableRowSorter<>(fields);
    private String currentKind;
    private boolean writable, committing;
    private long stamp;
    private ScriptPropertyDocument document;
    private record PropertyKey(String group,String label,ScriptPropertyDocument.Spec spec,studio.pvf.sceneedit.SourceDocument.Kind token){}
    private Map<PropertyKey,String> baseline=Map.of();
    private Map<PropertyKey,String> current=Map.of();
    private Map<Integer,String> commerceRoles = Map.of();
    private final CommerceCells commerceCells;

    PropertySheetPanel(String kind, Apply apply, boolean binaryScript) {
        this.apply=apply; this.binary=binaryScript; currentKind=kind;
        setName("resource-design-"+kind);
        setLayout(new BorderLayout(4,5)); setBorder(BorderFactory.createEmptyBorder(6,6,6,6));
        var toolbar=new JPanel(new BorderLayout(5, 0));
        title.setText("分组");
        toolbar.add(title, BorderLayout.WEST);
        group.setName("resource-field-group");
        group.addItem(ALL);
        group.addActionListener(e -> filterGroup());
        toolbar.add(group, BorderLayout.CENTER);
        top.add(toolbar,BorderLayout.NORTH); top.add(overview,BorderLayout.CENTER);
        add(top, BorderLayout.NORTH);

        table.setName("resource-values");
        table.putClientProperty("studio.resourceStyle",true);
        table.setRowSorter(sorter); table.setFillsViewportHeight(true);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        var editor=new Editor();
        editor.setClickCountToStart(1);
        EditorStyle.fields(table,row->canRestore(table.convertRowIndexToModel(row)),this::displayValue);
        table.setDefaultEditor(String.class,editor);
        commerceCells = switch(kind) {
            case "equip","avatar","recipe","consumable" -> new CommerceCells(table,2,commerceRolesKey -> commerceRoles.get(commerceRolesKey),String.class);
            default -> null;
        };
        table.getTableHeader().setReorderingAllowed(false);
        var scroll=new JScrollPane(table);
        table.setRowHeight(Math.max(42,table.getRowHeight()+6));
        table.setFont(table.getFont().deriveFont(13f));
        table.setBackground(EditorStyle.surface());
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new java.awt.Dimension(6,1));
        table.getColumnModel().getColumn(0).setPreferredWidth(86);
        table.getColumnModel().getColumn(1).setPreferredWidth(128);
        table.getColumnModel().getColumn(1).setCellRenderer(new AttributeRenderer());
        table.getColumnModel().getColumn(2).setPreferredWidth(142);
        table.getColumnModel().getColumn(3).setPreferredWidth(82);
        table.getColumnModel().getColumn(3).setCellRenderer(new OriginalRenderer());
        table.addMouseListener(new java.awt.event.MouseAdapter(){
            @Override public void mouseClicked(java.awt.event.MouseEvent e){
                int row=table.rowAtPoint(e.getPoint());
                if(SwingUtilities.isLeftMouseButton(e)&&e.getClickCount()==1&&row>=0&&table.columnAtPoint(e.getPoint())==3)
                    restoreRow(row);
            }
        });
        table.registerKeyboardAction(e->restoreRow(table.getSelectedRow()),KeyStroke.getKeyStroke("alt BACK_SPACE"),WHEN_ANCESTOR_OF_FOCUSED_COMPONENT);
        table.getTableHeader().setDefaultRenderer(new javax.swing.table.DefaultTableCellRenderer(){
            @Override public Component getTableCellRendererComponent(JTable t,Object v,boolean s,boolean f,int r,int c){
                super.getTableCellRendererComponent(t,v,s,f,r,c);
                setBorder(BorderFactory.createEmptyBorder(8,6,8,5));setBackground(EditorStyle.rail());
                setForeground(EditorStyle.muted());setHorizontalAlignment(c==3?SwingConstants.RIGHT:SwingConstants.LEFT);
                return this;
            }
        });
        table.setSelectionBackground(EditorStyle.selected());table.setSelectionForeground(EditorStyle.ink());
        table.setGridColor(new java.awt.Color(128,143,160,50));
        title.setForeground(EditorStyle.muted());
        table.setToolTipText("点击当前值进行编辑，回车应用，Esc 取消。点击有还原标记的原值可以恢复该项。");
        group.setToolTipText("按属性分组筛选");
        scroll.setBorder(BorderFactory.createEmptyBorder());
        add(scroll,BorderLayout.CENTER);
        remaining.setEditable(false); remaining.setLineWrap(true); remaining.setWrapStyleWord(true);
        remaining.setName("resource-unmapped"); remaining.setBackground(getBackground());
        var footer=new JPanel(new BorderLayout(0,2));
        var summary=new JPanel(new BorderLayout(3,0));summary.add(status);
        EditorStyle.button(rawDetails,EditorStyle.Tone.QUIET);
        rawDetails.addActionListener(e->{unmapped.setVisible(rawDetails.isSelected());revalidate();});
        summary.add(rawDetails,BorderLayout.EAST);status.setForeground(EditorStyle.muted());
        unmapped.setVisible(false);rawDetails.setVisible(false);
        footer.add(summary,BorderLayout.NORTH); unmapped.setViewportView(remaining);footer.add(unmapped,BorderLayout.CENTER);
        add(footer,BorderLayout.SOUTH);
        EditorStyle.surfacePanels(this);setBorder(BorderFactory.createEmptyBorder(10,11,5,12));
        scroll.getViewport().setBackground(EditorStyle.surface());group.setPreferredSize(new java.awt.Dimension(165,32));
    }
    void original(ScriptPropertyDocument source){
        baseline=unique(source);table.repaint();
    }
    private static PropertyKey key(ScriptPropertyDocument.Cell cell){
        return new PropertyKey(cell.group(),cell.label(),cell.spec(),cell.token().kind());
    }
    private static Map<PropertyKey,String> unique(ScriptPropertyDocument source){
        if(source==null)return Map.of();
        var seen=new java.util.HashSet<PropertyKey>();var values=new java.util.HashMap<PropertyKey,String>();
        for(var cell:source.cells()){
            if(cell.spec().kind()==ScriptPropertyDocument.Kind.NATIVE)continue;
            var key=key(cell);
            if(!seen.add(key))values.remove(key);else values.put(key,cell.value());
        }
        return Map.copyOf(values);
    }
    String displayValue(String raw){return raw;}
    String originalValue(int row){
        if(document==null||row<0||row>=document.cells().size())return null;
        var key=key(document.cells().get(row));return current.containsKey(key)?baseline.get(key):null;
    }
    boolean canRestore(int row){
        var value=originalValue(row);
        return writable&&value!=null&&!value.equals(document.cells().get(row).value());
    }
    void restoreRow(int viewRow){
        if(viewRow<0||viewRow>=table.getRowCount())return;
        int row=table.convertRowIndexToModel(viewRow);
        var before=document;
        if(!finishEditing()||document!=before||!canRestore(row))return;
        try{
            applyDocumentEdit(before,before.edit(row,originalValue(row)));
        }catch(IOException invalid){report(invalid.getMessage());}
    }
    private final class OriginalRenderer extends javax.swing.table.DefaultTableCellRenderer{
        private final Icon reset=EditorStyle.symbol("undo");
        OriginalRenderer(){putClientProperty("html.disable",true);}
        @Override public Component getTableCellRendererComponent(JTable t,Object value,boolean selected,boolean focus,int view,int column){
            super.getTableCellRendererComponent(t,value,selected,focus,view,column);
            boolean enabled=canRestore(t.convertRowIndexToModel(view));
            setIcon(enabled?reset:null);setHorizontalAlignment(SwingConstants.RIGHT);setHorizontalTextPosition(SwingConstants.LEFT);
            setBorder(BorderFactory.createEmptyBorder(0,2,0,5));setForeground(enabled?EditorStyle.amber():EditorStyle.muted());
            setText(value==null?"—":displayValue(value.toString()));
            setToolTipText(enabled?"恢复为 "+value+"   ·   Alt+Backspace":value==null?"原包中没有唯一匹配的可对照属性":"原包中的值为 "+value);
            return this;
        }
    }
    private static final class AttributeRenderer extends JPanel implements javax.swing.table.TableCellRenderer{
        private final JLabel label=new JLabel(),category=new JLabel();
        AttributeRenderer(){
            super(new BorderLayout(0,1));setBorder(BorderFactory.createEmptyBorder(3,5,3,2));
            label.putClientProperty("html.disable",true);category.putClientProperty("html.disable",true);
            category.setForeground(EditorStyle.jade());category.setFont(category.getFont().deriveFont(11f));
            add(category,BorderLayout.NORTH);add(label);
        }
        public Component getTableCellRendererComponent(JTable t,Object value,boolean selected,boolean focus,int row,int col){
            String group=String.valueOf(t.getValueAt(row,0));
            boolean first=row==0||!group.equals(t.getValueAt(row-1,0));
            category.setText(group);category.setVisible(first&&t.getColumnModel().getColumn(0).getWidth()==0);
            label.setForeground(EditorStyle.ink());label.setText(String.valueOf(value));label.setFont(t.getFont());
            setBackground(selected?t.getSelectionBackground():t.getBackground());
            setToolTipText(group+"   /   "+value);return this;
        }
    }
    JTable values() { return table; }
    final void revealProperty(int row){
        if(document==null || row<0 || row>=document.cells().size() || !finishEditing())return;
        if(table.convertRowIndexToView(row)<0)group.setSelectedItem(document.cells().get(row).group());
        int selected=table.convertRowIndexToView(row);
        if(selected<0)return;
        table.setRowSelectionInterval(selected,selected);
        table.scrollRectToVisible(table.getCellRect(selected,2,true));
    }
    void dockOverview(JPanel host){
        var owner=host==null?top:host;
        owner.add(overview,BorderLayout.CENTER);owner.revalidate();
    }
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
            current=unique(document);
            if(commerceCells!=null)commerceRoles=next==null?Map.of():CommerceChoices.roles(next);
            fields.fireTableDataChanged();
            if (next!=null) {
                currentKind=next.kind(); title.setText("分组");
                setName("resource-design-"+currentKind);
                refreshOverview(next);
                refreshGroups();
                remaining.setText(next.unhandled().isEmpty() ? "" : "含原生字段的区段：" + String.join("、",next.unhandled()));
                remaining.setCaretPosition(0);
                rawDetails.setVisible(!next.unhandled().isEmpty());
                unmapped.setVisible(!next.unhandled().isEmpty()&&rawDetails.isSelected());
            }
        }
        status.setText(error!=null && !error.isBlank() ? error : summary());
        status.setToolTipText(status.getText());
    }
    private String summary(){
        int shown=table.getRowCount(),total=fields.getRowCount();
        return (shown==total?String.valueOf(total):shown+" / "+total)+" 项属性  ·  点击当前值编辑，回车应用";
    }
    boolean showsGroup(String category) { return true; }
    final void refreshGroups() {
        if (document == null) return;
        var groups=new LinkedHashSet<String>();
        groups.add(ALL);
        for(var field:document.cells()) if(showsGroup(field.group())) groups.add(field.group());
        Object last=group.getSelectedItem();
        if(groups.contains(NATIVE)&&groups.size()>2){
            groups.addFirst(COMMON);
            if(group.getItemCount()==1)last=COMMON;
        }
        group.setModel(new DefaultComboBoxModel<>(groups.toArray(String[]::new)));
        if(groups.contains(last)) group.setSelectedItem(last);
        filterGroup();
    }
    private void filterGroup() {
        Object selected=group.getSelectedItem();
        sorter.setRowFilter(new RowFilter<>() {
            @Override public boolean include(Entry<? extends Fields,? extends Integer> entry) {
                String category=entry.getStringValue(0);
                return showsGroup(category) && (selected==null || ALL.equals(selected) || selected.equals(category)
                        || COMMON.equals(selected)&&!NATIVE.equals(category));
            }
        });
        if(document!=null){status.setText(summary());status.setToolTipText(status.getText());}
    }
    @Override boolean finishEditing() {return !table.isEditing() || table.getCellEditor().stopCellEditing();}

    private final class Fields extends AbstractTableModel {
        @Override public int getRowCount() { return document==null ? 0 : document.cells().size(); }
        @Override public int getColumnCount() { return 4; }
        @Override public Class<?> getColumnClass(int c) { return String.class; }
        @Override public String getColumnName(int c) { return switch(c){case 0 -> "分组"; case 1 -> "属性";case 3 -> "原值"; default -> "当前值";}; }
        @Override public Object getValueAt(int row,int column) {
            var field=document.cells().get(row);
            return switch(column) {case 0 -> field.group(); case 1 -> field.label();case 3 -> originalValue(row);default -> field.value();};
        }
        @Override public boolean isCellEditable(int row,int column) {return writable&&column==2;}
    }
    private final class Editor extends FieldTextEditor {
        private JComboBox<ActorStrings.Option> pick;
        @Override public Object getCellEditorValue(){
            return pick!=null&&pick.getSelectedItem() instanceof ActorStrings.Option option?option.raw():super.getCellEditorValue();
        }
        private long version;
        private ScriptPropertyDocument snapshot;
        private int row;
        @Override public Component getTableCellEditorComponent(JTable source,Object value,boolean selected,int viewRow,int col){
            version=stamp; snapshot=document; row=source.convertRowIndexToModel(viewRow);
            pick=null;
            if(PropertySheetPanel.this instanceof ActorDesignPanel actor){
                var options=actor.strings.choices().get(value);
                if(options!=null){
                    pick=new JComboBox<>(options.toArray(ActorStrings.Option[]::new));
                    pick.setPrototypeDisplayValue(new ActorStrings.Option("","选择对应文本"));
                    for(var option:options)if(option.raw().equals(value)){pick.setSelectedItem(option);break;}
                    pick.addActionListener(e->{if(e.getSource()==pick&&source.isEditing())stopCellEditing();});
                    return pick;
                }
            }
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
