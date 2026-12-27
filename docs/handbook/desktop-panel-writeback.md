# 桌面面板的字段写回与复验

关于房间内直接改对象、共享编辑的保存范围和独立地图的整组撤销，请参阅[房间编辑和动画预览](room-and-animation-editing.md)。

在文件树打开资源，修改专用面板中的字段，保存草稿，再点“导出新 PVF”。在另一个工作区打开导出的文件，从同一路径核对字段。区段、场景、代码视图和撤销历史共用一个编辑文档。输入包保持只读。

字段回读报告会注明是否使用了原包节选。“字段回读截图”记录重开后的字段值；同一条目如在完整资源环境中验证过画面，还可以打开“完整资源预览”。例如第二章班图女战士的待机姿态由 PVF 内的 `monster/bantu/baanimation/stay.ani` 和客户端 `sprite_monster_bantu.NPK` 中的 `Monster/Bantu/BantuAmazones.img` 第 0 帧共同提供。这个待机动作只有一帧，核对动画播放时需另选多帧动作。

首次打开完整 PVF 时，编辑器会查找其同目录下的 `ImagePacks2` 或 `Sprite`。新包导出到其他目录后，可在“资源预览”中点“选择资源目录”指定对应客户端的贴图目录。

## V2.2 资源编辑与保存范围

NPC、怪物、被动对象等属性页可以在分组中查看常用属性、全部字段和原生字段。当前值的中文显示通过词典解析。编辑时沿用原生标记，单项还原沿用原文件的同一字段。任务、角色和对白的名字、图号与目标说明只用于显示。要改对白文字，请从 NPC 的「对白」进入所引用的词典单独修改并保存。仅浏览、切换帧、改变外观参数、切换攻击框、播放粒子或访问关联 NPC 均不生成草稿。

