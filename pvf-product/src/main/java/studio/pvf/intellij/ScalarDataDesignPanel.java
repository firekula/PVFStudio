package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import studio.pvf.workspace.BinaryScriptCodec;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** Named SD constants, grouped by skill family or indexed by the UI's coordinate and state keys. */
final class ScalarDataDesignPanel extends ResourceDesignPanel<ScalarDataDesignPanel.Scalars> {
    record Row(String type, String key, String value, Token keyToken, Token valueToken) {}
    private static final Set<String> TYPES=Set.of("int","float","string");
    private static final Pattern INTEGER=Pattern.compile("[+-]?[0-9]+");
    private static final Pattern DECIMAL=Pattern.compile("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?");

    static String kind(String path) {
        String p=path.replace('\\','/').toLowerCase(Locale.ROOT);
        if (!p.endsWith(".sd")) return "";
        if (p.startsWith("data/skill/")) return "skill-data";
        return p.startsWith("data/ui/") ? "ui-data" : "";
    }

    record Scalars(SourceDocument source, List<Row> rows, boolean binary) {
        static Scalars parse(String text, boolean binary) throws IOException {
            SourceDocument source=SourceDocument.parse(text);
            if (!source.diagnostics().isEmpty()) throw new IOException(source.diagnostics().getFirst().message());
            var sections=source.sections();
            if (sections.isEmpty() || source.tokens().getFirst().kind()!=SourceDocument.Kind.TAG)
                throw new IOException("缺少常量类型段");
            var records=new ArrayList<Row>();
            for (int i=0; i<sections.size(); i++) {
                var group=sections.get(i);
                String type=group.tag();
                if(type.startsWith("/") && TYPES.contains(type.substring(1)) && group.values().isEmpty())continue;
                if (!TYPES.contains(type) || i+1>=sections.size()) throw new IOException("区段缺少匹配边界或暂未识别：" + type);
                String next=sections.get(i+1).tag();
                if(!TYPES.contains(next) && !(next.startsWith("/") && TYPES.contains(next.substring(1))))
                    throw new IOException("无法核对常量类型边界：" + next);
                var tokens=group.values();
                if (tokens.size()%2!=0) throw new IOException("常量缺少键或值：" + type);
                for(int j=0; j<tokens.size(); j+=2) {
                    Token key=tokens.get(j), value=tokens.get(j+1);
                    String name=literal(key,binary);
                    if (name.isBlank()) throw new IOException("常量键为空");
                    String display;
                    if (type.equals("string")) display=literal(value,binary);
                    else {
                        if (value.kind()!=SourceDocument.Kind.ATOM) throw new IOException("数值常量的字段类型错误：" + name);
                        String raw=value.raw();
                        if (binary && type.equals("float") && !raw.endsWith("f"))
                            throw new IOException("浮点槽含有其他类型的原始 token：" + name);
                        display=type.equals("float") && raw.endsWith("f") ? raw.substring(0,raw.length()-1):raw;
                        number(type,display);
                    }
                    records.add(new Row(type,name,display,key,value));
                }
            }
            return new Scalars(source,List.copyOf(records),binary);
        }

