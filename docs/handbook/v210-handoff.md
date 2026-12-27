# PVF Studio V2.10 交接

## 从主工作区继续

后续开发用主目录 PVFStudio 的 codex/pvf-core 分支。V2.10 源码提交 86c3da9 和 93b2a73 来自 codex/editor-v2-01527，基于 0.15.27 的 f40836a。主目录原有的维护文档提交 3d21804 已保留。原先 57 项未提交删除已在本机 stash 和本地标签 backup/pvf-core-pre-v210-deletions 留档。不要在新版上直接应用这份删除记录。

本次合入内容导航、地图与副本房间编辑、角色和物品预览、NPC 与任务关联、粒子及怪物自动对练。操作和构建命令见[房间编辑和动画预览](room-and-animation-editing.md)。已有 Windows 成品仍在同级 PVFStudio-v2-editor 的 pvf-product/build/product/PVFStudio-0.15.27-EditorV2.10 下。Git 只交付源码与验证工具。主目录构建需配置本地 SDK 和 JBR。不要将游戏资源、运行时、用户草稿或本地分析文件加入版本库。

## 下一项工作：解除对练卡住的状态

V2.10 仍是平地、无限生命、按攻击框和受击框重叠计数的离线对练。以下是排查结果与待办，尚未实现。目标是通用状态切换，禁止按怪物编号、名称或文件名特判。

1. 用 monster/cosmofiend/darksteel.mob 对战 #14 monster/tau/tauguard.mob，启用增加对手。截图在 4.77 秒发动攻击 3，8.37 秒仍悬空。用种子 42 重放并记录每个单位的动作、帧、坐标、退出条件、目标和命中。排查 pvf-preview 的 Battle.Unit.act 和 Battle.Model，以及 pvf-product 的 BattleDialog.Stage。
2. 起跳动画三帧为 250、100、10000 ms。最后一帧等待客户端状态切换。检查 ACT1 回调 0x6fc850，帧索引达到 2 时启动高度参数 800 的跳跃，Z 达到 600 后悬停 3000 ms。期间产生 8 个下落对象 30496，使用 FallingSteel.ptl。落地后检查 0x5ce0c0 的动作切换。随后主体转向目标位置，切换 etc motion 0 和前后层 1、2，下降至 Z 不高于 50 时回到普通状态并生成 30495。核对目标选择、重力和地面对象销毁条件。上述编号仅供验证。
3. 从 validation/act1_events.py、NativeAttackEvents 和 ScenePreview 把回调转换成可复用的阶段事件。Battle 的高度必须同时影响绘制、碰撞、落点和视野。保持普通 ANI 编辑器的原始帧长，避免统一截断长帧。
4. 牛头护卫 Damage1 也有 10000 ms 保持帧，hit recovery 为 950。核对客户端受击退出计时、攻击 ATK 的反应、击退、浮空、倒地和起身。不要把恢复参数直接当毫秒。另查 Battle.Model 在脚本没有 equipment 时跳过合成攻击范围的问题。该样本的攻击框来自构造时装备的 weapon01，需让选招和碰撞使用同一套合成层。
5. 加入 BattleTest 回归，验证起跳、悬停、落地、再次选招，受击后能恢复和反击，同次接触不会无限刷新硬直。再用不同怪物做至少 30 秒的连续对练，并和客户端逐帧对照。

## 验证边界

- 合并前 V2.10 的 Gradle 测试记录为 909 项通过。独立 ACT1 副本 Script.pvf 的 SHA-256 为 BC397D1463F1F0F749BBD169400B640D0C8A5D1F6E6E97CFDA797099F995AC27。外部工作树 build/v2-checks/v210 下有 tests6.log 和 coverage.md，均未入库。
- 使用 java -cp "<产品及依赖类路径>" validation/BattleCheck.java "<独立资源目录>"，追加 sweep 可遍历登记表。目录需含 Script.pvf 和 ImagePacks2。此前 289 项均能进入对练，259 项在 8 秒内出招，263 项在 30 秒内出招。遍历只测首次出招，不能证明动作可以结束。
- 本次合并仅校验源树一致性和 Git 差异。没有重新编译、运行单测、执行导出回读、独立解析或实机验收。没有修改 PVF 格式或写入逻辑来解决战斗问题。
