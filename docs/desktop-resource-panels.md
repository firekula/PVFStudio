# 桌面专用资源面板

在 PVFStudio 中打开 PVF，从文件树进入条目。已接入的用途会打开设计视图。设计、分屏、代码共用同一份文档，修改会出现在标签的未保存状态中。装备、装扮、消耗品和技能的 ACT1 设计视图还保留穿戴及效果预览。

双击表格中可编辑的值，输入后按 Enter。按 Esc 取消本格编辑。用 Ctrl+S 保存到当前包的草稿，用“导出新 PVF”写到另一个文件。在菜单打开输出 PVF 后，从相同路径进入设计视图即可核对新值。编辑时若源文档已变化，面板会重新解析并提示重新选择。

正文编码可在“文件 → 打开编码”中选择。ACT1、Legacy 和 UUID 默认分别使用 GBK、MS949 和 Big5。一个包内也可能存在使用另一种编码的条目，手动选择会随该标签保存。

按内容自动选码时，地区商城模板、中文装备索引和日版道具商店索引中的原生韩文说明会触发 CP949。表格中的多行字段双击后展开。Enter 插入换行，Ctrl+Enter 提交，已有的 CR、LF 和 CRLF 各自保留。70S2 签到说明与空 B0 原生字段的桌面回读、字符串表和脚本字节检查使用 `validation/native_text_roundtrip.py`。

### 索引、城镇和界面资源

- LST 按内容用途打开。资源映射提供编号和路径；技能、物品、NPC、怪物等名称表按原顺序提供名称和编号。地区映射可以跳到基础索引。AI 操作值、任务分组、教程角色和商城目录各有对应字段。
- CBT 的正常、悬停、按下、禁用和高亮帧使用同包原生图像索引或图像路径。带高亮状态的皮肤可以改高亮帧。
- UI 可以编辑控件类型、名称、坐标、文字编号和参数，以及原文件里的父控件、动作、尺寸和对齐。空的标题页可以创建第一个控件。TWN 的城镇名、进入等级、所需任务、过场图像、区域类型和酒馆的两个原生参数均可在城镇区域面板中修改。
- 在 WDM 的世界选图面板双击地下城或所需任务的值，从“名称/id”列表中选取同包资源。选“无需任务/-1”可清除任务限制。字段只写入所选编号，本地化名称来自包内目录、资源和字符串表。遇到缺失的资源引用，面板保留原编号。如果名称来自 B0 的全局字符串槽，在 `stringtable.bin` 面板改完后按 Ctrl+S 保存草稿，再切回 WDM 查看新名称。

70S2 有 1,112 条名称的原始共享槽无法无损还原成韩文。名称格显示槽号时，可以直接录入新名称，也可以选中该行并点击“查看原始槽位”，在共享字符串表中查看和编辑确切字节。

文件菜单的自动编码也检查条目正文。第二、三章的 `town/stormpass.twn` 含有韩文注释，按 CP949 打开。以前保存为包默认编码的这些标签会在重开时重新识别，当前版本还会记住手动指定的编码。

### 创建空资源的首条记录

地区装备索引只有说明行时，可以设置“首条映射编号”，再在“资源路径”列输入相对于索引的资源文件名。地区商城没有商品时，先设置“首条商品号”，再填写物品编号。ACT1 地区商城的韩文说明指定使用 `[national item]`。新增道具的数量为 1，售价为 0，两项都可以继续在货架表格中修改。原有说明保留。

创角赠礼只含 `[create character gift]` 开闭标记时，在“赠送物品”页输入物品编号。面板会在两个标记之间创建 `common` 职业组；可继续编辑职业、活动起止时间、通知标题和正文。若原包的字符串表缺少新增区段名，脚本与字符串表会随同一份新 PVF 导出。70S2 空赠礼和 DOF86 已配置赠礼的独立字节检查见 `validation/original_empty_records.py`。

大富翁棋盘、商城柜台、活动条件、角色经验、任务编号迁移、NPC 好感、竞速等面板使用“记录组”选择区段。空的怪物数值表先填写等级来创建 24 列原生行。只留 B0 头的预留脚本可以选择首个原生字段的类型。七包登记了 701 个这批资源，含 56 个原始数据行为空的条目。字段顺序核对使用 `validation/RemainingCatalogAudit.java`，实际桌面用例和区段位置在 `validation/remaining_catalog_cases.py`。

