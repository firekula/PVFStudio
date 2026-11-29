package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import studio.pvf.preview.ResourceScript;
import studio.pvf.sceneedit.MapDocument;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;
import studio.pvf.workspace.BinaryView;
import java.io.IOException;
import java.util.*;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;

/** Finds direct references in the mounted archive, using registered IDs only at typed positions. */
final class IncomingReferences {
    record Hit(String source, int line, int start, int end, String spelling, String kind) {
        @Override public String toString() { return source + "    第 " + line + " 行    " + kind + "    " + spelling; }
    }
    record Result(List<Hit> hits, int scanned, int skipped, boolean limited, boolean incompleteIds) {}
    private static final int LIMIT = 10000;
    private static final Pattern LINK = Pattern.compile("<(\\d+)::[^<>]+>|@9\\((\\d+)\\)");
    private static final Pattern CODE_STRINGS = Pattern.compile("//[^\\n]*|/\\*[\\s\\S]*?\\*/|<!--(?:[\\s\\S]*?)-->|\"((?:\\\\.|[^\"\\\\])*)\"|'((?:\\\\.|[^'\\\\])*)'");
    private static final Pattern LUA_STRINGS = Pattern.compile("--\\[(=*)\\[[\\s\\S]*?(?:\\]\\1\\]|\\z)|--[^\\n]*|"
            +"\\[(?<eq>=*)\\[(?<block>[\\s\\S]*?)\\]\\k<eq>\\]|"
            +"\"(?<dq>(?:\\\\.|[^\"\\\\])*)\"|'(?<sq>(?:\\\\.|[^'\\\\])*)'");
    private final String target, suffix, basename;
    private final Set<String> paths;
    private final Set<Integer> ids = new HashSet<>();
    private final SkillReferenceIndex skills = new SkillReferenceIndex();
    private final List<Hit> hits = new ArrayList<>();

