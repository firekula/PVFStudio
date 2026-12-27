package studio.pvf.intellij;

import studio.pvf.core.PvfArchive;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.ScriptEdit;
import studio.pvf.workspace.BinaryScriptCodec;
import studio.pvf.workspace.PvfTextEncoding;
import studio.pvf.workspace.TextCodec;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

/** Read-only per-entry audit of native controls in CBT, UI and town documents. */
public final class RegionalFieldAudit {
    static String escaped(String text){return text.replace("\r","\\r").replace("\n","\\n").replace("\t","\\t");}
    static boolean marker(SourceDocument.Token t){return t.kind()==SourceDocument.Kind.STRING && t.value().matches("\\[[^\\]]+\\]");}
    static boolean delimiter(String group,SourceDocument.Token t){
        if(group.equals("button-skin"))return marker(t);
        return group.equals("town") && (t.value().equalsIgnoreCase("[minimap rect]") || t.value().equalsIgnoreCase("[/minimap rect]"));
    }
    static String prove(String path,String kind,String text,byte[] original,Charset cp,boolean binary,BinaryScriptCodec.StringTable pool,byte[] poolBytes)throws Exception{
        ScriptEdit change=null;String field="";
        if(kind.equals("button-skin")){
            var m=ButtonSkinDesignPanel.read(text);
            int old=Integer.parseInt(m.buttons().getFirst().frames().getFirst().raw());
            change=m.frameEdit(0,0,Integer.toString(old+1));field="按钮 1 正常帧";
        }else{
            var m=RegionDesignPanel.parseRegion(kind,text,binary,path);
            for(var row:m.fields()){
                String value=row.value();
                String wanted=null;
                if(row.label().equals(RegionPurposeFields.NEW_CONTROL))wanted="100";
                else if(row.label().equals(RegionPurposeFields.NEW_IMAGE))wanted="Interface/newstyle/windows/PvP_Channel_list.img";
                else if(row.label().equals(RegionPurposeFields.EVENT_UI)&&row.token().range().start()==row.token().range().end())
                    wanted="UI/Event/EventFolderListPopupWindow/eventnotice001.ui";
                else if(!row.label().equals(RegionPurposeFields.STRINGS)&&!row.label().equals(RegionPurposeFields.INTS)&&value.matches("-?\\d+")){
                    long num=Long.parseLong(value);if(num<Integer.MAX_VALUE)wanted=Long.toString(num+1);
                }
                if(wanted!=null)try{change=m.edit(row,wanted);field=row.group()+" "+row.label();break;}catch(IOException invalid){/* try another valid physical value */}
            }
            if(change==null)for(var row:m.fields()){
                if(row.token().kind()!=SourceDocument.Kind.STRING || marker(row.token()))continue;
                change=m.edit(row,row.value()+"2");field=row.group()+" "+row.label();break;
            }
        }
        if(change==null)throw new IOException("没有可更改的原生字段");
        String next=change.applyTo(text),reopened;byte[] encoded;
        if(binary){
            byte[] baseline=original.length==0?new byte[]{(byte)0xB0,(byte)0xD0}:original;
            var compiled=BinaryScriptCodec.encode(next,baseline,pool);encoded=compiled.script();
            reopened=BinaryScriptCodec.decode(encoded,Arrays.equals(compiled.stringTable(),poolBytes)?pool:new BinaryScriptCodec.StringTable(compiled.stringTable(),cp));
        }else{encoded=TextCodec.encode(next,cp);reopened=TextCodec.decode(encoded,cp);}
        var wanted=SourceDocument.parse(next).tokens().stream().map(SourceDocument.Token::raw).toList();
        var actual=SourceDocument.parse(reopened).tokens().stream().map(SourceDocument.Token::raw).toList();
        if(Arrays.equals(original,encoded)||!wanted.equals(actual))throw new IOException("原生字段写回后不一致");
        if(kind.equals("button-skin"))ButtonSkinDesignPanel.read(reopened);else RegionDesignPanel.parseRegion(kind,reopened,binary,path);
        return field;
    }
    public static void main(String[] args)throws Exception{
        try(var out=Files.newBufferedWriter(Path.of(args[0]));var gaps=Files.newBufferedWriter(Path.of(args[1]))){
            out.write("sample\tpath\tkind\tencoding\tstate\tfields\tvalues\tmissing\tstatus\tverified_edit\tsource_bytes\tsha256\n");
            gaps.write("sample\tpath\tgroup\tsection\tmissing\tfirst\n");
            for(int i=2;i<args.length;i+=2)try(var archive=PvfArchive.open(Path.of(args[i+1]))){
                var fallback=PvfTextEncoding.defaultCharset(archive.format());String sample=args[i];
                BinaryScriptCodec.StringTable pool=null;byte[] poolBytes=null;
                if(archive.entries().stream().anyMatch(e->e.path().equals("stringtable.bin"))){
                    poolBytes=archive.readBytes("stringtable.bin");pool=new BinaryScriptCodec.StringTable(poolBytes,fallback);
                }
                for(var e:archive.entries()){
                    String path=e.path();
                    if(Boolean.getBoolean("pvf.audit.only") && !path.equals(System.getProperty("pvf.audit.example")))continue;
                    String kind=path.endsWith(".twn")?"town":path.endsWith(".ui")||path.endsWith(".ui.bk")?"ui":path.endsWith(".cbt")?"button-skin":"";
                    if(kind.isEmpty())continue;
                    var data=archive.readBytes(path);
                    boolean seed=data.length==0&&path.equals("ui/titlebook/normaltab.ui")&&pool!=null
                        &&BinaryScriptCodec.isScript(archive.readBytes("ui/titlebook/eventtab.ui"));
                    boolean b=seed||BinaryScriptCodec.isScript(data);var cp=PvfTextEncoding.forEntry(archive.format(),path,data,fallback,true);
                    String text="",error="",encoding=seed?"empty->B0":b?"B0":cp.name();
                    try{text=seed?"":b?BinaryScriptCodec.decode(data,pool):TextCodec.decode(data,cp);}
                    catch(Exception broken){error="DECODE "+broken;try{text=TextCodec.decode(data,Charset.forName("MS949"));encoding+="->MS949";}catch(Exception ignored){text="";}}
                    if(path.equals(System.getProperty("pvf.audit.example")) && sample.equals(System.getProperty("pvf.audit.sample",sample)))System.out.println(sample+" "+path+"\n"+text);
                    var source=SourceDocument.parse(text);Set<SourceDocument.Range> fields=new HashSet<>();String tested="";
                    try{
                        if(kind.equals("button-skin")){
                            for(var btn:ButtonSkinDesignPanel.read(text).buttons()){
                                fields.add(btn.image().range());for(var tok:btn.frames())fields.add(tok.range());
                            }
                        }else for(var field:RegionDesignPanel.parseRegion(kind,text,b,path).fields()){
                            fields.add(field.token().range());
                            if(Boolean.getBoolean("pvf.audit.regionTypes")&&field.label().equals("区域类型"))
                                System.out.println(sample+"\t"+field.value());
                        }
                        if(Boolean.getBoolean("pvf.audit.prove") && error.isEmpty())tested=prove(path,kind,text,data,cp,b,pool,poolBytes);
                    }catch(Exception failed){error+=" MODEL "+failed.getMessage();}
                    int n=0,missing=0;
                    for(var section:source.sections()){
                        String group=section.tag();var uncovered=new ArrayList<String>();
                        for(var t:section.values()){
                            if(delimiter(kind,t))continue;
                            n++;if(!fields.contains(t.range())){uncovered.add(t.raw());missing++;}
                        }
                        if(!uncovered.isEmpty())gaps.write(String.join("\t",sample,path,kind,escaped(section.tag()),Integer.toString(uncovered.size()),escaped(String.join(" ",uncovered.subList(0,Math.min(6,uncovered.size())))))+"\n");
                    }
                    out.write(String.join("\t",sample,path,kind,encoding,error.isEmpty()?"parsed":"failed",
                        Integer.toString(fields.size()),Integer.toString(n),Integer.toString(missing),escaped(error),escaped(tested),
                        Integer.toString(data.length),HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(data)))+"\n");
                }
                out.flush();gaps.flush();
            }
        }
    }
}