第一至第三章的 `sample/` 中有四份目录外 ETC。自动模式按路径与正文中的韩文标记选择 CP949。分解样例按元素显示晶块序列，装扮合成区分稀有和普通的部件及权重，旧商城样例展示 NPC 头像帧、招呼语和商品清单。教程提示卡可编辑韩文标题、四行正文及图像路径，并保留原文件中的空格行和末行换行状态。

## 文件树与编辑操作

| 资源用途 | 在桌面中的操作 |
| --- | --- |
| 游戏规则与 ETC | 从等级曲线选行修改金币上限和 SP，按等级、职业、地图或商品选择记录。公会成长、装备强化、独立掉落组、随机词条、战区和决斗场有各自的字段或分组。 |
| 装备、角色、技能与剧情 | 在角色定义和职业成长之间切换，编辑穿戴层、学习条件、配方材料、任务奖励、对白和商店货单。 |
| 地图、副本与动作 | 在 MAP 和 DGN 场景面板编辑属性，从动画时间轴选帧，从动作或 AI 记录选择指令，从地块表修改通行属性。 |
| 界面、索引与文件附件 | 编辑按钮帧、资源索引、地区清单、语言源码、包内图像和全局字符串。查看原生附件目录或元数据时，表格标明可写的项目。 |

在带有“原生区段”按钮的脚本面板中，可切换查看额外记录和源顺序。没有专用用途匹配的条目可进入原生字段、普通文本或字节检查器。字节检查器支持按十六进制偏移跳转并修改单字节。各用途的字段完成度以实际编辑记录为准。

## 已验证的范围

两个小型验收包分别采用 ACT1 文本和 UUID 容器。UUID 包含使用共享字符串表的 B0 脚本，两包也包含实际编码的原生附件和经典二进制 ANI。95 个原型布局逐一通过桌面操作，角色定义与职业成长共用 CHR 入口。第九批每包 123 个操作，涉及 106 个面板标识，累计改变 121 个条目。一个资源可承载多个操作。

每项依次从文件树打开，修改控件，执行菜单撤销和重做，保存草稿，关闭窗口，再打开草稿核对。随后从桌面导出到新 PVF，在独立工作区重新打开输出并复核同一控件。离线报告可按面板、路径或数值检索，并可打开输出包及重开时的完整窗口截图。独立 Python 校验器比较全部明文、适用 CRC、目录、间隙及尾部，并核对未修改条目和输入摘要。

| 批次 | 该批纳入的代表性内容 |
| --- | --- |
| 1–3 | 金币上限、SP、索引、词条、按钮帧、装备、商城、消耗品、技能、任务、动画及经典 ANI |
| 4–6 | 强化与掉落、角色成长、怪物、宠物、粒子、动作与 AI、场景与界面、更多配置规则 |
| 7 | 补齐 95 个原型布局，覆盖少见资源和原生附件 |
| 8 | 每项加入真实菜单撤销和重做，增加独立掉落、其他 ACT1 规则、原生区段与字节检查 |
| 9 | 增加复合后缀、地区小地图和其他原生变体，逐项记录草稿、输出值及截图 |

## 重做桌面验收

从当前工作树运行下列命令。每次桌面检查在 `build/product-checks/` 生成独立目录，`smoke-results/panels.html` 可离线浏览，`resource-design-verified.json` 记录原始值、重开值和摘要。

```powershell
$env:JAVA_HOME = (Resolve-Path 'build/sdk/jbr-21.0.9-b1038.78').Path
.\gradlew.bat --offline '-PwithIntellij=true' :pvf-product:assembleProduct test
python -B validation/resource_design_audit.py fixtures build/resource-design-fixtures --version 9
python -B tools/check_product.py --product pvf-product/build/product/PVFStudio-0.15.27 --archive build/resource-design-fixtures/resource-design-text-v9.pvf --resource-design
python -B tools/check_product.py --product pvf-product/build/product/PVFStudio-0.15.27 --archive build/resource-design-fixtures/resource-design-b0-v9.pvf --resource-design
python -B tools/check_product.py --product pvf-product/build/product/PVFStudio-0.15.27 --archive build/resource-design-fixtures/resource-design-b0-v9.pvf --shared-slot
```

[设计及原型](superpowers/specs/2026-11-29-resource-editors-design.md) · [七包目录与原缺口的逐条处理结果](resource-panel-coverage.tsv)

