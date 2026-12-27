package studio.pvf.intellij;

import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Section;
import studio.pvf.sceneedit.SourceDocument.Token;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** ETC tables with independent native layouts; grouping tokens refer to the original source. */
final class ExtendedRuleSchema {
    record Workspace(String title,String selector) {}
    static final Map<String,Workspace> TYPES=Map.ofEntries(
            entry("sample-avatar-compose","装扮合成样例","职业 / 品级 / 部位 / 材料"),
            entry("sample-dismantle","装备分解样例","晶块 / 抽取 / 技能"),
            entry("drop","等级掉落","概率档 / 物品等级范围"), entry("hell-group","深渊派对","怪物组 / 出现条件"),
            entry("death-tower","死亡塔奖励","楼层 / 奖励参数"), entry("exp-rules","经验倍率","经验来源"),
            entry("avatar-compose","装扮合成","部位 / 材料组"), entry("dismantle","装备分解","元素晶块 / 稀有度"),
            entry("name-constraints","命名限制","字符宽度 / 范围"), entry("word-filter","词语过滤","词条 / 跳过字符"),
            entry("random-affix","随机词条","词条 / 等级"), entry("npc-materials","NPC 材料索引","NPC / 职业索引"),
            entry("tower-floors","绝望塔楼层","楼层匹配 / 入场规则"), entry("premium-rules","会员权益","权益编号 / 发放规则"));
    private static Map.Entry<String,Workspace> entry(String key,String title,String selector) {
        return Map.entry(key,new Workspace(title,selector));
    }
    private final String kind;
    private final EtcRuleDocument doc;
    private Token identity;
    private Token level;
    private int bandCount;
    private String mode="",phase="";
    private static final Set<String> AFFIX_PAIRS=Set.of("all activestatus resistance","all elemental resistance","attack speed",
            "attack success","bleeding resistance","burn resistance","cast speed","confuse resistance","cooltime","curse resistance",
            "dark attack","dark resistance","disenchant","duration","event attack success","fire attack","fire resistance","freeze resistance",
            "hold resistance","hp max","light attack","light resistance","lightning resistance","magical attack","magical critical hit",
            "magical defense","move speed","mp max","physical attack","physical critical hit","physical defense","posion resistance",
            "probability","reduce duration to human armor at pvp module","reduce probability to human armor at pvp module","sleep resistance",
            "slow resistance","stone resistance","stuck resistance","stuck","stun resistance","water attack","water resistance");

    ExtendedRuleSchema(String kind,EtcRuleDocument doc) {this.kind=kind;this.doc=doc;}

    void boundary(String tag){
        if(!kind.equals("random-affix"))return;
        switch(tag){
            case "dungeon","pvp" -> {mode=tag.equals("dungeon")?"副本":"决斗场";identity=null;level=null;phase="";}
            case "/dungeon","/pvp" -> {mode="";identity=null;level=null;phase="";}
            case "/option" -> {identity=null;level=null;phase="";}
            case "/level" -> {level=null;phase="";}
            case "if" -> phase="条件";
            case "then" -> phase="效果";
            case "/if","/then" -> phase="";
            default -> {}
        }
    }

