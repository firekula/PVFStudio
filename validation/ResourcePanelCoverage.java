package studio.pvf.intellij;

import studio.pvf.core.*;
import studio.pvf.preview.EmbeddedPvfImage;
import studio.pvf.workspace.*;
import java.io.*;
import java.nio.charset.*;
import java.nio.file.*;
import java.util.*;

/**
 * Read-only inventory of the product's purpose routes. No workspace, asset extraction, or edits.
 * java ... studio.pvf.intellij.ResourcePanelCoverage output.tsv ACT1=path/to/script.pvf ...
 */
public final class ResourcePanelCoverage {
    private static final Set<String> ATTACHMENTS=Set.of(".exe",".rar",".lnk",".rtf",".xml",".dat",".img",".a",".bin");
    private static final Set<String> SCRIPT_COPIES=Set.of(".act(diff)",".obj(diff)",".mob(diff)",".ai(diff)",".atk(diff)",".als(diff)",".ptl(diff)");
    private record Group(String scope,String suffix,String directory){}
    private static final class Count {
        long n;final String sample;
        Count(String sample){this.sample=sample;}
    }
    private static <K> void count(Map<K,Count> counts,K key,String path){
        counts.computeIfAbsent(key,k->new Count(path)).n++;
    }
    private static String suffix(String p){
        int slash=p.lastIndexOf('/'),dot=p.lastIndexOf('.');
        return dot<=slash+1||dot==p.length()-1?"(none)":p.substring(dot);
    }
    private static String directory(String path){
        int i=path.lastIndexOf('/');if(i<0)return "/";
        String dir=path.substring(0,i);int depth=dir.indexOf('/');
        if(depth>=0){int third=dir.indexOf('/',depth+1);if(third>=0)dir=dir.substring(0,third);}
        return dir+"/";
    }
    private static String clean(String s){return s.replace('\t',' ').replace('\r',' ').replace('\n',' ');}
    private static void row(PrintWriter output,String... values){
        if(values[values.length-1].isEmpty())values[values.length-1]="-";
        output.print(String.join("\t",Arrays.stream(values).map(ResourcePanelCoverage::clean).toList()));
        output.print('\n');
    }
    public static void main(String[] args)throws Exception {
        if(args.length<2)throw new IllegalArgumentException("output.tsv sample=source.pvf ...");
        Path out=Path.of(args[0]).toAbsolutePath().normalize();
        for(int i=1;i<args.length;i++){
            String[] a=args[i].split("=",2);
            if(a.length!=2||a[0].isBlank()||!Files.isRegularFile(Path.of(a[1])))throw new IOException("缺少样本："+args[i]);
            Path p=Path.of(a[1]).toRealPath();if(p.equals(out)||Files.exists(out)&&Files.isSameFile(p,out))throw new IOException("输出与输入相同");
        }
        try(var output=new PrintWriter(Files.newBufferedWriter(out,StandardCharsets.UTF_8))){
            row(output,"sample","record","scope_or_format","group_or_suffix","count","sample_path_or_sha256","detail");
            for(int i=1;i<args.length;i++){
                String[] a=args[i].split("=",2);try(var archive=PvfArchive.open(Path.of(a[1]))){scan(a[0],archive,output);}
                output.flush();
            }
            if(output.checkError())throw new IOException("报告写入失败");
        }
    }
    private static Set<String> previousGaps(String sample)throws IOException {
        String inventory=System.getProperty("pvf.coverage.previous");
        if(inventory==null)return Set.of();
        Set<String> result=new HashSet<>();
        for(String line:Files.readAllLines(Path.of(inventory),StandardCharsets.UTF_8)){
            String[] fields=line.split("\t",-1);
            if(fields.length==7 && fields[0].equals(sample) && fields[1].equals("unmatched-entry"))result.add(fields[5]);
        }
        return result;
    }
    private static void scan(String sample,PvfArchive archive,PrintWriter out)throws Exception {
        var purposes=new TreeMap<String,Count>();var markers=new TreeMap<String,Count>();
        var suffixes=new TreeMap<String,Count>();var gaps=new LinkedHashMap<Group,Count>();
        var unmatchedByGrammar=new TreeMap<String,List<String>>();
        var charset=Charset.forName(archive.format()==PvfFormat.ACT1?"GBK":"Big5");
        BinaryScriptCodec.StringTable strings=archive.entries().stream().anyMatch(e->e.path().equals("stringtable.bin"))
                ? new BinaryScriptCodec.StringTable(archive.readBytes("stringtable.bin"),charset):null;
        BinaryScriptCodec.StringTable alternative=null;
        var former=previousGaps(sample);
        long candidates=0,missingEtc=0,missingOther=0,totalEtc=0;
        for(var e:archive.entries()){
            String path=e.path(),suffix=suffix(path);boolean etc=path.startsWith("etc/");
            if(etc)totalEtc++;
            boolean lang=!LanguageDesignPanel.kind(path).isEmpty();
            String k=ResourcePanelRegistry.forPath(path,false);
            boolean variant=BinaryAniCodec.isVariant(path);
            boolean scriptCopy=SCRIPT_COPIES.contains(suffix);
            boolean regional=k.equals("region-minimap");
            boolean koreanSample=k.startsWith("sample-");
            boolean probe=former.contains(path)|| !RemainingVariantRoutes.logicalPath(path,true).equals(path) || RemainingVariantRoutes.isEmptyMarker(path) ||variant||scriptCopy||regional||koreanSample||lang||ATTACHMENTS.contains(suffix)||path.endsWith("/.empty.")||path.equals(".empty.");
            if(e.length()==0)count(markers,"zero-byte",path);
            if(probe){
                byte[] data=archive.readBytes(e);
                boolean b0=BinaryScriptCodec.isScript(data);
                if(koreanSample){
                    Charset chosen=PvfTextEncoding.forEntry(archive.format(),path,data,charset,true);
                    try{
                        String source=TextCodec.decode(data,chosen);
                        boolean fields=switch(k){
                            case "sample-tutorial" -> !KoreanTipSamplePanel.read(source).cards().isEmpty();
                            case "sample-cashshop" -> !RecordBookDesignPanel.read(RecordBookProfiles.get(k),source,b0).sheets().get("npc info").isEmpty();
                            default -> {
                                var model=EtcRuleDocument.parse(k,source,b0);
                                yield !model.sheets().isEmpty()&&model.notes().isEmpty();
                            }
                        };
                        count(markers,(fields?"fields-found-":"incomplete-")+k+"-"+chosen.name(),path);
                    }catch(IOException malformed){count(markers,"format-unreadable-"+k,path);}
                }
                k=ResourcePanelRegistry.forPath(path,b0);
                if(scriptCopy||regional){
                    try{
                        String text=b0&&strings!=null?BinaryScriptCodec.decode(data,strings):TextCodec.decode(data,charset);
                        int fields = switch(k){
                            case "object","monster" -> ActorDesignPanel.parseActor(path,text,b0).cells().size();
                            case "action","ai","attack","animation-layers" -> MotionLogicPanel.parseMotion(path,text,b0).cells().size();
                            case "particle" -> (int)ParticleDesignPanel.parseEmitter(text,b0).rows().stream().filter(f->f.supported()).count();
                            case "region-minimap" -> RegionDesignPanel.parseRegion(k,text,b0).fields().size();
                            default -> 0;
                        };
                        count(markers,(fields>0?"fields-found-":"no-writable-fields-")+(regional?k:suffix),path);
                    }catch(IOException invalid){
                        count(markers,"format-unreadable-"+(regional?k:suffix),path);
                        if(regional&&b0&&strings!=null&&!charset.name().equalsIgnoreCase("GBK"))try{
                            if(alternative==null)alternative=new BinaryScriptCodec.StringTable(archive.readBytes("stringtable.bin"),Charset.forName("GBK"));
                            if(!RegionDesignPanel.parseRegion(k,BinaryScriptCodec.decode(data,alternative),true).fields().isEmpty())
                                count(markers,"fields-via-GBK-"+k,path);
                        }catch(IOException unsupported){ /* The primary failure remains in the inventory. */ }
                    }
                }
                if(variant){
                    try{
                        String source=BinaryAniCodec.isBinary(path,data)?BinaryAniCodec.decode(data,charset):
                                b0&&strings!=null?BinaryScriptCodec.decode(data,strings):TextCodec.decode(data,charset);
                        if(!BinaryAniCodec.hasFrameHeader(source))throw new IOException("没有可识别的帧头");
                        count(markers,"verified-animation-"+suffix,path);
                    }catch(IOException invalid){
                        k="";count(markers,"unsupported-animation-"+suffix,path);
                        String peer=RemainingAnimationRecovery.canonicalSibling(path);
                        if(!peer.isEmpty())try{
                            if(RemainingAnimationRecovery.fromSibling(peer,data,archive.readBytes(peer),charset)!=null)k="animation-recovery";
                        }catch(IOException missing){ /* A damaged variant without a donor remains unmatched. */ }
                    }
                }
                if(RemainingVariantRoutes.isEmptyMarker(path)||path.equals("stringtable.bin")||suffix.equals(".img")||suffix.equals(".a")||path.endsWith(".empty.")){
                    try{
                        var nativeAsset=BinaryResourceAsset.open(path,data,StandardCharsets.UTF_8);
                        if(nativeAsset!=null){k=nativeAsset.kind();count(markers,"native-"+k,path);}
                        else if(suffix.equals(".img"))count(markers,b0?"img-with-B0-script":"img-other-signature",path);
                    }catch(IOException invalid){k="";count(markers,"invalid-native-"+suffix,path);}
                }
                if(Set.of(".exe",".rar",".lnk",".rtf",".xml").contains(suffix)||path.endsWith("/config.dat")){
                    count(markers,"attachment-"+suffix+"-"+(NativeAttachmentCodec.matches(path,data)?"native-envelope":b0?"B0-script":"other-envelope"),path);
                }
                if(RemainingExecutableRecovery.candidate(path))try{
                    var tool=RemainingExecutableRecovery.fromSibling(path,data,archive.readBytes(RemainingExecutableRecovery.PEER));
                    if(tool!=null)k=tool.kind();
                }catch(IOException noDonor){ /* Other editions can use a valid executable at this path. */ }
                var repair=RemainingPayloadRepair.open(path,data);
                if(repair!=null)k=repair.kind();
                if(path.equals(RemainingEquipmentStats.PATH)){
                    try {k=RemainingEquipmentStats.open(path,data).kind();}catch(IOException malformed){k="";}
                }
                if(lang)count(markers,LanguageDesignPanel.kind(path)+"-"+(b0?"B0-script":NativeLanguageCodec.matches(path,data)?"native-source":"other-envelope"),path);
            }
            if(former.contains(path))row(out,sample,"previous-gap",etc?"etc":"outside-etc",k.isEmpty()?"unmatched":k,"1",path,suffix);
            if(!k.isEmpty()){
                count(purposes,k,path);candidates++;
            }else{
                String scope=etc?"etc":"outside-etc";if(etc)missingEtc++;else missingOther++;
                count(suffixes,scope+" "+suffix,path);count(gaps,new Group(scope,suffix,directory(path)),path);
                String grammar=scope+"\t"+grammar(archive,e,strings);
                unmatchedByGrammar.computeIfAbsent(grammar,g->new ArrayList<>()).add(path);
            }
        }
        row(out,sample,"archive",archive.format().name(),"entries",String.valueOf(archive.fileCount()),archive.sha256(),"");
        row(out,sample,"summary","all","route-candidates",String.valueOf(candidates),"","路径或受支持载荷候选。未解析全部字段");
        row(out,sample,"summary","etc","entries",String.valueOf(totalEtc),"","");
        row(out,sample,"summary","etc","unmatched",String.valueOf(missingEtc),"","");
        row(out,sample,"summary","outside-etc","unmatched",String.valueOf(missingOther),"","");
        purposes.forEach((k,c)->row(out,sample,"candidate","all",k,Long.toString(c.n),c.sample,""));
        markers.forEach((k,c)->row(out,sample,"payload-marker","all",k,Long.toString(c.n),c.sample,"签名或目录长度检查"));
        suffixes.forEach((k,c)->{String[] pair=k.split(" ",2);row(out,sample,"unmatched-suffix",pair[0],pair[1],Long.toString(c.n),c.sample,"");});
        var top=gaps.entrySet().stream().sorted(Comparator.<Map.Entry<Group,Count>>comparingLong(v->v.getValue().n).reversed()
                .thenComparing(e->e.getValue().sample)).toList();
        for(String scope:List.of("etc","outside-etc")){
            int n=0;
            for(var group:top){
                var k=group.getKey();if(!k.scope().equals(scope))continue;
                var c=group.getValue();
                String detail=n++<10?describe(archive,c.sample,strings):"";
                row(out,sample,"unmatched-directory",scope,k.directory()+"*"+k.suffix(),Long.toString(c.n),c.sample,detail);
            }
        }
        unmatchedByGrammar.forEach((key,paths)->{
            String[] g=key.split("\t",2);Collections.sort(paths);
            for(String p:paths)row(out,sample,"unmatched-entry",g[0],g[1],"1",p,suffix(p));
        });
        System.out.printf(Locale.ROOT,"%s %,d entries; %,d candidates; unmatched ETC %,d, other %,d%n",sample,archive.fileCount(),candidates,missingEtc,missingOther);
    }
    private static String grammar(PvfArchive archive,PvfEntry entry,BinaryScriptCodec.StringTable strings)throws IOException {
        if(entry.length()==0)return "零字节";
        if(entry.length()>8*1024*1024)return "载荷超过 8 MiB，未读正文";
        byte[] bytes=archive.readBytes(entry);
        if(BinaryScriptCodec.isScript(bytes)){
            if((bytes.length-2)%5!=0)return "B0 非对齐 token";
            var head=java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
            for(int i=2;i+4<bytes.length;i+=5)if(bytes[i]==5&&strings!=null){
                try{return "B0 "+strings.read(head.getInt(i+1));}catch(IOException invalid){return "B0 标签不可解码";}
            }
            return "B0 无标签";
        }
        if(bytes.length==1)return "单字节 0x"+HexFormat.of().formatHex(bytes);
        for(int i=0;i<Math.min(128,bytes.length);i++)if(bytes[i]==0)return "二进制字段 / 暂无可写结构";
        var text=new String(bytes,0,Math.min(4096,bytes.length),StandardCharsets.US_ASCII);
        var tag=java.util.regex.Pattern.compile("\\[[^\\r\\n\\]\\[]{1,80}\\]").matcher(text);
        return tag.find()?"文本 "+tag.group():"文本或不明字节 / 无可见标签";
    }
    private static String describe(PvfArchive a,String path,BinaryScriptCodec.StringTable table)throws IOException{
        var entry=a.entry(path);if(entry.length()==0)return "0 bytes";
        if(entry.length()>512*1024)return entry.length()+" bytes";
        var data=a.readBytes(entry);String source;
        if(BinaryScriptCodec.isScript(data)){
            if(table==null)return "B0 script";
            try{source=BinaryScriptCodec.decode(data,table);}
            catch(IOException invalid){return "B0 · "+invalid.getMessage();}
        }else {
            for(int i=0;i<Math.min(128,data.length);i++)if(data[i]==0)return "hex "+HexFormat.of().formatHex(data,0,Math.min(24,data.length));
            source=new String(data,0,Math.min(512,data.length),StandardCharsets.US_ASCII);
        }
        var tag=java.util.regex.Pattern.compile("\\[[^\\r\\n\\]\\[]{1,60}\\]").matcher(source);
        var found=new LinkedHashSet<String>();while(tag.find()&&found.size()<6)found.add(tag.group());
        if(!found.isEmpty())return "tags "+String.join(" ",found);
        return "hex "+HexFormat.of().formatHex(data,0,Math.min(24,data.length));
    }
}
