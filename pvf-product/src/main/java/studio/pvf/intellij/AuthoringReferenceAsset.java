package studio.pvf.intellij;

import studio.pvf.core.PvfArchive;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.BinaryScriptCodec;
import studio.pvf.workspace.PvfWorkspace;
import studio.pvf.workspace.NativeAttachmentCodec;

import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;

/** The 70S2 documentation pack contains PVF script tokens in these RTF-named entries. */
final class AuthoringReferenceAsset extends BinaryAssetEditor {
    static final String KIND="author-reference-fragment";
    static final String IMPORT="从其他 PVF 导入同路径 RTF…";
    static final String KEEP="保留原生参考片段";
    private static final String PREFIX="#分别存储的同路径 RTF ";
    private static final Set<String> PATHS=Set.of(
            "apc function history","how to edit key","destination select","apc function & use","apc tool info",
            "apc bug report","how to edit ai","death tower bug report","apc suggestion","on off skill list",
            "how to edit aic","apc knowhow & attention");
    private record Donor(byte[] bytes,String filename,String sha){}
    private final Map<String,Donor> donors=new ConcurrentHashMap<>();
    private final String original,entry;
    private final Charset charset;
    private final Path sourceArchive;
    private byte[] saved,previousScript;
    private String previousProjection;

    static boolean matches(String path,boolean script){
        String dir="aicharacter/doc/";
        return script && path.startsWith(dir) && path.endsWith(".rtf")&&PATHS.contains(path.substring(dir.length(),path.length()-4));
    }
    static AuthoringReferenceAsset open(PvfWorkspace workspace,String path,byte[] bytes,Charset charset)throws IOException{
        if(!matches(path,BinaryScriptCodec.isScript(bytes)))return null;
        return new AuthoringReferenceAsset(workspace.archive().sourcePath(),path,bytes,workspace.readText(path,charset),charset);
    }
    private AuthoringReferenceAsset(Path sourceArchive,String entry,byte[] bytes,String original,Charset charset)throws IOException{
        Fragment.read(original);
        this.sourceArchive=sourceArchive;this.entry=entry;this.original=original;this.charset=charset;
        saved=bytes.clone();previousScript=saved;previousProjection=original;
    }
    @Override String kind(){return KIND;}
    @Override String projection(){return original;}
    private Donor selected(String text)throws IOException{
        if(!text.startsWith(PREFIX))return null;
        Donor candidate=donors.get(text.substring(PREFIX.length()).strip());
        if(candidate==null)throw new IOException("请重新选择并校验来源 PVF");
        return candidate;
    }
    private Donor load(Path file)throws IOException{
        if(Files.isSameFile(sourceArchive,file))throw new IOException("请选择其他版本的 PVF");
        byte[] bytes;
        try(var archive=PvfArchive.open(file)){bytes=archive.readBytes(entry);}
        // Match the destination editor's actual RTF parser and encoding selection before offering an import.
        if(BinaryScriptCodec.isScript(bytes))throw new IOException("所选包的同路径条目也是原生参考片段");
        var text=NativeAttachmentCodec.decode(entry,bytes,charset);
        AttachmentDocument.parse("rich-text",text);
        String sha=RemainingPayloadRepair.digest(bytes);
        var donor=new Donor(bytes,file.getFileName().toString(),sha);
        donors.put(sha,donor);return donor;
    }
    private ScriptEdit choose(String current,Donor donor){
        return new ScriptEdit("导入同路径 RTF",current,List.of(new ScriptEdit.Replacement(0,current.length(),current,PREFIX+donor.sha)));
    }
    @Override void stage(PvfWorkspace workspace,String path,String text)throws IOException{
        synchronized(workspace){
            if(!Arrays.equals(saved,workspace.readBytes(path)))throw new IOException("参考片段已变化，请重新打开");
            var donor=selected(text);
            if(donor!=null){
                if(BinaryScriptCodec.isScript(saved))workspace.requireScriptProjection(path,previousProjection,charset);
                if(!Arrays.equals(saved,donor.bytes))workspace.stageBytes(path,donor.bytes);
                saved=donor.bytes;
            }else{
                Fragment.read(text);
                if(BinaryScriptCodec.isScript(saved))workspace.stageEditorText(path,text,charset,previousProjection);
                else workspace.stageRestoredScript(path,saved,previousScript,previousProjection,text,charset);
                saved=workspace.readBytes(path);previousScript=saved;previousProjection=workspace.readText(path,charset);
            }
        }
    }
    @Override String describeChanges(byte[] baseline,byte[] live,String text)throws IOException{
        if(!Arrays.equals(live,saved))throw new IOException("参考片段已变化，请重新打开");
        var donor=selected(text);
        if(donor!=null)return "同路径原件 "+donor.filename+" · "+donor.bytes.length+" 字节 · SHA-256 "+donor.sha;
        return "原始载荷 "+baseline.length+" 字节 · 当前参考片段 "+Fragment.read(text).source.tokens().size()+" 个原生字段";
    }
    @Override ResourceDesignPanel<?> panel(ResourceDesignPanel.Apply apply){return new Panel(apply);}

