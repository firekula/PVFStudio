package studio.pvf.intellij;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Native sheets use the observed record width. Repeated headings are retained in source order. */
final class RecordBookProfiles {
    record Sheet(String tag,String title,List<String> columns) {}
    record Profile(String id,String title,List<Sheet> sheets) {}
    private static final Map<String,Profile> PROFILES = new LinkedHashMap<>();
    private static Sheet sheet(String tag,String title,String labels) {
        return new Sheet(tag,title,List.of(labels.split("\\|")));
    }
    private static void profile(String id,String title,Sheet... sheets) {
        PROFILES.put(id,new Profile(id,title,List.of(sheets)));
    }
    static {
        profile("sample-cashshop","旧商城 NPC 与商品样例",sheet("npc info","商城 NPC","头像路径|帧号|招呼语"),
                sheet("avatar","装扮商品","商品编号"),sheet("item","物品商品","商品编号"));
        profile("guild","公会成长",sheet("guild levelup cost","公会升级","等级|经验|金币"),
                sheet("guild create cost","创建公会","金币"),sheet("guild point acquirement ratio","公会点数","获得系数"),
                sheet("guild exp prob","经验概率","原生值"),sheet("guild exp weight","经验权重","权重"));
        profile("war-area","战区开放与入场",sheet("time table","开放时段","时点"),sheet("counter","时段计数","数量"),
                sheet("door fee","入场费用","金币"),sheet("ban interval","再次入场间隔","时间"));
        profile("status-rules","异常状态数值",sheet("active status duration","状态持续时间","原生值"),
                sheet("active status max level","等级上限","等级"),sheet("active status power 1","效果系数一","原生值"),
                sheet("active status power 2","效果系数二","原生值"));
        profile("pvp-exp","决斗场经验",sheet("pvp experience","段位经验","段位|经验"),
                sheet("pvp experience max grade","最高段位","段位"),sheet("pvp experience loss","损失经验","原生值"),
                sheet("pvp rank rate","排名系数","原生值"));
        profile("reseal","装备重封",sheet("rarity weight","稀有度权重","权重"),sheet("grade","品级","原生值"),
                sheet("extended rarity weight","扩展稀有度","权重"));
        profile("tutorial-tip","教程提示卡",sheet("level","提示等级","等级"),sheet("no","提示编号","编号"),
                sheet("priority","提示优先级","优先级"),sheet("title","标题引用","引用"),
                sheet("content","正文引用","引用"),sheet("image","提示配图","资源路径"));
        profile("client-settings","客户端参数",sheet("script version","脚本版本","版本"),sheet("nation code","地区","地区码"),
                sheet("durability decrease rate","耐久消耗","系数一|系数二|系数三"),
                sheet("test channel server info","测试频道服务器","地址引用|端口"),
                sheet("first channel server info","首个频道服务器","地址引用|端口"));
        profile("chaos-shop","混沌战场商店",sheet("consume items","消耗品","物品 ID|数量|原生费用"),
                sheet("fairy items","精灵物品","物品 ID|数量|原生费用"),
                sheet("improve items","强化物品","物品 ID|数量|原生费用"),
                sheet("special items","特殊物品","物品 ID|数量|原生费用"));
        profile("marble","棋盘活动",sheet("dice value","骰子","最小点数|最大点数"),
                sheet("dungeon difficulty list","难度表","地下城 ID|难度"),sheet("reward item","奖励表","物品 ID|数量"),
                sheet("player max","人数上限","玩家数"),sheet("enter level","入场等级","最低等级"),
                sheet("enter max level","等级上限","最高等级"),sheet("die count","骰子个数","数量"),
                sheet("dungeon list","关卡","等级一|等级二|地下城 ID"));
        profile("chat-emote","聊天表情",sheet("type","解锁条件","条件类型|数值"),sheet("ani","表情动画","动画路径"),
                sheet("macro","触发文字","文字"));
        profile("expert-job","副职业",sheet("expertness exp","熟练度与称号","原生等级参数|经验参数|称号"),
                sheet("clear quests","解锁任务","任务 ID"),sheet("giveup cost","放弃费用","金币"),sheet("compound rate","合成档位","级差|成功值|参数三|参数四"),
                sheet("skill","职业技能","技能 ID"));
        profile("guide-index","教程索引",sheet("entry","教程条目","标题|分类|页面编号|原生参数四|引用|原生参数六"),
                sheet("cart","教程分类","分类名|附加文字"),sheet("linktmpl","链接样式","编号|红|绿|蓝|文本"),
                sheet("notice exception","通知例外","编号"),sheet("guide exception","教程例外","编号"));
        profile("pvp-missions","决斗场任务",sheet("rank range","段位范围","最低段位|最高段位"),
                sheet("rate range","比率范围","下限|上限"),sheet("target character","目标职业","职业"),
                sheet("grade","任务级别","级别"),sheet("condition","完成条件","条件|参数一|参数二|参数三"),
                sheet("prev mission","前置任务","编号"),sheet("next mission","后继任务","编号"));
        profile("equipment-aura","装备光环",sheet("event time","事件时序","时机|间隔"),sheet("range","效果范围","半径"),
                sheet("duration","持续时间","时间"),sheet("type","类型","类型值"),sheet("object type","目标对象","类别"),
                sheet("ally type","阵营","阵营"),sheet("event","事件","行为|参数"),sheet("file name","绑定资源","路径"),
                sheet("attach target","挂载对象","目标"),sheet("attach pos","挂载位置","位置"));
        profile("region-towns","区域城镇",sheet("towns","辖区城镇","城镇 ID"),sheet("name","区域名称","名称"),
                sheet("english name","英文名称","名称"),sheet("minimap","区域小地图","文件路径"));
        profile("event-gift","创建角色赠礼",sheet("item","赠送物品","物品 ID"),sheet("apply job","适用职业","职业"),
                sheet("new account event start time","活动开始","日期及时间"),sheet("new account event end time","活动结束","日期及时间"),
                sheet("create title","通知标题","文本键"),sheet("create text","通知正文","文本键"));
        profile("appendage","附加状态",sheet("duration","持续时间","时间"),sheet("type","状态类型","类型"),
                sheet("buff","增益标记","标记"),sheet("icon image","状态图标","IMG 路径|帧号"),sheet("max overlap","叠加上限","数量"),
                sheet("int data","整数参数","整数"),sheet("float data","浮点参数","浮点数"),sheet("string data","文字参数","文字"));
        profile("combo","技能连携",sheet("combo cool","连携冷却","技能 ID|冷却参数一|冷却参数二"),
                sheet("combo cool avg rate","冷却倍率","系数"),sheet("combo damage bonus","伤害加成","原生值"),
                sheet("combo effect time","连携效果时间","时间"));
        profile("quick-party","快速组队",sheet("dungeon","组队地下城","地下城 ID|名称|最低等级|最高等级"),
                sheet("name","地区名称","名称"),sheet("level","区域等级","下限|上限"));
        profile("event-button","活动信息按钮",sheet("imagestartindex","按钮图集","起始帧"),sheet("id","按钮编号","编号"),
                sheet("tooltip","提示内容","状态|提示文字"));
        profile("raid-settings","活动副本规则",sheet("basic reward exp","经验奖励","等级|经验"),sheet("normal dungeon","普通地下城","地下城 ID"),
                sheet("boss dungeon","领主地下城","地下城 ID"),sheet("team count","队伍","队伍数"),sheet("user count","玩家","人数"),
                sheet("required fatigue","入场疲劳","消耗"),sheet("clear reward item","通关奖励","物品 ID|数量"),
                sheet("fail reward item","失败奖励","物品 ID|数量"),sheet("clear bonus rate","通关系数","系数"),
                sheet("fail bonus rate","失败系数","系数"));
        profile("material-output","材料产出",sheet("output","产出记录","物品 ID|原生权重|数量|标记"),
                sheet("material","所需材料","物品 ID|数量"),sheet("group num","材料组编号","编号"));
    }
    static Profile get(String id) { return PROFILES.get(id); }
    static String kind(String path) {
        if(path.equals("sample/cashshopsample.etc"))return "sample-cashshop";
        String rule=switch(path) {
            case "etc/guild.etc" -> "guild";case "etc/wararea.etc" -> "war-area";
            case "etc/activestatustable.etc","etc/activestatustable_ex.etc" -> "status-rules";
            case "etc/pvp_ref.etc" -> "pvp-exp";case "etc/reseal.etc" -> "reseal";
            case "etc/tutorialtip.etc" -> "tutorial-tip";case "etc/etcparameter.etc" -> "client-settings";
            case "etc/chaosfpshop.etc" -> "chaos-shop";default -> "";
        };
        if(!rule.isEmpty())return rule;
        if(path.equals("event/createcharactergift.evt"))return "event-gift";
        if(path.equals("ui/rapidparty/dungeonlist.dl"))return "quick-party";
        if(path.equals("event/dualraid/dualraid.info"))return "raid-settings";
        if(path.equals("ui/event/informationbuttoninfo.evn"))return "event-button";
        String suffix=path.substring(path.lastIndexOf('.')+1);
        return switch(suffix) {
            case "blu" -> "marble";case "emo" -> "chat-emote";case "exj" -> "expert-job";
            case "glist" -> "guide-index";case "msn" -> "pvp-missions";case "ora" -> "equipment-aura";
            case "rgn" -> "region-towns";case "apd" -> "appendage";case "cmb" -> "combo";
            case "vm" -> path.startsWith("etc/pcroom") ? "material-output" : "";
            default -> "";
        };
    }
}
