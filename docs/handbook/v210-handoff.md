# PVF Studio V2.10 交接

## 从主工作区继续

后续开发用主目录 PVFStudio 的 codex/pvf-core 分支。V2.10 源码提交 86c3da9 和 93b2a73 来自 codex/editor-v2-01527，基于 0.15.27 的 f40836a。主目录原有的维护文档提交 3d21804 已保留。原先 57 项未提交删除已在本机 stash 和本地标签 backup/pvf-core-pre-v210-deletions 留档。不要在新版上直接应用这份删除记录。

本次合入内容导航、地图与副本房间编辑、角色和物品预览、NPC 与任务关联、粒子及怪物自动对练。操作和构建命令见[房间编辑和动画预览](room-and-animation-editing.md)。本轮已在主工作区装配并验证本地产品 `pvf-product/build/product/PVFStudio-0.15.27`；同级 PVFStudio-v2-editor 下的 `pvf-product/build/product/PVFStudio-0.15.27-EditorV2.10` 保留为此前构建目录，不与主工作区的新装配混淆。Git 只交付源码与验证工具。主目录构建需配置本地 SDK 和 JBR。不要将游戏资源、运行时、用户草稿或本地分析文件加入版本库。

## 本轮续做：解除对练卡住的状态（2026-12-27）

接手记录中的五项待办已实现，依据仍是固定 ACT1 映像和独立第一章资源副本，未改 PVF 格式、解析长度或写入逻辑。本轮从 HEAD `ebac87c6adf18c0baa168259d510f85c00a3af12` 的干净工作区开始，改动随本轮提交进入 `codex/pvf-core`。

1. **复现和诊断**　种子 42、`monster/cosmofiend/darksteel.mob` 对 `#14 monster/tau/tauguard.mob`（增加对手）在旧版可稳定复现：暗影魔进入 `Jump.ani` 后停在第 3 帧（三帧 250/100/10000 ms），主体始终原地等待；两只牛头护卫更早进入 `Damage1.ani` 后停在唯一保持帧，直到 10350/10000 ms 动画结束才退出。`Battle.Unit.act` 只按整个 ANI 时长等待，模型没有 Z、阶段事件或独立受击计时；`Battle.Model` 仅在 MOB 有显式 `[equipment]` 时从合成轨道扩充选招范围，漏掉原生构造器装配的 `weapon01`。`BattleDialog.Stage` 也没有把 Z 纳入取景和绘制。
2. **原生核对**　在 `build/v211/` 的只读 IDA 副本和反汇编核对了以下规则：
   - `0x6FC850`：ANI 帧索引 `>=2` 且在地面时调用 `sub_6FA940(1000)` 与 `sub_4CA2F0(800)`。`sub_4CA2F0` 读取运动组件重力系数（`dword_B0E9E8=500`），以 `sqrt(2·height·|g|)` 赋初速；`Z>=600` 时清除竖直速度和重力并设置 `3000 ms` 计时，恢复重力后 `Z<=50` 且控制器状态为 4 时发送 `MATEO_DESTROY`、生成 #30495。悬停开始时随机生成 8 个 #30496，参数来自 `FallingSteel.ptl`；结束时选择最近角色、转向并恢复重力，同时切换 `etc motion` 0 和后层 1、前层 2。
   - `0x5CE0C0`：#30496 落到 `Z<=0` 时进入一次性地面状态，切到落地动作并启动 `200 ms` 计时；其地面动作是 `DarkSteelSteelGround.ani`，销毁由所属暗影魔的落地事件回收。
   - `0x489D80`：普通受击分支的计时上限是 `150 ms`，先用 `max(0, 2000 - hit_recovery × 系数)` 得到恢复窗口，再以 `floor(窗口 × 0.25 × 系数)` 计算；`damage reaction` 另有 `none/damage/down`。因此牛头护卫的原始 `hit recovery 950` 不是 950 ms；离线使用原生 `-1` 哨兵对应的系数 `1.0` 时结果是 150 ms。完整客户端还会按攻击来源修正系数并执行霸体、异常状态和网络伤害，未在本轮还原。
