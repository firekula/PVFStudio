package studio.pvf.intellij;

import studio.pvf.preview.EmbeddedPvfImage;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.workspace.BinaryScriptCodec;
import studio.pvf.workspace.PvfWorkspace;
import studio.pvf.workspace.TextCodec;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

/** Explicit replacement of two observed mismatches between the entry name and its payload. */
final class RemainingPayloadRepair extends BinaryAssetEditor {
    static final String IMAGE = "monster/newmonsters/gbl/webcannon/action/throwweb.img";
    static final String SQUIRREL = "sqr/character/newswordman/hardattack_0/po_hardattack_0.nut";
    private record Candidate(byte[] bytes, int frames, String filename) {}
    private final boolean image;
    private final byte[] original;
    private final Map<String,Candidate> imported = new ConcurrentHashMap<>();
    private byte[] saved;

    static RemainingPayloadRepair open(String path, byte[] bytes) {
        if (IMAGE.equals(path) && BinaryScriptCodec.isScript(bytes)) return new RemainingPayloadRepair(true,bytes);
        if (SQUIRREL.equals(path) && bytes.length==2 && BinaryScriptCodec.isScript(bytes)) return new RemainingPayloadRepair(false,bytes);
        return null;
    }
    private RemainingPayloadRepair(boolean image,byte[] bytes) {
        this.image=image;
        original=bytes.clone();
        saved=original;
    }
    @Override String kind(){return image ? "image-recovery" : "squirrel-placeholder";}
    @Override String projection(){return image ? "// IMG 替换\n" : "// Squirrel 占位初始化 · UTF-8\n";}
    static String digest(byte[] bytes) {
        try {return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));}
        catch (NoSuchAlgorithmException impossible){throw new AssertionError(impossible);}
    }
    String importImage(Path file)throws IOException {
        byte[] bytes=Files.readAllBytes(file);
        if(!EmbeddedPvfImage.matches(bytes))throw new IOException("需要 Neople IMG 文件");
        var parsed=EmbeddedPvfImage.open(bytes);
        if(parsed.size()==0)throw new IOException("IMG 没有图像帧");
        // Detect broken compressed payloads and unresolved frame links before allowing replacement.
        for(int i=0;i<parsed.size();i++)parsed.pixels(i);
        String key=digest(bytes);
        imported.putIfAbsent(key,new Candidate(bytes,parsed.size(),file.getFileName().toString()));
        return key;
    }
    private String value(String text)throws IOException {
        if(!text.startsWith(projection()))throw new IOException("缺少修复记录的表头");
        return text.substring(projection().length());
    }
    byte[] render(String text)throws IOException {
        String value=value(text);
        if(value.isEmpty())return original;
        if(image) {
            Candidate candidate=imported.get(value);
            if(candidate==null)throw new IOException("请选择已校验的 IMG");
            return candidate.bytes();
        }
        if(value.indexOf('\0')>=0)throw new IOException("源码含空字符");
        LanguageSourceDocument.parse(value,false);
        return TextCodec.encode(value,StandardCharsets.UTF_8);
    }
    ScriptEdit change(String text,String value)throws IOException {
        render(projection()+value);
        return new ScriptEdit(image?"替换 IMG":"初始化 Squirrel 源码",text,List.of(
                new ScriptEdit.Replacement(projection().length(),text.length(),value(text),value)));
    }
    @Override void stage(PvfWorkspace workspace,String path,String text)throws IOException {
        synchronized(workspace){
            if(!Arrays.equals(saved,workspace.readBytes(path)))throw new IOException("原始条目已变化，请重开并核对");
            byte[] bytes=render(text);
            if(!Arrays.equals(bytes,saved))workspace.stageBytes(path,bytes);
            saved=bytes;
        }
    }
    @Override String describeChanges(byte[] baseline,byte[] live,String text)throws IOException {
        if(!Arrays.equals(saved,live))throw new IOException("条目已变化，请重开并核对");
        byte[] next=render(text);
        return "原始载荷 "+baseline.length+" 字节  "+digest(baseline)+"\n导出载荷 "+next.length+" 字节  "+digest(next);
    }
    @Override ResourceDesignPanel<?> panel(ResourceDesignPanel.Apply apply){return new RepairPanel(apply);}
    private final class RepairPanel extends CatalogFieldsPanel<String> {
        RepairPanel(Apply apply){
            super(RemainingPayloadRepair.this.kind(),apply);
            var table=grid("resource-values",new String[]{"核对项","当前值"},()->image?4:2,
                    (row,col)->{
                        if(col==0)return (image?List.of("替换来源","图像帧数","原始载荷 SHA-256","替换载荷 SHA-256"):
                                List.of("初始源码","原始载荷")).get(row);
                        String v=model.substring(projection().length());
                        if(!image)return row==0?v:"B0 D0 · 空脚本";
                        Candidate entry=imported.get(v);
                        return switch(row){
                            case 0->entry==null?"保留原始载荷":entry.filename();
                            case 1->entry==null?"—":Integer.toString(entry.frames());
                            case 2->digest(original);
                            default->v;
                        };
                    },(row,col)->!image&&row==0&&col==1?v->change(model,v):null);
            table.getColumnModel().getColumn(1).setPreferredWidth(460);
            add(new JScrollPane(table));
            var actions=new JPanel(new FlowLayout(FlowLayout.LEADING));
            var edit=new JButton(image?"选择替换 IMG…":"编辑初始源码…");
            edit.setName(image?"select-native-img":"initialize-squirrel-source");
            edit.addActionListener(e->{if(!finishEditing()||!isWritable())return;
                String before=model;long stamp=version();
                if(image)chooseImage(before,stamp,edit);
                else {
                    var area=new JTextArea(before.substring(projection().length()),14,64);
                    if(JOptionPane.showConfirmDialog(this,new JScrollPane(area),"Squirrel 源码",JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION)
                        applyValue(before,stamp,area.getText());
                }
            });
            actions.add(edit);
            var reset=new JButton("保留原始载荷");
            reset.addActionListener(e->{if(finishEditing()&&isWritable())applyValue(model,version(),"");});
            actions.add(reset);add(actions,BorderLayout.NORTH);
        }
        private void chooseImage(String before,long stamp,JButton edit) {
            var chooser=new JFileChooser();
            chooser.setFileFilter(new FileNameExtensionFilter("Neople IMG","img"));
            if(chooser.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;
            Path file=chooser.getSelectedFile().toPath();
            edit.setEnabled(false);message.setText("正在校验图像帧…");
            new SwingWorker<String,Void>(){
                protected String doInBackground()throws IOException{return importImage(file);}
                protected void done(){
                    edit.setEnabled(true);
                    try {applyValue(before,stamp,get());}
                    catch(InterruptedException interrupted){Thread.currentThread().interrupt();}
                    catch(ExecutionException failure){message.setText("读取 IMG 失败："+failure.getCause().getMessage());}
                }
            }.execute();
        }
        private void applyValue(String before,long stamp,String v) {
            try{applyDialogEdit(before,stamp,change(before,v));}
            catch(IOException invalid){message.setText(invalid.getMessage());}
        }
        @Override String parse(String source)throws IOException{render(source);return source;}
        @Override String designTitle(){return image?"IMG 载荷修复":"空 Squirrel 初始化";}
        @Override protected void modelChanged(){}
        @Override protected String statusText(){return image?"原始载荷为 B0 区段。选择已确认来源的 IMG 后可在重开时编辑帧与像素。":"原始载荷只含 B0 文件头。填写源码后以 UTF-8 写回此路径。";}
    }
}
