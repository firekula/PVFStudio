package studio.pvf.intellij;

import studio.pvf.sceneedit.SourceDocument.Kind;
import studio.pvf.sceneedit.SourceDocument.Section;
import java.io.IOException;
import java.util.*;
import static studio.pvf.intellij.ScriptPropertyDocument.*;
import static studio.pvf.intellij.ScriptPropertyDocument.Kind.*;

final class ActorFields {
    private ActorFields() {}
    private static final Map<String,String> ATTRIBUTES = Map.ofEntries(
            Map.entry("hp max","HP 上限"),Map.entry("mp max","MP 上限"),Map.entry("physical attack","力量"),
            Map.entry("magical attack","智力"),Map.entry("physical defense","体力"),Map.entry("magical defense","精神"),
            Map.entry("mp regen speed","MP 恢复速度"),Map.entry("inventory limit","负重上限"),Map.entry("attack speed","攻击速度"),
            Map.entry("cast speed","施放速度"),Map.entry("move speed","移动速度"),Map.entry("hit recovery","硬直"),Map.entry("jump power","跳跃力"));
    private static final Map<String,String> MOTIONS = Map.ofEntries(
            Map.entry("waiting motion","待机"),Map.entry("basic motion","基础"),Map.entry("move motion","移动"),
            Map.entry("walk motion","步行"),Map.entry("run motion","奔跑"),Map.entry("rest motion","休息"),
            Map.entry("sit motion","坐下"),Map.entry("jump motion","跳跃"),Map.entry("down motion","倒地"),
            Map.entry("dash motion","冲刺"),Map.entry("attack motion","普通攻击"),Map.entry("jumpattack motion","跳跃攻击"),
            Map.entry("skill motion","技能"),Map.entry("over skill motion","进阶技能"),Map.entry("response motion","回应"),
            Map.entry("etc motion","附加"),Map.entry("damage motion 1","受击一"),Map.entry("damage motion 2","受击二"));
    private static final Map<String,String> CREATURE = Map.ofEntries(
            Map.entry("skill recovery time","技能恢复时间（ms）"),Map.entry("over skill recovery time","进阶技能恢复时间（ms）"),
            Map.entry("start level","初始等级"),Map.entry("permission level","携带等级"),Map.entry("max level","最高等级"),
            Map.entry("parent max level","原形态等级上限"),Map.entry("learn overskill level","进阶技能习得等级"),
            Map.entry("skill mp","技能 MP"),Map.entry("over skill mp","进阶技能 MP"),Map.entry("evolution level","进化等级"),
            Map.entry("evolution quest","进化任务编号"),Map.entry("evolution creature id","进化目标编号"));
    private static final Map<String,String> MONSTER = Map.ofEntries(
            Map.entry("level","等级"),Map.entry("attack speed","攻击速度"),Map.entry("move speed","移动速度"),
            Map.entry("cast speed","施放速度"),Map.entry("hit recovery","硬直"),Map.entry("weight","重量"),
            Map.entry("sight","视野"),Map.entry("warlike","好战度"),Map.entry("attack delay","攻击延迟"),
            Map.entry("fire resistance","火抗性"),Map.entry("water resistance","冰抗性"),
            Map.entry("light resistance","光抗性"),Map.entry("dark resistance","暗抗性"));
    private static final Map<String,String> AIC = Map.of("think term","思考间隔","vision","视野","warlike","好战度",
            "destination change term","目标位置更新间隔","keep distance with target","保持目标距离");

