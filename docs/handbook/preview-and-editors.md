# 资源预览、地图与副本编辑边界

本页回答“画面从哪些配置构成、改哪里、哪些操作只是预览”。当前核对于 2026-12-27，分支 `codex/pvf-core`，根版本 `0.15.27`；V2.10 的 `pvf-preview`、`pvf-scene-edit` 与桌面 `pvf-product` 源码都在当前工作树，本地产品已装配并完成桌面冒烟。本页保留下层预览、格式与渲染合同；当前内容编辑、房间操作和自动对练入口见[房间编辑和动画预览](room-and-animation-editing.md)与[V2.10 交接](v210-handoff.md)。

**2026-10-26 设计阶段曾把 MAP/DGN 限定为文本解析与只读预览；V2.10 已提供 `pvf-scene-edit` 和桌面可视化编辑。** 当前支持拖动 MAP 对象、编辑 DGN 房间与连接、Code/Split/Design、待确认范围与撤销/重做等操作，具体边界和已知限制以[房间编辑和动画预览](room-and-animation-editing.md)为准；历史[设计](../superpowers/specs/2026-10-26-map-dungeon-visual-editor-design.md)和[计划](../superpowers/plans/2026-10-26-map-dungeon-visual-editor.md)只作背景，不再作为当前缺口清单。

## 1. 阅读顺序与分层

| 问题 | 当前实现 |
| --- | --- |
| 图标或 ANI 引用如何提取 | [ResourceScript](../../pvf-preview/src/main/java/studio/pvf/preview/ResourceScript.java)：`references`、`animation`、`animationCandidates` |
| NPK/IMG 为什么找不到或解码失败 | [NpkResources](../../pvf-preview/src/main/java/studio/pvf/preview/NpkResources.java)、[ImgArchive](../../pvf-preview/src/main/java/studio/pvf/preview/ImgArchive.java) |
| 单帧缩放、旋转、裁剪、颜色 | [PreviewRenderer](../../pvf-preview/src/main/java/studio/pvf/preview/PreviewRenderer.java)、[AdditiveComposite](../../pvf-preview/src/main/java/studio/pvf/preview/AdditiveComposite.java) |
| 动画与粒子时间 | [AnimationTimeline](../../pvf-preview/src/main/java/studio/pvf/preview/AnimationTimeline.java)、[ParticleScript](../../pvf-preview/src/main/java/studio/pvf/preview/ParticleScript.java)、[ParticleTimeline](../../pvf-preview/src/main/java/studio/pvf/preview/ParticleTimeline.java) |
| TIL/MAP 地块、放置、图层 | [SceneScript](../../pvf-preview/src/main/java/studio/pvf/preview/SceneScript.java)、[ScenePreview](../../pvf-preview/src/main/java/studio/pvf/preview/ScenePreview.java) |
| 世界坐标和客户端视口 | [SceneCoordinates](../../pvf-preview/src/main/java/studio/pvf/preview/SceneCoordinates.java)、[SceneCamera](../../pvf-preview/src/main/java/studio/pvf/preview/SceneCamera.java) |
| 实体列表、待机、ACT 起始动作 | [EntityScript](../../pvf-preview/src/main/java/studio/pvf/preview/EntityScript.java)、[ActionScript](../../pvf-preview/src/main/java/studio/pvf/preview/ActionScript.java) |
| ACT1 隐式怪物装备 | [NativeEquipmentRecipes](../../pvf-preview/src/main/java/studio/pvf/preview/NativeEquipmentRecipes.java)、[act1-equipment.tsv](../../pvf-preview/src/main/resources/studio/pvf/preview/act1-equipment.tsv) |
| ACT1 怪物自动对练与阶段事件 | [Battle](../../pvf-preview/src/main/java/studio/pvf/preview/Battle.java)、[BattlePhase](../../pvf-preview/src/main/java/studio/pvf/preview/BattlePhase.java)、[NativePhaseEvents](../../pvf-preview/src/main/java/studio/pvf/preview/NativePhaseEvents.java)、[act1-phase-events.tsv](../../pvf-preview/src/main/resources/studio/pvf/preview/act1-phase-events.tsv) |
| DGN 布局、候选与门状态 | [DungeonScript](../../pvf-preview/src/main/java/studio/pvf/preview/DungeonScript.java)、[DungeonPreview](../../pvf-preview/src/main/java/studio/pvf/preview/DungeonPreview.java) |
| 旧韩文关键字与层名 | [ScriptDialect](../../pvf-preview/src/main/java/studio/pvf/preview/ScriptDialect.java) |

