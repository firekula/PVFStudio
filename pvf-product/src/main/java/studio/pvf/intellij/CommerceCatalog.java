package studio.pvf.intellij;

import studio.pvf.core.PvfArchive;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.workspace.BinaryScriptCodec;
import studio.pvf.workspace.PvfWorkspace;
import java.io.IOException;
import java.util.*;

/** Reads names, retail fields and town placements from the currently mounted PVF. Confined to the catalog worker. */
final class CommerceCatalog {
    record Option(String value,String text,String id) {
        Option(String value,String text){this(value,text,value);}
        @Override public String toString(){return id.isEmpty()?text:text+"/"+id;}
    }
    record Item(String path,String name,String price,String effects,String image,int frame) {}
    private final WdmReferenceCatalog.Reader reader;
    private final Map<Integer,Map<String,Option>> textChoices=new HashMap<>(),slotChoices=new HashMap<>();
    private final Map<String,String> productPaths=new LinkedHashMap<>(),npcPaths=new LinkedHashMap<>();
    private final Map<String,Item> products=new HashMap<>();
    private final Map<String,Set<String>> places=new HashMap<>();
    private final Map<Integer,Boolean> npcTags=new HashMap<>();
    private final Map<String,Set<String>> shopkeepers=new HashMap<>();
    private Map<String,Option> itemNames,npcNames;
    private String vocabularyDirectory="";
    private Map<String,Map<String,Option>> vocabulary=Map.of();
    private boolean mapsLoaded;

