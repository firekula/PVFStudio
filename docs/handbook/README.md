# PVFStudio 维护手册

**当前进度见 [V2.10 交接与战斗问题](v210-handoff.md)**。主工作区已合入桌面源码。下文 0.13.5 的缺失记录仅描述历史状态。

初次接手先读 [START-HERE](../../START-HERE.md)。本套说明覆盖核心源码和桌面边界；文中的 `pvf-product` 缺失是 2026-11-17 被核对工作区的本地状态，并未作为删除提交。新克隆须自行检查当前文件及产品构建结果，不能直接照搬这一状态。

| 文档 | 重点 |
| --- | --- |
| [格式与解析](pvf-format-and-parser.md) | ACT1/UUID/Legacy 头部、目录、密钥、CRC、边界、条目读取 |
| [修改与写回](editing-and-writing.md) | 保真导出、结构改动、布局与填充、备份和失败保护 |
| [维护与验收检查单](pvf-maintenance-checklist.md) | 改动定位、正反例、已知实现缺口、可复现探针和交接证据 |
| [CLI 与 API](cli-and-api.md) | 真实命令、Java API、文本与二进制脚本、调用示例 |
| [架构与工作区](architecture-and-workspace.md) | 模块职责、草稿、编码、搜索、源身份、会话 |
| [预览与编辑](preview-and-editors.md) | NPK/IMG、ANI、PTL、MAP/TIL/DGN、可视化与未实现边界 |
| [构建测试与运维](build-test-operations.md) | 工具链、核心/桌面构建、独立校验、外部资源、缺失源码 |
| [索引与重建](reference/README.md) | 全部跟踪路径、缺失文件、Java public 声明和历史文档 |

推荐阅读顺序：解析问题从“格式”开始；实际修改从“CLI/API → 修改写回 → 工作区”开始；预览与游戏不一致从“预览 → 对应解析器 → 独立验证”开始。不要一次性加载全部历史验收报告。

现有 [docs/pvf-format.md](../pvf-format.md)、[兼容性](../pvf-compatibility.md)、[文件操作](../file-operations.md)、[历史验证](../development-validation.md)仍有价值，但其日期、支持层和已删除源码路径须结合当前工作区核对。

新增格式支持时，至少补充：一份最小合法样例、一份畸形/截断/越界样例、只读解析、精确允许修改的字段、无修改往返、目标字段修改及未修改条目对比、独立验证器的范围。不能只有 GUI 截图或“程序未崩溃”。
