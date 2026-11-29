package studio.pvf.intellij;

import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import java.awt.*;
import java.io.IOException;

/** A directory marker can have an explicitly authored opaque payload. No game fields are inferred. */
final class EmptyAttachmentPanel extends ResourceDesignPanel<BinaryResourceAsset.State> {
    private final BinaryResourceAsset asset;
    private final Apply apply;
    private final Rows rows=new Rows();
    private final JTable table=new JTable(rows);
    private final JLabel status=new JLabel();
    private BinaryResourceAsset.State state;
    private String hex="";
    private long stamp;
    private boolean writable,committing;
    EmptyAttachmentPanel(BinaryResourceAsset asset,Apply apply){
        this.asset=asset;this.apply=apply;setName("resource-design-empty");
        setLayout(new BorderLayout(4,5));setBorder(BorderFactory.createEmptyBorder(8,8,8,8));
        var header=new JPanel(new GridLayout(0,1));header.add(new JLabel("占位附件"));header.add(new JLabel(asset.path));
        add(header,BorderLayout.NORTH);
        table.setName("resource-values");table.setFillsViewportHeight(true);table.getTableHeader().setReorderingAllowed(false);
        table.setDefaultEditor(String.class,new Editor());
        add(new JScrollPane(table),BorderLayout.CENTER);add(status,BorderLayout.SOUTH);
    }
    @Override String designTitle(){return "占位附件";}
    @Override BinaryResourceAsset.State parse(String text)throws IOException{return asset.parse(text);}
    @Override void install(BinaryResourceAsset.State next,long version,boolean canWrite,String error){
        if(table.isEditing()&&!committing&&(stamp!=version||!canWrite))table.getCellEditor().cancelCellEditing();
        stamp=version;writable=next!=null&&canWrite;state=next;
        hex=next==null?"":asset.payload(next);rows.fireTableDataChanged();
        status.setText(error!=null&&!error.isBlank()?error:"每两个十六进制数字表示一个字节；清空载荷可以恢复零长度条目。");
    }
    @Override boolean finishEditing(){return !table.isEditing()||table.getCellEditor().stopCellEditing();}
    private final class Rows extends AbstractTableModel {
        @Override public int getRowCount(){return state==null?0:2;}
        @Override public int getColumnCount(){return 2;}
        @Override public String getColumnName(int c){return c==0?"字段":"当前值";}
        @Override public Class<?> getColumnClass(int c){return String.class;}
        @Override public boolean isCellEditable(int row,int c){return writable&&row==0&&c==1;}
        @Override public Object getValueAt(int row,int c){
            if(c==0)return row==0?"字节载荷（十六进制）":"逻辑长度";
            return row==0?hex:Integer.toString((hex.length()+1)/3);
        }
    }
    private final class Editor extends DefaultCellEditor {
        private BinaryResourceAsset.State snapshot;private long version;
        Editor(){super(new JTextField());}
        @Override public Component getTableCellEditorComponent(JTable t,Object value,boolean chosen,int row,int col){
            snapshot=state;version=stamp;return super.getTableCellEditorComponent(t,value,chosen,row,col);
        }
        @Override public boolean stopCellEditing(){
            try{
                if(!writable||snapshot!=state||version!=stamp)throw new IOException("附件内容已更新，请重新选择");
                String value=getCellEditorValue().toString();
                if(!value.equals(hex)){committing=true;apply.apply(stamp,asset.change(state.text(),"H",value));}
                return super.stopCellEditing();
            }catch(IOException bad){status.setText(bad.getMessage());return false;}finally{committing=false;}
        }
    }
}