    record Fragment(SourceDocument source, NativeSectionsPanel.Outline words, Donor donor){
        static Fragment read(String text)throws IOException{
            var doc=SourceDocument.parse(text);
            if(!doc.diagnostics().isEmpty())throw new IOException(doc.diagnostics().getFirst().message());
            return new Fragment(doc,new NativeSectionsPanel.Outline(doc,List.of(),true),null);
        }
        String value(int index)throws IOException{
            var t=source.tokens().get(index);
            return t.kind()==SourceDocument.Kind.TAG?t.value():words.value(t);
        }
        ScriptEdit edit(int index,String value)throws IOException{
            var token=source.tokens().get(index);
            if(token.kind()==SourceDocument.Kind.TAG)return source.replace("修改参考标签",token.range(),heading(value));
            return words.edit(token,value);
        }
        ScriptEdit add(String type,String value)throws IOException{
            String nativeValue=switch(type){
                case "整数" -> Integer.toString(NativeField.integer(value));
                case "浮点数" -> NativeField.literal(new SourceDocument.Token(SourceDocument.Kind.ATOM,"0.0f",new SourceDocument.Range(0,0)),value.replaceFirst("[fF]$",""),true);
                case "字符串" -> BinaryScriptCodec.quote(value);
                case "标签" -> heading(value);
                default -> throw new IOException("请选择字段类型");
            };
            int at=source.text().length();
            return source.replace("新增参考字段",new SourceDocument.Range(at,at),source.newline()+nativeValue+source.newline());
        }
        static String heading(String name)throws IOException{
            String clean=name.strip();
            if(clean.isEmpty()||clean.equals("/")||clean.matches("(?s).*[\\[\\]\\p{Cntrl}].*"))throw new IOException("请输入可用的原生标签名");
            return "["+clean+"]";
        }
    }

    private final class Panel extends CatalogFieldsPanel<Fragment>{
        final JComboBox<String> newType=new JComboBox<>(new String[]{"整数","字符串","浮点数","标签"});
        Panel(Apply apply){
            super(KIND,apply);
            var grid=grid("resource-values",new String[]{"位置","原生类型","值"},()->model.donor==null?model.source.tokens().size()+2:1,
                    (r,c)->{
                        if(r==0)return c==0?"导出内容":c==1?"来源":model.donor==null?KEEP:model.donor.filename;
                        int idx=r-1;
                        if(idx==model.source.tokens().size())return c==0?"新增字段":c==1?newType.getSelectedItem().toString():"";
                        var t=model.source.tokens().get(idx);
                        if(c==0)return Integer.toString(idx+1);
                        if(c==1)return switch(t.kind()){case TAG->"标签";case STRING->"字符串";case ATOM->t.raw().startsWith("@")?
                                t.raw().split("\\(",2)[0]:t.raw().endsWith("f")?"浮点数":"整数";};
                        try{return model.value(idx);}catch(IOException invalid){return invalid.getMessage();}
                    },(r,c)->{
                        if(r==0||c!=2)return null;
                        int idx=r-1;return idx==model.source.tokens().size()?v->model.add((String)newType.getSelectedItem(),v):v->model.edit(idx,v);
                    });
            var toolbar=new JPanel(new FlowLayout(FlowLayout.LEADING,6,0));
            toolbar.add(new JLabel("新增字段类型"));toolbar.add(newType);
            var browse=new JButton(IMPORT);browse.setName("import-authoring-reference");toolbar.add(browse);
            newType.addActionListener(e->{if(!grid.isEditing())refresh(grid);});
            browse.addActionListener(e->browse());
            add(toolbar,BorderLayout.NORTH);add(new JScrollPane(grid));
        }
        private void browse(){
            if(model==null || !isWritable() || !finishEditing())return;
            var file=new JFileChooser();file.setFileFilter(new FileNameExtensionFilter("PVF 资源包","pvf"));
            if(file.showOpenDialog(this)!=JFileChooser.APPROVE_OPTION)return;
            var snapshot=model;long when=version();Path path=file.getSelectedFile().toPath();
            new SwingWorker<Donor,Void>(){
                @Override protected Donor doInBackground()throws IOException{return load(path);}
                @Override protected void done(){
                    try{applyDialogEdit(snapshot,when,choose(snapshot.source.text(),get()));}
                    catch(InterruptedException ex){Thread.currentThread().interrupt();}
                    catch(ExecutionException ex){message.setText("读取同路径 RTF 失败："+ex.getCause().getMessage());}
                    catch(IOException invalid){message.setText(invalid.getMessage());}
                }
            }.execute();
        }
        @Override Fragment parse(String text)throws IOException{
            var donor=selected(text);
            if(donor==null)return Fragment.read(text);
            return new Fragment(SourceDocument.parse(text),null,donor);
        }
        @Override String designTitle(){return "作者参考片段";}
        @Override protected void modelChanged(){}
        @Override protected String statusText(){
            return model.donor==null?"本版本原文为 B0 D0 参考片段 · "+model.source.tokens().size()+" 个原生字段":
                    "将导出 "+entry+" 的 RTF 原件 · "+model.donor.bytes.length+" 字节 · SHA-256 "+model.donor.sha;
        }
    }
}
