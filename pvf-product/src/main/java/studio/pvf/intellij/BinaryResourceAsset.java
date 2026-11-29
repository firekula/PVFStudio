package studio.pvf.intellij;

import studio.pvf.preview.EmbeddedPvfImage;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.workspace.BinaryScriptCodec.StringTable;
import studio.pvf.workspace.PvfWorkspace;
import studio.pvf.workspace.TextCodec;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.*;

/** The editor document holds only changed fields. Original indexed bytes stay off the Swing document. */
final class BinaryResourceAsset extends BinaryAssetEditor {
    record State(String text,Map<Integer,String> strings,Map<EmbeddedPvfImage.Field,Integer> geometry,
                 Map<EmbeddedPvfImage.Pixel,Integer> pixels,String payload) {}
    final String path;
    final Charset charset;
    final StringTable table;
    final EmbeddedPvfImage image;
    private final byte[] initial;
    private byte[] persisted;
    private State saved;

    private BinaryResourceAsset(String path,byte[] bytes,Charset cs,StringTable table,EmbeddedPvfImage image)throws IOException {
        this.path=path;charset=cs;initial=bytes.clone();persisted=initial;this.table=table;this.image=image;
        saved=parse(projection());
    }
    static BinaryResourceAsset open(String path,byte[] bytes,Charset charset)throws IOException {
        if(path.equalsIgnoreCase("stringtable.bin"))return new BinaryResourceAsset(path,bytes,charset,new StringTable(bytes,charset),null);
        if(path.toLowerCase(Locale.ROOT).endsWith(".img")&&EmbeddedPvfImage.matches(bytes))
            return new BinaryResourceAsset(path,bytes,charset,null,EmbeddedPvfImage.open(bytes));
        String canonical=path.replace('\\','/').toLowerCase(Locale.ROOT);
        if(bytes.length<=65536&&(canonical.endsWith("/.empty.")||canonical.equals(".empty.")
                ||canonical.equals("character/mage/animation/zrr_ani/doll_mad/a.a")))
            return new BinaryResourceAsset(path,bytes,charset,null,null);
        return null;
    }
    private boolean emptyAttachment(){return table==null&&image==null;}
    String kind(){return emptyAttachment()?"empty":table==null?"image":"string-table";}
    String projection(){return emptyAttachment()?"// PVF 占位附件 · 字节改动\n":table==null?"// PVF IMG · 帧几何与像素改动\n":"// PVF stringtable.bin · 全局槽位改动\n";}
    ResourceDesignPanel<?> panel(ResourceDesignPanel.Apply apply){return emptyAttachment()?new EmptyAttachmentPanel(this,apply):new BinaryResourcePanel(this,apply);}
    String payload(State state){return state.payload()!=null?state.payload():HexFormat.ofDelimiter(" ").withUpperCase().formatHex(initial);}