预览模块没有 core/workspace/IntelliJ 依赖。[build.gradle.kts](../../pvf-preview/build.gradle.kts) 仅添加测试库。容器解码和草稿覆盖由调用方完成，传给 `ScenePreview.TextLookup` 的已经是可预览文本；图片查询由 `SpriteLookup` 提供，真实应用使用 `NpkResources`，测试可以给合成图片。

## 2. PVF 配置与客户端资源必须匹配

PVF 保存脚本、索引、ANI/PTL 和场景配置；像素通常来自客户端 NPK 或独立 IMG。只提供 PVF 不足以绘出完整场景。选同一版本客户端的资源，不能因另一客户端恰好有同名 IMG 就视为正确结果。

`NpkResources.scan(selected)` 优先使用所选目录下 `ImagePacks2`，否则使用 `Sprite`，再递归寻找 `.npk`/`.img`。没有资源或全部失败会抛错；单个坏包会进入 warnings，不遮掉其他可用资源。目录发现、包索引和完成阶段通过独立 `ProgressListener` 回调。

参数必须是目录，不能把单个 `.npk` 或 `.img` 直接传给 `scan`。选择客户端根目录时，存在 `ImagePacks2` 就不会再合并同级 `Sprite`；独立 IMG 的索引名取决于所选根下的相对路径，选得过深会丢掉 ANI 引用需要的路径前缀。先记录 `directory()` 返回的实际根、`packCount()` / `looseImageCount()` / `imageCount()` 和 `warnings()`，再诊断脚本引用。

| 规则 | 实现边界 |
| --- | --- |
| NPK | `NeoplePack_Bill\0`；20 字节头、264 字节目录记录；目录上限 200,000 项，严格检查范围 |
| NPK 名称 | 已知明文/异或路径按 MS949 解码；统一小写、斜杠和 `sprite/` 前缀 |
| 删除目录项 | 长度 0 或 unsigned `0xFFFFFFFF` 跳过并提示 |
| 独立 IMG | 按所选资源根目录的相对路径索引，支持 DNF_Single `Sprite` |
| IMG | 支持 v1/v2、ARGB1555/ARGB4444/BGRA8888、链接帧，原始或 zlib 像素；未知版本/颜色/越界/链接循环失败 |
| 重复路径 | 同一路径命中多份 NPK/IMG 时拒绝猜优先级，报告所有来源 |
| 可变路径 | `%d`、`%02d` 等十进制占位符需显式参数；值 0–999999、宽度不超过 8，未知 `%` 和参数不足失败 |

资源索引保存文件大小和修改时间，每次查找（包括返回像素缓存前）核对来源变化。资源替换后必须重新 `scan`，桌面 UI 是重新选择目录；现有检测不是完整文件摘要监控，不能当内容认证。

`imageCount()` 是规范化后路径键的数量，不是所有包内目录槽的总数；重复路径可能在扫描成功后、首次 `sprite` / `info` 查询时才被拒绝。扫描独立 IMG 时仅检查最小长度并建立索引，真正的格式、帧和像素检查是按需进行；不能用“扫描完成”声称全部 IMG 均可解码。

### 缓存与内存上限

`NpkResources` 仅先读目录，按需加载 IMG。IMG 元数据为最近使用 32 项；像素缓存按宽×高×4 估算，最多 32 MiB。`ImgArchive` 单帧像素上限 16×1024×1024，边长也有校验。

`ScenePreview` 每个场景另外缓存解析过的脚本、实体目录/定义/ACT、准备好的帧和失败图片诊断；准备帧缓存上限 32 MiB 且最多 128 项，单次场景采样所用像素估算预算为 96 MiB，超限的图层/粒子会跳过并诊断。图层数量还限制为 8192。修改查询源后应重新创建场景，不要保留旧 `ScenePreview` 并期望所有配置缓存自动变更。共享像素不能就地着色/翻转，否则会污染其他对象。

## 3. 配置覆盖层与异步结果

桌面 GUI 用 `PvfStudioFrame.updatePreview()` 收集当前及已打开引用文件的内存快照，查询顺序为未保存 Document → 已保存工作区草稿 → 原包。`ResourcePreviewPanel` 接收 source/lookup 并在后台解析；编辑停止约 350 ms 后刷新。草稿覆盖的实现细节见[工作区页](architecture-and-workspace.md)。