    static String kind(String name) {
        if (name.matches("etc/compoundavatar_[a-z_]+\\.etc")) return "avatar-compose";
        if (name.matches("etc/randomoption/options/[^/]+\\.etc")) return "random-affix";
        return switch(name) {
            case "sample/disjointsample.etc" -> "sample-dismantle";
            case "sample/compoundavatarsample.etc" -> "sample-avatar-compose";
            case "etc/itemdropinfo_monster_hell.etc","etc/itemdropinfo_monseter.etc","etc/itemdropinfo_object.etc",
                    "etc/itemdropinfo_monseter_extra.etc","etc/itemdropinfo_common.etc" -> "drop";
            case "etc/hellparty.etc" -> "hell-group";
            case "etc/deathtower.etc" -> "death-tower";
            case "etc/serverparameter.etc" -> "exp-rules";
            case "etc/disjoint.etc" -> "dismantle";
            case "etc/invalidname.etc" -> "name-constraints";
            case "etc/slangname.etc","etc/slanglist.etc" -> "word-filter";
            case "etc/materialitemwithnpc.tbl" -> "npc-materials";
            case "etc/towerofdespair.etc" -> "tower-floors";
            case "etc/premiumlist.etc" -> "premium-rules";
            default -> "";
        };
    }
    void read(Section section) throws IOException {
        String tag=section.tag();
        var v=section.values();
        switch(kind) {
            case "sample-avatar-compose" -> sampleAvatar(section);
            case "sample-dismantle" -> sampleDismantle(section);
            case "drop" -> drop(section);
            case "hell-group" -> hell(section);
            case "avatar-compose" -> avatar(section);
            case "dismantle" -> dismantle(section);
            case "word-filter","name-constraints" -> words(section);
            case "random-affix" -> affix(section);
            case "npc-materials" -> materials(section);
            case "premium-rules" -> premium(section);
            case "exp-rules" -> {
                String title=switch(tag){
                    case "clear exp bonusrate" -> "副本通关"; case "monster exp bonusrate" -> "击败怪物";
                    case "party user number exp bonusrate" -> "组队人数";
                    case "party user number exp bonusrate starter server" -> "新手服务器组队人数";
                    case "dungeon difficulty exp bonusrate" -> "副本难度"; case "clear rank exp bonusrate" -> "通关评价";
                    default -> "";};
                if(title.isEmpty()) doc.unsupported(section); else table(title,"n",v,0,"经验倍率");
            }
            case "death-tower" -> {
                String column=switch(tag) {
                    case "reward exp weight","illusion reward exp weight","apc exp weight","monster exp weight" -> "经验权重";
                    case "reward card num","illusion reward card num" -> "奖励卡数量";
                    case "reward gold weight" -> "金币权重"; case "reward item prob" -> "奖品原生概率";
                    default -> "";};
                if(column.isEmpty()) doc.unsupported(section);
                else table(switch(tag) {
                    case "reward exp weight","reward card num" -> "死亡塔楼层 · "+column;
                    case "illusion reward exp weight","illusion reward card num" -> "迷妄塔楼层 · "+column;
                    case "apc exp weight" -> "APC 经验"; case "monster exp weight" -> "怪物经验";
                    default -> column;}, tag.contains("num")||tag.endsWith("prob")?"i":"n",v,0,column);
            }
            case "tower-floors" -> {
                if (tag.equals("each layer matching dungeon")) table("楼层对应副本","ii",v,0,"楼层","副本编号");
                else if(Set.of("enterable count","min level","top layer","npc layer").contains(tag)){
                    String field=switch(tag){case "enterable count"->"可进入次数";case "min level"->"最低等级";case "top layer"->"最高楼层";default->"NPC 层原始值";};
                    table(field,"i",v,0,field);
                } else doc.unsupported(section);
            }
            default -> doc.unsupported(section);
        }
    }
    private void drop(Section s) throws IOException {
        var v=s.values();
        switch(s.tag()) {
            case "drop prob count" -> {bandCount=asInt(single(v));table("概率档数量","i",v,-1,"分档数");}
            case "dungeon difficulty drop prob" -> {
                require(bandCount>0 && v.size()%bandCount==0,"分档数无法确定难度列");
                int width=v.size()/bandCount;
                require(width==6 || width==7,"尚未识别该记录宽度");
                var columns=new String[width];columns[0]="最低等级";columns[1]="最高等级";
                for(int i=2;i<width;i++) columns[i]="难度 "+(i-1)+" 概率";
                table("等级与难度概率","i".repeat(width),v,2,columns);
            }
            case "item drop ref table" -> table("掉落等级修正","iii",v,2,"等级","向下偏移","向上偏移");
            case "gold drop ref table" -> table("等级金币掉落","iii",v,1,"等级","基础金币","浮动百分比");
            case "basis of rarity dicision" -> table("稀有度阈值序列","i",v,0,"原始阈值");
            default -> doc.unsupported(s);
        }
    }
    private void hell(Section s) throws IOException {
        var v=s.values();
        switch(s.tag()) {
            case "group index" -> {identity=null;identity=singleInt(v);}
            case "group" -> {
                require(identity!=null && v.size()>1 && matches(v.getFirst(),'s'),"缺少怪物组编号或组别");
                var rows=typedRows("ii",v.subList(1,v.size()));
                var expanded=new ArrayList<List<Token>>();
                for(var row:rows) expanded.add(List.of(row.get(0),row.get(1),v.getFirst(),identity));
                add("怪物组 "+identity.raw()+" · "+v.getFirst().value(),expanded,-1,"成员编号","成员原始参数","组别","组编号");
            }
            case "max base value","min base value","base value","base rising value","sub base rates","level difference rates",
                    "difficulty rates","party rates","ancient dungeon add rate","guide line value" ->
                    table("出现条件 · "+s.tag(),"n",v,0,"原生参数");
            default -> doc.unsupported(s);
        }
    }
    private void sampleAvatar(Section s)throws IOException {
        var values=s.values();
        if(s.tag().matches("(hat|hair|face|neck|coat|pants|belt|shoes) avatar")){
            int rare=asInt(values.getFirst());
            require(rare>=0&&(values.size()-1)%2==0&&rare<=(values.size()-1)/2,"稀有候选数与材料记录不符");
            int split=1+2*rare;
            table(s.tag()+" · 稀有数量","i",values.subList(0,1),-1,"稀有候选数");
            table(s.tag()+" · 稀有候选","ii",values.subList(1,split),1,"装扮编号","相对权重");
            table(s.tag()+" · 普通候选","ii",values.subList(split,values.size()),1,"装扮编号","相对权重");
        }else if(s.tag().equals("rare rate"))table("稀有装扮概率","si",values,1,"装扮部位","万分率");
        else avatar(s);
    }
    private void sampleDismantle(Section s)throws IOException {
        var v=s.values();
        switch(s.tag()){
            case "cube index" -> {dismantle(s);table("晶块元素","s",v.subList(0,1),-1,"元素属性");}
            case "legacy info" -> {
                require(v.size()>=2,"抽取表缺少等级或默认产物");
                table("抽取条件","ii",v.subList(0,2),-1,"抽取等级","默认物品编号");
                table("等级 "+v.getFirst().raw()+" · 抽取候选","ii",v.subList(2,v.size()),1,"物品编号","原始概率");
            }
            case "skill info" -> {
                table("主分解技能","i",v.subList(0,1),-1,"技能编号");
                table("职业与元素技能","siis",v.subList(1,v.size()),-1,"职业","成长类型","技能编号","元素属性");
            }
            case "skill prob" -> table("技能生效概率","nn",v,1,"1级概率（%）","满级概率（%）");
            default -> doc.unsupported(s);
        }
    }
    private void avatar(Section s) throws IOException {
        var v=s.values();String tag=s.tag();
        switch(tag) {
            case "rare rate","upper rare rate" -> table("部位稀有率 · "+tag,"si",v,1,"装扮部位","原始概率");
            case "material","material_upper","material_lower","material_ancient" ->
                    countedPairs("消耗材料 · "+tag,v,"材料编号","材料数量");
            case "character type" -> table("职业","s",v,-1,"职业标记");
            case "grade","upper grade" -> table("品级 · "+tag,"i",v,-1,"品级");
            default -> {
                if(tag.matches("(hat|hair|face|neck|coat|pants|belt|shoes) rare avatar"))
                    table("稀有装扮 · "+tag,"ii",v,1,"装扮编号","权重");
                else if(tag.matches("(hat|hair|face|neck|coat|pants|belt|shoes) avatar"))
                    countedPairs("装扮候选 · "+tag,v,"装扮编号","权重");
                else doc.unsupported(s);
            }
        }
    }
    private void countedPairs(String title,List<Token> values,String first,String second) throws IOException {
        int group=0;
        for(int i=0;i<values.size();) {
            int count=asInt(values.get(i++));
            require(count>=0 && count<=(values.size()-i)/2,"声明数量与实际记录不匹配");
            int end=i+2*count;
            table(title+" · "+(++group),"ii",values.subList(i,end),1,first,second);
            i=end;
        }
    }
    private void dismantle(Section s) throws IOException {
        var v=s.values();
        switch(s.tag()) {
            case "cube index" -> {
                require(v.size()>1 && matches(v.getFirst(),'s'),"缺少元素标识");
                table("晶块 · "+v.getFirst().value(),"i",v.subList(1,v.size()),-1,"晶块编号");
            }
            case "cube creation const" -> {
                require(v.size()>=2,"缺少稀有度倍率");
                table("晶块生成","i",v.subList(0,1),-1,"生成常量");
                table("稀有度奖励","n",v.subList(1,v.size()),0,"晶块倍率");
            }
            case "additional result" -> {
                int rarity=0;
                for(int i=0;i<v.size();rarity++) {
                    int count=asInt(v.get(i++));require(count>=0 && count<=v.size()-i,"附加奖励计数越界");
                    table("附加产物 · 稀有度 "+rarity,"i",v.subList(i,i+count),-1,"附加物品编号");
                    i+=count;
                }
            }
            case "skill prob" -> table("技能概率","n",v,0,"原始概率");
            default -> doc.unsupported(s);
        }
    }
    private void words(Section s) throws IOException {
        var v=s.values();String tag=s.tag();
        if(tag.equals("slang")){table("过滤词条","s",v,-1,"词条");return;}
        String width=tag.startsWith("one byte")?"单字节":tag.startsWith("two byte")?"双字节":"";
        if(width.isEmpty()){doc.unsupported(s);return;}
        if(tag.endsWith(" range")) table(width+"字符范围","hh",v,-1,width+"起点",width+"终点");
        else if(tag.equals("one byte")||tag.equals("two byte")||tag.endsWith(" skip char"))
            table(width+(tag.endsWith("skip char")?"跳过字符":"字符表"),"h",v,-1,width+"字符码");
        else doc.unsupported(s);
    }
    private void affix(Section s) throws IOException {
        var v=s.values();
        switch(s.tag()){
            case "option" -> {identity=null;identity=singleInt(v);level=null;}
            case "level" -> {level=null;level=singleInt(v);}
            case "item aura" -> affixRows("光环",typedRows("ssnn",v),2,"属性","运算符","原生数值","原生参数");
            case "stat","add absolute damage" -> affixRows(s.tag(),typedRows("ssn",v),2,"属性","运算符","原生数值");
            case "target","increase damage" -> affixRows(s.tag(),typedRows("sn",v),1,"原生标记","原生数值");
            case "target type","elemental property" -> affixRows(s.tag(),typedRows("ss",v),-1,"第一档标记","第二档标记");
            case "separate attack" -> affixRows(s.tag(),typedRows("nn",v),0,"攻击参数 1","攻击参数 2");
            case "skill levelup" -> {
                require(v.size()>=4 && matches(v.get(0),'i') && matches(v.get(1),'i'),"缺少技能记录头");
                int count=asInt(v.get(2));
                require(count>=0,"每个职业的技能数不能为负数");
                var rows=new ArrayList<List<Token>>();
                for(var row:taggedParameters(v.subList(3,v.size()),count)) rows.add(List.of(row.get(0),row.get(1),v.get(0),v.get(1)));
                affixRows("技能等级",rows,1,"职业标记","技能编号","技能参数 1","技能参数 2");
            }
            case "active status" -> affixRows("异常状态",taggedParameters(v,-1),1,"状态标记","状态原生参数");
            default -> {
                if(AFFIX_PAIRS.contains(s.tag()))
                    affixRows(s.tag(),typedRows("nn",v),0,"第一档原生值","第二档原生值");
                else doc.unsupported(s);
            }
        }
    }
    private List<List<Token>> taggedParameters(List<Token> v,int expectedPerGroup) throws IOException {
        var rows=new ArrayList<List<Token>>();
        for(int i=0;i<v.size();){
            var tag=v.get(i++);require(matches(tag,'s'),"参数组缺少标记");
            int start=i;
            while(i<v.size() && matches(v.get(i),expectedPerGroup<0?'n':'i'))rows.add(List.of(tag,v.get(i++)));
            if(expectedPerGroup<0)require(start<i,"参数组缺少数值");
            else require(i-start==expectedPerGroup,"职业的技能编号数与声明数量不符");
        }
        return rows;
    }
    private void affixRows(String name,List<List<Token>> rows,int plot,String... nativeColumns) throws IOException {
        require(level!=null,"缺少词条等级");
        var cols=new ArrayList<>(List.of(nativeColumns));
        cols.add("词条等级");if(identity!=null)cols.add("词条编号");
        var expanded=new ArrayList<List<Token>>();
        for(var row:rows){var fields=new ArrayList<>(row);fields.add(level);if(identity!=null)fields.add(identity);expanded.add(fields);}
        String title=(mode.isEmpty()?"":mode+" · ")+(phase.isEmpty()?"":phase+" · ")+name
                +(identity==null?"":" #"+identity.raw())+" · 等级 "+level.raw();
        add(title,expanded,plot,cols.toArray(String[]::new));
    }
    private void materials(Section s) throws IOException {
        var v=s.values();String tag=s.tag();
        if(tag.equals("npc")) table("NPC 名册","is",v,-1,"NPC 编号","名称");
        else if(tag.equals("repeat index")) table("重复项索引","i",v,-1,"索引编号");
        else if(tag.equals("normal index")||tag.startsWith("normal index ")) {
            var rows=new ArrayList<List<Token>>();
            for(int i=0;i<v.size();) {
                Token key=v.get(i++);require(matches(key,'i') && i<v.size() && literal(v.get(i++),"->"),"缺少 -> 分隔");
                while(i<v.size() && !v.get(i).raw().equals("-1")){
                    require(i+2<v.size() && matches(v.get(i),'i') && matches(v.get(i+1),'i') && literal(v.get(i+2),","),"索引行分隔不完整");
                    rows.add(List.of(key,v.get(i),v.get(i+1)));i+=3;
                }
                require(i<v.size(),"缺少 -1 行结束标志");i++;
            }
            add("材料索引 · "+tag,rows,-1,"源索引","关联编号","原生关联值");
        } else doc.unsupported(s);
    }
    private void premium(Section s) throws IOException {
        var v=s.values();String tag=s.tag();
        if(tag.equals("type")) {identity=null;identity=singleInt(v);return;}
        if(identity==null){doc.unsupported(s);return;}
        String column=switch(tag) {
            case "fatigue" -> "疲劳值";case "coin" -> "复活币";case "term" -> "有效期";
            case "exp","bonus exp" -> "经验加成";case "inventory limit" -> "背包限制";case "expire time" -> "到期时间";
            case "name" -> "权益名称";case "attr" -> "属性标记";case "gold bonus" -> "金币奖励标记";
            case "apply date" -> "应用日期";case "cerashop discount rate" -> "商城折扣";
            case "apply target server" -> "目标服务器";case "over skill" -> "技能参数";
            case "unlimit fatigue" -> "无限疲劳标记";case "quest item drop rate" -> "任务物品掉率";
            case "independent drop rate" -> "独立掉率"; default -> "";};
        List<List<Token>> rows;String[] columns;
        if(tag.equals("items")){rows=typedRows("ii",v);columns=new String[]{"物品编号","发放数量","权益编号"};}
        else if(!column.isEmpty()){
            rows=typedRows(Set.of("name","attr","gold bonus","apply target server").contains(tag)?"s":"n",v);
            columns=new String[]{column,"权益编号"};
        } else {doc.unsupported(s);return;}
        var expanded=new ArrayList<List<Token>>();
        for(var row:rows){var fields=new ArrayList<>(row);fields.add(identity);expanded.add(fields);}
        add("权益 "+identity.raw()+" · "+(tag.equals("items")?"物品":column),expanded,-1,columns);
    }
    private static boolean literal(Token t,String value){return t.kind()==SourceDocument.Kind.STRING && t.value().equals(value);}
    private static Token single(List<Token> v) throws IOException {require(v.size()==1,"索引包含多个值");return v.getFirst();}
    private static Token singleInt(List<Token> v) throws IOException {Token t=single(v);asInt(t);return t;}
    private static int asInt(Token t) throws IOException {
        try{return Integer.parseInt(t.raw());}catch(NumberFormatException e){throw new IOException("计数或编号不是原生整数");}
    }
    private static void require(boolean ok,String message) throws IOException {if(!ok)throw new IOException(message);}
    private static boolean matches(Token t,char type) {
        if(type=='s')return t.kind()==SourceDocument.Kind.STRING;
        if(t.kind()!=SourceDocument.Kind.ATOM)return false;
        try{
            if(type=='n')return Float.isFinite(Float.parseFloat(t.raw()));
            if(type=='h' && t.raw().matches("(?i)0x[0-9a-f]+"))return Integer.parseUnsignedInt(t.raw().substring(2),16)>=0;
            Integer.parseInt(t.raw());return true;
        }catch(NumberFormatException invalid){return false;}
    }
    private static List<List<Token>> typedRows(String types,List<Token> v) throws IOException {
        int width=types.length();require(v.size()%width==0,"记录缺少配对的原生字段");
        var rows=new ArrayList<List<Token>>();
        for(int i=0;i<v.size();i+=width){
            var row=v.subList(i,i+width);
            for(int c=0;c<width;c++)require(matches(row.get(c),types.charAt(c)),"字段类型与原生记录不符");
            rows.add(row);
        }
        return rows;
    }
    private void table(String title,String types,List<Token> v,int plot,String...columns) throws IOException {
        add(title,typedRows(types,v),plot,columns);
    }
    private void add(String title,List<List<Token>> rows,int plot,String...columns) {
        doc.add(title,columns,rows,List.of(),plot);
    }
}
