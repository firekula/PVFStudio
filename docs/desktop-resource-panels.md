# 桌面专用资源面板

在 PVFStudio 中打开 PVF，从文件树进入条目。已接入的用途会打开设计视图。设计、分屏、代码共用同一份文档，修改会出现在标签的未保存状态中。装备、装扮、消耗品和技能的 ACT1 设计视图还保留穿戴及效果预览。

双击表格中可编辑的值，输入后按 Enter。按 Esc 取消本格编辑。用 Ctrl+S 保存到当前包的草稿，用“导出新 PVF”写到另一个文件。在菜单打开输出 PVF 后，从相同路径进入设计视图即可核对新值。编辑时若源文档已变化，面板会重新解析并提示重新选择。

正文编码可在“文件 → 打开编码”中选择。ACT1、Legacy 和 UUID 默认分别使用 GBK、MS949 和 Big5。一个包内也可能存在使用另一种编码的条目，手动选择会随该标签保存。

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

[设计及原型](superpowers/specs/2026-11-29-resource-editors-design.md) · [七包目录与未匹配的逐条路径](resource-panel-coverage.tsv)

共享字符串冲突专项从两个标签同时打开引用该槽的装备索引与字符串表。把槽 4 的 `iron.equ` 改成 `steel.equ` 并保存后，在旧索引标签里改编号会触发过期提示。重新打开该条目再将 1001 改成 1011，导出后仍引用槽 4，读取到 `steel.equ`。其他 302 个槽和其余 124 个条目保留原值。

## 七份真实 PVF

ACT1、第二章、第三章、DNF_Single、70S2、DOF86 和 100 级包合计 2,157,646 个目录条目。按路径结合部分载荷检测，有 2,155,992 个条目命中专用面板候选，仍有 1,654 个没有匹配用途，其中根 `etc/` 内 683 个，其他目录 971 个。台账中的 `unmatched-entry` 行记录包名、原路径和首个可读标签或字节特征。入口匹配后还需逐字段和方言核验。[完整台账](resource-panel-coverage.tsv)

- 七类带 `(diff)` 的脚本中，1,169 个实际解析到了可写字段。1,783 个 `.ani(diff)` 样本中有 1,770 个可用经典动画解码，193 个 `.ani(copy)` 样本均未通过该解码器。
- 33 份地区小地图读到了图层或点位字段，其中 100 级包的 `emperor_government.mm` 需选择 GBK。
- 70S2、86、100 级包的随机词条配置分别有 174、174、184 份。每份都用真实脚本改写一处整数后重编并读回，各包原始共享字符串表均逐字节保留。100 级仍有 8 份含需要进一步解释的区段。这一项采用内存编码验证。

## 2026-11-29 本机桌面验收

[打开本机逐面板验收索引](../build/product-checks/desktop-panels-20261129.html)，可以按面板或路径检索，并排查看不同容器中的重开截图。

本次开发构建使用独立工作树，产品文件为 `pvf-product/build/product/PVFStudio-0.15.27/PVFStudio.exe`。其 `app/lib/pvf-studio.jar` SHA-256 为 `fedc0c33cb998375e8a3253948580bf2499dd86891715481dc9c006ad46e6c9b`。Gradle 六个模块共有 677 项测试，全部通过。独立 Python 验证器另有 14 个通过的测试。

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

## 尚待完成的专用操作

- 地图和副本的已有场景编辑器覆盖已识别的场景字段。各版本的特殊布局、动作和 AI 指令，以及帧的增删、重排和所有组合操作仍需逐项验收。
- RAR4 面板可修改满足约束的等长成员名并更新头 CRC，PE 面板支持符合条件的映像版本字段，快捷方式面板可修改图标索引。这些验收不覆盖任意压缩内容重建、PE 资源修改或全部快捷方式字段。
- 候选面板中的未知区段、只读派生值及不明二进制结构单独记录。对较晚期事件、配置表和部分副本文件的业务含义尚需继续解析。不同客户端在游戏中加载及行为验证单独记录。
