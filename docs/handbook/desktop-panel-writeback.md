# 桌面面板的字段写回与复验

在文件树打开资源，修改专用面板中的字段，保存草稿，再点“导出新 PVF”。在另一个工作区打开导出的文件，从同一路径核对字段。区段、场景、代码视图和撤销历史共用一个编辑文档。输入包保持只读。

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
