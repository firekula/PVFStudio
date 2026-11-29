package studio.pvf.intellij;

import studio.pvf.core.PvfArchive;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.BinaryScriptCodec;
import studio.pvf.workspace.PvfTextEncoding;
import studio.pvf.workspace.PvfWorkspace;


import java.io.IOException;
import java.nio.charset.*;
import java.util.*;
import java.util.regex.Pattern;

final class WdmReferenceCatalog {
    record Option(String id,String name,String path) { @Override public String toString(){return name+"/"+id;} }
    private static final Option NO_QUEST=new Option("-1","无需任务","");
    static final WdmReferenceCatalog EMPTY=new WdmReferenceCatalog(Map.of(),Map.of());
    private final Map<String,Option> dungeons,quests,disabledQuests;
    private final List<Option> dungeonOptions,questOptions;

    WdmReferenceCatalog(Map<String,Option> dungeons,Map<String,Option> quests){
        this(dungeons,quests,Map.of());
    }
    private WdmReferenceCatalog(Map<String,Option> dungeons,Map<String,Option> quests,Map<String,Option> disabledQuests){
        this.disabledQuests=Map.copyOf(disabledQuests);
        this.dungeons=Map.copyOf(dungeons);this.quests=Map.copyOf(quests);
        this.dungeonOptions=List.copyOf(dungeons.values());
        var list=new ArrayList<Option>();list.add(NO_QUEST);list.addAll(quests.values());questOptions=List.copyOf(list);
    }
    List<Option> options(WdmReferenceFields.Kind kind){return kind==WdmReferenceFields.Kind.DUNGEON?dungeonOptions:questOptions;}
    Option current(WdmReferenceFields.Kind kind,String value){
        if(value.equals("-1"))return kind==WdmReferenceFields.Kind.QUEST?NO_QUEST:new Option(value,"空地下城","");
        String key=value;
        try{key=Integer.toString(Integer.parseInt(value));}catch(NumberFormatException ignored){}
        var found=(kind==WdmReferenceFields.Kind.DUNGEON?dungeons:quests).get(key);
        if(found==null && kind==WdmReferenceFields.Kind.QUEST)found=disabledQuests.get(key);
        if(found!=null && found.id().equals(value))return found;
        return new Option(value,found!=null?found.name():value.isEmpty()?"空值":"未登记",found==null?"":found.path());
    }

    static WdmReferenceCatalog load(PvfWorkspace workspace,Map<String,String> open) throws IOException {
        var reader=new Reader(workspace,open);
        var dungeon=reader.index("dungeon/dungeon.lst");
        String questIndex=reader.exists("n_quest/quest.lst")?"n_quest/quest.lst":"quest/quest.lst";
        var quest=reader.index(questIndex);
        reader.tables=reader.index(reader.exists("n_string.lst")?"n_string.lst":"string.lst");
        String directory=questIndex.substring(0,questIndex.indexOf('/')+1);
        var inactive=new LinkedHashMap<String,Option>();
        for(var option:reader.options(reader.disabledQuests,directory,".qst").values())
            if(!quest.containsKey(Integer.parseInt(option.id())))inactive.put(option.id(),new Option(option.id(),"已停用·"+option.name(),option.path()));
        return new WdmReferenceCatalog(reader.options(dungeon,"dungeon/",".dgn"),reader.options(quest,directory,".qst"),inactive);
    }

