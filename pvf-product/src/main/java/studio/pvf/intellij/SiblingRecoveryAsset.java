package studio.pvf.intellij;

import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.workspace.PvfWorkspace;
import javax.swing.*;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;

/** A damaged copy can be explicitly replaced by its complete, independently parsed sibling. */
final class SiblingRecoveryAsset extends BinaryAssetEditor {
    static final String KEEP = "保留当前载荷", RESTORE = "使用同包原件";
    private final String header,kind,title,detailLabel,detailValue,status;
    private final String sibling;
    private final byte[] original, donor;
    private final String originalDigest, donorDigest;
    private byte[] saved;
    SiblingRecoveryAsset(String kind,String title,String sibling,byte[] original,byte[] donor,String detailLabel,String detailValue,String status){
        this.kind=kind;this.title=title;this.sibling=sibling;this.original=original;this.donor=donor;
        this.detailLabel=detailLabel;this.detailValue=detailValue;this.status=status;header="// "+title+"\n";
        originalDigest=sha(original);donorDigest=sha(donor);saved=original;
    }
    private static String sha(byte[] input) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(input));}
        catch(NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    @Override String kind(){return kind;}
    @Override String projection(){return header+KEEP;}
    private boolean restoring(String text)throws IOException {
        if(text.equals(projection()))return false;
        if(text.equals(header+RESTORE))return true;
        throw new IOException("未知载荷处理方式");
    }
    ScriptEdit choice(String current,String value)throws IOException {
        restoring(header+value);
        return new ScriptEdit("选择载荷来源",current,List.of(
                new ScriptEdit.Replacement(header.length(),current.length(),current.substring(header.length()),value)));
    }
    @Override void stage(PvfWorkspace workspace,String path,String projection)throws IOException {
        boolean replace=restoring(projection);
        synchronized(workspace){
            if(!Arrays.equals(saved,workspace.readBytes(path)))throw new IOException("副本草稿已变化，请重新打开");
            if(replace && !Arrays.equals(donor,workspace.readBytes(sibling)))throw new IOException("同包原件已变化，请重新打开并核对");
            byte[] result=replace?donor:original;
            if(!Arrays.equals(saved,result))workspace.stageBytes(path,result);
            saved=result;
        }
    }
    @Override String describeChanges(byte[] baseline,byte[] live,String text)throws IOException {
        if(!Arrays.equals(saved,live))throw new IOException("副本已变化，请重新打开");
        return "当前载荷 "+sha(baseline)+"\n导出载荷 "+(restoring(text)?donorDigest:originalDigest);
    }
    @Override ResourceDesignPanel<?> panel(ResourceDesignPanel.Apply apply){return new RecoveryPanel(apply);}
    private final class RecoveryPanel extends CatalogFieldsPanel<String> {
        RecoveryPanel(Apply apply){
            super(kind,apply);
            var table=grid("resource-values",new String[]{"核对项","当前值"},()->6,
                    (r,c)->c==0?List.of("导出内容","同包原件",detailLabel,"原始载荷字节","副本 SHA-256","原件 SHA-256").get(r):
                            switch(r){case 0->model.substring(header.length());case 1->sibling;case 2->detailValue;
                                case 3->Integer.toString(original.length);case 4->originalDigest;default->donorDigest;},
                    (r,c)->r==0&&c==1?v->choice(model,v):null);
            table.getColumnModel().getColumn(0).setPreferredWidth(110);
            table.getColumnModel().getColumn(1).setPreferredWidth(420);
            add(new JScrollPane(table));
            var buttons=new JPanel(new FlowLayout(FlowLayout.LEADING));
            for(String label:List.of(RESTORE,KEEP)){
                var button=new JButton(label);button.setName(label.equals(RESTORE)?"restore-sibling":"keep-original");
                button.addActionListener(e->{if(!finishEditing()||!isWritable()||model==null)return;
                    try{applyDialogEdit(model,version(),choice(model,label));}
                    catch(IOException invalid){message.setText(invalid.getMessage());}});buttons.add(button);
            }
            add(buttons,BorderLayout.NORTH);
        }
        @Override String parse(String text)throws IOException{restoring(text);return text;}
        @Override String designTitle(){return title;}
        @Override protected void modelChanged(){}
        @Override protected String statusText(){return status;}
    }
}