共享字符串冲突专项从两个标签同时打开引用该槽的装备索引与字符串表。把槽 4 的 `iron.equ` 改成 `steel.equ` 并保存后，在旧索引标签里改编号会触发过期提示。重新打开该条目再将 1001 改成 1011，导出后仍引用槽 4，读取到 `steel.equ`。其他 302 个槽和其余 124 个条目保留原值。

## 原包条目的桌面编辑与回读

七份样本共含 2,157,646 个目录条目。本轮按包名和原路径重新核对了提交 6279688 的 1,654 条缺口，根目录 `etc/` 下 683 条，其他目录 971 条。每一条的处理面板都在清单的 `previous-gap` 行，`candidate` 行按包统计用途。同路径在不同版本可以有不同的正文，例如已填好的表、空标签和零字节占位符。[逐条清单](resource-panel-coverage.tsv)

- ETC 用途包括区域平衡、仓库升级、职业初始装备、每日任务、GM 名册、阵营规则、奖励与开放日程等。选择原生区段或表页后可直接改值。空模板从专用表格填写第一条记录。新面板从区段下拉框选择额外字段，原有 ETC 规则和记录面板从“其他原生字段”页进入。仅含两个 B0 标记字节的 Nexon 商城和网吧增益模板可先填写原生区段名。[683 个 ETC 原件的字段对照](../build/remaining-etc-field-coverage.tsv)
- 活动、角色与怪物参数、商店、任务映射及棋盘等目录外规则按正文选择表头。选择具体奖励组、条件或棋格后，可分别修改职业、数值、引用或文本。701 个原包条目中的 1,340,799 个原生字段均已与面板逐个对照。[字段对照结果](../build/catalog-token-audit.tsv)
- 装备、物品、技能、角色和动作属性表保留用途分组，也列出原文件内的其他值。MAP 和 DGN 的“原生区段”可编辑场景属性表之外的记录，并可切回场景。原生区段支持增加字段、删除字段和重命名区段。Lua 和 Squirrel 可从语句树选择字面值、标识符、注释和完整语句。空源码支持填写第一条语句。
- 损坏的动画副本先显示当前载荷与经解析的同包原件，选择恢复后，新包中的原路径可直接打开动画编辑器。70S2 的异常 IMG 可从用户选择的有效 IMG 恢复。空 Squirrel 可填写源码。时间轴可复制、删除、前移或后移选中帧，连同图像、坐标、时长和未知原生字段一起保存。旧装备属性矩阵按装备编号显示每行的 34 个原生值，已知首列是装备编号，其余属性保留原生列序。[270 个变体与特殊载荷的逐条检查](../build/remaining-270-audit.tsv)
- 70S2 的 12 份 RTF 后缀作者参考文件保存的是 B0 片段。可以修改原生字段、给空片段添加首值，也可在面板里从另一份 PVF 导入同路径 RTF。两份损坏的工具附件可选择同包中已核对的 PE 原件恢复，再以静态元数据面板打开。
- XML 树可以改配对标签、自闭合元素和属性名。普通文本的行尾列支持逐行选择 CR、LF、CRLF 或移除末行的行尾。即使正文文字相同，修改行尾也可保存和撤销。
- 两份 RAR4 中的 488 个文件可从成员目录查看、修改正文或从文件导入。修改的成员以存储模式写回，更新长度及 CRC，保留其他压缩流。快捷方式可修改本地目标路径、文件属性、大小和时间，也可改显示命令、热键、图标索引和字符串。变更目标时同步更新 Windows 使用的目标 ID 列表和 LinkInfo。PE 支持静态编辑时间戳、版本及节名。压缩目录不含文件正文。[两份原包的成员及 CRC 核验](../build/static-original-field-round1/original-members-audit.json)
- 各包的 B0 字符串可以跨编码。指向有效槽位但无法按当前编码往返的值显示其原生类型和槽号，共享字符串面板提供“原始字节”列，可修改混合编码槽，也能在同一槽重新输入文本。每个槽保留原编号，长度变化时更新后续偏移。只有空载荷或占位标记的条目按其实际可用结构初始化或修复。

上一轮构建按七包清单抽查了当时登记的 **248 种面板**。逐例台账收录 **56 批、354 次真实资源编辑**。其中 350 次使用从原包抽取的原始正文、共享字符串表及所需同包依赖，另有 4 次直接从两份完整原包进入面板。每例都从文件树打开资源，在界面修改后导出新 PVF，并在独立工作区重开核对。测试记录包括原值、修改值、撤销重做、窗口截图和输出包。独立读取器核对预期字段或恢复正文、未改条目、目录及适用的校验值。全面板回读的样本数量与七包目录的总条数分别统计。[桌面截图与本机输出包](../build/product-checks/original-resource-panels.html) · [可随源码核对的逐例台账](resource-panel-ui-acceptance.tsv) · [字段写回与复验](handbook/desktop-panel-writeback.md)