ANI 的帧编辑、全局参数和 PTL 的原生数值仍使用原有文档事务和格式校验。参数的中文标题与图像短文件名由表格渲染器提供。编辑值时保留完整路径及原始参数，写入不依赖画布中的像素和特效方向。参阅[资源操作和独立复验](room-and-animation-editing.md#npc任务与动画)。

## 城镇、界面与房间合成预览

在“资源预览”中选择与当前 PVF 配套的 ImagePacks2 或 IMG 目录。UI 的合成项按原坐标叠放控件。城镇的区域矩形内显示对应 MAP 的缩略图，点选矩形或字段可查看完整区域。副本设计视图按所选房间的起点、Boss、普通或深渊配置取 MAP。地图索引、实体索引及关联脚本各自按条目证据解码；已经打开的文档提供当前编辑内容。第二章格拉卡第一套布局的 (1,0) 可从原包自动选出 MAP 1024，对应文件名是 1027.map。

在怪物的动作列表选择待机或攻击可以查看身体与装备的组合。第二章牛头兵在 monster/monster.lst 中登记为 11。其斧头、牛角和头发随身体动作切换，攻击另受 MOB 的霸体状态配置控制。无头骑士登记为 1081，原包标有常驻霸体。作者可以切换预览状态来比较开启与关闭时的画面。提交的录像用于校对剪影扩张、收缩和颜色变化，录像时间取每帧显示时间戳。不同目标的受击结果还取决于其状态及运行时判定。动作、图层、录像时间和已知差异见[组合预览与第二章实资源验收](composed-resource-preview.md)。

## 查找文件引用

在文件树、路径搜索结果或打开的文件标签上右键选择“查找引用”。编辑当前文件时也可以按 Alt+F7。双击结果或按 Enter 即可打开来源并选中引用原文。查询会读取当前挂载的 PVF、已保存草稿及已打开文档的未保存内容。退出对话框会停止后台查询。

文件路径按资源相对目录和包内目录解析。已支持的编号关系包括地图放置、世界地图的地下城及任务、物品货位、NPC 的商店、任务奖励和本地化表。查找技能时还会读取职业技能表，定位前置技能、装备技能加成、职业初始技能和 AI 角色技能。不同职业可使用相同的技能编号，查询会核对职业和编号所在的字段。结果给出文件、行号和引用字段。程序运行时拼接的名称需要结合相应脚本继续定位。不能解码、未支持或大于 16 MiB 的源条目计入跳过数，一次最多显示 10,000 处。

## 第二章原包装配与写回复验

以下命令在已有工作树运行。验收程序打开真实格拉卡房间，从牛头兵查找并跳转至放置记录，调整 testbutton.ui 的第一个按钮和赫顿玛尔第零区域的 MAP，保存草稿，导出新包，在另一个工作区核对字段与画面。最后以独立读取器逐项比较原包和导出包。

```powershell
python -B -X utf8 validation/room_visual_acceptance.py F:/DNFS1C2/Script.pvf F:/DNFS1C2/ImagePacks2 build/chapter-two-room-check
```

## 各格式的保存行为

| 正文 | 面板如何保存 |
| --- | --- |
| 文本脚本 | 保留原有编码，按源位置替换选中的值，保留其他文本、注释和换行。配对的区段重命名同时更新结束标记。 |
| B0 脚本 | 使用五字节原生 token。修改数值保留类型，修改字符串时复用适当槽位或追加编码可往返的新槽位。无法解码的已有字符串可按原生类型和索引保留。 |
| 旧装备属性矩阵 | 通过整数词项定位行与原生列，只写入对应的整数值；同一面板可容纳 18,432 行和 34 列。 |
| 动画、图像与占位 | 正常资源使用帧、图层、图像字段及像素编辑。损坏副本的面板显示来源，明确选用有效内容后写入原路径。没有源字段的占位项从其用途允许的首条记录开始。 |
| 共享字符串表 | 按编号查看文本、字节数和十六进制原文。编辑不可解码的槽时，可直接修改原始字节。导出时更新槽偏移，并检查当前草稿中的同一槽是否有冲突。 |
| 动画时间轴 | 选中一帧可整体前移、后移、复制或删除。图像、效果、碰撞与未知参数随帧移动，显示序号与帧数随操作更新。 |
| XML 和文本行尾 | 树中重命名元素会同时更新配对结束标签。双击属性名或属性值进行修改。文本行尾列可在 CRLF、LF、CR 之间切换，末行可添加或移除行尾。 |
| RAR4 成员 | 选择目录中的文件，点击“查看与编辑成员”或“导入成员文件”。写回会计算展开长度和 CRC，把修改的正文存为标准存储成员。原来的压缩流可通过撤销恢复。 |
| PE 和快捷方式 | 工具附件在静态属性表中编辑。Shell Link 的说明、相对路径、工作目录、参数与图标位置可以新增或修改，程序更新相应标志及长度。DOF86 的本地目标可在“目标路径”中重定向，保存时同步生成 PIDL 和 LinkInfo，并移除旧目标的跟踪记录。 |
| 未有语义名称的参数 | 界面保留文件里的区段、类型及原生序号。可定位、改值并导出。实际效果以游戏使用该字段的实现为准。 |

## 复验

使用项目的 JDK 与离线 SDK 运行 Gradle，桌面构建任务为 `:pvf-product:assembleProduct`，测试启用 `-PwithIntellij=true`。已保存的验收索引列出真实原文、控件读数、截图和每个输出 PVF 的 SHA-256。[逐例台账](../resource-panel-ui-acceptance.tsv)

真实原件的专项程序包括共享字符串原始槽（validation/raw_string_slot_acceptance.py）、逐帧移动及增删（validation/animation_timeline_operations.py）、XML 和行尾（validation/attachment_structure_cases.py）及压缩包和工具附件（validation/static_attachment_cases.py）。各程序的帮助列出源输入与输出目录选项。UI 记录中的来源样本和程序摘要可以在台账筛选。同一面板可能有多个字段或版本样本。

完整原包的验证程序是 validation/full_archive_design_cases.py。prepare 按清单校对 ACT1 和第二章源包的 SHA-256，记录条目及预期改动。exercise 从原路径打开完整包，在独立草稿目录修改，输出新 PVF，逐项比对目录和允许修改的正文。若导出已经完成而自动关闭窗口超时，可用 validation/reopen_full_archive.py 在独立进程读取已有输出。这个 Windows 截图程序使用 pywin32 和 Pillow。

以下命令在工作树根目录执行。第一组使用原包的一组用途代表，先读取界面实际可编辑的单元格，再选择原生字节能核对的修改。可向 `prepare` 传入 `--requests`，其 JSON 为多个 `[面板编号, 原路径, 视图名]`。使用新的 `build/` 子目录保存该轮小包和工作区。

```powershell
python -X utf8 validation/original_panel_suite.py prepare --sample ACT1 --archive 'G:/Game/DNF_ACT1/DFLegacy/DNF2008/Script.pvf' --output build/local-original-act1
python -X utf8 validation/original_panel_suite.py inspect --output build/local-original-act1
python -X utf8 validation/original_panel_suite.py select --output build/local-original-act1
python -X utf8 validation/original_panel_suite.py exercise --output build/local-original-act1 --only equip,guild,monster
```

`needs-case.json` 列出仍需针对性编写操作或字节断言的样本。ETC、目录外规则、修复动作和占位初始化的复验入口分别为 `validation/remaining_etc_cases.py`、`validation/remaining_catalog_cases.py`、`validation/remaining_variant_cases.py`。现有报告与输出包可用下列命令重建检索页面。脚本会检查每个引用的 PNG 和新包摘要，并检验七份目录里的每种用途都有实际回读。

```powershell
$program = (Get-FileHash pvf-product/build/product/PVFStudio-0.15.27/app/lib/pvf-studio.jar).Hash
python -X utf8 validation/real_panel_index.py --expect-jar-sha256 $program --inventory docs/resource-panel-coverage.tsv --from-table docs/resource-panel-ui-acceptance.tsv --table build/rechecked-panel-ui.tsv --index build/product-checks/rechecked-panel-ui.html
```

`validation/ResourcePanelCoverage.java` 对实际 PVF 进行只读盘点。可在 JVM 中设置 `pvf.coverage.previous` 为上一轮 TSV 的路径，从其中的 `unmatched-entry` 生成逐条 `previous-gap` 对照。盘点表还记录各包的 SHA-256，便于识别原始版本。[七包盘点](../resource-panel-coverage.tsv)

### LST 索引、词典和任务清单

普通索引和地区索引按编号及资源路径编辑。`*.jpn.lst` 和 `*.lst.jpn` 等地区后缀均可打开对应基础索引。地图索引可修改随机选图指令，空索引可在首行录入映射。原文的块注释、分组说明、空行保留在原位置。技能、物品、怪物、NPC、APC 和被动对象的名称索引按「名称、编号」显示。AI 操作值字典、商城配置目录、禁发任务和教程角色清单使用各自的字段。史诗、训练和随机日常任务清单显示原生区段及其中的值。

二进制名称表依据引用槽里的实际文字选择编码。选中显示 `@7(编号)` 的名称后，可点击「查看原始槽位」核对或编辑该槽的十六进制字节。修改共享槽会影响引用它的其他记录。在名称格中直接填写新名称可以只修改当前记录的引用。70S2 残缺名称的逐槽编码、同 ID 跨版本比对、原始字节及错误签名，可用 `python -B -X utf8 validation/list_name_slot_evidence.py --output build/new-slot-evidence` 重新生成。

下列命令扫描七个原包的所有 LST 和地区变体。脚本使用所选桌面产品的路由、自动编码和文档模型，逐格校验参数写入位置。GUI 专项用小 PVF 保存从原包抽取的真实条目，核对原文、撤销重做、草稿恢复、导出重开和独立预测的字节。每个操作批次使用新目录。

```powershell
python -B -X utf8 validation/list_resource_acceptance.py audit
python -B -X utf8 validation/list_resource_acceptance.py prepare --sample DNFS1C2
python -B -X utf8 validation/list_resource_acceptance.py exercise --sample DNFS1C2 --attempt desktop-check
```


### 整包打开与写回复验

从工作树根目录执行以下命令。第一条在实际桌面通过文件树逐一打开该包的 LST（含地区变体）、CBT、UI（含 .ui.bk）、TWN、WDM，检查用途面板是否出现可编辑控件。逐文件结果在 `opened-resources.tsv`。第二条对第二章整包内的六个字段执行实际编辑、撤销重做、草稿恢复及导出重开，并用独立读包器逐条比对正文和目录。WDM 的独立专项实际点击下拉选项，再在新工作区核对显示名称和写入的 ID。修改 B0 全局名称槽后，先在 `stringtable.bin` 面板按 Ctrl+S 保存草稿，再切回世界选图面板查看名称。

```powershell
python -B validation/regional_desktop.py scan DNFS1C2 'F:/DNFS1C2/Script.pvf' build/regional-tree-c2-local
python -B validation/regional_desktop.py edit DNFS1C2 'F:/DNFS1C2/Script.pvf' build/regional-export-c2-local
python -B validation/wdm_choices_desktop.py DNFS1C2 build/wdm-c2-local --archive 'F:/DNFS1C2/Script.pvf'
```

空的 `ui/titlebook/normaltab.ui` 在同包 `eventtab.ui` 使用 B0 且存在字符串表时，以 B0 写入首个控件。原文件为零字节时，撤销至空正文可以保存回零字节。空的活动公告清单以同包活动清单为建项模板；原件本身没有记录可用来确认客户端对新公告的运行时行为。

### 技能、任务、角色脚本和本地化词典

在编码菜单选「自动」后，树中打开的技能、任务、NPC、怪物、召唤物、职业和 AI 角色脚本会依据正文识别原始编码。第一章和第二章都含有韩文制作注释。简中、日文和繁中词典还涉及 CP936、Windows-31J 和 CP950。手工选定编码会覆盖自动识别。部分原始日文词典和制作人员 TXT 中已经损坏的字节会显示为 `⟦HH⟧`，编辑其他文字时保留这些字节。词典末尾原有的零字节在导出时保留。空词典可填写首条键和译文。

SKL 支持单独查看地下城和决斗场的等级参数。技能面板可以播放特效并通过「编辑所选 ANI」打开该包中的动画，修改后切回技能页即可看见当前编辑内容。动画来源包括脚本中的路径、被动对象与当前播放分支采用的动画。在缺乏客户端时序依据的版本，职业目录中名称吻合的动画会标注为「同名动画」，可独立播放和编辑。其触发时机、目标与组合顺序仍需对应版本客户端确认。

第二章使用客户端按职业和部位登记的默认装备编号（`0x4B40D0`）。打开 CHR 后，编辑器从当前包的 `equipment/equipment.lst` 读取这套装备，使用当前打开的 CHR 动作和 NPK 帧来组合身体、穿戴及武器。五职业默认武器编号依次为鬼剑士 27900、格斗家 29000、神枪手 31300、魔法师 33300 和圣职者 35000。角色字段位于同页的「角色定义」中。

五职业 CHR 的「简化待机」和「简化移动」各有独立 ANI，在动作下拉框中直接选择。第二章客户端读取 `[simple rest motion]` 和 `[simple move motion]`，分别构建整身剪影；后者以 120% 播放速度为每一帧换算毫秒数。原包中 100 ms 的帧在简化移动中持续 83 ms，普通待机和穿戴动作沿用各自的设定。重建映像在 `0x821CF2`、`0x821D1B` 读取两项，在 `0x494D3B` 设置简化移动速度。

可用第二章原包复核桌面模型的全部 CHR 动作。审核分别读取 CHR 的动作表、默认物品的 LAY 引用和原始 ANI，对照 NPK 的帧号、裁切位置、缩放与旋转，以及默认穿戴的绘制顺序。每个身体帧分别检查暂停与帧内播放、朝左与朝右。结果按职业、动作和帧写入三个 TSV 文件。`--samples` 另从当前包按职业及 `[sub type]` 选取不同于默认外观的武器，并为每个职业同时更换发型、上衣、裤子和鞋。`samples.tsv` 记录实际物品编号、路径和外观参数。每种武器和每套换装分别核对全部 CHR 动作。`--samples` 选取所登记图像齐全的服装，`--first-samples` 可复查装备表里最先遇到的非默认外观。第二章格斗家 43401 登记的 `ft_hair0100d.img` 在该版本的两套图包中都缺失，后一种检查会报告这个后发图层。

```powershell
$poseJar = 'pvf-product/build/product/PVFStudio-0.15.27/app/lib/pvf-studio.jar'
$poseDir = 'build/c2-pose-audit/characters'
New-Item -ItemType Directory -Force -Path "$poseDir/classes" | Out-Null
javac -encoding UTF-8 -cp $poseJar -d "$poseDir/classes" validation/ChapterTwoCharacterPoseAudit.java
java -Xmx1500m -cp "$poseDir/classes;$poseJar" studio.pvf.preview.ChapterTwoCharacterPoseAudit F:/DNFS1C2/Script.pvf F:/DNFS1C2/ImagePacks2 "$poseDir/after"
java -Xmx1500m -cp "$poseDir/classes;$poseJar" studio.pvf.preview.ChapterTwoCharacterPoseAudit F:/DNFS1C2/Script.pvf F:/DNFS1C2/ImagePacks2 "$poseDir/samples" --samples
```

在角色预览中切换动作，若第二章客户端为该动作绑定了已核实的技能，工具栏会出现「打开关联技能」。技能页可通过「编辑所选 ANI」打开源动画。关联依据为当前职业技能表的编号和 CHR 的扩展动作序号。以下记录的序号从 0 开始。

| 职业 | 技能编号 | CHR 扩展动作 | 已组合的表现 |
| --- | ---: | ---: | --- |
| 格斗家 | 60、52、75 | 19、35、36 | 砖袭的三层砖块和挥击、天罗地网的网线与网面、毒影针 |
| 神枪手 | 67 | 41 | 盖波加之拳手中开关位于穿戴层 2151，身体第 5 帧触发独立的开关闪光 |
| 魔法师 | 4、12、20 | 1/29、2/28、5 | 龙牙的前后两层以第 6 帧攻击框定位，天击及龙牙支持普通和粉末姿态，鞭挞组合鞭影 |
| 圣职者 | 31、33、43 | 19、20、25 | 圣拳连击、破碎之锤的挥击效果、纯白之刃两层施放效果 |
| 鬼剑士 | 5、64 | 1、25 | 普通鬼斩按当前 SKL 的范围百分数绘制两层刀光，十字斩绘制两层施放刀光 |

其他技能可能依赖命中目标、觉醒召唤物或职业状态机。「打开关联技能」只对已确认的绑定显示。怪物的准备动作、投射物、受损部件、判定框与霸体受击的操作见[组合预览手册](composed-resource-preview.md)。

在工作目录运行下列专项，可复核五职业穿戴、格斗家的技能跳转和神枪手的手中开关。桌面从字段表修改格斗家的「范围 X」并导出，独立验证器随后检查新包中每个条目的正文。

```powershell
python -B -X utf8 tools/check_product.py --product pvf-product/build/product/PVFStudio-0.15.27 --archive F:/DNFS1C2/Script.pvf --npk F:/DNFS1C2/ImagePacks2 --chapter-two-character
```

QST 的等级、交付、目标和文案可以在任务专用页编辑。部分 NPC 只含 `[set invisible on proc]`，可直接在「处理时隐藏 NPC」复选框中修改。原版技能和怪物脚本中出现的误拼结束标签会保留在原位置，可编辑字段仍定位到各自的原生 token。

`validation/ScriptPanelCorpusAudit.java` 按包逐条调用十类脚本的实际面板模型并记录条目编码、数据行数和解析错误。原创内容为空、只含注释或开关标记的资源可以有零个数据行。第二章技能动画专项使用 `pvf.smoke.gamePreview=true`、`pvf.smoke.skillAniNavigation=true` 及配套的 `pvf.preview.npk` 运行，验证非零时刻的绘制与打开选中的 ANI 面板。

### 物品字段和 NPC 货架

在 EQU、STK 面板双击名称、说明等引用，可以按文字或键筛选当前挂载包的词条。候选显示“内容/引用”，保存时写入所选原生键。二进制物品的文本表号与共享键槽分别可选。绑定、职业、物品种类、稀有度等有独立原生值的字段显示含义和原值。其他单行配置提供同目录同类物品在相同字段位置使用过的值，也可直接输入新数值或文字。图标帧的已有值按同一个 IMG 归组，多行说明保留换行编辑。

打开 SHP 后可查看对应货架、每日货单和有分页标志的商品组。货位显示配置名称、编号、价格、效果和挂载的客户端 IMG 图标。设置「选择图标资源目录」后可读取 NPK。选择货位并打开商品定义即可修改来源字段。金币读取物品的 `[price]`，有 `[need material]` 时另列材料名称、编号与数量。显示的地点来自 SHP 的 NPC、NPC 的商店角色及城镇、副本等 MAP 中登记的坐标。包里没有商品定义、位置或价格时，界面保留原编号并显示缺项。购买跟踪清单单独标注。

使用 `python -B -X utf8 validation/commerce_desktop.py build/commerce-c2-check` 从登记的第二章原件提取实际条目，在桌面选择词条、绑定、同类帧值、输入自定义等级及替换商店货位。加上 `--binary --source "G:/单机DNF/DOF86版经典/86客户端/Script.pvf"` 并选择新的输出目录，可核对 DOF86 二进制名称槽。两个入口均导出新 PVF、重新打开并逐条核对预期字节。