面板以 `generation` 与 `directoryGeneration` 隔离过期预览/资源索引；回到 EDT 前检查版本和关闭状态。取消 PVF 查询用 `job.cancel(false)`，不打断挂载原包 FileChannel。修改或重构 UI 时必须保留“切到 B 后，A 的慢解析不会覆盖 B”的检查。选择资源目录、播放、相机移动和预览起点/Boss 不应调用 `stageText` 或导出。

## 4. 动画与粒子不是游戏逻辑解释器

`ResourceScript.animation` 接受文本或 workspace 投影后的经典二进制 ANI 文本，保留文件帧顺序。重复/跳号 FRAME、声明帧数不一致可以产生诊断；未知二进制 ANI 必须在 workspace 层拒绝可写投影，不能假设预览解析器能解原字节。

单帧应用 IMG 裁剪偏移、完整画布原点、IMAGE POS/RATE/ROTATE、RGBA 和翻转。场景支持普通透明混合与 LINEARDODGE；其他效果提示未实现。旋转单位和枢轴不能凭画面感觉替换：`PreviewRenderer` 与其像素测试是修改入口。

时间线对每个 ANI 独立累计 DELAY，循环按自身周期取模，非循环保持最后一帧；零时长帧不会导致无限循环。场景共用绝对毫秒值，不能在一个轨道循环时重置所有轨道。场景可以插值变换与 RGBA，独立 ANI 面板以关键帧检查为主。

PTL 使用确定性种子，支持已解析的频率、寿命、三轴运动、区域和透明度；上限为每生成器 1024、每场景 8192 个粒子、嵌套 4 层。回退时间可复现不等于复制客户端随机序列。普通场景预览和单动作预览不执行 AI、战斗、角色移动、触发器、销毁/攻击事件、音效或完整动态碰撞；MOB 的「自动战斗」另行运行[组合预览](composed-resource-preview.md)记录的有限离线阶段、受击与弹道规则，不还原完整客户端战斗、伤害公式、异常状态、地图障碍或服务器行为。ACT 只提取已支持的初始 MOTION 与零起始子动画，不是 ACT 虚拟机。

## 5. 地图坐标和层序：修改时最容易破坏的规则

| 项目 | 当前规则 |
| --- | --- |
| 世界到画面 | `screenY = y - z + 120`；实体原点在脚下，镜像不围绕裁剪后图像中心 |
| 基础地块 | 宽 224；通行格 14 列，每格 16×12；基础高度按实际通行行数，不强制全部 30 行 |
| 扩展地块 | 每行世界高度 120，按基础地块列数换行；最后不完整行忽略并诊断 |
| 新版 `[img pos]` | 调整基础地块图像原点，不移动物体、通行格和扩展地块；不能重复叠加 DGN 同名标签 |
| 通行值 | 0 可通行、1 仅浮空、2 禁行；地下城显示红/橙格，城镇显示 `virtual movable area` 矩形并集 |
| 层序 | distantback/middleback/closeback/bottom/normal/close 及 below/upper 由 `SceneScript.stage` 决定；仅 normal 按地面 Y 稳定排序，其他层保留创建顺序 |
| 视差 | far/middle/near 横向比例包括居中相机和平移；不把横向比例用于纵向 |
| 总览与客户端视口 | 总览包含可绘制装饰范围；640×480 视口按实际相机裁剪，不被地块图片矩形提前裁掉 |
| 相机范围 | X=`max(0, 基础块数×224−640)`；Y=`floor(扩展块数/基础块数)×120`，与较短基础图片高度分开 |

普通 NPC/怪物/被动对象经各自 `.lst` 查定义、再找待机 ANI/ACT。二进制投影可能把多个实体放在同一行，`EntityScript` 按字段结构拆记录，不能按换行认定一个实体。特殊容器只画容器，不提前生成内含怪物/掉落；条件怪物默认隐藏，开启也只是画候选。未注册编号和纯逻辑对象保留诊断，不随意换成别的待机动画。

ACT1 隐式装备来自有原生证据的配方；`act1-equipment.tsv` 必须进入运行 classpath。滚动背景只支持已核对的对象规则，不能将所有带 `int data` 的 OBJ 都视为循环背景。历史原生地址、样例和差异证据分别见[地图场景](../map-scene-preview.md)、[ACT 实体](../action-preview.md)、[客户端证据](../client-preview-evidence.md)；地址只适用于记录的客户端。

## 6. DGN：布局、MAP 候选和门

