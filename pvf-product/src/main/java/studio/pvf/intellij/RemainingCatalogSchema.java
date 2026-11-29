package studio.pvf.intellij;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import studio.pvf.sceneedit.SourceDocument;
import studio.pvf.sceneedit.SourceDocument.Token;

/** Column names and record boundaries from the ACT1, Chapter Two and UUID editions. */
final class RemainingCatalogSchema {
    private static final Set<String> STANDARD_SHOP=Set.of("coin","item","cargo upgrade kit","cho service",
            "premium","creature coupon","creature","avagacha coupon");
    static boolean shopRows(List<RemainingCatalog.Page> result,String tag,String title,List<Token> values) {
        if(!STANDARD_SHOP.contains(tag))return false;
        var groups=new ArrayList<RemainingCatalog.Page>();
        int groupStart=0,groupWidth=0;
        for(int i=0;i<values.size();) {
            if(i+8>=values.size())return false;
            Token label=values.get(i+6);
            int width=label.kind()==SourceDocument.Kind.STRING?9:
                    label.raw().startsWith("@9(") && values.get(i+7).raw().startsWith("@10(")?10:0;
            if(width==0 || i+width>values.size())return false;
            if(groupWidth!=0 && groupWidth!=width){
                groups.add(shopPage(tag,title,values.subList(groupStart,i),groupWidth));groupStart=i;
            }
            groupWidth=width;i+=width;
        }
        groups.add(shopPage(tag,title,values.subList(groupStart,values.size()),groupWidth));
        result.addAll(groups);return true;
    }
    private static RemainingCatalog.Page shopPage(String tag,String title,List<Token> values,int width){
        var columns=new ArrayList<>(List.of("商品编号","物品编号","数量","参数 1","参数 2","售价"));
        if(width==10)columns.addAll(List.of("说明字符串表","说明文本索引"));
        else columns.add("商品说明");
        columns.addAll(List.of("标记 1","标记 2"));
        return new RemainingCatalog.Page(tag,title+" · 商品 "+values.getFirst().raw(),List.copyOf(columns),values);
    }
    static List<String> columns(String purpose,String path,String tag,List<Token> v) {
        int size=v.size();
        String first=v.getFirst().raw();
        if (size==2 && first.startsWith("@9(") && v.get(1).raw().startsWith("@10("))
            return List.of("字符串表编号","文本索引");
        if (first.equals("`+`") || first.equals("`%`"))return List.of("调整方式","数值");
        if (tag.isEmpty())return switch(purpose) {
            case "catalog-monster-stats" -> numbered("等级","属性",24);
            case "catalog-experience" -> List.of("所需经验");
            case "catalog-price" -> List.of("等级价格");
            case "catalog-job-gifts" -> List.of("职业编号","奖励文件");
            case "catalog-dungeon-balance" -> size==52?List.of("普通","冒险","勇士","王者"):
                    size==65?numbered("难度 1","难度",5):List.of("修正参数");
            case "catalog-raid-switch" -> List.of("变量","赋值符","开关");
            default -> List.of("原生参数");
        };
        if(purpose.equals("catalog-world-pattern"))return List.of("X","Y");
        if(purpose.equals("catalog-price"))return List.of(tag.equals("repair cost")?"修理费用":"价格参数");
        if(purpose.equals("catalog-dungeon-balance") || purpose.equals("catalog-dungeon-revision")
                || purpose.equals("catalog-raid-switch")) {
            if(size==400 || size==198)return List.of("等级","修正值");
            if(size==2800 || size==1386)return numbered("参数 1","参数",14);
        }
        if(tag.equals("equipment index")&&purpose.equals("catalog-char-defaults"))return numbered("装备组","装备槽",size);
        if(tag.startsWith("key value ")&&purpose.equals("catalog-char-defaults")){
            var cols=new ArrayList<>(List.of("资源键","默认值"));
            for(int i=2;i<size;i++)cols.add(i%2==0?"索引 "+(i/2):"绑定值 "+(i/2));
            return cols.size()==size?cols:List.of("绑定值");
        }
        if (tag.equals("key") && purpose.equals("catalog-key-bindings"))return switch(size){
            case 2 -> List.of("按键","映射值");
            case 5 -> List.of("名称","绑定编号","类别","位置","键码");
            case 6 -> List.of("字符串表编号","名称索引","绑定编号","类别","位置","键码");
            default -> List.of("按键参数");
        };
        if (tag.equals("npc") && path.endsWith("/seriablessingnpcdialog.evt"))return size==7?
                List.of("NPC","位置","立绘编号","标题表","标题索引","对白表","对白索引"):
                List.of("NPC","位置","立绘编号","标题","对白");
        if(tag.equals("info") && purpose.equals("catalog-hud-menu"))
            return List.of("菜单编号","窗口","资源 1","资源 2","资源 3","资源 4");
        if(tag.equals("reward") && (path.endsWith("/attendance.evt") || path.contains("levelupsupport")
                || path.endsWith("/tw_creatednf.evt") || path.endsWith("/tw_goldenegg.evt")
                || path.endsWith("/tw_supportgrowtype.evt") || path.endsWith("/tw_happyhour.evt")))
            return List.of("物品编号","数量");
        if(tag.equals("avatar list") && purpose.equals("catalog-avatar-pool"))
            return List.of("池编号","职业","装扮编号","档位","权重");
        if(tag.endsWith("avatar ability list") && size%5==0 && size>=5 && v.get(1).kind()==SourceDocument.Kind.STRING)
            return List.of("池编号","职业","能力类型","能力编号","权重");
        if(tag.equals("display avatar list"))return List.of("装扮编号","显示参数 1","显示参数 2","显示参数 3");
        if(tag.equals("avatar list") && purpose.equals("catalog-event-avatar"))return List.of("装扮编号");
        if(tag.equals("detail") && size==6)return List.of("参数 1","参数 2","参数 3","参数 4","邮件标题","邮件正文");
        if(tag.equals("bonus") && purpose.equals("catalog-shop-bonus") && size==10)
            return List.of("商品编号","档位 1","参数 1","奖励 1","档位 2","参数 2","奖励 2","档位 3","参数 3","奖励 3");
        return switch(tag) {
            case "int","float" -> List.of("常量名","值");
            case "tile" -> List.of("格子类型","效果参数");
            case "quest mapping table" -> List.of("旧任务编号","分隔符","目标任务编号");
            case "condition match" -> List.of("条件编号","条件类型","参数");
            case "condition reward" -> List.of("条件编号","物品编号","数量","参数 1","参数 2");
            case "idx" -> size==2 && path.endsWith("/ingameeventlist.evt")?List.of("活动编号","规则文件"):List.of("编号");
            case "event server levelup reward" -> List.of("等级","奖励物品");
            case "group min max level" -> List.of("组别","最低等级","最高等级");
            case "group support level" -> List.of("组别","发奖等级");
            case "level up support item" -> List.of("等级","物品编号","数量");
            case "equipment item" -> List.of("类别","装备编号");
            case "stackable item" -> List.of("类别","物品编号","数量");
            case "job type" -> size==3?List.of("职业组","职业参数 1","职业参数 2"):List.of("职业");
            case "sub type" -> List.of("奖励组","奖励类型");
            case "common skill" -> List.of("技能编号");
            case "avatar display" -> List.of("职业","显示数量");
            case "skill tree" -> List.of("职业","技能树文件");
            case "color" -> List.of("红","绿","蓝");
            case "level range","receiver level range" -> List.of("最低等级","最高等级");
            case "command" -> List.of("命令编号","类别","说明","命令格式","帮助");
            case "import" -> List.of("事件文件");
            case "creature list" -> List.of("池编号","宠物编号","权重","参数 1","参数 2","关联宠物","参数 3","参数 4","显示序号");
            case "difficulty" -> List.of("难度","加权值");
            case "piece reward table" -> List.of("档位","碎片数");
            case "exp reward table" -> List.of("奖励经验");
            case "gold reward table" -> List.of("奖励金币");
            case "expertjob level limit" -> List.of("副职业等级","需求角色等级");
            case "extend item","send item info","receiver reward item info","marking reward" -> List.of("物品编号","数量");
            case "ui back image","ui slot image" -> List.of("图像文件","帧号");
            case "voice avatar" -> List.of("语音组","名称","类别","装扮编号","附加参数");
            case "minimini kingdom riding object index" -> List.of("骑乘编号","对象编号");
            case "special bead list" -> List.of("宝珠编号");
            case "npc favor exp" -> List.of("好感等级","所需经验");
            case "favorable npc list","illustration variable npc list" -> List.of("NPC 编号");
            case "favor duration buff list" -> List.of("增益编号","增益类型","数值");
            case "reward item index" -> List.of("奖励物品编号");
            case "reward item count" -> List.of("奖励数量");
            case "recommand channel" -> List.of("频道参数 1","频道参数 2");
            case "dungeon start condition member count" -> List.of("开赛人数");
            case "enter condition level upper" -> List.of("最高入场等级");
            case "enter condition level lower" -> List.of("最低入场等级");
            case "require fatigue" -> List.of("消耗疲劳值");
            case "seria blessing" -> numbered("阶段","祝福参数",6);
            default -> List.of(tag);
        };
    }
    static List<String> numbered(String first,String label,int width){
        var result=new ArrayList<String>();result.add(first);
        for(int i=1;i<width;i++)result.add(label+" "+(i+(first.endsWith(" 1")?1:0)));
        return result;
    }
    private RemainingCatalogSchema(){}
}