### LST、CBT、UI、TWN 和 WDM 的逐文件检查

| 样本 | LST | CBT | UI | TWN | WDM |
| --- | ---: | ---: | ---: | ---: | ---: |
| ACT1 | 38 | 0 | 0 | 6 | 8 |
| 第二章 | 51 | 4 | 3 | 6 | 9 |
| 第三章 | 50 | 4 | 3 | 6 | 9 |
| DNF_Single | 45 | 0 | 0 | 0 | 0 |
| 70S2 | 71 | 8 | 322 | 15 | 22 |
| DOF86 | 83 | 8 | 328 | 44 | 49 |
| Level100 | 83 | 8 | 348 | 47 | 46 |
| 合计 | 421 | 32 | 1,004 | 124 | 143 |

每个条目单独从文件树打开，检查可见的用途面板里有可编辑的控件。UI 数量包括两份 `.ui.bk` 布局备份。七包中的 143 份 WDM 含有 1,883 个地下城或任务引用位置。同包没有登记的旧引用会保留原 ID；有明确停用记录且能定位名称的旧任务显示停用名称。

本轮桌面构建为 0.15.27，应用 JAR 的 SHA-256 为 `cf4f96ee42dbc152108ccd3056e2ce94f2f9fb1b77fb31e0c395a88d53161f04`。六个 Gradle 模块实跑 740 项测试，独立 Python 验证器实跑 14 项，全部通过。第二章完整源包的 69,399 个条目参加了两次独立比对。一次在 LST、CBT、UI 和 TWN 中改六个条目，另一次在同一 WDM 修改四个引用位置。后者涉及一个地下城、两处进入条件和一个深渊任务。每次均在新工作区重开输出，并比较改动位置及同包其余内容。DOF86 的 B0 选项使用同包原始正文和索引依赖构成的 12 条目样本，覆盖跨 `[in progress]` 标记的任务引用。

[七包逐文件打开记录](../build/regional-tree-cf4f96ee.tsv) · [24 次 LST 桌面回读](../build/list-final-proof-cf4f96ee.json) · [第二章六项编辑、重开截图和完整输出包](../build/regional-export-cf4f96ee/smoke-results/panels.html) · [WDM 选项与整包结果](../build/wdm-c2-cf4f96ee/results/wdm-verified.json) · [DOF86 选项与独立读回](../build/wdm-86-cf4f96ee/results/wdm-verified.json) · [逐条 LST 字段](../build/list-audit-cf4f96ee.tsv) · [逐条 CBT、UI、TWN 字段与写回](../build/region-proof-cf4f96ee.tsv)

### 上一轮交付构建

2026-11-29 的桌面构建为 PVFStudio 0.15.27，应用 JAR 的 SHA-256 为 2ac8b43dd3abd1f52bd616e359fbb38a99aaf9495d95a0d87c7e28fe18d26756。六个 Gradle 模块实跑 720 项测试，全部通过，无跳过。独立 Python 验证器的 14 项测试全部通过。70S2 的签到多行说明和空 B0 条目另有真实桌面专项，核对了重开后的 CRLF、字符串槽和整条脚本字节。[测试记录](../build/desktop-delivery-tests.log) · [多行字段与空脚本回读](../build/native-text-2ac8b43d/smoke-results/native-text-verified.json)

两种容器的 v9 合成回归各完成 123 次桌面编辑。共享槽冲突回归还核对了重新打开后对同一槽的引用。[ACT1 合成回归](../build/product-checks/20261129-150212-07bca8d5/smoke-results/panels.html) · [UUID 合成回归](../build/product-checks/20261129-150212-75e61893/smoke-results/panels.html) · [共享槽回读](../build/product-checks/20261129-145603-7be522f5/smoke-results/shared-slot-verified.json)

#### 两份完整原包的桌面导出