`DungeonScript.parse` 读取多个 maze、size/greed、起点、Boss 和显式候选；`DungeonPreview.load` 经 `dungeon/dungeon.lst` 定位 DGN 编号，并遍历 `map/map.lst` 的 MAP 元数据。没有注册 DGN 时仅使用明确指定 MAP，不根据文件名猜测关联。

方向位是右 1、上 2、左 4、下 8；顺序为左/右/上/下的接口数组不要与位值次序混淆。`AA`–`PP` 对应 0–15，旧韩文框线码由解析器转换。相邻两端必须互相声明通路，单向连接关闭并诊断；零格通常未使用，教程起点/单格有例外。Boss `-1 -1` 是无 Boss。

自动候选同时检查 MAP `[dungeon]`、type 和 greed；显式 `[map specification]` / `[boss map specification]` 保留已指定、类型匹配的 MAP，门型不一致只诊断，不直接丢弃。缺失索引/文件或解析失败不能用无关 MAP 填充。`arrange(mazeIndex,start,boss,seed)` 生成可复现方案，不恢复在线实例随机结果。

`gates(layout,room,map,cleared,bossCondition)` 计算 NORMAL/BOSS/WALL；从 DGN 的 pathgate object 选 OBJ，使用 MAP 原始 pathgate pos。`ScenePreview.loadRoom` 加入门动画和通行格，不能从单独 MAP 推断完整 DGN 门状态。上/下没有墙体槽时不创建对象；门 TIL 按 max 合并通行值并延伸左右边列。

解析上限：DGN 256 套布局、每套 50×50、MAP 索引 8192。预览的“房间已清理/Boss 条件满足”只是参数；没有执行任务、道具、深渊激活或服务器门禁。当前没有完整深渊编辑模型。

## 7. 历史图形编辑设计的理解

[2026-10-26 设计](../superpowers/specs/2026-10-26-map-dungeon-visual-editor-design.md)与[计划](../superpowers/plans/2026-10-26-map-dungeon-visual-editor.md)保留为历史背景。V2.10 已实现主要的 MAP/DGN 可视化编辑、共享文档、待确认范围和撤销/重做；当前操作与边界见[房间编辑和动画预览](room-and-animation-editing.md)。不要把旧计划中的执行模式、机器路径、基线提交或未勾选任务直接当作当前缺口或授权。

设计时强调的约束仍应遵守：

1. 保留注释、未知字段、换行和重复实体身份的源码范围模型，以及带 baseline/expected 校验的最小文本替换；预览 records 不是无损 writer。
2. 一份 Document 同时服务代码与图形面，过期拖动或解析不能覆盖较新的代码输入。
3. MAP 克隆、`map.lst` 注册、DGN 引用更新需要专用范围与撤销模型，不能把多个普通 `stageText` 顺序调用当成跨文件事务。
4. DGN 多 maze、普通/Boss/深渊角色与共享 MAP 要隔离范围；删除房间不等于删除共用地图文件。
5. 模型测试、真实产品和客户端验收分开报告。旧版“可以看见房间”不证明新版“编辑后可保存和加载”。

## 8. 当前测试与历史证据如何使用

当前 `pvf-preview` 有 72 个测试套件、472 项测试，覆盖资源格式、坐标/相机、动画/粒子、实体、图层、候选与门，以及自动对练的 `BattleTest` 11 项；`pvf-scene-edit` 55 项、`pvf-product` 283 项另在各自模块验证。重点回归名称可用下面命令定位：

```powershell
rg -n '@Test' pvf-preview/src/test
.\gradlew.bat :pvf-preview:test --console=plain
```

真实资源探针清单和 classpath 见[构建与验证](build-test-operations.md)。历史文档记录过 ACT1 30,294 ANI、1,092 MAP/619 TIL、43 DGN；86 的 431/449 DGN 成功解析并保留 18 项失败诊断；100 级只覆盖特定读取/预览样本。数字是当次样本和版本范围，未在本页重新验收。100 级结构导出和游戏加载仍不能据此宣告通过。

探针报告还要确认目标确实被遍历：例如 `MapAlignmentAudit` 的 MAP 前缀没有命中时也能输出 `PASS maps=0`；`EntityCompatibilityAudit` 的 `COMPLETED` 也允许零地图和问题实体。把本次预期 MAP/DGN 路径、实际命中数、渲染时间/相机、warnings 和缺失图片一起交接；具体报告字段见构建页的“探针结果判定”。
