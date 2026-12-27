package studio.pvf.intellij;

import studio.pvf.preview.GameScript;
import studio.pvf.preview.GameItemInfo;
import java.awt.Color;
import studio.pvf.preview.ResourceScript;
import java.io.IOException;
import java.util.*;

/** A read-only content index. The PVF path is always the identity, even across name collisions. */
final class StudioContents {
    private static final java.util.regex.Pattern CONTROL=java.util.regex.Pattern.compile("[\\p{Cntrl}]+");
    private StudioContents(){}
    static final List<Kind> SHORTCUTS=List.of(Kind.SKILL,Kind.EQUIPMENT,Kind.DUNGEON,Kind.MAP,
            Kind.ITEM,Kind.MONSTER,Kind.NPC,Kind.ANIMATION);
    enum Kind {
        SKILL("技能",".skl"), EQUIPMENT("装备",".equ"), DUNGEON("副本",".dgn"), MAP("地图",".map"),
        ITEM("道具",".stk"), MONSTER("怪物",".mob"), NPC("NPC",".npc"), QUEST("任务",".qst"),
        PLAYER("角色",".chr",".aic"), CREATURE("宠物",".cre",".pet"), OBJECT("被动对象",".obj"),
        TOWN("城镇与世界地图",".twn",".wdm"), SHOP("商店",".shp"), ANIMATION("动画",".ani"),
        EFFECT("粒子",".ptl"), TILE("地块",".til"), ACTION("动作与攻击",".act",".atk"),
        TEXT("索引与文字",".lst",".str",".txt"), OTHER("其他文件"), SAMPLE("示例");
        final String title;
        private final Set<String> extensions;
        Kind(String title,String... suffixes){this.title=title;extensions=Set.of(suffixes);}
        static Kind of(String path){
            if(path.startsWith("sample/"))return SAMPLE;
            int dot=path.lastIndexOf('.');
            if(dot>path.lastIndexOf('/')){
                String suffix=path.substring(dot);
                for(var k:values())if(k.extensions.contains(suffix))return k;
            }
            return OTHER;
        }
        boolean hasNames(){
            return switch(this){
                case ANIMATION,EFFECT,TILE,ACTION,TEXT,OTHER -> false;
                default -> true;
            };
        }
    }
    static String stem(String path) {
        int slash=path.lastIndexOf('/')+1, dot=path.lastIndexOf('.');
        return path.substring(slash,dot>slash?dot:path.length());
    }
    static String family(String path){
        for(String part:path.split("/")){
            String label=switch(part){
                case "sample"->"示例";
                case "swordman","slayer"->"鬼剑士";
                case "fighter"->"格斗家";
                case "gunner"->"神枪手";
                case "mage"->"魔法师";
                case "priest"->"圣职者";
                case "thief"->"暗夜使者";
                case "weapon"->"武器";
                case "accessory"->"首饰";
                case "armor"->"防具";
                case "amulet"->"项链";
                case "ring"->"戒指";
                case "wrist"->"手镯";
                default->"";
            };
            if(!label.isEmpty())return label;
        }
        int i=path.lastIndexOf('/');
        return i>0&&path.indexOf('/')!=i?path.substring(path.lastIndexOf('/',i-1)+1,i):"";
    }
    static String readable(String title,String path){
        if(title==null||title.isBlank()||title.stripLeading().startsWith("<"))return stem(path);
        String flat=CONTROL.matcher(title).replaceAll(" ").strip();
        return flat.isBlank()?stem(path):flat.substring(0,Math.min(flat.length(),160));
    }
    static boolean korean(String value){
        return value!=null && value.codePoints().anyMatch(c->Character.UnicodeScript.of(c)==Character.UnicodeScript.HANGUL);
    }
    static String displayName(String name,String alternate,String path){
        String fallback=stem(path);
        // Sample files may contain only a developer's foreign-language test name.
        if(path.startsWith("sample/")&&(alternate==null||alternate.isBlank()))return fallback;
        String value=readable(name,path);
        if(value.equals(fallback)||value.equals(path.substring(path.lastIndexOf('/')+1))||korean(value)){
            String other=readable(alternate,path);
            if(!other.equals(fallback)&&!korean(other))return other;
            if(!korean(value))return fallback;
        }
        return value;
    }
    record Item(String path,Kind kind,String number,String title,String family,String aliases,ResourceScript.Reference image,
                Color nameColor,String searchText){
        Item(String path,Kind kind,String number,String title,String family,String aliases,ResourceScript.Reference image){
            this(path,kind,number,title,family,aliases,image,null);
        }
        Item(String path,Kind kind,String number,String title,String family,String aliases,ResourceScript.Reference image,Color nameColor){
            this(path,kind,number,title,family,aliases,image,nameColor,
                    (kind.title+" "+title+" "+aliases+" "+family+" "+number+" "+path).toLowerCase(Locale.ROOT));
        }
        String subtitle(){
            if((title.equals("不使用")||title.equals("未使用"))&&!aliases.isBlank())
                return (number.isBlank()?"":"#"+number+"  ·  ")+aliases;
            String label=family.isBlank()||kind==Kind.SAMPLE?kind.title:family;
            if(kind==Kind.SAMPLE||kind==Kind.OTHER||kind==Kind.TEXT)label+="  ·  "+extension(path);
            return (number.isBlank()?"":"#"+number+"   ·   ")+label;
        }
        boolean matches(String query){return matches(query.strip().toLowerCase(Locale.ROOT).split("\\s+"));}
        boolean matches(String[] words){
            for(String token:words){
                if(token.startsWith("#")&&token.length()>1){
                    if(!number.equals(token.substring(1)))return false;
                }else if(!searchText.contains(token))return false;
            }
            return true;
        }
        Item readName(GameScript.Lookup lookup){
            return readName(lookup,new GameScript.Strings(lookup,new ArrayList<>()));
        }
        Item readName(GameScript.Lookup lookup,GameScript.Strings strings){
            if(!kind.hasNames())return this;
            try{
                String text=lookup.read(path);
                if(text==null)return this;
                var fields=GameScript.fields(text.substring(0,Math.min(text.length(),65536)));
                var named=named(resolve(strings,GameScript.value(fields,path.endsWith(".chr")?"growtype name":"name")),resolve(strings,GameScript.value(fields,"name2")));
                if(kind==Kind.CREATURE){
                    var ref=ActorStrings.LINK.matcher(GameScript.value(fields,"name"));
                    if(ref.matches()&&named.title().equals(ref.group(2))){
                        String dict=GameScript.catalog(lookup.read("string.lst")).get(GameScript.integer(ref.group(1),-1));
                        if(dict!=null&&dict.endsWith(".chn.str")){
                            String label=ActorStrings.fallback(ref.group(2),named.title(),ActorStrings.table(lookup.read(dict.replace(".chn.str",".kor.str"))));
                            named=named(label,"");
                        }
                    }
                }
                return new Item(path,kind,number,named.title(),family,named.aliases(),ContentImages.reference(fields),
                        (kind==Kind.EQUIPMENT||kind==Kind.ITEM)?new Color(GameItemInfo.itemNameRgb(fields)):null);
            }catch(IOException|RuntimeException unreadable){return this;}
        }
        private String resolve(GameScript.Strings strings,String raw){
            if(raw.isBlank())return "";
            try{return strings.resolve(raw);}
            catch(IOException|RuntimeException unreadable){return "";}
        }
        Item named(String name,String alternate){
            return named(name,alternate,nameColor);
        }
        Item named(String name,String alternate,Color color){
            String localized=displayName(name,alternate,path);
            String other=readable(localized.equals(readable(name,path))?alternate:name,path);
            if(other.equals(localized)||other.equals(stem(path)))other="";
            return new Item(path,kind,number,localized,family,other,image,color);
        }
    }
    static String extension(String path){
        int dot=path.lastIndexOf('.');
        return dot<=path.lastIndexOf('/')?"文件":path.substring(dot+1).toUpperCase(Locale.ROOT);
    }
    static boolean listPath(String path){
        return switch(path){
            case "equipment/equipment.lst","dungeon/dungeon.lst","map/map.lst","stackable/stackable.lst",
                    "character/character.lst","aicharacter/aicharacter.lst","monster/monster.lst","npc/npc.lst",
                    "passiveobject/passiveobject.lst","quest/quest.lst","itemshop/itemshop.lst","creature/creature.lst",
                    "worldmap/worldmap.lst","town/town.lst","pet/pet.lst" -> true;
            default -> path.startsWith("skill/")&&path.endsWith("skill.lst");
        };
    }
    static Map<String,Item> catalog(Set<String> paths,GameScript.Lookup lookup){
        var ids=new HashMap<String,String>();
        for(String list:paths)if(listPath(list))try{
            for(var row:GameScript.catalog(lookup.read(list)).entrySet()){
                for(String path:ResourceScript.animationCandidates(list,row.getValue())){
                    if(!paths.contains(path))continue;
                    ids.merge(path,row.getKey().toString(),(before,after)->before.equals(after)?before:"");
                    break;
                }
            }
        }catch(IOException|RuntimeException unavailable){ /* Unlisted files still open by path. */ }
        Map<String,Item> result=new LinkedHashMap<>();
        paths.stream().sorted(Comparator.comparing((String p)->!ids.containsKey(p)).thenComparing(Comparator.naturalOrder()))
                .forEach(path->result.put(path,new Item(path,Kind.of(path),ids.getOrDefault(path,""),stem(path),family(path),"",null)));
        return result;
    }
}
