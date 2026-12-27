package studio.pvf.intellij;

import javax.swing.*;
import javax.swing.event.*;
import javax.swing.table.*;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.util.function.IntFunction;

/** Retains the grid's native source-range transaction while replacing its ID editor with a chooser. */
final class WdmReferenceCells {
    private final JTable table;
    private final java.util.function.Supplier<JComboBox<WdmReferenceCatalog.Option>> newPicker;
    private final Selector editor;
    private WdmReferenceCatalog catalog=WdmReferenceCatalog.EMPTY;

    WdmReferenceCells(JTable table,IntFunction<WdmReferenceFields.Kind> role) {
        this(table,role,()->WdmWideComboBox.create());
    }
    WdmReferenceCells(JTable table,IntFunction<WdmReferenceFields.Kind> role,
                      java.util.function.Supplier<JComboBox<WdmReferenceCatalog.Option>> newPicker){
        this.table=table;this.newPicker=newPicker;
        var column=table.getColumnModel().getColumn(2);
        var renderer=table.getDefaultRenderer(Object.class);
        var referenceRenderer=new DefaultTableCellRenderer();
        column.setMinWidth(table.getFontMetrics(table.getFont()).stringWidth("…/-2147483648")+40);
        column.setCellRenderer((host,value,selected,focus,row,col)->{
            var kind=role.apply(host.convertRowIndexToModel(row));
            if(kind==null)return renderer.getTableCellRendererComponent(host,value,selected,focus,row,col);
            var option=catalog.current(kind,String.valueOf(value));
            referenceRenderer.getTableCellRendererComponent(host,option,selected,focus,row,col);
            WdmChoiceDisplay.present(referenceRenderer,option,host.getCellRect(row,col,false).width);
            return referenceRenderer;
        });
        editor=new Selector(table.getDefaultEditor(Object.class),role);
        column.setCellEditor(editor);
    }

    void update(WdmReferenceCatalog current) { if(catalog==current)return;catalog=current;editor.refreshChoices();table.repaint(); }

    private final class Selector extends AbstractCellEditor implements TableCellEditor {
        private final TableCellEditor delegate;
        private final IntFunction<WdmReferenceFields.Kind> role;
        private JComboBox<WdmReferenceCatalog.Option> choices;
        private JTextComponent nativeInput;
        private WdmReferenceFields.Kind activeRole;
        private boolean refreshing;
        private void refreshChoices(){
            if(choices==null||!table.isEditing()||table.getEditorComponent()!=choices)return;
            refreshing=true;
            try{
                boolean visible=choices.isPopupVisible();
                if(visible)choices.hidePopup();
                populate(choices,activeRole,nativeInput.getText());
                if(visible)choices.showPopup();
            }finally{refreshing=false;}
        }
        private void populate(JComboBox<WdmReferenceCatalog.Option> box,WdmReferenceFields.Kind kind,String value){
            var current=catalog.current(kind,value);
            var options=new DefaultComboBoxModel<WdmReferenceCatalog.Option>();
            for(var option:catalog.options(kind))options.addElement(option);
            if(options.getIndexOf(current)<0)options.insertElementAt(current,0);
            box.setModel(options);box.setSelectedItem(current);box.setToolTipText(current.toString());
        }

        Selector(TableCellEditor delegate,IntFunction<WdmReferenceFields.Kind> role) {
            this.delegate=delegate;this.role=role;
            delegate.addCellEditorListener(new CellEditorListener(){
                public void editingCanceled(ChangeEvent event){fireEditingCanceled();}
                public void editingStopped(ChangeEvent event){fireEditingStopped();}
            });
        }
        @Override public Component getTableCellEditorComponent(JTable host,Object value,boolean selected,int row,int col) {
            var input=delegate.getTableCellEditorComponent(host,value,selected,row,col);
            var kind=role.apply(host.convertRowIndexToModel(row));
            choices=null;
            if(kind==null || !(input instanceof JTextComponent text))return input;
            nativeInput=text;
            activeRole=kind;
            var combo=newPicker.get();
            WdmChoiceDisplay.install(combo);
            populate(combo,kind,String.valueOf(value));
            combo.setName("wdm-"+kind.name().toLowerCase(java.util.Locale.ROOT)+"-choices");
            combo.setPrototypeDisplayValue(new WdmReferenceCatalog.Option("00000","世界地图中的地下城或任务名称",""));
            combo.setMaximumRowCount(18);choices=combo;
            combo.addActionListener(e->{if(!refreshing && choices==combo && table.isEditing())stopCellEditing();});
            return combo;
        }
        @Override public Object getCellEditorValue(){return delegate.getCellEditorValue();}
        @Override public boolean stopCellEditing(){
            if(choices!=null && choices.getSelectedItem() instanceof WdmReferenceCatalog.Option option)nativeInput.setText(option.id());
            return delegate.stopCellEditing();
        }
        @Override public void cancelCellEditing(){delegate.cancelCellEditing();}
    }
}
