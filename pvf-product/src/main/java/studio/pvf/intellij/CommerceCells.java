package studio.pvf.intellij;

import java.awt.Component;
import java.awt.event.*;
import java.util.*;
import java.util.function.IntFunction;
import javax.swing.*;
import javax.swing.event.*;
import javax.swing.table.*;
import javax.swing.text.JTextComponent;

/** Offers name/ID choices while committing through the original cell's source-range editor. */
final class CommerceCells {
    private final JTable table;
    private final IntFunction<String> role;
    private Map<String,Map<String,CommerceCatalog.Option>> data=Map.of();
    private final Editor editor;
    CommerceCells(JTable table,int column,IntFunction<String> role,Class<?> type){
        this.table=table;this.role=role;
        var col=table.getColumnModel().getColumn(column);var normal=table.getDefaultRenderer(type);
        var decorated=new DefaultTableCellRenderer();
        decorated.putClientProperty("html.disable",true);
        col.setCellRenderer((host,value,selected,focus,row,c)->{
            var options=options(host.convertRowIndexToModel(row));
            String group=role.apply(host.convertRowIndexToModel(row));
            if(options==null||group.startsWith("seen:"))return normal.getTableCellRendererComponent(host,value,selected,focus,row,c);
            var option=selected(options,String.valueOf(value));
            decorated.getTableCellRendererComponent(host,option,selected,focus,row,c);
            WdmChoiceDisplay.present(decorated,new WdmReferenceCatalog.Option(option.id(),option.text(),""),host.getCellRect(row,c,false).width);
            return decorated;
        });
        editor=new Editor(table.getDefaultEditor(type));col.setCellEditor(editor);
    }
    private Map<String,CommerceCatalog.Option> options(int row){
        String group=role.apply(row);if(group==null)return null;
        var fixed=CommerceChoices.FIXED.get(group);return fixed!=null?fixed:data.getOrDefault(group,Map.of());
    }
    private static CommerceCatalog.Option selected(Map<String,CommerceCatalog.Option> options,String raw){
        return options.getOrDefault(raw,new CommerceCatalog.Option(raw,"未登记"));
    }
    void update(Map<String,Map<String,CommerceCatalog.Option>> data){
        this.data=data;table.repaint();
        if(table.isEditing()&&table.getEditorComponent()==editor.box&&editor.box!=null)editor.populate(editor.query);
    }
    private final class Editor extends AbstractCellEditor implements TableCellEditor {
        final TableCellEditor base;JComboBox<Object> box;JTextComponent input;int modelRow;String original,query="";
        boolean updating;int serial;
        Editor(TableCellEditor base){this.base=base;base.addCellEditorListener(new CellEditorListener(){
            public void editingStopped(ChangeEvent e){box=null;fireEditingStopped();}
            public void editingCanceled(ChangeEvent e){box=null;fireEditingCanceled();}
        });}
        @Override public Component getTableCellEditorComponent(JTable host,Object value,boolean selected,int row,int col){
            var actual=base.getTableCellEditorComponent(host,value,selected,row,col);
            modelRow=host.convertRowIndexToModel(row);var options=options(modelRow);box=null;
            if(options==null||!(actual instanceof JTextComponent field))return actual;
            input=field;original=String.valueOf(value);query="";serial++;
            var combo=new JComboBox<Object>();box=combo;combo.setEditable(true);combo.setMaximumRowCount(18);
            var rows=new DefaultListCellRenderer();rows.putClientProperty("html.disable",true);combo.setRenderer(rows);
            combo.setPrototypeDisplayValue("商品、物品名称或原生编号 · 000000000");
            combo.setName("commerce-choices");
            combo.setToolTipText(role.apply(modelRow).startsWith("seen:")?"选择同目录同类物品的字段值，或输入自定义值":"输入名称、键或编号筛选，选择后写入原生值");
            populate("");
            var search=(JTextField)combo.getEditor().getEditorComponent();
            search.getDocument().addDocumentListener(new DocumentListener(){
                void change(){if(updating||box!=combo)return;int expected=++serial;SwingUtilities.invokeLater(()->{
                    if(expected!=serial||box!=combo||updating||!table.isEditing())return;
                    String text=search.getText();if(combo.getSelectedItem() instanceof CommerceCatalog.Option o && o.toString().equals(text))return;
                    query=text;populate(query);if(combo.isShowing()&&!combo.isPopupVisible())combo.showPopup();
                });}
                public void insertUpdate(DocumentEvent e){change();}public void removeUpdate(DocumentEvent e){change();}public void changedUpdate(DocumentEvent e){change();}
            });
            combo.addActionListener(e->{if(!updating&&box==combo&&table.isEditing()&&
                    (combo.getSelectedItem() instanceof CommerceCatalog.Option || e.getActionCommand().equals("comboBoxEdited")))stopCellEditing();});
            SwingUtilities.invokeLater(()->{if(box==combo){search.requestFocusInWindow();search.selectAll();}});
            return combo;
        }
        void populate(String query){
            var options=options(modelRow);if(options==null||box==null)return;
            String needle=query.strip().toLowerCase(Locale.ROOT);
            var model=new DefaultComboBoxModel<Object>();
            var current=role.apply(modelRow).startsWith("seen:")?new CommerceCatalog.Option(original,original,""):selected(options,original);
            model.addElement(current);
            int count=0;for(var opt:options.values()){
                if(opt.value().equals(original))continue;
                if(!needle.isEmpty()&&!opt.toString().toLowerCase(Locale.ROOT).contains(needle)&&!opt.value().equalsIgnoreCase(needle))continue;
                model.addElement(opt);if(++count>=300)break;
            }
            updating=true;try{
                box.setModel(model);
                if(query.isEmpty())box.setSelectedItem(current);else{box.setSelectedItem(query);box.getEditor().setItem(query);}
            }finally{updating=false;}
        }
        @Override public Object getCellEditorValue(){return base.getCellEditorValue();}
        @Override public void cancelCellEditing(){serial++;base.cancelCellEditing();}
        @Override public boolean stopCellEditing(){
            if(box!=null){
                var typed=String.valueOf(box.getEditor().getItem());var chosen=box.getSelectedItem();
                if(chosen instanceof CommerceCatalog.Option opt && typed.equals(opt.toString()))typed=opt.value();
                else {
                    var options=options(modelRow);
                    if(options!=null&&!options.containsKey(typed)){
                        for(var opt:options.values())if(opt.toString().equals(typed)){typed=opt.value();break;}
                    }
                }
                input.setText(typed);
            }
            serial++;return base.stopCellEditing();
        }
    }
}
