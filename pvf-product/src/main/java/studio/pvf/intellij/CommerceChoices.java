package studio.pvf.intellij;

import java.util.*;
import studio.pvf.sceneedit.SourceDocument;

final class CommerceChoices {
    private CommerceChoices(){}
    static Map<String,CommerceCatalog.Option> options(String... pairs){
        var result=new LinkedHashMap<String,CommerceCatalog.Option>();
        for(int i=0;i<pairs.length;i+=2)result.put(pairs[i],new CommerceCatalog.Option(pairs[i],pairs[i+1]));
        return Collections.unmodifiableMap(result);
    }
    private static Map<String,CommerceCatalog.Option> flags(String pairs){
        var out=new ArrayList<String>();for(var pair:pairs.split("\\|")){var p=pair.split("=");out.add("["+p[0]+"]");out.add(p[1]);}
        return options(out.toArray(String[]::new));
    }
    static final Map<String,Map<String,CommerceCatalog.Option>> FIXED=Map.of(
        "attach type",flags("free=自由交易|trade=可交易|sealing=封装|trade delete=交易后删除"),
        "usable job",flags("all=全职业|swordman=鬼剑士|fighter=格斗家|gunner=神枪手|mage=魔法师|priest=圣职者|thief=暗夜使者"),
        "stackable type",flags("etc=其他|waste=消耗品|material=材料|quest=任务物品|recipe=设计图|throw=投掷物|booster=开启道具|cera booster=商城开启道具|cera package=商城礼包|creature=宠物|feed=饲料|legacy=传承|pandora box=魔盒|random ss upgradable legacy=随机特殊可升级传承|random upgradable legacy=随机可升级传承|set=组合|stackable legacy=堆叠传承|unlimited waste=无限消耗品|upgradable legacy=可升级传承"),
        "equipment type",flags("amulet=项链|artifact blue=蓝色宠物装备|artifact green=绿色宠物装备|artifact red=红色宠物装备|breast avatar=胸部装扮|coat avatar=上衣装扮|coat=上衣|creature=宠物|face avatar=脸部装扮|hair avatar=头发装扮|hat avatar=帽子装扮|pants avatar=下装装扮|pants=下装|ring=戒指|shoes avatar=鞋子装扮|shoes=鞋|shoulder=护肩|skin avatar=皮肤装扮|title name=称号|waist avatar=腰部装扮|waist=腰带|weapon=武器|wrist=手镯"),
        "op",options("+","加","-","减","*","乘","/","除","%","百分比"),
        "rarity",options("0","普通","1","高级","2","稀有","3","神器","4","史诗","5","勇者"));
    static Map<Integer,String> roles(ScriptPropertyDocument doc) {
        var positions=new HashMap<SourceDocument.Range,Integer>();
        for(int r=0;r<doc.cells().size();r++)positions.put(doc.cells().get(r).token().range(),r);
        var result=new LinkedHashMap<Integer,String>();
        for(var section:doc.source().sections()){
            var tokens=section.values();
            for(int i=0;i<tokens.size();i++){
                var t=tokens.get(i);var r=positions.get(t.range());if(r==null)continue;
                var field=doc.cells().get(r);var kind=field.spec().kind();String role=null;
                var ref=WdmReferenceCatalog.Reader.LOCALIZED.matcher(t.raw());
                if(ref.matches())role="text:"+ref.group(1);
                else if(doc.binary()&&t.raw().matches("@9\\(\\d+\\)")&&i+1<tokens.size()&&tokens.get(i+1).raw().matches("@10\\(\\d+\\)"))role="tables";
                else if(doc.binary()&&i>0&&t.raw().matches("@10\\(\\d+\\)")&&tokens.get(i-1).raw().matches("@9\\(\\d+\\)")){
                    String prev=tokens.get(i-1).raw();role="slot:"+prev.substring(3,prev.length()-1);
                }else if(kind==ScriptPropertyDocument.Kind.RESULT_ID)role="recipe-items";
                else if(section.tag().equals("need material")&&i%2==0)role="materials";
                else if(kind==ScriptPropertyDocument.Kind.OP)role="op";
                else if(section.tag().equals("rarity")||kind==ScriptPropertyDocument.Kind.ENUM&&FIXED.containsKey(section.tag()))role=section.tag();
                if(role==null){
                    if(field.value().contains("\n")||field.value().contains("\r"))continue;
                    var word=NativeField.TYPED_WORD.matcher(t.raw());
                    String storage=word.matches()?"@"+word.group(1):t.kind().name();
                    role="seen:"+section.tag()+"/"+i+"/"+kind+"/"+storage;
                    if(i==1 && Set.of("icon","field image").contains(section.tag()))
                        role+="/"+tokens.getFirst().value().toLowerCase(Locale.ROOT);
                }
                result.put(r,role);
            }
        }
        return result;
    }
}
