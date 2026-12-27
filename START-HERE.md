# 接手 PVFStudio

**当前进度见 [V2.10 交接与战斗问题](docs/handbook/v210-handoff.md)**。主工作区已合入桌面源码。下文 0.13.5 的缺失记录仅描述历史状态。

面向没有历史聊天的新开发者、开源模型和其他 agent。先读 [AGENTS.md](AGENTS.md)，再按任务进入下面的专题。涉及文件解析、修改、保存时，不要只读旧 README 的功能列表。

## 先确认当前工作区

本文核对于 2026-11-17，源码基线为 `b47bb46e4e662cee316d959b64432e0f934f3da5`，源码版本为 `0.13.5`。当时被核对的本机工作区中，**`pvf-product/` 有 57 个受跟踪文件缺失**，包括构建定义、平台锁、GUI 源码和测试。这是本机未提交的工作区状态，不是对提交树或新克隆的判断：如果提交树仍有这些文件，新克隆会正常检出它们。实际状态先运行：

```powershell
git status --short
git rev-parse HEAD
git diff --name-status -- pvf-product
Get-Content settings.gradle.kts
```

这批删除是当时本机已有状态，文档任务没有恢复或提交删除。默认设置包含 `pvf-core`、`pvf-workspace`、`pvf-cli`、`pvf-preview`；`withIntellij=true` 指向 `pvf-product`，是否存在须看当前检出。被核对的本机 `intellij-workbench/` 只有生成物，不是替代源码项目。历史发行可用、已有 EXE 可运行、当前检出能完整重建是不同结论。

## 按任务阅读

| 任务 | 必读说明 |
| --- | --- |
| 识别 PVF 格式、解密目录或条目、定位 CRC/边界失败 | [格式与解析](docs/handbook/pvf-format-and-parser.md) |
| 改脚本字节、增删改名、保真写回、备份与竞争处理 | [修改与写回](docs/handbook/editing-and-writing.md) |
| 排查已知边界、准备格式变更的正反例与交接 | [维护与验收检查单](docs/handbook/pvf-maintenance-checklist.md) |
| 调用 Java API 或批处理 CLI | [CLI 与 API](docs/handbook/cli-and-api.md) |
| 草稿、文本编码、搜索、会话与源包身份 | [架构与工作区](docs/handbook/architecture-and-workspace.md) |
| ANI、PTL、地图、地下城、NPK/IMG 预览 | [预览与编辑边界](docs/handbook/preview-and-editors.md) |
| 装依赖、编译、测试、发行、排错 | [构建测试与运维](docs/handbook/build-test-operations.md) |
| 不知道文件位置 | [完整文档目录](docs/handbook/README.md)、[文件索引](docs/handbook/reference/files.tsv) |
| 将导出物交给 DFLegacy | 相邻仓库的 [资源子项目协作](../DFLegacy/knowledge/handbook/resource-subprojects.md) |

最后一个链接假定 `PVFStudio/` 与 `DFLegacy/` 同级；独立 clone 时按实际工作区找到 DFLegacy，不需要复制其运行数据。

## 修改前必须知道

- `Ctrl+S` 保存草稿；导出才生成新的 PVF。不能把“编辑器里显示改了”当作游戏已读取新包。
- 容器格式、脚本文本编码、二进制脚本、二进制 ANI 是不同层。不能把所有条目直接按 UTF-8 改写。
- 保留原文件、源 SHA256、输入章别/版本、精确修改白名单；输出选择新路径。已有备份/别名/竞争保护不能为了导出方便删除。
- 结构改名不会自动改正文中的引用；字符串表共享键、地图引用和资源关系要单独验证。
- 解析/回读通过不等于客户端运行通过；预览也不执行完整游戏逻辑。
- 缺 GUI 源码时可以阅读和验证仍完整的核心模块；不能用旧生成文件冒充本次源码构建。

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