3. **实现**　新增 `BattlePhase` 与 `NativePhaseEvents`，读取 `act1-phase-events.tsv`。`Battle` 只按资源路径、攻击槽和 ANI 引用查阶段表，不包含任何按怪物编号、名称或文件名的条件；测试可通过包内注入对任意合成 MOB 注册同样的阶段。`Pose` 新增 `z/action/frame/elapsed/duration/vx/vz/grounded/target`，Z 同时进入绘制、XYZ 碰撞框、落地和舞台缩放取景，原始 ANI 时长保持不变。跳跃、悬停、下落、落地现在由数据化阶段驱动；落地清除对应落铁，生成 #30495 冲击并回到普通选招。
4. **受击与碰撞**　普通 `damage` 使用原生计时公式并退出保持帧；`down` 使用倒地动作及有界的击退、浮空、落地、起身。连续攻击窗口按来源/效果分别记录已命中目标，目标恢复不会使同一次接触重复刷新硬直。`Battle.Model` 始终从 `ScenePreview.actor` 的合成轨道扩充选招范围，因而隐式 `weapon01` 能同时参与选招和碰撞。
5. **离线边界**　阶段表只覆盖本轮核对出的暗影魔起跳动作；其它未登记的长保持帧仍按原有通用状态处理，后续应继续从回调扩展表而不是在代码中加特判。落铁伤害/目标过滤、击退位移和浮空幅度、倒地起身时长是离线近似；未实现完整伤害公式、霸体/异常状态、地图障碍、网络或服务器战斗。没有做真实客户端逐帧录像对照。

## 本轮实际验证

- 环境：JDK 17.0.16（预览与独立 Java 工具）、JDK 21.0.12 + 本地 Community 2025.2.6.3 SDK + JBR 21.0.9（桌面源码编译/测试）。输入副本 SHA-256 `BC397D1463F1F0F749BBD169400B640D0C8A5D1F6E6E97CFDA797099F995AC27`；证据目录 `DNF.exe` SHA-256 `6B4850BEAF67EC61ADB04AE17F119F16278DD05E97B8FFCA871A9BDB547DE0D5`。独立资源目录位于同级 worktree 的 `build/v2-checks/interaction/input`，未写回游戏目录或用户工作区。
- `.\gradlew.bat --offline :pvf-preview:test --rerun-tasks --console=plain`（JDK 17）：退出 0，`pvf-preview` 72 个 suite、**472 项通过**，失败/错误/跳过 0；其中 `BattleTest` 11 项（原 5 项 + 6 项新回归）全通过。新回归覆盖起跳/悬停/落地/再选招、150 ms 与 25 ms 恢复窗口、连续接触不刷新、受击后反击、倒地浮空起身反击、隐式武器层选招与碰撞。
- `.\gradlew.bat --offline -PwithIntellij=true -PintellijLocalPath=<SDK> -PpvfRuntimePath=<JBR> :pvf-product:test --rerun-tasks --console=plain`（JDK 21）：退出 0，桌面源码（含 `BattleDialog.Stage` 与扩展后的 `ContentLibrarySmoke`）编译成功，`pvf-product` 65 个 suite、**283 项通过**。另运行 core/workspace/cli/scene-edit 单测，分别 35/66/4/55 项通过；全模块共 **915 项通过**。
- `.\gradlew.bat --offline -PwithIntellij=true -PintellijLocalPath=<SDK> -PpvfRuntimePath=<JBR> :pvf-product:verifyProduct :pvf-product:verifyCli --console=plain`：退出 0，在本机构建原生启动器并装配主工作区产品 `pvf-product/build/product/PVFStudio-0.15.27`，输出 307 modules / 66 platform JARs、零捆绑插件；`product-check/result.properties` 为 `status=PASS`，CLI `schema preview` 返回 `ok=true`。已装配产品的 `app/lib/pvf-studio.jar` SHA-256 为 `5D1F9DC360D7E6A6AFC593105871E981DCD8820007BDD744F3691B1892381E54`。本轮未制作安装器或发布 ZIP，也未替换同级旧成品目录。
- `python -B -X utf8 validation/content_library.py --product pvf-product/build/product/PVFStudio-0.15.27 --archive <独立 Script.pvf> --npk <独立 ImagePacks2> --output build/v2-checks/library-v211-4`：退出 0，PASS。48,326 个条目的桌面内容回归通过，独立 Python 审计核对输入 SHA-256 未变；新增原生对话框回归选择 `#14 tauguard.mob`、勾选「增加对手」并以 2× 运行，`verified.txt` 记录 `Battle extra guards=2`、`hover Z=600 frame=2 time=5792`、`landing time=10272 impact=30495 fallers cleared`、`guard counter time=10624`、`hero reattack time=10624 action=attack motion Animation_DarkSteel/Jump.ani`。实际窗口截图 `monster-battle-hover.png` 与 `monster-battle-landing.png` 位于该忽略目录；截图与日志不是实机客户端验收。
- `python -B -X utf8 validation/act1_phases.py build/client-coordinate-evidence <独立 Script.pvf> --check pvf-preview/src/main/resources/studio/pvf/preview/act1-phase-events.tsv`：退出 0，PASS；核对镜像/PVF 摘要、`0x6FC850`、`0x5CE0C0`、`0x489D80`、重力/缩放常量及阶段表字节一致。
- `java -cp "<pvf-core;pvf-workspace;pvf-preview classes/resources>" validation/BattleCheck.java <独立资源目录>`：退出 0。专项连续对练 30 秒输出 `attacks=26 hits=24 hover=5760 fall=8768 land=10256 switches=5`，两只牛头护卫均从倒地恢复并再次出招；其余七场 30 秒对练均继续出招/召唤/落雷。日志在忽略目录 `build/v211/battle-check.txt`。
- `... validation/BattleCheck.java <独立资源目录> sweep`：退出 0，289 个登记编号全部进入对练，280 个配置通用攻击表；8 秒内首次出招 **272**（原 259），30 秒内 **272**（原 263）。原未出招的牛头护卫现在因隐式武器合成范围而进入通用选招；遍历仍只测首次出招。日志 `build/v211/sweep-fixed.txt`。
- `git diff --check` 通过。未提交的游戏资源、用户草稿、运行时或分析文件均未写入 Git；IDB 副本、反汇编、运行日志留在被忽略的 `build/v211/`。

