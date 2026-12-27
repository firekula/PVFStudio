package studio.pvf.intellij;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Each entry lists the paths of one observed authoring format. The primary sheet defines its native columns. */
final class RemainingEtcProfiles {
    record Profile(String id,String title,String section,String rows,List<String> columns) {}
    private static final Map<String,Profile> BY_PATH = new HashMap<>();
    private static final Map<String,Profile> BY_ID = new HashMap<>();
    private static void register(String id,String title,String section,String rows,String columns,String paths) {
        var profile = new Profile("etc-"+id,title,section,rows,List.of(columns.split("\\|")));
        if (BY_ID.put(profile.id(),profile)!=null) throw new IllegalStateException(id);
        for(String path:paths.split(" ")) if(BY_PATH.put("etc/"+path,profile)!=null)throw new IllegalStateException(path);
    }
    static {
        register("zone-scaling","战区属性平衡","equalization","等级区间 / 平衡系数","平衡参数","chaosequalize.tbl warroomequalize.tbl");
        register("emote-triggers","聊天表情触发词","emoticon tag","表情命令 / 关键词","触发词","emoticontypetags.etc");
        register("channel-areas","频道与地下城分区","dungeon","频道分区 / 地下城","分区参数","channel_info.etc channelrecommendlevel.etc channeluiinfo.etc");
        register("equipment-sets","装备套装效果","equipment part set","套装 / 部件效果","套装记录","equipmentpartset.etc equipmenteffectset.etc");
        register("gm-roster","分服 GM 名单","first","服务器 / 名册","角色名","gmlist.etc");
        register("tutorial-prompts","教程提示与对白","say","教学阶段 / 文本","说话者|对白","tutorialinfo.etc tutorialmessage.etc");
        register("zone-drops","战区与网吧掉落","world drop","等级 / 物品池","物品池参数","worlddropwararea.etc worlddroppcroom.etc worlddropwarareapcroom.etc worlddroppcroom2.etc");
        register("avatar-job-index","职业装扮合成目录","","职业 / 配置文件","职业编号|配置路径","compoundavatar.etc");
        register("sparring-opponents","练习场对手","ai list","对手 / 角色","序号|电脑角色 ID|等级|职业名|对手名|原生标记","pvppracticeailist.etc");
        register("difficulty-penalties","难度惩罚","common trap explosion","难度 / 陷阱数值","爆炸系数","difficultpenalty.etc");
        register("skill-cutscenes","觉醒技能过场","skill index","技能 / 镜头动作","职业|转职|技能 ID","ultimateskillcutscene.etc");
        register("tower-balance","塔内战斗修正","dead tower slave hp equalization","塔型 / 修正项","修正值","deathtowerclient.etc bosstowerclient.etc");
        register("tower-dialog","死亡塔进场与通关对白","dialog on map start","楼层 / 对白","楼层|对白","deathtowerdialog.etc");
        register("material-npcs","NPC 材料归属","npc","材料 / NPC","材料参数","materialitemwithnpc_real.tbl");
        register("arena-maps","决斗场场地配置","pvp map order","场地 / 出场顺序","地图 ID","pvpmapbasicdata.etc");
        register("allowed-network","服务器地址与端口","white port","白名单 / 地址段","起始端口|结束端口","whiteipportlist.etc");
        register("item-use-limits","限时物品使用限制","refill item","物品 / 生效期","物品 ID|原生限额|截止时间","chn_server_limititemusageinfo.etc timelimiteditemslist.etc timelimiteditemslist_jpn.etc");
        register("season-event","服务器限时活动","level","条件 / 奖励","等级","chn_2009_summer_vacation_event.etc unlimitchallenge.etc");
        register("regional-store","商城柜台与货单","npc info","柜台 / 货单","柜台参数","cashshop.etc cerashop.etc cerashop_first.etc mileageshop.etc");
        register("release-notes","客户端更新公告","","公告 / 正文行","公告正文","update.etc");
        register("linked-characters","角色关联成长","link level","关联角色 / 加成","关联等级","characlinksystem.etc linksystem/characlinksystem.etc linksystem/charactermanage.etc");
        register("tower-points","塔内积分与背景音乐","bgm","积分阶段 / 奖励","楼层|背景音乐","bloodwar.etc warroomwptable.tbl");
        register("growth-dialog","成长引导 NPC 对白","npc","触发 / 对话","NPC ID|窗口位置|原生序号|标题|对白","growthpowernpcdialog.etc");
        register("expression-icons","角色情绪与图标","emotion icon info","表情 / 图标","表情 ID|图集|帧号","emotionexpressiondata.etc");
        register("security-buffs","安全验证奖励与属性","goblinpad reward","奖励 / 属性","奖励参数","securityreward.etc cleanpadbuff.etc");
        register("ap-missions","行动点任务与通知","action point user message","行动点 / 任务 / 消息","行动点|通知","chn_actionpointsystem.etc chn_actionpointsystem_gm.etc apsystem_properties.etc actionpointsystem.etc chn_actionpointsystem_prop.etc");
        register("screenshot-sites","场景截图地点","pos","地点 / 坐标","X|Y","screenshotposinfo.etc");
        register("purchase-limits","商城限购","account restrict","账号 / 购买限制","限购参数","newcashshop_restrict.etc");
        register("league-stats","联赛徽章与装扮平衡","all stat","徽章类型 / 属性","属性值","leaguenormalemblembalance.etc leagueemblembalanceetc.etc leagueavatarbalance.etc leaguedualemblembalance.etc");
        register("unicode-ranges","命名 Unicode 范围","range","字符范围","首码位|末码位","restrictnameunicoderangetable.etc");
        register("ultimate-dungeons","极限地下城清单","apply ultimate","适用地下城","地下城 ID","ultimatedungeonlist.etc");
        register("job-tutorial","分职业新手教学","dialog","教学阶段 / 教学素材","角色参数|位置参数|对白","globaltutorialinfo/*.etc");
        register("village-raid","城镇入侵","attacked map info","城镇 / 战斗配置","地图参数","villageattacked.etc");
        register("avatar-lottery","装扮抽选","avatar coin info","奖池 / 职业 / 属性","硬币 ID","avatar_roulette_jar.etc avatar_roulette/avatarfixedhiddenoptionlist.etc");
        register("avatar-colors","装扮配色","avatar color map","颜色映射","颜色编号|原生颜色一|原生颜色二|原生颜色三|资源名","avatarcolorvariation.etc");
        register("emblem-crafting","徽章升级与装扮转化","emblem compound cost","徽章 / 装扮转化","档位|费用","emblemrenewal/avatar_recharge_jpn.etc emblemrenewal/emblem_compound_jpn.etc emblemrenewal/avatar_convert_jpn.etc");
        register("item-dictionary","物品词典与来源索引","base table","物品 / 索引 / 来源","物品 ID|词典索引","itemdictionary/(r)baseitemdictionarytable.etc itemdictionary/(r)dungeon_name.etc itemdictionary/(r)lotterylistmakeequip.etc itemdictionary/(r)recipelistmakeequip.etc itemdictionary/(r)independentdropinfo.etc itemdictionary/(r)dungeondropinfo.etc itemdictionary/(r)itemdictionary.etc itemdictionary/(r)unvisibleitem.etc");
        register("expeditions","佣兵派遣","mercenary reward per period","派遣周期 / 奖励","周期|奖励系数","mercenary.etc");
        register("labyrinth","迷宫关卡成长","character exp table","关卡 / 等级 / 经验","等级|经验","labyrinth.etc");
        register("skill-preload","技能资源预载","skill","职业 / 技能资源","技能参数","skillpreload.etc");
        register("affix-selection","随机词条分组与抽选","part type","部位 / 词条组 / 权重","类型|装备部位|权重","randomoption/optiongroupselection.etc randomoption/optiongrouping.etc randomoption/partselection.etc randomoption/optionquantity.etc randomoption/randomizedoptionoverall1.etc randomoption/randomizedoptionoverall2.etc");
        register("affix-properties","随机词条属性与重置","option text","词条 / 数值和描述","词条 ID|长说明|短说明","randomoption/regenerationrandomoption.etc randomoption/randomoptions.etc randomoption/optiontext.etc randomoption/optionnumbering.etc randomoption/auctionrandomcategory.etc");
        register("practice-combos","职业连击练习","replay","角色 / 连招 / 回放","回放路径","pvppracticecombo.etc pvppracticecombo/*.etc");
        register("monster-draft","怪物选择界面","window pos","怪物选择 / 界面位置","X|Y","nextmonsterchoiceparameters.etc");
        register("ride-events","骑乘活动","common cool time","坐骑 / 出现条件","冷却时间","ridableevent.etc");
        register("party-finder","组队匹配条件","require party num","区域 / 副本 / 队伍","副本类型|难度|需求人数","partymatchinginfo.etc quickparty.etc");
        register("broadcast-items","物品广播","common items","广播物品列表","物品 ID","broadcastitem.etc");
        register("loading-messages","载入画面提示","message","区域 / 提示文字","提示文字","contentsloadingadvermessage.etc loadingadvermessage.etc ingameadvertisementparameter.etc");
        register("drop-rates","掉落控制系数","control of gold drop amount rate per level","等级 / 掉落原生比率","等级|金币系数","itemdropinfo_control.etc independent_drop.etc");
        register("movies","客户端剧情影片","file path","触发条件 / 影片","影片文件","ingamemovielist.etc questmovielist.etc");
        register("item-operations","物品追踪与补偿","dblog getitem","记录 / 物品 / 邮件","物品 ID|截止时间","chn_dblogitem.etc tw_deleteinvaliditem.etc");
        register("title-collection","称号簿与称号兑换","title change item id","称号 / 转换 / 效果","称号物品 ID","titlebook.etc aradtitlechange_sub.etc aradtitlechange_main.etc titleballooninfo.etc");
        register("chronicle-destruction","异界装备分解","destruction result","分解 / 系数","分解系数","chronicle.etc");
        register("dungeon-rank","地下城通关评分","rank grade","评分项 / 等级门槛","分数门槛","ranksysteminfo.etc");
        register("schedules","活动与服务时间表","schedule","活动 / 开放时段","日程参数","chn_schedule.etc aradeventperoid.etc chn_servercheckschedule.etc");
        register("equipment-effects","穿戴效果资源","animation","穿戴效果 / 动画","动画文件","effectlevel.etc additionaleffectlist.etc equipmentaniscript.etc");
        register("npc-stores","NPC 商店与兑换","random exchange item","商人 / 货物与权重","原生权重|物品 ID|数量","secretshop.etc exchangeitemnpc.etc");
        register("equipment-sockets","装备镶嵌孔","socket info","装备部位 / 插槽","插槽种类","chn_equipmentsockettypelist.etc");
        register("arena-loadouts","公平决斗配装与基础属性","job index","职业 / 属性与装备","职业 ID","fairpvpequipment.etc fairpvpstat.etc");
        register("daily-missions","每日任务与在线任务","online quest","任务条件 / 奖励","条件值|任务文字","missionsystem.etc onlinequest.etc");
        register("altar-battles","祭坛关卡与召唤","gage upgrade cost percent","关卡 / 技能与召唤","消耗系数","advancealtar/advancealtarconfig.etc advancealtar/advancealtarmode.etc advancealtar/advancealtarsummondata.etc");
        register("altar-rewards","祭坛成就与商店","star reset fee gold","成就 / 奖励 / 费用","次数|金币","advancealtar/advancealtarachievementreward.etc advancealtar/advancealtarshop.etc");
        register("npc-affinity","NPC 好感与礼物","item","角色 / 礼物","物品 ID|数量","npcrelationevent.etc");
        register("equipment-grade","装备品级样本","grade_0","品级 / 样本","原生数值","equipmentgradesample.etc");
        register("upgrade-jars","强化罐奖励","upgrade max","罐子 / 强化档位","强化上限","eventupgradejar.etc");
        register("newbie-builds","新手技能与装扮推荐","grow type","职业 / 推荐配置","转职","newbieskillselect.etc newbierecommendselectoption.etc");
        register("hidden-npcs","隐藏 NPC 清单","hidden npc","NPC / 可见设置","NPC ID","hiddennpc.etc");
        register("billing-data","计费测试物品","id no","计费参数 / 编号","编号","billingtestdata.etc");
        register("contact-effects","联络影像素材","summon pos","NPC / 召唤和特效位置","X|Y|Z","imagecommunication.etc");
        register("item-crafting","物品制作与宠物合成","itemmaking exp limit","制作等级 / 合成表","熟练度|经验上限","bindsphere.etc itemmakingskill.etc compoundcreaturejpn.etc");
        register("job-guides","职业说明与推荐","qp tooltip mapping","职业 / 提示","编号|提示","jobexplanation.etc qpguide.etc");
        register("auction-items","拍卖行推荐","recommend item","推荐物品","物品 ID","auction_recommend_item.etc");
        register("doll-tutorial","人偶教学","doll index at fitting level","适用等级 / 人偶","最低等级|最高等级|人偶 ID","dolltutorial.etc");
        register("arena-skills","决斗技能树","skill","职业 / 技能 / 等级","技能 ID|技能等级","pvpskilltree/*.etc pvpskillpoint.etc");
        register("level-loadout","等级体验角色","skill","等级 / 职业 / 技能与赠品","技能 ID|技能等级","superman/*.etc");
        register("item-catalog","物品分类与属性目录","","品类 / 编号 / 物品","物品参数","itemtypemaster.etc itemgroupname.tbl iteminfo.dat");
        register("boost-meter","增益能量槽","max gage","能量 / 奖励倍率","能量上限","boostergage.etc");
        register("chat-tabs","聊天标签页","mode path","模式 / 标签","界面文件","chatsystem.etc");
        register("dialog-portraits","对话头像索引","npc image index pair","角色 / 头像图集与帧","头像参数","dialogwindowimageindex.etc");
        register("amplification","装备增幅与强化分离","option mapping table","部位 / 增幅 / 费用","属性名|映射编号","amplifyitem.etc amplifyupgrade.etc upgrade_separate.etc");
        register("premium-services","会员权益与装备租赁","main premium image index","权益 / 服务物品","权益图标参数","premiumlist_new.etc premiumserviceeffect.etc pcbangrentalservice.etc");
        register("reward-packages","公共赠礼","package selection","职业 / 发放物品","物品 ID|数量","uniquerewardforallusers.etc");
        register("quest-pieces","碎片任务索引","piece quest list","碎片 / 任务映射","碎片序号|任务 ID","questpiece.etc");
        register("combo-damage","决斗连击伤害修正","pvp combo damage reduce","连击档位 / 修正值","档位|伤害修正值","pvprevisiontable/combodamagerevisiontable.etc");
        register("quest-shop","QP 属性商店","icon","属性 / 技能图标 / 升级","图集|帧号","questshop.etc");
        register("account-vault","账号仓库","upgrade info","仓库扩展 / 档位","格数|金币上限|原生费用一|原生费用二","accountcargo.etc");
        register("tower-rewards","塔内通关奖励","reward item prob","奖励档 / 概率","原生概率值","bloodclearreward.etc global_bosstower.etc");
        register("support-strikers","支援角色技能","position","支援技能 / 联携","X|Y|Z","linksystem/striker.etc");
        register("arena-tips","决斗场技巧提示","tip","提示 / 技巧","提示文本","pvptip.etc");
        register("faction-war","势力战与连胜","victorious reward time","势力 / 连胜档位","奖励时长","power.etc");
        register("crane-prizes","抓娃娃机奖品","item","奖品 / 出现与抓取权重","物品 ID","craneminigameitem.etc");
        register("motion-timings","角色动作时限检查","","动作 / 时限","动作编号|原生时限","motionhackcheck.etc");
        register("return-player-buffs","回归角色成长奖励","breakaway section","离开等级区间 / 经验奖励","分组|最低等级|最高等级","growthpowerrewardbuff.etc");
        register("reward-process","活动物品发放流程","item process","发放记录","原生流程参数","araditemrewardprocesslist.etc");
        register("regional-store-template","Nexon 区域商城模板","template-heading","商城原生区段","区段名","newcashshop_nexon.etc.kor");
        register("pc-room-level-buffs","网吧等级增益模板","template-heading","增益原生区段","区段名","pcbanglevelbuff.etc");
    }
    static Profile forPath(String path) {
        var profile=BY_PATH.get(path);
        if(profile!=null)return profile;
        int slash=path.lastIndexOf('/');
        return slash>3 && path.endsWith(".etc") ? BY_PATH.get(path.substring(0,slash)+"/*.etc") : null;
    }
    private RemainingEtcProfiles() {}
}
