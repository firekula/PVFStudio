# 接手 PVFStudio

**当前进度见 [V2.10 交接与对练状态](docs/handbook/v210-handoff.md)**。主工作区已合入 V2.10 桌面源码、场景编辑与离线对练修复，下文关于旧版本和 57 项产品删除的记录仅描述历史状态。

面向没有历史聊天的新开发者、开源模型和其他 agent。先读 [AGENTS.md](AGENTS.md)，再按任务进入下面的专题。涉及文件解析、修改、保存时，不要只读旧 README 的功能列表。

## 先确认当前工作区

本文核对于 2026-12-27，分支为 `codex/pvf-core`，根版本为 `0.15.27`。当前工作树包含完整 `pvf-product` 与 `pvf-scene-edit` 源码；2026-11-17 曾记录的 57 项 `pvf-product` 受跟踪文件缺失只保留为历史说明，后续 V2.10 合并已恢复，不代表当前状态。当前对练修复已随本轮提交维护。实际状态先运行：

```powershell
git status --short
git rev-parse HEAD
git branch --show-current
git diff --name-status -- pvf-product
Get-Content settings.gradle.kts
```

当前默认 [settings.gradle.kts](settings.gradle.kts) 包含 `pvf-core`、`pvf-workspace`、`pvf-cli`、`pvf-preview`、`pvf-scene-edit`；`withIntellij=true` 加入 `pvf-product`。`intellij-workbench/` 只是历史原型遗留，不是当前产品工程。主工作区已在 2026-12-27 装配并验证本地产品 `pvf-product/build/product/PVFStudio-0.15.27/`；构建输出由 Git 忽略，主目录重建需配置本地 Community SDK 与 JBR，方法见[房间编辑和动画预览](docs/handbook/room-and-animation-editing.md)和[构建测试与运维](docs/handbook/build-test-operations.md)。历史发行可用、已有 EXE 可运行、当前检出能完整重建是不同结论。

## 按任务阅读

| 任务 | 必读说明 |
| --- | --- |
| 识别 PVF 格式、解密目录或条目、定位 CRC/边界失败 | [格式与解析](docs/handbook/pvf-format-and-parser.md) |
| 改脚本字节、增删改名、保真写回、备份与竞争处理 | [修改与写回](docs/handbook/editing-and-writing.md) |
| 排查已知边界、准备格式变更的正反例与交接 | [维护与验收检查单](docs/handbook/pvf-maintenance-checklist.md) |
| 调用 Java API 或批处理 CLI | [CLI 与 API](docs/handbook/cli-and-api.md) |
| 草稿、文本编码、搜索、会话与源包身份 | [架构与工作区](docs/handbook/architecture-and-workspace.md) |
| ANI、PTL、地图、地下城、NPK/IMG 预览 | [预览与编辑边界](docs/handbook/preview-and-editors.md) |
| V2 内容编辑、房间编辑、试穿与自动对练 | [房间编辑和动画预览](docs/handbook/room-and-animation-editing.md) |
| 当前对练修复、验证证据与未覆盖项 | [V2.10 交接与对练状态](docs/handbook/v210-handoff.md) |
| 装依赖、编译、测试、发行、排错 | [构建测试与运维](docs/handbook/build-test-operations.md) |
| 不知道文件位置 | [完整文档目录](docs/handbook/README.md)、[文件索引](docs/handbook/reference/files.tsv) |
| 将导出物交给 DFLegacy | 相邻仓库的 [资源子项目协作](../DFLegacy/knowledge/handbook/resource-subprojects.md) |

最后一个链接假定 `PVFStudio/` 与 `DFLegacy/` 同级；独立 clone 时按实际工作区找到 DFLegacy，不需要复制其运行数据。

## 修改前必须知道

- `Ctrl+S` 保存草稿；导出才生成新的 PVF。不能把“编辑器里显示改了”当作游戏已读取新包。
- 容器格式、脚本文本编码、二进制脚本、二进制 ANI 是不同层。不能把所有条目直接按 UTF-8 改写。
- 保留原文件、源 SHA256、输入章别/版本、精确修改白名单；输出选择新路径。已有备份/别名/竞争保护不能为了导出方便删除。
- 结构改名不会自动改正文中的引用；字符串表共享键、地图引用和资源关系要单独验证。
- 解析/回读通过不等于客户端运行通过；普通场景与单动作预览不执行完整游戏逻辑，MOB 自动对练只运行已记录的有限离线规则，见[组合预览与自动对练](docs/handbook/composed-resource-preview.md)。
- 当前工作树已包含 GUI 与场景编辑源码；若某个检出缺少文件，先核对 Git 状态和版本，不能用旧生成文件冒充本次源码构建。

## 最小交接

若所用工具不自动读取项目指令，把下面这段作为新任务的起始提示；`CLAUDE.md`、`GEMINI.md` 也只指向这套统一文档，不保存另一份规则：

```text
先读当前仓库 AGENTS.md 和 START-HERE.md，再按任务读维护手册。
任务：<写明问题、预期结果和允许修改范围>。
不要依赖历史聊天。先报告源码/资源身份与已有改动，再核对实现和测试。
修改解析或写回时，对照格式分支和未修改字节保持合同；完成后记录实际验证与未覆盖项。
```

```text
任务与输入格式/编码：
HEAD 和已有工作区差异：
输入资源身份（不提交游戏资源）：
涉及类/方法和改动白名单：
执行命令、退出码、输出及验证报告：
源文件/无关条目是否保持：
尚未验证的客户端行为：
下一步：
```