## 接手时记录与原生证据（已处理）

以下保留接手时的原文以便追溯；其中“尚未实现”描述的是接手前状态。

1. 用 monster/cosmofiend/darksteel.mob 对战 #14 monster/tau/tauguard.mob，启用增加对手。截图在 4.77 秒发动攻击 3，8.37 秒仍悬空。用种子 42 重放并记录每个单位的动作、帧、坐标、退出条件、目标和命中。排查 pvf-preview 的 Battle.Unit.act 和 Battle.Model，以及 pvf-product 的 BattleDialog.Stage。
2. 起跳动画三帧为 250、100、10000 ms。最后一帧等待客户端状态切换。检查 ACT1 回调 0x6fc850，帧索引达到 2 时启动高度参数 800 的跳跃，Z 达到 600 后悬停 3000 ms。期间产生 8 个下落对象 30496，使用 FallingSteel.ptl。落地后检查 0x5ce0c0 的动作切换。随后主体转向目标位置，切换 etc motion 0 和前后层 1、2，下降至 Z 不高于 50 时回到普通状态并生成 30495。核对目标选择、重力和地面对象销毁条件。上述编号仅供验证。
3. 从 validation/act1_events.py、NativeAttackEvents 和 ScenePreview 把回调转换成可复用的阶段事件。Battle 的高度必须同时影响绘制、碰撞、落点和视野。保持普通 ANI 编辑器的原始帧长，避免统一截断长帧。
4. 牛头护卫 Damage1 也有 10000 ms 保持帧，hit recovery 为 950。核对客户端受击退出计时、攻击 ATK 的反应、击退、浮空、倒地和起身。不要把恢复参数直接当毫秒。另查 Battle.Model 在脚本没有 equipment 时跳过合成攻击范围的问题。该样本的攻击框来自构造时装备的 weapon01，需让选招和碰撞使用同一套合成层。
5. 加入 BattleTest 回归，验证起跳、悬停、落地、再次选招，受击后能恢复和反击，同次接触不会无限刷新硬直。再用不同怪物做至少 30 秒的连续对练，并和客户端逐帧对照。

## 后续建议

1. 用隔离的真实第一章客户端和同一种子录制暗影魔起跳与牛头护卫受击的逐帧动作、Z、坐标和状态时刻，对照本轮离线近似，尤其是落铁运动、击退/浮空幅度和倒地起身时长。
2. 若要覆盖更多长保持动作，继续在固定映像中核对回调并扩充 `act1-phase-events.tsv` 与 `validation/act1_phases.py`，不要向 `Battle` 增加按编号/名称/路径分支。
3. 需要分发时再执行 `productZip` 或 Inno 安装器流程，并对发布包做独立 ZIP CRC/身份校验；本轮的本地产品装配、`verifyProduct`、`verifyCli` 和桌面自动对练冒烟已完成，但不等于正式发布。