    static ScriptPropertyDocument parse(String kind,String text,boolean binary) throws IOException {
        return ScriptPropertyDocument.parse(text,binary,(sections,b) -> {
            var context=new IdentityHashMap<Section,String>();
            String scope=kind.equals("layers")?"动作绑定":"基础属性";
            for(var s:sections){
                if(kind.equals("character")) {
                    if(s.tag().equals("initial value")) scope="基础属性";
                    else if(s.tag().matches("growtype [0-9]+"))scope="成长 · 转职 "+s.tag().substring(9);
                    else if(s.tag().matches("awakening [0-9]+"))scope="成长 · 觉醒 "+s.tag().substring(10);
                } else if(kind.equals("layers") && s.tag().equals("layer") && s.values().size()==1)
                    scope="图层 "+s.values().getFirst().value();
                context.put(s,scope);
            }
            return new Format(kind,s->fields(kind,s,context.get(s),b),s->kind.equals("character")
                    && s.values().isEmpty() && (s.tag().equals("initial value") || s.tag().matches("(growtype|awakening) [0-9]+")));
        },true);
    }
    private static List<Cell> fields(String kind,Section s,String scope,boolean binary) {
        String tag=s.tag(); var v=s.values(); int n=v.size();
        if(n==0)return List.of();
        String group="基本信息";var specs=new ArrayList<Spec>();
        if(tag.equals("name") || tag.equals("field name")) {
            specs.add(field(tag.equals("name")?"名称":"场景名称",v.getFirst().kind()==Kind.ATOM?LINK:TEXT));
        } else if(tag.equals("width") && n==2) {
            specs.add(field("范围 X",NONNEG));specs.add(field("范围 Y",NONNEG));
        } else if(MOTIONS.containsKey(tag)) {
            group=kind.equals("layers")?scope:"动作绑定";
            for(int i=0;i<n;i++) specs.add(field(MOTIONS.get(tag)+(n==1?"":" "+(i+1)),PATH));
        } else if(kind.equals("character")) {
            if(tag.equals("job")) specs.add(field("职业",ENUM));
            else if(ATTRIBUTES.containsKey(tag) && n==1){
                group=scope; var raw=v.getFirst().raw();
                specs.add(field(ATTRIBUTES.get(tag),binary && !raw.endsWith("f")?INT:FLOAT));
            } else if(tag.equals("growtype name") || tag.equals("awakening name")) {
                group="成长 · 名称";
                for(int i=0;i<n;i++) specs.add(field((tag.equals("growtype name")?"转职名称 ":"觉醒名称 ")+(i+1),
                        v.get(i).kind()==Kind.ATOM?LINK:TEXT));
            } else return List.of();
        } else if(kind.equals("layers")) {
            if(!tag.equals("layer")) return List.of();
            group=scope; specs.add(field("图层序号",INT));
        } else if(kind.equals("monster")) {
            if(MONSTER.containsKey(tag) && n<=2) {
                group="战斗属性";
                repeated(specs,MONSTER.get(tag),n,tag.equals("level")?NONNEG:INT);
            } else if(tag.equals("ability category") && n%3==0) {
                group="属性修正";
                for(int i=1;i<=n/3;i++){
                    specs.add(field("修正 "+i+" · 属性",ENUM));specs.add(field("修正 "+i+" · 运算",OP));
                    specs.add(field("修正 "+i+" · 数值",INT));
                }
            } else if(tag.equals("category")) {
                group="怪物分类";repeated(specs,"类别",n,ENUM);
            } else return List.of();
        } else if(kind.equals("npc")) {
            switch(tag){
                case "small face","big face","popup face" -> {
                    group="面像";
                    String face=tag.equals("small face")?"小头像":tag.equals("big face")?"大头像":"交谈立绘";
                    specs.add(field(face+" · 路径",PATH));specs.add(field(face+" · 帧号",NONNEG));
                }
                case "field animation" -> {group="场景表现";specs.add(field("场景动画",PATH));}
                case "field wav","popup wav" -> {group="场景表现";repeated(specs,"音效",n,TEXT);}
                case "role" -> {
                    group="交互职能";if(n%2!=0)return List.of();
                    for(int i=1;i<=n/2;i++) {
                        specs.add(field("职能 "+i+" · 类型",ENUM));specs.add(field("职能 "+i+" · 参数",INT));
                    }
                }
                default -> {return List.of();}
            }
        } else if(kind.equals("ai-character")) {
            if(AIC.containsKey(tag)){
                group="行为参数";specs.add(field(AIC.get(tag),NONNEG));
            } else if(tag.equals("key stream") || tag.equals("ai pattern")){
                group=tag.equals("key stream")?"输入序列":"行为脚本";repeated(specs,"路径",n,PATH);
            } else if(tag.equals("quick skill") && n%2==0){
                group="快捷技能";
                for(int i=1;i<=n/2;i++) {
                    specs.add(field("快捷槽 "+i+" · 技能编号",NONNEG));specs.add(field("快捷槽 "+i+" · 等级",NONNEG));
                }
            } else if(tag.equals("minimum info") && n==16 && v.get(12).kind()==Kind.STRING){
                group="基础角色";
                specs.add(field("名称",v.getFirst().kind()==Kind.ATOM?LINK:TEXT));
                specs.add(field("职业编号",NONNEG)); specs.add(field("转职编号",NONNEG));specs.add(field("二次转职编号",NONNEG));
                specs.add(field("显示转职外观",NONNEG));specs.add(field("角色等级",NONNEG));
                while(specs.size()<n)specs.add(null);
            } else return List.of();
        } else {
            boolean creature=kind.equals("creature"), pet=kind.equals("pet"), obj=kind.equals("object");
            if(creature && CREATURE.containsKey(tag)){
                group="成长与技能";specs.add(field(CREATURE.get(tag),NONNEG));
            } else if((creature||pet) && tag.equals("move speed") && n==5){
                group="移动参数";
                for(String axis:List.of("X 速度 1","X 速度 2","Y 速度 1","Y 速度 2","Z 速度"))
                    specs.add(field(axis,INT));
            } else if((creature||pet) && (tag.equals("gravity")||tag.equals("floating height"))){
                group="移动参数";specs.add(field(tag.equals("gravity")?"重力":"悬浮高度",INT));
            } else if(pet && tag.equals("recovery time")){
                group="行为参数";specs.add(field("恢复时间（ms）",NONNEG));
            } else if(obj && tag.equals("piercing power")){
                group="对象属性";specs.add(field("穿透力",INT));
            } else if(tag.equals("layer")){group="场景表现";specs.add(field("绘制层",ENUM));}
            else if(tag.equals("attack info")){group="攻击定义";repeated(specs,"攻击资源",n,PATH);}
            else return List.of();
        }
        return map(s,binary,group,specs);
    }
    private static void repeated(List<Spec> target,String name,int count,ScriptPropertyDocument.Kind kind) {
        for(int i=0;i<count;i++)target.add(field(name+(count==1?"":" "+(i+1)),kind));
    }
}
