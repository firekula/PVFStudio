package studio.pvf.intellij;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/** Shared headers only where native tag meanings agree. Path-specific layouts take precedence. */
final class RemainingEtcColumns {
    private static final ConcurrentHashMap<String,List<String>> HEADERS = new ConcurrentHashMap<>();
    static List<String> names(String path,String tag) {
        String layout=local(path,tag);
        if(layout==null)layout=switch(tag) {
            case "town index","town" -> "城镇 ID";
            case "quest index","require quest" -> "任务 ID";
            case "file path","movie path" -> "影片路径";
            case "job index","character job","job name" -> "职业";
            case "grow type index","grow type" -> "转职";
            case "awakening type" -> "觉醒阶段";
            case "required level","level limit" -> "所需等级";
            case "required item","target item","common items","unvisible item","unvisible dungeon select item" -> "物品 ID";
            case "equipment type" -> "装备类型";
            case "tab rect" -> "左|上|右|下";
            case "pos","window pos","npc pos","start position" -> "X|Y";
            case "effect pos","summon pos" -> "X|Y|Z";
            case "skill index" -> "职业|转职|技能 ID";
            case "ani file" -> "动画路径";
            case "title","postal title","send mail title" -> "标题";
            case "send mail content","postal letter","explain","message" -> "正文";
            case "pos_description" -> "地点说明";
            case "white ip" -> "IP 第一段|IP 第二段|IP 第三段|末段起始|末段结束";
            case "emoticon animation info" -> "动画文件|原生标志|附加资源";
            case "action point medal reward" -> "起始 AP|截止 AP|奖励物品 ID|数量";
            case "action point today reward" -> "档位|目标 AP|原生奖励值|奖励物品 ID|数量";
            case "action point user message","action point system message","message by point" -> "行动点|消息";
            case "change ultimatecutscene ani file" -> "类型|动画路径";
            case "move dir" -> "X|Y|时长";
            case "dialog on map start","dialog on map complete" -> "楼层|对白";
            case "master type","material type" -> "分类 ID|分类名";
            case "weapon type","armor type" -> "适用职业 / 部位|原生类别|原生子类|分类索引|名称";
            case "item type" -> "类型|原生参数 1|主分类|原生参数 3|原生参数 4|名称";
            case "doll indexes for inventory check" -> "人偶 ID";
            case "event period" -> "活动 ID|开始年|开始月|开始日|开始时|结束年|结束月|结束日|结束时";
            case "icon" -> "图集|帧号";
            case "init skill tree" -> "序号|技能 ID";
            case "static basic skill" -> "技能 ID|等级";
            case "emblem list" -> "分组|徽章物品 ID";
            case "random exchange item" -> "抽选权重|物品 ID|数量";
            case "chance","probability","success rate","pickratio","viewratio" -> "原生概率值";
            case "need material","purify material","purify only material" -> "材料 ID|数量";
            case "option","striker module impossible" -> "原生编号";
            case "version" -> "版本";
            case "viewcnt","cnt" -> "数量";
            case "socket info" -> "插槽类型";
            case "level" -> null;
            default -> null;
        };
        return layout==null?null:HEADERS.computeIfAbsent(layout,s->List.of(s.split("\\|")));
    }

    private static String local(String path,String tag) {
        if(path.startsWith("etc/globaltutorialinfo/"))return switch(tag){
            case "tutorial notice" -> "阶段|X|Y|指示动画";
            case "avatar" -> "部位|装扮 ID";
            case "equipment" -> "方案|部位|装备 ID";
            case "skill" -> "方案|快捷栏位置|原生角色参数|技能 ID|原生技能参数";
            case "passive skill" -> "方案|原生位置|技能 ID";
            case "item" -> "物品 ID|数量";
            case "dungeonindex" -> "教学地下城 ID";
            default -> null;
        };
        if(path.startsWith("etc/pvpskilltree/") || path.startsWith("etc/superman/"))return switch(tag){
            case "skill","static basic skill" -> "技能 ID|技能等级";
            case "item" -> "物品 ID|数量";
            case "level" -> "角色等级";
            default -> null;
        };
        if(path.endsWith("/iteminfo.dat")&&tag.isEmpty())return "物品 ID|原生标记 1|原生标记 2|原生标记 3|原生标记 4|原生标记 5|原生标记 6|原生标记 7|原生标记 8|原生标记 9|原生标记 10|原生标记 11|原生标记 12|原生索引|本地名称|英文名|分类编号";
        if(path.endsWith("/(r)itemdictionary.etc")&&tag.isEmpty())return "物品 ID|原生类别|原生标记 2|等级|原生分类索引|原生标记 5|原生标记 6|原生标记 7|原生标记 8|原生标记 9|原生标记 10|原生标记 11|名称";
        if(path.endsWith("/itemgroupname.tbl")&&tag.isEmpty())return "分类编号|分组标识";
        if(path.endsWith("/chn_servercheckschedule.etc")&&tag.equals("schedule"))return "原生类别|服务编号|开启|有效开始|有效结束|星期|开始时间|结束时间";
        if(path.endsWith("/materialitemwithnpc_real.tbl")&&tag.equals("npc"))return "NPC 编号|名称";
        if(path.contains("/pvppracticecombo/") && tag.equals("combo"))return "练习编号|连招名称|职业编号|原生参数 1|原生参数 2";
        if(path.endsWith("optiongroupselection.etc") && (tag.equals("choose option group")||tag.equals("modified option selection")))return "品级|原生筛选值|部位|原生条件 1|原生条件 2|组数|词条组 1|词条组 2|词条组 3|原生值 1|原生值 2|原生权重";
        if(path.endsWith("questshop.etc"))return switch(tag){
            case "quest status info" -> "属性|运算符|成长值";
            case "level info" -> "等级|所需点数";
            case "quest point" -> "QP";
            default -> null;
        };
        if(path.endsWith("tutorialinfo.etc") || path.endsWith("tutorialmessage.etc"))return switch(tag){
            case "say","text","guide","ani" -> "触发编号|文本 / 资源";
            default -> null;
        };
        if(path.endsWith("npcrelationevent.etc"))return switch(tag){
            case "index","gift npc log" -> "NPC ID";
            case "gift item log","can not give item" -> "物品 ID";
            case "item","reward" -> "物品 ID|数量";
            default -> null;
        };
        if(path.endsWith("cerashop.etc")||path.endsWith("cerashop_first.etc")||path.endsWith("mileageshop.etc"))return switch(tag){
            case "npc info" -> "头像图集|帧号";
            case "coin","item","premium","creature","package" -> "商品编号|物品 ID|数量|原生字段 3|原生字段 4|价格|名称 / 说明|原生字段 7|原生字段 8|原生字段 9";
            case "gift disallowance","gift only","not stackable buy","immediately adaptive product" -> "商品编号";
            default -> null;
        };
        if((path.endsWith("fairpvpequipment.etc")||path.endsWith("uniquerewardforallusers.etc")) && tag.equals("package selection"))return "物品 ID|数量";
        return null;
    }
    private RemainingEtcColumns() {}
}
