package studio.pvf.intellij;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;

/** Ordinary values stay single-line. The text area keeps every existing CR and LF in its document. */
class FieldTextEditor extends DefaultCellEditor {
    private final JTextArea area=new JTextArea();
    private final JScrollPane scroll=new JScrollPane(area);
    private JTable expanded;
    private int row,oldHeight;
    FieldTextEditor(){
        super(new JTextField());
        area.setName("resource-multiline-input");
        area.setLineWrap(true);area.setWrapStyleWord(true);
        area.setToolTipText("换行请按 Enter，完成编辑请按 Ctrl+Enter");
        area.getInputMap().put(KeyStroke.getKeyStroke("ctrl ENTER"),"commit-field");
        area.getActionMap().put("commit-field",new AbstractAction(){
            @Override public void actionPerformed(ActionEvent e){stopCellEditing();}
        });
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.addFocusListener(new java.awt.event.FocusAdapter(){
            @Override public void focusGained(java.awt.event.FocusEvent e){area.requestFocusInWindow();}
        });
    }
    @Override public Component getTableCellEditorComponent(JTable table,Object old,boolean selected,int r,int c){
        String text=String.valueOf(old);
        if(!text.contains("\n") && !text.contains("\r"))return super.getTableCellEditorComponent(table,old,selected,r,c);
        expanded=table;row=r;oldHeight=table.getRowHeight(r);
        area.setFont(table.getFont());area.setText(text);area.setCaretPosition(0);
        int lines=Math.clamp(area.getLineCount(),3,7);
        table.setRowHeight(row,Math.max(oldHeight,lines*area.getFontMetrics(area.getFont()).getHeight()+10));
        SwingUtilities.invokeLater(()->{if(expanded==table && table.getEditorComponent()==scroll)area.requestFocusInWindow();});
        return scroll;
    }
    @Override public Object getCellEditorValue(){return expanded==null?super.getCellEditorValue():area.getText();}
    @Override protected void fireEditingStopped(){try{super.fireEditingStopped();}finally{restoreHeight();}}
    @Override protected void fireEditingCanceled(){try{super.fireEditingCanceled();}finally{restoreHeight();}}
    private void restoreHeight(){
        if(expanded!=null && row<expanded.getRowCount())expanded.setRowHeight(row,oldHeight);
        expanded=null;
    }
}