| 原包 | 界面修改及独立重开读数 | 整包核对 |
| --- | --- | --- |
| 第一章 ACT1 | GM 空名单新增 test，雪山地块的通行格由 2 改为 1。 | 48,326 个条目逐一比对，恰有这两条变化。[完整新 PVF](../build/full-original-gui/2ac8b43d-ACT1/smoke-results/edited.pvf) · [验收报告](../build/full-original-gui/2ac8b43d-ACT1/smoke-results/whole-archive-verified.json) |
| 第二章 DNFS1C2 | 材料兑换表的 NPC 编号由 1 改为 2，花瓣攻击 IMG 的帧偏移 X 由 15 改为 16。 | 69,399 个条目逐一比对，恰有这两条变化。原驱动在导出后关闭旧窗口超时，随后冷启独立桌面进程打开同一份新包。两项读数和 125% 比例的窗口均已核对。[完整新 PVF](../build/full-original-gui/2ac8b43d-DNFS1C2/smoke-results/edited.pvf) · [验收报告](../build/full-original-gui/2ac8b43d-DNFS1C2/smoke-results/whole-archive-verified.json) |

两次均从游戏目录只读挂载源 PVF，新包写入验证目录。核对后两份来源的 SHA-256 均与七包盘点记录相同。

## 6279688 的原型与合成包验收记录

[打开本机逐面板验收索引](../build/product-checks/desktop-panels-20261129.html)，可以按面板或路径检索，并排查看不同容器中的重开截图。

提交 6279688 的开发构建使用独立工作树，产品文件为 `pvf-product/build/product/PVFStudio-0.15.27/PVFStudio.exe`。其 `app/lib/pvf-studio.jar` SHA-256 为 `fedc0c33cb998375e8a3253948580bf2499dd86891715481dc9c006ad46e6c9b`。Gradle 六个模块共有 677 项测试，全部通过。独立 Python 验证器另有 14 个通过的测试。

| 桌面运行 | 可查看的本机记录 |
| --- | --- |
| ACT1 合成包的 123 项 | [实际窗口和逐项回读值](../build/product-checks/20261129-135110-3527d64d/smoke-results/panels.html) |
| UUID 合成包的 123 项 | [实际窗口和逐项回读值](../build/product-checks/20261129-135212-4f6c2361/smoke-results/panels.html) |
| 共享字符串槽冲突与重新加载 | [槽位、截图清单和独立校验](../build/product-checks/20261129-135059-eb3be638/smoke-results/shared-slot-verified.json) |
| ACT1 原始正文 | [四项规则与四种目录外 ETC 样例](../build/product-checks/real-act1-20261129-134943-8f6aba/smoke-results/panels.html) |
| 第二章 UUID 中的原始韩文正文 | [分解、装扮合成、商城与教程](../build/product-checks/real-uuid-20261129-135005-7f0dcb/smoke-results/panels.html) |
| 第三章 UUID 中的原始韩文正文 | [同四项在第三章的回读](../build/product-checks/real-uuid-20261129-135032-8d9c85/smoke-results/panels.html) |
| 70S2 原始 B0 与完整共享字符串表 | [金币上限、独立掉落与怪物参数](../build/product-checks/real-uuid-20261129-135047-2498ff/smoke-results/panels.html) |
| Legacy 原始 CP949 正文 | [角色宽度、怪物宽度、地块通行与动画时长](../build/product-checks/real-legacy-samples-final/smoke-results/panels.html) |

原始正文验收仅取所列条目及对照条目，在独立小包中运行桌面导出。程序只读取来源 PVF。下列入口分别接收第一至第三章、70S2 或 DNF_Single 的源路径，原文摘要和独立导出比较均保存在运行目录中。

```powershell
python -B validation/real_resource_panels.py --product pvf-product/build/product/PVFStudio-0.15.27 --archive '<ACT1、DNFS1C2、DNFS1C3 或 70S2 原包>'
python -B validation/real_legacy_panels.py --product pvf-product/build/product/PVFStudio-0.15.27 --archive '<DNF_Single 原包>' --output build/product-checks/real-legacy-repeat
```

## 原生结构与验收范围

- 压缩长度、目录偏移和校验值由对应的写回器计算。对同一共享字符串槽的并发修改，编辑器会提示重开该条目。
- 源文件里没有字段名的属性按原生序号显示，例如旧装备表的第 2 至 34 列。损坏资源显示实际可用内容及恢复依据。
- 桌面验收验证资源字段、导出文件和读回结果。客户端内的动画表现、数值效果和各版本任务行为需要对应客户端运行验证。

## 组合画面与文件引用

城镇总览、房间预览、怪物组合动作、文件引用查询与第二章桌面验收入口见[面板写回手册](handbook/desktop-panel-writeback.md)。