    CommerceCatalog(PvfWorkspace workspace,Map<String,String> overlay) throws IOException {
        reader=new WdmReferenceCatalog.Reader(workspace,overlay);
        reader.tables=reader.index(reader.exists("n_string.lst")?"n_string.lst":"string.lst");
    }
    static boolean relevant(String p){return p.endsWith(".equ") || p.endsWith(".stk") || p.endsWith(".lst") || p.endsWith(".str") ||
            p.endsWith(".npc") || p.endsWith(".twn") || p.endsWith(".map") || p.equals("stringtable.bin");}
    private void index(String file,String dir,String suffix,Map<String,String> paths)throws IOException {
        for(var record:reader.index(file).entrySet()){
            String id=record.getKey().toString(),path=record.getValue();
            if(!path.endsWith(suffix))continue;
            if(!path.startsWith(dir)||!reader.exists(path))path=dir+path;
            if(reader.exists(path)){
                String old=paths.putIfAbsent(id,path);
                if(old!=null&&!old.equals(path))paths.put(id,"");
            }
        }
    }
    private void productIndex()throws IOException{
        if(!productPaths.isEmpty())return;
        index("equipment/equipment.lst","equipment/",".equ",productPaths);
        index("stackable/stackable.lst","stackable/",".stk",productPaths);
    }
    private Map<String,Option> names(Map<String,String> paths,boolean allowEmpty)throws IOException{
        var out=new LinkedHashMap<String,Option>();
        if(allowEmpty)out.put("-1",new Option("-1","空位"));
        for(var e:paths.entrySet()){
            if(e.getValue().isEmpty())continue;
            String name;
            try{name=reader.name(e.getValue());}catch(IOException|IllegalArgumentException invalid){name="";}
            if(name.isBlank())name=e.getValue();
            out.put(e.getKey(),new Option(e.getKey(),name));
        }
        return Collections.unmodifiableMap(out);
    }
    Map<String,Option> items()throws IOException{
        if(itemNames==null){productIndex();itemNames=names(productPaths,true);}
        return itemNames;
    }
    Map<String,Option> npcs()throws IOException{
        if(npcNames==null){index("npc/npc.lst","npc/",".npc",npcPaths);npcNames=names(npcPaths,false);}
        return npcNames;
    }
    Map<String,Option> tables(){
        var out=new LinkedHashMap<String,Option>();reader.tables.forEach((id,path)->out.put(id.toString(),new Option(id.toString(),path)));
        return out;
    }
    Map<String,Map<String,Option>> suggestions(String owner)throws IOException {
        int slash=owner.lastIndexOf('/'),dot=owner.lastIndexOf('.');
        if(dot<0)return Map.of();
        String directory=owner.substring(0,slash+1),extension=owner.substring(dot),key=directory+"*"+extension;
        if(key.equals(vocabularyDirectory))return vocabulary;
        var collected=new HashMap<String,Map<String,Option>>();
        for(var path:reader.workspace.paths()){
            if(!path.startsWith(directory)||path.indexOf('/',directory.length())>=0||!path.endsWith(extension))continue;
            try{
                boolean binary=BinaryScriptCodec.isScript(reader.workspace.readBytes(path));
                String text=source(path);
                var model=(extension.equals(".equ")?EquipmentDocument.parse(text,binary):ItemDesignPanel.parseItem(text,binary)).withNativeFields();
                var roles=CommerceChoices.roles(model);
                for(var e:roles.entrySet()){
                    if(!e.getValue().startsWith("seen:"))continue;
                    String raw=model.cells().get(e.getKey()).value();
                    if(raw.isBlank()||raw.length()>500||raw.contains("\n")||raw.contains("\r"))continue;
                    collected.computeIfAbsent(e.getValue(),ignored->new LinkedHashMap<>()).putIfAbsent(raw,new Option(raw,raw,""));
                }
            }catch(IOException|IllegalArgumentException unavailable){ /* Other readable siblings still supply field suggestions. */ }
        }
        vocabularyDirectory=key;vocabulary=collected;return collected;
    }
    Map<String,Option> strings(int table,boolean slot)throws IOException{
        var cache=slot?slotChoices:textChoices;
        if(cache.containsKey(table))return cache.get(table);
        String path=reader.tables.get(table);
        var out=new LinkedHashMap<String,Option>();
        if(path!=null && reader.exists(path)){
            reader.localized(table,"");
            var values=reader.locale.get(table);
            if(slot && reader.pool!=null){
                for(int i=0;i<reader.pool.size();i++){
                    try {
                        var key=reader.pool.read(i);var content=values.get(key);
                        if(content!=null){String raw=Integer.toString(i);out.put(raw,new Option(raw,display(content),"<"+table+"::"+key+">"));}
                    }catch(IOException invalid){ /* Opaque slot. */ }
                }
            }else if(!slot)for(var e:values.entrySet()){
                String reference="<"+table+"::"+e.getKey()+">";
                out.put(reference,new Option(reference,display(e.getValue()),reference));
            }
        }
        var result=Collections.unmodifiableMap(out);cache.put(table,result);return result;
    }
    private static String display(String text){return text.replace("\\n"," ").replace("\\r","").replace("%%","%");}
    private String field(String raw,String defaultValue)throws IOException{
        var link=WdmReferenceCatalog.Reader.LOCALIZED.matcher(raw);
        if(link.matches()){
            String text=reader.localized(Integer.parseInt(link.group(1)),link.group(2));
            return text.isEmpty()?raw:text;
        }
        return raw.isEmpty()?defaultValue:raw;
    }
    private String source(String p)throws IOException{
        var open=reader.open.get(p);if(open!=null)return open;
        byte[] data=reader.workspace.readBytes(p);
        if(BinaryScriptCodec.isScript(data))return reader.pool==null?"":BinaryScriptCodec.decode(data,reader.pool);
        return reader.text(p,data);
    }
    private String value(SourceDocument doc,String tag)throws IOException{
        var fields=doc.sections(tag);if(fields.isEmpty())return "";
        var v=fields.getFirst().values();if(v.isEmpty())return "";
        var first=v.getFirst();
        var bank=NativeField.TYPED_WORD.matcher(first.raw());
        if(bank.matches()&&bank.group(1).equals("9")&&v.size()>1&&reader.pool!=null){
            var key=NativeField.TYPED_WORD.matcher(v.get(1).raw());
            if(key.matches()&&key.group(1).equals("10"))return reader.localized(Integer.parseInt(bank.group(2)),reader.pool.get(Integer.parseInt(key.group(2))));
        }
        return field(first.value(),"");
    }
    Item item(String id)throws IOException{
        if(products.containsKey(id))return products.get(id);
        productIndex();String path=productPaths.get(id);if(path==null||path.isEmpty())return null;
        String text=source(path);var doc=SourceDocument.parse(text);
        String name=value(doc,"name");
        var descriptions=new LinkedHashSet<String>();
        for(var tag:List.of("basic explain","detail explain","explain")){
            String detail=value(doc,tag);if(!detail.isBlank())descriptions.add(detail);
        }
        for(var section:doc.sections("stat change")){
            var values=section.values();
            for(int i=0;i+2<values.size();i+=3){
                String stat=values.get(i+2).value(),op=values.get(i).value(),amount=values.get(i+1).value();
                descriptions.add(STATS.getOrDefault(stat,stat)+" "+op+amount);
            }
        }
        String duration=value(doc,"stat change duration");
        if(!duration.isBlank())descriptions.add("持续 "+duration+" ms");
        if(path.endsWith(".equ")){
            try{
                var equipment=EquipmentDocument.parse(text,BinaryScriptCodec.isScript(reader.workspace.readBytes(path)));
                for(var attribute:equipment.cells())if(attribute.group().equals("战斗属性"))
                    descriptions.add(attribute.label()+" "+attribute.value());
            }catch(IOException unavailable){ /* Literal descriptions remain available for irregular equipment scripts. */ }
        }
        String flavor=value(doc,"flavor text");if(!flavor.isBlank())descriptions.add(flavor);
        String image="";int frame=-1;
        var icons=doc.sections("icon");if(!icons.isEmpty()&&icons.getFirst().values().size()>=2){
            var icon=icons.getFirst().values();
            image=icon.getFirst().value();
            try{frame=Integer.parseInt(icon.get(1).raw());}catch(NumberFormatException ignored){}
        }
        String price=value(doc,"price");var costs=new ArrayList<String>();
        for(var materials:doc.sections("need material")){
            var tokens=materials.values();if(tokens.isEmpty()||tokens.size()%2!=0)continue;
            for(int i=0;i<tokens.size();i+=2){
                String material=tokens.get(i).raw(),quantity=tokens.get(i+1).raw();
                if(!CatalogFieldsPanel.integer(tokens.get(i))||!CatalogFieldsPanel.integer(tokens.get(i+1)))continue;
                var option=items().get(material);costs.add((option==null?"未登记/"+material:option.toString())+" × "+quantity);
            }
        }
        if(!costs.isEmpty()){if(!price.isBlank())costs.addFirst(price+" 金币");price=String.join(" + ",costs);}
        var item=new Item(path,name,price,String.join("\n",descriptions).replace("\\n","\n").replace("%%","%"),image,frame);
        products.put(id,item);return item;
    }
    private static final Map<String,String> STATS=Map.ofEntries(
        Map.entry("physical attack","力量"),Map.entry("magical attack","智力"),Map.entry("physical defense","体力"),
        Map.entry("magical defense","精神"),Map.entry("physical critical hit","物理暴击率"),Map.entry("magical critical hit","魔法暴击率"),
        Map.entry("attack speed","攻击速度"),Map.entry("move speed","移动速度"),Map.entry("cast speed","施放速度"),
        Map.entry("hp max","最大 HP"),Map.entry("mp max","最大 MP"));
    String locations(String npc)throws IOException{
        if(!mapsLoaded)loadMaps();
        return String.join("\n",places.getOrDefault(npc,Set.of()));
    }
    private void loadMaps()throws IOException{
        var towns=new LinkedHashMap<String,String>();index("town/town.lst","town/",".twn",towns);
        var townRooms=new HashSet<String>();
        for(String town:towns.values()){
            if(town.isEmpty())continue;
            try{
                var doc=SourceDocument.parse(source(town));String name=value(doc,"name");
                if(name.isBlank())name=town;
                for(var area:doc.sections("area")){
                    for(var t:area.values()){
                        if(!t.value().toLowerCase(Locale.ROOT).endsWith(".map"))continue;
                        String map=PvfArchive.normalizePath(t.value());if(!map.startsWith("map/"))map="map/"+map;
                        if(!reader.exists(map))continue;
                        addPlacements(map,name,source(map));townRooms.add(map);
                    }
                }
            }catch(IOException|IllegalArgumentException invalid){ /* Other towns may still supply the location. */ }
        }
        for(var map:reader.workspace.paths()){
            if(!map.startsWith("map/")||!map.endsWith(".map")||townRooms.contains(map))continue;
            try{
                String open=reader.open.get(map);
                if(open!=null){addPlacements(map,"",open);continue;}
                byte[] bytes=reader.workspace.readBytes(map);
                if(containsNpcSection(bytes))addPlacements(map,"",BinaryScriptCodec.isScript(bytes)?
                        BinaryScriptCodec.decode(bytes,reader.pool):reader.text(map,bytes));
            }catch(IOException|IllegalArgumentException unavailable){ /* Keep other placements when an unrelated map is damaged. */ }
        }
        mapsLoaded=true;
    }
    private boolean containsNpcSection(byte[] bytes)throws IOException{
        if(BinaryScriptCodec.isScript(bytes)){
            if(reader.pool==null)return false;
            for(int pos=2;pos+4<bytes.length;pos+=5)if(bytes[pos]==5){
                int slot=WdmReferenceCatalog.Reader.word(bytes,pos);Boolean match=npcTags.get(slot);
                if(match==null){match=reader.pool.get(slot).equalsIgnoreCase("[npc]");npcTags.put(slot,match);}
                if(match)return true;
            }
        }else for(int i=0;i+4<bytes.length;i++){
            if(bytes[i]=='[' && (bytes[i+1]|32)=='n' && (bytes[i+2]|32)=='p' && (bytes[i+3]|32)=='c' && bytes[i+4]==']')return true;
        }
        return false;
    }
    private void addPlacements(String map,String town,String text)throws IOException{
        var room=SourceDocument.parse(text);String title=value(room,"map name");
        // Several ACT1/C2 maps share the Korean "PVP no name" placeholder.
        if(title.equals("PVP 노네임")||title.equals("PVP 畴匙烙"))title="";
        String where=(town.isBlank()?"":town+" · ")+(title.isBlank()?"":title+" · ")+map;
        for(var listing:room.sections("npc")){
            var v=listing.values();
            for(int i=0;i+1<v.size();i++){
                if(!CatalogFieldsPanel.integer(v.get(i)) || !Set.of("[left]","[right]").contains(v.get(i+1).value().toLowerCase(Locale.ROOT)))continue;
                String point=i+3<v.size()&&CatalogFieldsPanel.integer(v.get(i+2))&&CatalogFieldsPanel.integer(v.get(i+3))?
                        " ("+v.get(i+2).raw()+", "+v.get(i+3).raw()+")":"";
                places.computeIfAbsent(v.get(i).raw(),unused->new LinkedHashSet<>()).add(where+point);
            }
        }
    }
    Set<String> sellers(String path)throws IOException {
        if(shopkeepers.isEmpty()){
            npcs();var shops=new HashMap<String,String>();index("itemshop/itemshop.lst","itemshop/",".shp",shops);
            for(var e:npcPaths.entrySet()){
                if(e.getValue().isEmpty())continue;
                try{
                    var doc=SourceDocument.parse(source(e.getValue()));
                    for(var role:doc.sections("role")){
                        var values=role.values();
                        for(int i=0;i+1<values.size();i++)if(values.get(i).value().equalsIgnoreCase("[item shop]")){
                            String shop=shops.get(values.get(i+1).raw());
                            if(shop!=null)shopkeepers.computeIfAbsent(shop,k->new LinkedHashSet<>()).add(e.getKey());
                        }
                    }
                }catch(IOException|IllegalArgumentException invalid){ /* Other NPCs remain available. */ }
            }
            shopkeepers.putIfAbsent("",Set.of());
        }
        return shopkeepers.getOrDefault(path,Set.of());
    }
}
