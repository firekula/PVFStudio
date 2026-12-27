package studio.pvf.intellij;

import java.io.IOException;
import java.util.*;
import studio.pvf.preview.GameScript;
import studio.pvf.intellij.CatalogFieldsPanel.Option;
import studio.pvf.intellij.QuestDesignPanel.*;

final class QuestValues {
    private static List<Option> choices(String... pairs){
        var out=new ArrayList<Option>();
        for(int i=0;i<pairs.length;i+=2)out.add(new Option(pairs[i],pairs[i+1]));
        return List.copyOf(out);
    }
    static final List<Option> JOBS=choices("-1","所有职业","0","鬼剑士","1","格斗家","2","神枪手","3","魔法师","4","圣职者");
    static final List<Option> GROW=choices("-1","不限","0","未转职","1","转职 1","2","转职 2","3","转职 3","4","转职 4");
    static final List<Option> DIFFICULTY=choices("-1","不限","0","普通","1","冒险","2","勇士","3","王者");
    static final List<Option> SUBTYPE=choices("-1","未指定","0","子类型 0");
    static final List<Option> CLEAR=choices("0","限时通关","1","限制被击次数","2","技巧达标","3","操作达标","4","不使用复活币","5","队伍人数","6","通关","7","评分达标");
    static final Map<String,List<Option>> ENUMS=Map.of(
        "grade",choices("[epic]","主线","[common unique]","普通","[normaly repeat]","重复","[achievement]","成就"),
        "type",choices("[meet npc]","拜访 NPC","[hunt monster]","击败怪物","[seeking]","收集物品","[clear map]","通过地图","[condition under clear]","按条件通关","[pvp rank]","决斗等级"),
        "reward type",choices("[item]","物品","[grow type]","转职","[creature evolution]","宠物进化","[awakening type]","觉醒","[hell challenge]","深渊挑战"),
        "job",choices("[all]","所有职业","[swordman]","鬼剑士","[fighter]","格斗家","[gunner]","神枪手","[mage]","魔法师","[priest]","圣职者"),
        "grow type",GROW,"difficulty",DIFFICULTY,"exposed by npc",choices("0","否","1","是"),"job change quest",choices("0","普通任务","1","转职任务","2","觉醒任务","10","宠物任务"));
    static String label(List<Option> choices,String raw){
        for(var choice:choices)if(choice.value().equals(raw))return choice.label();
        return raw;
    }
    static String goal(String type,String subtype,int i,int size){
        if(type.equals("meet npc"))return "NPC 编号";
        if(type.equals("clear map"))return "地图编号";
        if(type.equals("pvp rank"))return "决斗等级";
        if(type.equals("seeking")&&size%2==0)return "第 "+(i/2+1)+" 组 · "+(i%2==0?"物品编号":"需要数量");
        if(type.equals("hunt monster")&&size%4==0)return "第 "+(i/4+1)+" 组 · "+List.of("地下城编号","最低难度","怪物编号","击败数量").get(i%4);
        if(type.equals("condition under clear")){
            int width=switch(subtype){case "4","6"->2;default->3;};
            if(size%width==0)return "第 "+(i/width+1)+" 组 · "+switch(i%width){
                case 0->"地下城编号";case 1->"最低难度";default->switch(subtype){
                    case "0"->"时间上限（秒）";case "1"->"被击次数上限";case "2"->"最低技巧（%）";case "3"->"最低操作（%）";
                    case "5"->"队伍人数";case "7"->"最低评分";default->"通关参数";};};
        }
        return "原始参数 "+(i+1);
    }
    static String category(Field field){
        String label=field.label();
        if(label.endsWith("物品编号"))return "item";
        if(label.endsWith("任务编号"))return "quest";
        if(label.endsWith("怪物编号"))return "monster";
        if(label.endsWith("地下城编号"))return "dungeon";
        if(label.endsWith("地图编号"))return "map";
        if(label.endsWith("NPC")||label.equals("NPC 编号"))return "npc";
        return "";
    }
    private final Map<String,Map<Integer,String>> catalogs=new HashMap<>();
    private final GameScript.Lookup lookup;
    private final GameScript.Strings strings;
    QuestValues(GameScript.Lookup lookup,GameScript.Strings strings){this.lookup=lookup;this.strings=strings;}
    private Map<Integer,String> catalog(String dir)throws IOException{
        if(!catalogs.containsKey(dir))catalogs.put(dir,GameScript.catalog(lookup.read(dir+"/"+dir+".lst")));
        return catalogs.get(dir);
    }
    String resolve(String group,String raw){
        if(group.isEmpty())return raw;
        if(raw.equals("-1"))return "不限 / 未指定  #-1";
        if(group.equals("item")&&raw.equals("0"))return "金币  #0";
        try{
            for(String dir:group.equals("item")?List.of("stackable","equipment"):List.of(group)){
                String file=catalog(dir).get(GameScript.integer(raw,-1));if(file==null)continue;
                String path=GameScript.resolve(dir+"/"+dir+".lst",file,lookup);if(path==null)continue;
                var fields=GameScript.fields(lookup.read(path));
                String name=strings.resolve(GameScript.value(fields,dir.equals("map")?"map name":"name")).strip();
                if(name.isBlank()||name.startsWith("<"))name=StudioContents.stem(path);
                return name+"  #"+raw;
            }
        }catch(IOException|IllegalArgumentException unavailable){}
        return "未解析  #"+raw;
    }
    Map<String,List<Option>> growth(){
        var result=new HashMap<String,List<Option>>();
        try{
            if(lookup.read("character/character.lst")==null)return Map.of();
            for(var entry:catalog("character").entrySet()){
                String file=GameScript.resolve("character/character.lst",entry.getValue(),lookup);
                if(file==null)continue;
                var fields=GameScript.fields(lookup.read(file));
                var values=GameScript.values(fields,"growtype name");
                if(values.isEmpty())continue;
                var options=new ArrayList<Option>();
                options.add(GROW.getFirst());
                for(int i=0;i<values.size();i++){
                    String title=strings.resolve(values.get(i)).strip();
                    if(title.isEmpty()||title.startsWith("<"))continue;
                    options.add(new Option(""+i,title+"  #"+i));
                }
                if(options.size()<2)continue;
                result.put(""+entry.getKey(),List.copyOf(options));
                result.put(GameScript.value(fields,"job"),List.copyOf(options));
            }
        }catch(IOException unavailable){ /* Keep numeric job choices for incomplete archives. */ }
        return Map.copyOf(result);
    }
    List<Option> people(){
        var result=new ArrayList<Option>();result.add(new Option("-1","未指定"));
        try{for(int id:catalog("npc").keySet()){
            String raw=Integer.toString(id);result.add(new Option(raw,resolve("npc",raw)));
        }}catch(IOException missing){}
        return List.copyOf(result);
    }
}