    private IncomingReferences(String target, Set<String> paths) {
        this.target = target;
        this.paths = paths;
        basename = target.substring(target.lastIndexOf('/')+1);
        suffix = basename.contains(".") ? basename.substring(basename.lastIndexOf('.')) : "";
    }
    static Result scan(String target, Set<String> paths, GameScript.Lookup lookup, BooleanSupplier cancelled,
                       IntConsumer progress) throws IOException {
        if(cancelled.getAsBoolean())return new Result(List.of(),0,0,false,false);
        var search = new IncomingReferences(target, paths);
        String index = search.index();
        boolean incompleteIds=search.suffix.equals(".skl") && !search.skills.load(target,paths,lookup,cancelled);
        if(index!=null){
            try{
                if(!paths.contains(index))throw new IOException("索引缺失");
                String text=lookup.read(index);
                if(text==null || BinaryView.isView(text))throw new IOException("索引不可读");
                var rows=IndexDocument.parse("index",text,text.startsWith("#PVF_File")).rows();
                // The last definition is the effective binding for a repeated ID.
                var bindings=new HashMap<Integer,String>();
                for(var row:rows)bindings.put(Integer.parseInt(row.key()),row.value());
                for(var binding:bindings.entrySet())if(search.pointsToTarget(index,binding.getValue()))search.ids.add(binding.getKey());
            }catch(IOException|IllegalArgumentException unavailable){incompleteIds=true;}
        }
        if(cancelled.getAsBoolean())return new Result(List.of(),0,0,false,incompleteIds);
        int scanned=0, skipped=0;
        for (String owner : new TreeSet<>(paths)) {
            if (cancelled.getAsBoolean() || search.hits.size() >= LIMIT) break;
            if ((scanned++ & 127) == 0) progress.accept(scanned);
            try {
                String text = lookup.read(owner);
                if (text == null || BinaryView.isView(text)) { skipped++; continue; }
                search.inspect(owner,text.replace("\r\n","\n").replace('\r','\n'));
            } catch (IOException | IllegalArgumentException unreadable) { skipped++; }
        }
        return new Result(List.copyOf(search.hits),scanned,skipped,search.hits.size() >= LIMIT,incompleteIds);
    }
    private String index() {
        return switch (suffix) {
            case ".shp" -> "itemshop/itemshop.lst";
            case ".mob" -> "monster/monster.lst";
            case ".npc" -> "npc/npc.lst";
            case ".obj" -> "passiveobject/passiveobject.lst";
            case ".map" -> "map/map.lst";
            case ".dgn" -> "dungeon/dungeon.lst";
            case ".stk" -> "stackable/stackable.lst";
            case ".equ" -> "equipment/equipment.lst";
            case ".qst" -> paths.contains("n_quest/quest.lst") ? "n_quest/quest.lst" : "quest/quest.lst";
            case ".str" -> paths.contains("n_string.lst") ? "n_string.lst" : "string.lst";
            default -> null;
        };
    }
    private boolean pointsToTarget(String owner, String reference) {
        String value=reference.toLowerCase(Locale.ROOT).replace("\\\\","/").replace('\\','/');
        if (!(value.equals(basename) || value.endsWith("/"+basename))) return false;
        for(String path : ResourceScript.animationCandidates(owner,value)) if(paths.contains(path))return target.equals(path);
        return false;
    }
    private boolean typedOwner(String owner) {
        if (suffix.equals(".skl")) return skills.mayReference(owner);
        if (ids.isEmpty()) return false;
        if(owner.endsWith(".qst") && Set.of(".mob",".dgn",".npc",".stk",".equ",".qst").contains(suffix))return true;
        return switch (suffix) {
            case ".shp" -> owner.endsWith(".npc");
            case ".str" -> true;
            case ".qst", ".dgn" -> owner.endsWith(".wdm") || suffix.equals(".dgn") && owner.endsWith(".map");
            case ".map" -> owner.endsWith(".dgn");
            case ".stk",".equ" -> owner.endsWith(".shp");
            case ".mob",".obj",".npc" -> owner.endsWith(".map") || suffix.equals(".npc") && owner.endsWith(".shp") || suffix.equals(".obj") && owner.endsWith(".dgn");
            default -> false;
        };
    }
    private void inspect(String owner, String text) throws IOException {
        boolean literal=text.toLowerCase(Locale.ROOT).contains(basename);
        boolean typed=typedOwner(owner);
        if (!literal && (!typed || suffix.equals(".str") && !text.contains("::") && !text.contains("@9("))) return;
        var source=SourceDocument.parse(text);
        var found=new TreeMap<Integer,Map.Entry<Token,String>>();
        if(literal && (owner.endsWith(".xml") || owner.endsWith(".nut") || owner.endsWith(".lua"))) {
            boolean lua=owner.endsWith(".lua");
            var values=(lua?LUA_STRINGS:CODE_STRINGS).matcher(text);
            while(values.find()){
                String value;
                if(lua) value=values.group("dq")!=null?values.group("dq"):values.group("sq")!=null?values.group("sq"):values.group("block");
                else value=values.group(1)!=null?values.group(1):values.group(2);
                if(value!=null && pointsToTarget(owner,value)){
                    var token=new Token(SourceDocument.Kind.STRING,values.group(),new SourceDocument.Range(values.start(),values.end()));
                    found.put(values.start(),Map.entry(token,"文件路径"));
                }
            }
        } else if(literal) {
            var rooms=new HashSet<Token>();
            if(owner.endsWith(".twn") && suffix.equals(".map"))
                for(var section:source.sections("area"))if(section.values().size()>1)rooms.add(section.values().get(1));
            for(var token:source.tokens()){
                if(token.kind()==SourceDocument.Kind.TAG)continue;
                if(rooms.contains(token)){
                    String room=token.value().toLowerCase(Locale.ROOT).replace('\\','/');
                    if(!target.equals(room.startsWith("map/")?room:"map/"+room))continue;
                }else if(!pointsToTarget(owner,token.value()))continue;
                found.put(token.range().start(),Map.entry(token,owner.endsWith(".lst")?"索引路径":"文件路径"));
            }
        }
        try {
            if(typed) inspectIds(owner,text,source,found);
        }finally{
            record(owner,text,found);
        }
    }
    private void inspectIds(String owner,String text,SourceDocument source,TreeMap<Integer,Map.Entry<Token,String>> found)throws IOException {
        if(suffix.equals(".skl")) {
            skills.find(owner,source,(token,kind)->found.put(token.range().start(),Map.entry(token,kind)));
        } else if(suffix.equals(".str")) {
            for(var token:source.tokens()) {
                var match=LINK.matcher(token.raw());
                while(match.find()) {
                    String id=match.group(1)!=null?match.group(1):match.group(2);
                    if(hasId(id)){
                        int start=token.range().start()+match.start();
                        var link=new Token(SourceDocument.Kind.ATOM,match.group(),new SourceDocument.Range(start,start+match.group().length()));
                        found.put(start,Map.entry(link,"本地化引用"));
                    }
                }
            }
        } else if(owner.endsWith(".qst")){
            var quest=QuestDesignPanel.read(text,text.startsWith("#PVF_File"));
            if(suffix.equals(".stk")||suffix.equals(".equ"))
                for(var reward:quest.rewards())addId(found,reward.item(),"任务奖励");
            for(var field:quest.conditions())questId(found,field);
            for(var field:quest.setup())questId(found,field);
        } else if(owner.endsWith(".npc") && suffix.equals(".shp")){
            for(var role:source.sections("role")){
                var values=role.values();
                for(int i=0;i+1<values.size();i++)if(values.get(i).value().equalsIgnoreCase("[item shop]"))
                    addId(found,values.get(i+1),"NPC 商店");
            }
        } else if(owner.endsWith(".wdm")){
            for(var field:WdmReferenceFields.scan(source.sections())){
                boolean dungeon=field.kind()==WdmReferenceFields.Kind.DUNGEON;
                if(dungeon==suffix.equals(".dgn")) addId(found,field.token(),field.label());
            }
        } else if(owner.endsWith(".map") && !suffix.equals(".dgn")){
            for(var entity:MapDocument.parse(owner,text).entries()){
                String ext=switch(entity.type()){case NPC->".npc";case MONSTER->".mob";case PASSIVE,SPECIAL->".obj";default->"";};
                if(ext.equals(suffix))addId(found,entity.tokens().get(entity.fields().get("id")),"地图放置");
            }
        } else if(owner.endsWith(".shp")){
            var shop=ShopDesignPanel.read(text,text.startsWith("#PVF_File"));
            if(suffix.equals(".npc") && shop.npc()!=null)addId(found,shop.npc(),"销售 NPC");
            if(suffix.equals(".stk") || suffix.equals(".equ"))
                for(var shelf:shop.shelves())for(var slot:shelf.slots())addId(found,slot,shelf.name());
        } else for(var section:source.sections()){
            int first = switch (section.tag()) {
                case "seal door map index","warroom map index" -> owner.endsWith(".dgn") && suffix.equals(".map") ? 0 : -1;
                case "map specification","boss map specification" -> owner.endsWith(".dgn") && suffix.equals(".map") ? 2 : -1;
                case "pathgate object" -> owner.endsWith(".dgn") && suffix.equals(".obj") ? 0 : -1;
                case "dungeon" -> owner.endsWith(".map") && suffix.equals(".dgn") ? 0 : -1;
                default -> -1;
            };
            if(first>=0)for(int i=first;i<section.values().size();i++)addId(found,section.values().get(i),"["+section.tag()+"]");
        }
    }
    private void record(String owner,String text,Map<Integer,Map.Entry<Token,String>> found){
        int line=1, cursor=0;
        for(var entry:found.values()){
            if(hits.size()>=LIMIT)break;
            var token=entry.getKey();
            while(cursor<token.range().start())if(text.charAt(cursor++)=='\n')line++;
            hits.add(new Hit(owner,line,token.range().start(),token.range().end(),token.raw(),entry.getValue()));
        }
    }
    private void questId(Map<Integer,Map.Entry<Token,String>> found,QuestDesignPanel.Field field) {
        String label=field.label();
        int separator=label.indexOf(" · ");
        if(separator>=0)label=label.substring(separator+3);
        String kind=switch(label){
            case "前置任务编号","互斥任务编号" -> ".qst";
            case "怪物编号" -> ".mob";
            case "地下城编号" -> ".dgn";
            case "NPC 编号" -> ".npc";
            case "物品编号","发放物品编号" -> suffix.equals(".stk") ? ".stk" : ".equ";
            default -> Set.of("npc index","complete npc index","delete npc index").contains(field.section()) ? ".npc" : "";
        };
        if(suffix.equals(kind))addId(found,field.token(),field.label());
    }
    private boolean hasId(String value) {
        try { return ids.contains(Integer.parseInt(value)); } catch(NumberFormatException ignored){return false;}
    }
    private void addId(Map<Integer,Map.Entry<Token,String>> found,Token token,String kind) {
        if(hasId(token.value())) found.put(token.range().start(), Map.entry(token,kind));
    }
}
