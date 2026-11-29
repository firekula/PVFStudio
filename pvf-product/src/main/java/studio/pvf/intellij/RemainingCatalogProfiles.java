package studio.pvf.intellij;

import java.util.HashMap;
import java.util.Map;

/** Purpose keys correspond to observed game records. Unrelated extensions retain their normal routing. */
final class RemainingCatalogProfiles {
    record Profile(String id, String title, String selector, String rowLabel) {}
    private static final Map<String,Profile> rules = new HashMap<>();
    private static final Map<String,Profile> paths = new HashMap<>();
    private static Profile rule(String key,String title,String selector,String rowLabel) {
        var profile=new Profile("catalog-"+key,title,selector,rowLabel);
        rules.put(key,profile);
        return profile;
    }
    private static void files(Profile profile,String parent,String suffix,String names) {
        for(String name:names.split(" ")) paths.put(parent+name+suffix,profile);
    }
    private static void event(String key,String title,String selector,String rowLabel,String filenames) {
        files(rule(key,title,selector,rowLabel),"event/",".evt",filenames);
    }
    static {
        event("attendance","签到与累计在线奖励","签到条件与发奖","条件 / 奖励","attendance accountfirstlogin accountfirstlogin2 accountfirstlogindaily additemcountdb fatiguequantity pcbangbenefitplaytime tw_facebooklike");
        event("event-growth","角色成长与升级奖励","职业和等级奖励组","奖励记录","levelupreward levelupreward_account levelupsupport tw_levelupsupport tw_levelupsupport2nd tw_levelupsupport3rd tw_supportgrowtype growthcapsule growthweapon newaccountlevelup returnuserreward jumpingcharacter eventcharacter/40_event_character createcharactergiftcreature characdayevent");
        event("event-exchange","活动兑换与购买奖励","材料、商品与奖池","兑换记录","2012newyearevent thanksgivingpackages avatardisjointrandomreward exchangerandomitemreward objectbringupevent purchasecashitembonus horrorpackagebonuscera tw_dimensionpocket tw_glassbottleletter tw_magiclamp");
        event("event-mission","活动任务与完成条件","任务条件与发奖规则","条件 / 奖励","conditionevent conditioneventchkdungeon heromissionevent tw_goldenegg tw_happyhour eventjulysoulmate npcrelationevent tw_gabrielinterest");
        event("event-calendar","活动日历与通知","活动编号、时间和显示","日程记录","eventlistwindow eventnotice ingameeventlist simplevariousdata tw_creatednf");
        event("event-game","活动小游戏","棋局、目标与奖励","游戏记录","bingoevent tw_tictactoe tw_shootingstar tw_shootingstarposdata dimensionactivationevent");
        event("event-room","赛丽亚房间与活动演出","场景对象、素材与对白","演出记录","eventetc seriablessingnpcdialog seriaroomdecoanimation seriaroomdecoevent seriaroomdecoeventobjectlist");
        event("event-spawn","活动怪物与坐骑","怪物、地下城与时段","事件记录","ridableevent eventadvancedoblin eventadvancedoblin_gm");
        event("event-server","活动服务器成长与掉落","职业、等级与掉落表","服务器规则","eventserver/eventserver eventserver/eventserverlevelreward eventserver/eventserverworlddrop");
        var reward=rule("job-gifts","职业奖励配置","职业、装备与消耗品","奖励记录");
        files(reward,"event/eventreward/",".evt","reward reward_alljob reward_at_fighter reward_at_gunner reward_at_mage reward_creator_mage reward_demonic_swordman reward_fighter reward_gunner reward_mage reward_priest reward_swordman reward_thief");
        files(rule("event-avatar","活动装扮目录","装扮集合","装扮"),"event/",".evt","eventavatarlist");
        files(rule("marble-cell","大富翁格子效果","格子规则","格子属性"),"event/bluemarble/tile/",".bt","boss_unique drop end exp gold gold_goblin item jump kick move rope start unique mini_bakal mini_gaunis mini_kick mini_misile mini_nmaug mini_racing mini_rope mini_tiamat");
        files(rule("marble-board","大富翁棋盘","棋盘路线","格子"),"event/bluemarble/map/",".bm","1 2 3 4 5");
        files(rule("shop-counters","商城柜台目录","柜台与货架","商品记录"),"cashshop/",".shp","arad_cashshop newarad_cashshop sudden_shop_1 sudden_shop_2 sudden_shop_3");
        files(rule("avatar-pool","装扮与宠物抽取池","抽取列表与能力池","池内记录"),"cashshop/",".shp","belt_avagacha cap_avagacha coat_avagacha face_avagacha hair_avagacha neck_avagacha pants_avagacha shoes_avagacha skin_avagacha creatur_avagacha avarulet");
        files(rule("shop-bonus","商城购买额外奖励","商品与购买档位","奖励参数"),"cashshop/",".shp","purcahsebonusitem");
        files(rule("key-bindings","客户端按键与手柄绑定","输入设备和按键","绑定记录"),"clientonly/",".co","hotkeysystem hotkeysystemforcreator joypadmapping");
        files(rule("client-skills","技能列表与技能树导航","职业与技能分组","技能记录"),"clientonly/",".co","cancelskilllist commonskilllist skillshoptextguide skillshoptreespindex skillshoptreetpindex");
        files(rule("hud-menu","HUD 菜单按钮","窗口与按钮","菜单项"),"clientonly/",".co","mainhudmenu");
        files(rule("client-triggers","客户端剧情触发","导入、触发和对话","事件记录"),"clientonly/",".co","eventmakerlist eventmaker/growdialog");
        files(rule("client-commands","管理命令目录","命令分类","命令"),"clientonly/",".co","gmcmdmap");
        files(rule("experience","角色与宠物经验曲线","等级经验","等级"),"",".tbl","character/exptable creature/exptable");
        files(rule("price","等级价格与修理费用","价格档位","等级"),"",".tbl","character/pvppricetable equipment/pricetable stackable/pricetable");
        files(rule("quest-remap","任务编号迁移表","任务映射","映射记录"),"quest/",".tbl","questmappingtable");
        files(rule("world-pattern","世界地图图案坐标","图案组","坐标点"),"worldmap/",".tbl","worldmappatterntable worldmappatterntable2nd");
        files(rule("constants","脚本扩展常量","变量类型","常量"),"data/",".sd","extern test");
        files(rule("profession","副职业数值规则","职业、成功率与熟练度","规则"),"character/",".etc","expertjob");
        files(rule("char-defaults","职业默认装备与资源绑定","装备组与键值配置","配置项"),"character/characteretc/",".etc","atfighter atgunner atmage creatormage default demonicswordman fighter gunner mage priest swordman thief");
        files(rule("quest-tuning","任务难度与碎片奖励","难度、碎片和属性","规则"),"n_quest/",".etc","questparameter");
        files(rule("tower-apc","绝望塔 APC 配置","APC 参数组","配置项"),"aicharacter/",".etc","towerofdespair_apc");
        files(rule("collection","收藏箱与附魔属性","收藏项目与增益","记录"),"localization/collectbox/",".etc","collectboxinfo collectboxbuffinfo");
        files(rule("localized-items","地区物品与装扮绑定","套装、语音、宝珠与坐骑","配置记录"),"localization/",".etc","avatarseteffect/avatarseteffect minikindomridingobject specialbeadlist voiceavatar/voiceavatar");
        rule("monster-stats","怪物等级基础属性","怪物类别和等级表","等级行");
        rule("dungeon-balance","地下城难度与组队平衡","难度和修正属性","参数行");
        rule("dungeon-revision","地下城能力修正表","修正类型与数值","修正记录");
        files(rule("raid-switch","双人副本修正与调试配置","调试开关与能力修正","记录"),"dungeon/event/dual/table/",".tbl","dual_raid");
        files(rule("race","竞速地下城入场与名次奖励","入场、排名和频道","配置行"),"event/racingdungeon/",".info","racingdungeon");
        files(rule("favor","NPC 好感经验与增益","好感等级与奖励","配置行"),"npc/",".dat","common");
        files(rules.get("event-growth"),"event/",".evt","leveluprewarditem newaccountleveluptojob");
        files(rules.get("attendance"),"event/",".evt","jobfatigue usedfatiguegiveitem");
        files(rules.get("event-room"),"event/",".evt","seriablessing");
        files(rules.get("event-server"),"event/",".evt","selectservereventinfo");
        files(rules.get("client-triggers"),"clientonly/eventmaker/",".co","guidebook");
        files(rule("placeholder","预留脚本","预留区段","记录"),"",".etc","dummy");
    }
    static Profile forPath(String path) {
        Profile direct=paths.get(path);
        if(direct!=null)return direct;
        if(!path.endsWith(".tbl"))return null;
        String file=path.substring(path.lastIndexOf('/')+1);
        if(path.startsWith("monster/") && (file.matches("(?:boss|common|named|advancealtar)monsterbaseparameter\\.tbl")
                || path.startsWith("monster/newmonsters/") && path.endsWith("/riding_turtle/table/baseparameter.tbl")))return rules.get("monster-stats");
        if((path.startsWith("dungeon/") || path.startsWith("monster/")) &&
                (file.matches("monsterapcdifficultybonus(?:1|_(?:normal|raid[12]))?\\.tbl")
                || file.matches("fiendwar_diff[1-7]?\\.tbl|ms[12]?\\.tbl|daybreak(?:_mon)?\\.tbl|100lv_regular_3\\.tbl")))return rules.get("dungeon-balance");
        if(path.startsWith("dungeon/") && path.contains("/table/") && file.matches(
                "southerndale\\.tbl|towerof(?:bloodyfight|death|despair|illusion)\\.tbl|crackofdimension\\.tbl|tau_dungeon\\.tbl"))return rules.get("dungeon-revision");
        return null;
    }
    private RemainingCatalogProfiles(){}
}