        private static String literal(Token token,boolean binary) throws IOException {
            if (token.kind()!=SourceDocument.Kind.STRING) throw new IOException("此处需要带引号的字符串");
            return binary ? BinaryScriptCodec.unquote(token.raw()) : token.value();
        }
        private static void number(String type,String text) throws IOException {
            try {
                if(type.equals("int") && INTEGER.matcher(text).matches()) { Integer.parseInt(text); return; }
                if(type.equals("float") && DECIMAL.matcher(text).matches() && Float.isFinite(Float.parseFloat(text))) return;
            } catch(NumberFormatException invalid) { /* Report the same native type constraint. */ }
            throw new IOException(type.equals("int")?"请输入 32 位整数":"请输入有效的有限浮点数");
        }
        ScriptEdit edit(int index,int column,String value) throws IOException {
            Row row=rows.get(index);
            if (column!=1 && column!=2) throw new IOException("请选择变量名或常量值");
            boolean key=column==1;
            Token token=key?row.keyToken():row.valueToken();
            if (key) {
                String proposed=value;
                if(proposed.isBlank()||(!proposed.equals(row.key())&&rows.stream()
                        .anyMatch(r->r.type().equals(row.type())&&r.key().equals(proposed))))
                    throw new IOException("请输入该类型中未使用的变量名");
            }
            if (key || row.type().equals("string")) {
                if(binary) value=BinaryScriptCodec.quote(value);
                else {
                    char quote=token.raw().charAt(0);
                    int backslashes=0;
                    for (int j=value.length()-1;j>=0&&value.charAt(j)=='\\';j--) backslashes++;
                    if(value.indexOf(quote)>=0 || value.indexOf('\0')>=0 || backslashes%2!=0)
                        throw new IOException("字符会改变当前文本的引号边界");
                    value=quote+value+quote;
                }
            } else {
                value=value.strip();
                number(row.type(),value);
                if (row.type().equals("float") && (binary||token.raw().endsWith("f"))) value+="f";
            }
            return source.replace(key?"修改 SD 变量名":"修改 SD 常量值",token.range(),value);
        }
    }

    private static final String ALL="全部";
    private final boolean ui, binary;
    private final Apply apply;
    private final JComboBox<String> families=new JComboBox<>();
    private final JLabel summary=new JLabel(), status=new JLabel();
    private final Fields fields=new Fields();
    private final JTable table=new JTable(fields);
    private final TableRowSorter<Fields> sorter=new TableRowSorter<>(fields);
    private final DefaultListModel<Integer> anchors=new DefaultListModel<>();
    private final JList<Integer> anchorList=new JList<>(anchors);
    private Scalars model;
    private long version;
    private boolean writable, committing;