    private static final class Reader {
        static final Charset CP950=Charset.forName("MS950");
        static final Pattern LOCALIZED=Pattern.compile("<(\\d+)::([^>]+)>");
        static final Pattern COMMENTED_QUEST=Pattern.compile("(?im)^\\h*//+\\h*(\\d+)\\h+`([^`\\r\\n]+\\.qst)`\\h*(?://[^\\r\\n]*)?$");
        final Map<Integer,String> disabledQuests=new TreeMap<>();
        final PvfWorkspace workspace;
        final Map<String,String> open;
        final Charset charset;
        final Map<Integer,Map<String,String>> locale=new HashMap<>();
        final BinaryScriptCodec.StringTable pool;
        Map<Integer,String> tables=Map.of();
        Reader(PvfWorkspace workspace,Map<String,String> open)throws IOException{
            this.workspace=workspace;this.open=open;this.charset=PvfTextEncoding.defaultCharset(workspace.archive().format());
            pool=workspace.contains("stringtable.bin")?new BinaryScriptCodec.StringTable(workspace.readBytes("stringtable.bin"),charset):null;
        }
        boolean exists(String path)throws IOException{return open.containsKey(path)||workspace.contains(path);}
        Map<Integer,String> index(String path)throws IOException {
            if(!exists(path))return Map.of();
            String text=open.get(path);
            if(text==null){
                byte[] data=workspace.readBytes(path);
                if(BinaryScriptCodec.isScript(data)){if(pool==null)return Map.of();text=BinaryScriptCodec.decode(data,pool);}
                else text=text(path,data);
            }
            if(path.endsWith("/quest.lst")){
                var comments=COMMENTED_QUEST.matcher(text);var ambiguous=new HashSet<Integer>();
                while(comments.find())try{
                    int id=Integer.parseInt(comments.group(1));String file=PvfArchive.normalizePath(comments.group(2));
                    var previous=disabledQuests.putIfAbsent(id,file);if(previous!=null && !previous.equals(file))ambiguous.add(id);
                }catch(NumberFormatException|IOException invalid){ /* Malformed comments carry no ownership. */ }
                ambiguous.forEach(disabledQuests::remove);
            }
            var tokens=SourceDocument.parse(text).tokens();
            var index=new TreeMap<Integer,String>();var conflicts=new HashSet<Integer>();
            for(int i=0;i+1<tokens.size();i++){
                var key=tokens.get(i);var name=tokens.get(i+1);
                if(name.kind()!=SourceDocument.Kind.STRING)continue;
                try {
                    int id=Integer.parseInt(key.raw());
                    String value=PvfArchive.normalizePath(name.value().replace('\\','/'));
                    String old=index.putIfAbsent(id,value);
                    if(old!=null&&!old.equals(value))conflicts.add(id);
                    i++;
                } catch(NumberFormatException|IOException invalid){ /* One malformed entry need not hide subsequent IDs. */ }
            }
            conflicts.forEach(index::remove);
            return index;
        }
        String text(String path,byte[] data){
            var chosen=PvfTextEncoding.forEntry(workspace.archive().format(),path,data,charset,true);
            return new String(data,chosen);
        }
        Map<String,Option> options(Map<Integer,String> index,String dir,String suffix)throws IOException {
            var options=new LinkedHashMap<String,Option>();
            for(var entry:index.entrySet()){
                String relative=entry.getValue(),id=entry.getKey().toString();
                if(!relative.endsWith(suffix))continue;
                String path=dir+relative;
                if(!exists(path) && relative.startsWith(dir))path=relative;
                if(!exists(path))continue;
                String name;
                try{name=name(path);}catch(IOException|NumberFormatException invalid){name="";}
                options.put(id,new Option(id,name.isBlank()?"无名称":name,path));
            }
            return options;
        }
        String name(String path)throws IOException {
            String text=open.get(path);
            if(text==null){
                byte[] data=workspace.readBytes(path);
                if(BinaryScriptCodec.isScript(data))return binaryName(data);
                text=text(path,data);
            }
            for(var section:SourceDocument.parse(text).sections()){
                if(!section.tag().equals("name")||section.values().isEmpty())continue;
                var values=section.values();var first=values.get(0);
                var key=LOCALIZED.matcher(first.value());
                if(key.matches())return localized(Integer.parseInt(key.group(1)),key.group(2));
                var type=NativeField.TYPED_WORD.matcher(first.raw());
                if(type.matches()){
                    int value=Integer.parseInt(type.group(2));
                    if(type.group(1).equals("7") && pool!=null)return literal(value);
                    if(type.group(1).equals("9") && values.size()>1 && pool!=null){
                        var ref=NativeField.TYPED_WORD.matcher(values.get(1).raw());
                        if(ref.matches() && ref.group(1).equals("10"))return localized(value,pool.get(Integer.parseInt(ref.group(2))));
                    }
                    return "";
                }
                return first.value();
            }
            return "";
        }
        String binaryName(byte[] data)throws IOException{
            if(pool==null || (data.length-2)%5!=0)return "";
            for(int pos=2;pos+9<data.length;pos+=5){
                if(data[pos]!=5)continue;
                String tag;
                try{tag=pool.get(word(data,pos));}catch(CharacterCodingException invalid){continue;}
                if(!tag.equalsIgnoreCase("[name]"))continue;
                int type=data[pos+5],value=word(data,pos+5);
                if(type==7)return literal(value);
                if(type==9 && pos+14<data.length && data[pos+10]==10)return localized(value,pool.get(word(data,pos+10)));
                return "";
            }
            return "";
        }
        String literal(int slot)throws IOException {
            try{return pool.get(slot);}
            catch(CharacterCodingException invalid){
                if(!charset.equals(Charset.forName("Big5")))throw invalid;
                return CP950.newDecoder().decode(java.nio.ByteBuffer.wrap(pool.raw(slot))).toString();
            }
        }
        static int word(byte[] data,int tag){
            return (data[tag+1]&255)|(data[tag+2]&255)<<8|(data[tag+3]&255)<<16|data[tag+4]<<24;
        }
        String localized(int table,String key)throws IOException {
            var values=locale.get(table);
            if(values==null){
                String path=tables.get(table);
                values=path==null||!exists(path)?Map.of():readLocale(path);
                locale.put(table,values);
            }
            return values.getOrDefault(key,"");
        }
        Map<String,String> readLocale(String path)throws IOException {
            String text=open.get(path);
            boolean nativeBytes=text==null;
            if(nativeBytes)text=new String(workspace.readBytes(path),StandardCharsets.ISO_8859_1);
            var values=new HashMap<String,String>();
            var encoding=path.endsWith(".chn.str")?Charset.forName("GBK"):charset.equals(Charset.forName("Big5"))?CP950:charset;
            for(var line:(Iterable<String>)text.lines()::iterator){
                int pivot=line.indexOf('>');
                if(pivot<1)continue;
                String key=line.substring(0,pivot).strip();
                if(key.startsWith("//") || key.startsWith("#"))continue;
                String value=line.substring(pivot+1).strip();
                if(nativeBytes){
                    try{value=encoding.newDecoder().decode(java.nio.ByteBuffer.wrap(value.getBytes(StandardCharsets.ISO_8859_1))).toString();}
                    catch(CharacterCodingException invalid){continue;}
                }
                values.put(key,value);
            }
            return values;
        }
    }
}