    State parse(String text)throws IOException {
        if(!text.startsWith(projection()))throw new IOException("缺少二进制资源改动记录的表头");
        var strings=new LinkedHashMap<Integer,String>();var geometry=new LinkedHashMap<EmbeddedPvfImage.Field,Integer>();
        var pixels=new LinkedHashMap<EmbeddedPvfImage.Pixel,Integer>();
        String payload=null;
        for(String line:text.substring(projection().length()).split("\n")){
            if(line.isEmpty())continue;
            String[] entry=line.split("\t",-1);
            if(entry.length!=2)throw new IOException("每行需要一项字段和值，以制表符分隔");
            String[] key=entry[0].split(" ",-1);
            if(emptyAttachment()&&entry[0].equals("H")){
                if(payload!=null)throw new IOException("重复的附件载荷");
                byte[] bytes=decodeHex(entry[1]);payload=HexFormat.ofDelimiter(" ").withUpperCase().formatHex(bytes);
                continue;
            }
            try {
                int index=Integer.parseInt(key[1]);
                if(table!=null&&key.length==2&&key[0].equals("S")){
                    if(index<0||index>=table.size())throw new IOException("字符串槽位越界："+index);
                    String value=unescape(entry[1]);TextCodec.encode(value,charset);
                    if(strings.putIfAbsent(index,value)!=null)throw new IOException("重复的字符串槽位");
                } else if(image!=null&&key.length==3&&key[0].equals("F")){
                    var field=new EmbeddedPvfImage.Field(index,Integer.parseInt(key[2]));
                    int value=Integer.parseInt(entry[1]);image.checkField(field,value);
                    if(geometry.putIfAbsent(field,value)!=null)throw new IOException("重复的帧几何参数");
                } else if(image!=null&&key.length==4&&key[0].equals("P")){
                    var pixel=new EmbeddedPvfImage.Pixel(index,Integer.parseInt(key[2]),Integer.parseInt(key[3]));
                    if(!entry[1].matches("[0-9a-fA-F]{8}"))throw new IOException("像素颜色格式为 AARRGGBB");
                    image.checkPixel(pixel);
                    if(pixels.putIfAbsent(pixel,(int)Long.parseLong(entry[1],16))!=null)throw new IOException("重复的像素位置");
                } else throw new IOException("无法识别的资源字段："+entry[0]);
            } catch(IndexOutOfBoundsException|NumberFormatException error){throw new IOException("资源字段坐标或值无效："+entry[0],error);}
        }
        return new State(text,Map.copyOf(strings),Map.copyOf(geometry),Map.copyOf(pixels),payload);
    }
    private static byte[] decodeHex(String value)throws IOException{
        String compact=value.replace(" ","");
        if(compact.length()>131072)throw new IOException("占位附件载荷上限为 65536 字节");
        try{return HexFormat.of().parseHex(compact);}catch(IllegalArgumentException invalid){throw new IOException("请输入完整的十六进制字节，例如 41 42");}
    }
    ScriptEdit change(String text,String key,String value)throws IOException {
        String line=key+"\t"+(key.startsWith("S ")?escape(value):value)+"\n";
        int pos=text.indexOf("\n"+key+"\t");
        int start=pos<0?text.length():pos+1;
        int end=pos<0?start:text.indexOf('\n',start);
        end=end<0?text.length():pos<0?start:end+1;
        if(pos<0&&!text.endsWith("\n"))line="\n"+line;
        var edit=new ScriptEdit("修改资源字段",text,List.of(new ScriptEdit.Replacement(start,end,text.substring(start,end),line)));
        parse(edit.applyTo(text));return edit;
    }
    private static String escape(String value){return value.replace("\\","\\\\").replace("\n","\\n").replace("\r","\\r").replace("\t","\\t");}
    private static String unescape(String text)throws IOException {
        var result=new StringBuilder();
        for(int i=0;i<text.length();i++){
            char c=text.charAt(i);
            if(c=='\\'){
                if(++i>=text.length())throw new IOException("字符串转义未结束");
                c=switch(text.charAt(i)){case '\\'->'\\';case 'n'->'\n';case 'r'->'\r';case 't'->'\t';default->throw new IOException("无法识别的字符串转义");};
            }
            result.append(c);
        }
        return result.toString();
    }
    byte[] render(String text)throws IOException {
        var state=parse(text);
        if(emptyAttachment())return state.payload()==null?initial.clone():decodeHex(state.payload());
        return table==null?image.render(state.geometry(),state.pixels()):table.replace(state.strings());
    }
    void stage(PvfWorkspace workspace,String text)throws IOException {
        stage(workspace,path,text);
    }
    void stage(PvfWorkspace workspace,String currentPath,String text)throws IOException {
        var desired=parse(text);
        synchronized(workspace){
          synchronized(this){
            byte[] current=workspace.readBytes(currentPath),out=merge(current,desired);
            if(!Arrays.equals(current,out))workspace.stageBytes(currentPath,out);
            persisted=out;saved=desired;
          }
        }
    }
    synchronized byte[] renderCurrent(byte[] workspaceBytes,String text)throws IOException {
        return merge(workspaceBytes,parse(text));
    }
    private byte[] merge(byte[] current,State desired)throws IOException {
            if(emptyAttachment()){
                if(!Arrays.equals(current,persisted))throw new IOException("占位附件已由其他编辑修改，请重开此条目");
                return desired.payload()==null?initial.clone():decodeHex(desired.payload());
            }
            if(table==null){
                if(!Arrays.equals(current,persisted))throw new IOException("IMG 草稿已由其他编辑修改，请重开此条目");
                return image.render(desired.geometry(),desired.pixels());
            } else {
                var live=new StringTable(current,charset);
                var previous=new StringTable(persisted,charset);
                var slots=new TreeSet<>(saved.strings().keySet());slots.addAll(desired.strings().keySet());
                var updates=new LinkedHashMap<Integer,String>();
                for(int i:slots){
                    if(Objects.equals(saved.strings().get(i),desired.strings().get(i)))continue;
                    if(!previous.sameSlot(i,live))throw new IOException("字符串槽位 "+i+" 已被其他编辑修改，请重开此条目");
                    String value=desired.strings().get(i);updates.put(i,value==null?table.read(i):value);
                }
                return live.replace(updates);
            }
    }
    static String diff(String path,byte[] original,byte[] current,Charset charset)throws IOException {
        var a=open(path,original,charset);var b=open(path,current,charset);
        if(a==null||b==null||!a.kind().equals(b.kind()))return "资源格式发生变化";
        if(a.emptyAttachment())return "附件长度 "+original.length+" → "+current.length+" 字节\n首个字节差异位置："+Arrays.mismatch(original,current);
        var result=new StringBuilder();int changes=0;
        if(a.table!=null){
            result.append("字符串槽位 ").append(a.table.size()).append(" → ").append(b.table.size()).append('\n');
            for(int i=0;i<Math.max(a.table.size(),b.table.size());i++)if(!a.table.sameSlot(i,b.table)){
                changes++;if(changes<=200)result.append(i).append("  ").append(display(a.table,i)).append(" → ").append(display(b.table,i)).append('\n');
            }
        } else {
            result.append("IMG 帧数 ").append(a.image.size()).append(" → ").append(b.image.size()).append('\n');
            for(int i=0;i<Math.max(a.image.size(),b.image.size());i++){
                var old=i<a.image.size()?a.image.info(i):null;var now=i<b.image.size()?b.image.info(i):null;
                boolean payload=old==null||now==null||!a.image.samePayload(i,b.image);
                if(payload||!Objects.equals(old,now)){
                    changes++;if(changes<=200)result.append("帧 ").append(i).append("  ").append(old).append(" → ").append(now)
                            .append(payload?"  像素载荷或链接发生变化":"").append('\n');
                }
            }
        }
        return result.append("变化记录：").append(changes).toString();
    }
    @Override String describeChanges(byte[] original,byte[] workspaceBytes,String text)throws IOException {
        return diff(path,original,renderCurrent(workspaceBytes,text),charset);
    }
    private static String display(StringTable t,int i){
        if(i>=t.size())return "（无此槽）";
        if(t.length(i)>1024)return "（"+t.length(i)+" 字节）";
        try{return escape(t.read(i));}catch(IOException invalid){return "（编码不可解）";}
    }
}