    ScalarDataDesignPanel(String path,Apply apply,boolean binary) {
        this.apply=apply;this.binary=binary;
        ui="ui-data".equals(kind(path));setName("resource-design-"+kind(path));
        setLayout(new BorderLayout(5,5));
        setBorder(BorderFactory.createEmptyBorder(6,6,6,6));
        JPanel head=new JPanel(new BorderLayout(6,0));
        head.add(new JLabel(ui?"界面常量类型":"技能参数前缀"),BorderLayout.WEST);
        head.add(families,BorderLayout.CENTER);head.add(summary,BorderLayout.EAST);add(head,BorderLayout.NORTH);
        families.addActionListener(e->filter());
        table.setName("resource-values");table.setRowSorter(sorter);table.setRowHeight(25);
        table.getTableHeader().setReorderingAllowed(false);table.setFillsViewportHeight(true);
        table.setDefaultEditor(String.class,new CellEditor());
        if (ui) {
            var list=new JScrollPane(anchorList);list.setBorder(BorderFactory.createTitledBorder("坐标对与编号控件"));
            anchorList.setCellRenderer(new DefaultListCellRenderer(){
                @Override public Component getListCellRendererComponent(JList<?> l,Object value,int index,boolean selected,boolean focused){
                    JLabel label=(JLabel)super.getListCellRendererComponent(l,value,index,selected,focused);
                    if(model!=null && value instanceof Integer r && r<model.rows.size()) {
                        Row entry=model.rows.get(r);
                        label.setText(entry.key()+"  ·  "+entry.value());
                    }
                    return label;
                }
            });
            anchorList.addListSelectionListener(e->{
                Integer r=anchorList.getSelectedValue();
                if(!e.getValueIsAdjusting() && r!=null && finishEditing()){
                    families.setSelectedItem(ALL);
                    int v=table.convertRowIndexToView(r);
                    if(v>=0){table.setRowSelectionInterval(v,v);table.scrollRectToVisible(table.getCellRect(v,1,true));}
                }
            });
            var split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(table),list);
            split.setResizeWeight(.72);split.setDividerLocation(.72);add(split,BorderLayout.CENTER);
        } else add(new JScrollPane(table),BorderLayout.CENTER);
        add(status,BorderLayout.SOUTH);
    }
    JTable values(){return table;}
    @Override String designTitle(){return ui?"界面常量":"技能常量";}
    @Override Scalars parse(String text)throws IOException{return Scalars.parse(text,binary);}
    @Override boolean finishEditing(){return !table.isEditing()||table.getCellEditor().stopCellEditing();}
    private String family(Row r) {
        if(ui)return r.type();
        int space=r.key().indexOf(' ');
        return space>0?r.key().substring(0,space):r.key();
    }
    private void filter(){
        Object selected=families.getSelectedItem();
        sorter.setRowFilter(selected==null||ALL.equals(selected)?null:new RowFilter<>(){
            @Override public boolean include(Entry<? extends Fields,? extends Integer> e){
                return model!=null&&selected.equals(family(model.rows.get(e.getIdentifier())));
            }
        });
    }
    @Override void install(Scalars next,long stamp,boolean editable,String error){
        if (version!=stamp&&!committing&&table.isEditing()) table.getCellEditor().cancelCellEditing();
        version=stamp;writable=editable&&next!=null;
        if(next!=model){
            model=next;var choices=new LinkedHashSet<String>();choices.add(ALL);anchors.clear();
            if(next!=null){
                Set<String> names=new java.util.HashSet<>();for(Row r:next.rows)names.add(r.key().toLowerCase(Locale.ROOT));
                for(int i=0;i<next.rows.size();i++){
                    Row r=next.rows.get(i);choices.add(family(r));
                    String key=r.key().toLowerCase(Locale.ROOT);
                    if(ui&&r.type().equals("int")&&(!key.isEmpty()&&Character.isDigit(key.charAt(key.length()-1))
                            ||key.endsWith("x")&&names.contains(key.substring(0,key.length()-1)+"y")
                            ||key.endsWith("y")&&names.contains(key.substring(0,key.length()-1)+"x")))anchors.addElement(i);
                }
            }
            Object old=families.getSelectedItem();
            fields.fireTableDataChanged();
            families.setModel(new DefaultComboBoxModel<>(choices.toArray(String[]::new)));
            if(choices.contains(old))families.setSelectedItem(old);filter();
            summary.setText(fields.getRowCount()+" 个常量");
        }
        status.setText(error==null||error.isBlank()?"双击变量名或数值进行编辑":error);
    }
    private final class Fields extends AbstractTableModel {
        public int getRowCount(){return model==null?0:model.rows.size();}
        public int getColumnCount(){return 3;}
        public String getColumnName(int c){return switch(c){case 0->"原生类型";case 1->"变量名";default->"值";};}
        public Class<?> getColumnClass(int c){return String.class;}
        public boolean isCellEditable(int r,int c){return writable&&c!=0;}
        public Object getValueAt(int r,int c){
            Row row=model.rows.get(r);
            return switch(c){case 0->row.type();case 1->row.key();default->row.value();};
        }
    }
    private final class CellEditor extends DefaultCellEditor {
        private int row,col;
        private Scalars original;
        private long stamp;
        CellEditor(){super(new JTextField());}
        @Override public Component getTableCellEditorComponent(JTable t,Object value,boolean selected,int r,int c){
            row=t.convertRowIndexToModel(r);col=t.convertColumnIndexToModel(c);stamp=version;original=model;
            return super.getTableCellEditorComponent(t,value,selected,r,c);
        }
        @Override public boolean stopCellEditing(){
            try {
                if(!writable||stamp!=version||original!=model)throw new IOException("文档已变化，请重新选择要编辑的常量");
                String next=getCellEditorValue().toString();
                if(!next.equals(fields.getValueAt(row,col))){
                    committing=true;
                    apply.apply(stamp,original.edit(row,col,next));
                }
                return super.stopCellEditing();
            } catch(IOException invalid){status.setText(invalid.getMessage());return false;}
            finally{committing=false;}
        }
    }
}
