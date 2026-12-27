# 架构与持久工作区

本页用于接手模块边界、草稿保存、文件树操作、搜索和导出。容器字节布局见[格式与解析](pvf-format-and-parser.md)，编码/编译与 writer 见[修改与写回](editing-and-writing.md)，调用示例见[CLI 与 API](cli-and-api.md)。

核对日期：2026-11-17；源码提交：`b47bb46e4e662cee316d959b64432e0f934f3da5`。本页核心与工作区合同依据该提交；2026-12-27 复核时当前分支 `codex/pvf-core` 已包含完整的 `pvf-product` 和 `pvf-scene-edit`，根版本 `0.15.27`。2026-11-17 记录的 57 项 `pvf-product/` 本地删除已由 V2.10 合并恢复，只保留为历史说明。换一份 checkout 后须重新运行 `git status --short`。

## 1. 先认清可工作的模块

| 模块/目录 | 当前职责与依赖 | 接手入口 |
| --- | --- | --- |
| `pvf-core` | 只读容器、目录/条目、CRC、保真写出；不依赖桌面平台 | [格式页](pvf-format-and-parser.md) |
| `pvf-workspace` | 依赖 core；编码转换、二进制文本投影、持久草稿、结构变化、备份、正文搜索 | [PvfWorkspace.java](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfWorkspace.java) |
| `pvf-cli` | application，依赖 workspace，间接依赖 core | [CLI 页](cli-and-api.md) |
| `pvf-preview` | 独立 Java 库；接收文本和图片查询接口，解析/绘制资源，不读写 PVF 容器 | [预览页](preview-and-editors.md) |
| `pvf-scene-edit` | 依赖 preview 的 MAP/DGN 可视化编辑模型、房间修改范围与事务检查 | [房间编辑指南](room-and-animation-editing.md) |
| `pvf-product` | IntelliJ 独立桌面产品、产品装配与 GUI 测试；当前源码完整，默认核心构建需 `-PwithIntellij=true` 才包含 | [V2.10 交接](v210-handoff.md) |
| `intellij-workbench` | 历史原型的 `build/`、`launcher/` 遗留目录，`git ls-files intellij-workbench` 无结果 | 不能代替当前产品源码，不能凭已有二进制证明当前构建 |
| `tools`、`validation` | 构建/装配、独立验证器、真实资源探针和隔离客户端辅助脚本 | [构建与验证](build-test-operations.md) |

[settings.gradle.kts](../../settings.gradle.kts) 默认引入 core/workspace/cli/preview/scene-edit；只有 `-PwithIntellij=true` 才加入 `pvf-product`。默认库/场景编辑构建与完整桌面构建必须分别报告。

工作区的基本流向：

```text
PvfArchive（原包只读）
  → PvfWorkspace.readBytes（路径映射 + 持久草稿覆盖）
  → readText（普通文本 / B0 D0 脚本 / 经典二进制 ANI）
  → 调用方编辑快照
  → stageText 或 stageBytes（只发布草稿）
  → export / PvfBackupExport.export
  → PvfWriter.exportStructure（新包校验后发布）
```

## 2. 工作区的数据模型

核心类是 [PvfWorkspace](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfWorkspace.java)，实现 `AutoCloseable`。使用 `try-with-resources` 保证原包和锁句柄关闭。

| 字段/接口 | 含义 | 修改时必须保留的条件 |
| --- | --- | --- |
| `archive` | 当前只读 `PvfArchive` | 源包不能作为导出目标 |
| `origins` | 当前路径 → 原包路径；新文件用空字符串表示来源 | 重命名改变键，原始内容仍按旧路径读取；删除从映射中移除 |
| `drafts` | 当前路径 → 草稿 blob 文件名 | 读取优先使用 blob，不直接写入 PVF |
| `folders` | 用户创建的虚拟空目录 | 只在工作区显示/持久化；PVF 本身没有目录条目，空目录不产生导出文件 |
| `paths()` / `folders()` | 当前结构快照 | 文件树和查找应读这些接口，不能只遍历原包目录 |
| `dirtyPaths()` | 内容草稿、被移除的原路径及新/重命名路径的集合 | 不是 GUI 的“未按 Ctrl+S”标记；单独空目录不会作为文件草稿计数 |
| `readOriginalBytes/Text()` | 当前路径对应的原始内容；新文件为零字节 | 重命名后的原文差异仍按 origin 找到旧条目 |
| `scriptTables` / `originalScriptTables` | 按 `Charset` 缓存当前/原始 `stringtable.bin` | 当前表和原始表分开，不能用修改后的表解释原文 |

`readBytes(path)` 先规范化并确认路径存在；有草稿读草稿，否则沿 `origins` 读取原包。路径规则由 core 的 `normalizePath` / `encodeNewPath` 决定，不能直接用 OS 文件路径替代 PVF 虚拟路径。

当前有一项调用限制：`stageBatch` 清理字符串表缓存时检查传入 key 是否等于 `stringtable.bin`（忽略大小写），没有复用规范化后的 key。因而 `stageBytes("/stringtable.bin", ...)` 会保存到正确路径，却可能让同一工作区已缓存的脚本仍按旧表解读。直接替换共享表应始终使用规范名 `stringtable.bin`；若曾用带前缀/其他可规范化写法替换，正常关闭并重开工作区后再读或编译脚本。不要把旧缓存投影重新保存来“刷新”，它可能覆盖正确的新表。该行为是当前实现的限制，未在本次文档复核中修改源码。

### 原包身份与文件锁

`open(source, directory)` 将工作区目录规范化为绝对路径，创建 `workspace.lock` 并执行 `FileChannel.tryLock()`。同一工作区重复打开会抛出 `IOException`，不能通过删除锁文件绕过活动进程。

工作区清单绑定原包完整 SHA-256。重新打开时内容摘要不一致就拒绝加载；仅仅文件名相同不代表同一份原包。库 API 的调用方显式选择目录；桌面 GUI 另外把规范源路径和内容摘要用于生成用户工作区目录名，不要把 GUI 的命名规则误认为库 API 自动行为。

`open` 本身会创建工作区目录/锁文件；首次打开没有清单时还会写入空的 `workspace.properties`。因此“只读查看/探针不改 PVF”不等于“不会写本地文件”。需要文本投影的只读探针也应传独立可写目录；只查容器目录和原始条目字节时可直接使用 `PvfArchive`。

### 磁盘格式与提交顺序

```text
<workspace>/
  workspace.lock
  workspace.properties
  <64位内容SHA256>-<UUID>.bin
```

`workspace.properties` 当前写 `format=2`，读取兼容 `1` 和 `2`。主要键为 `archive.path`、`archive.sha256`、`change.<path>`、`delete.<path>`、`origin.<path>`、`folder.<path>`。不要手工修改绑定摘要来强行套用旧草稿。

`stageBatch` 先写新的 blob 并 `force(true)`，再将临时清单同步后通过 `ATOMIC_MOVE + REPLACE_EXISTING` 发布。文件系统不支持原子替换时显式失败，没有非原子降级。写清单失败会清理本次创建的 blob；加载时校验 blob 文件名模式、禁止符号链接并重算摘要。磁盘上出现未引用的旧 blob 不等于活跃草稿，不能据文件数量判断待导出条目数。

提交点是清单的原子替换。`stageBatch` 随后才更新内存映射、删除过期 blob，最后一步也可能抛出 `IOException`；所以异常不一律表示“草稿未保存”。遇到清理失败先保留整个工作区，正常关闭持有者后用同一源包重新打开，核对 `dirtyPaths()` 和目标字节，再决定是否重试；不要删除清单或直接重放一组跨文件修改。

### 编码由谁决定

`readText`、`readOriginalText` 和 `stageText` 都要求调用方传 `Charset`，工作区不自动识别语言。[PvfTextEncoding](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfTextEncoding.java) 提供的是桌面默认策略：ACT1 → GBK、LEGACY → MS949、UUID → Big5。CLI 的 `cat` / `stage-text` 缺省仍为 GBK，调用 CLI 时要显式传入其他编码。

`restoredCharset` 只修复一种旧会话：LEGACY、保存编码为 GBK，且按 MS949 能识别指定韩文标签而 GBK 不能。它不是通用乱码检测，也不会覆盖用户选择的 UTF-8 等编码。[TextCodec](../../pvf-workspace/src/main/java/studio/pvf/workspace/TextCodec.java) 使用严格解码并验证字节往返，不替换非法字符、不统一换行、不剥离 BOM；错误编码也可能对一段字节往返成功，因此仍要用已知标签/文字确认语义。

## 3. 保存与文件操作的真实语义

| 调用 | 具体行为 |
| --- | --- |
| `stageBytes(path, bytes)` | 保存已有路径的原始字节；与原包内容相同则移除该路径内容草稿 |
| `stageText(path, text, charset)` | 根据原字节选择普通文本、`BinaryScriptCodec` 或 `BinaryAniCodec`；编码/提交前失败保留原草稿，提交后清理异常按第 2 节核对 |
| `createFile(path, bytes)` | 新增路径和 blob 随同一个清单发布；创建失败恢复内存结构 |
| `createTextFile(path, charset)` | UUID 的 `.ani` 创建六个零字节空动画；有字符串表的已列举脚本扩展名创建 `B0 D0` 空脚本；其他情况创建 `#PVF_File\n` 文本 |
| `createDirectory(path)` | 保存虚拟空目录，不创建原包文件 |
| `rename(from, to)` | 文件或整棵虚拟目录改名；保留来源和已保存 blob；不会修改脚本正文引用 |
| `delete(path)` | 移除单文件或目录下结构与草稿映射；不会修改其他脚本中的引用 |
| `revert(path)` | 已有文件恢复该 origin 内容；新文件则删除。它不是“撤销所有结构操作”，例如不会把重命名后的路径自动改回旧名 |

目标名称冲突、文件和目录冲突、把目录移入自身、无效路径和超长 LEGACY 路径都会被拒绝。LEGACY 新路径编码后的上限为 1024 字节。

`stageText` 对 `B0 D0` 脚本同时发布脚本和字符串表草稿；这是 private `stageBatch` 的现有使用场景。当前没有公开的 `applyTextBatch` / `restoreBatch` 通用事务 API，多个 `stageText`、`createFile` 顺序调用不等于一项跨文件事务。图形编辑使用 `pvf-scene-edit` 内的专用范围与撤销模型，操作和边界见[房间编辑和动画预览](room-and-animation-editing.md)。

重命名/删除地图、ANI 或实体定义前，先用全文搜索列出引用，单独规划引用修改和验证。具体二进制文本规则见[修改与写回](editing-and-writing.md)。

## 4. 导出、备份与恢复

`PvfWorkspace.export(output)` 在同步块内复制当前 `origins` 和全部草稿字节，再调用 writer。导出开始后的草稿变化不会混入该次快照；调用方仍须保证导出结束前不关闭工作区。导出不会自动清空草稿。

[PvfBackupExport.export](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfBackupExport.java) 是桌面备份路径的库实现，与 CLI 的普通新文件导出不同：

1. 解析目标父目录真实路径，拒绝源包、源包硬链接别名、目录和符号链接目标。
2. 先验证原包未变化。目标不存在时备份原包；目标存在时备份目标的旧版本。
3. 备份写入目标旁 `backups/<名称>.before-export-<时间>-<随机值>.pvf`，同步并核对复制前后摘要。
4. 在目标旁临时目录导出并验证新包。
5. 若覆盖已有导出，再核对旧目标未被其他进程修改；要求原子替换。新目标使用不覆盖的 move 发布。
6. 发布前失败保留已完成备份和旧目标，并尝试清理本次临时文件。源码的 `finally` 在目标发布后仍会删除临时目录；若此时清理失败，调用方也可能收到异常，但目标已经是新版。先核对目标摘要、独立回读和备份实际路径，不能据异常直接覆盖回旧版或重复导出。

恢复时把备份作为一份独立 PVF 打开并核对内容；不要把备份内容直接覆盖到正在被工作区绑定的源包。备份文件与草稿目录是两种恢复材料，不能互相替代。

## 5. 搜索与未保存快照

[PvfTextSearch.scan](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfTextSearch.java) 接收路径列表和 `Reader`，库本身不决定“从 GUI 内存还是草稿取文本”。桌面 GUI 的 reader 顺序为打开编辑器的内存文本 → 持久工作区文本 → 原包；搜索和预览都需要调用方提供这一覆盖层。

搜索是字面量匹配（`Pattern.quote`），不是正则表达式；支持 Unicode 忽略大小写、路径子串过滤和调用方指定的结果上限。换行统一为 LF 后计算 UTF-16 offset，行/列从 1 开始。不可解码、null 或包含 NUL 的文本计入 skipped；其他 IO 错误交给调用方。`Result` 明确区分 `cancelled` 与 `limited`。

取消采用 `BooleanSupplier` 协作检查。不要为取消搜索中断正在读挂载 PVF 的线程，Java `FileChannel` 的中断可能关闭原包句柄。跳转搜索结果时还要核对当前文本片段是否仍匹配，旧 offset 不能无条件用于后续修改。

## 6. 当前桌面层与必验项

桌面源码位于 `pvf-product`，场景编辑模型位于 `pvf-scene-edit`；V2.10 已合入、装配并完成桌面回归。`intellij-workbench/` 的旧 `runIde` 命令只属于历史原型，不要用其替代当前产品构建。

| 当前类/入口 | 职责 |
| --- | --- |
| `PvfStudioMain` / `PvfStudioStarter` | 产品模块装载、独立用户目录和桌面入口 |
| `PvfStudioFrame` / `Session` | 文件树、打开/关闭、保存、导出、正文搜索、编辑器快照和资源释放 |
| `EditorSessionState` / `EditorTabs` | 标签顺序、编码、光标/滚动恢复、关闭范围 |
| `ResourcePreviewPanel` / `DungeonEditorPanel` / `SceneCanvas` / `BattleDialog` | 预览与场景编辑异步任务、资源目录、DGN 选择、画布、播放和离线对练 |
| `PvfSearchDialog` / `TaskProgress` | 后台全文搜索和分阶段进度 |

当前产品把工作区放在 `%USERPROFILE%\.pvf-studio\workspaces\`，平台配置/缓存/日志放在 `%USERPROFILE%\.pvf-studio\platform\editor-v2.9\`（V2.10 沿用该平台目录）；历史 0.1.x 原型使用 `platform/product/`。测试要用独立配置、用户目录和资源副本，不删除个人数据“解决”打不开问题。

当前桌面至少验证：Ctrl+S 只保存草稿、关闭的保存/放弃/取消、重命名后的标签与原文差异、编码错误保留原文、搜索命中与未保存文本同步、重启恢复光标/滚动、所有 editor/diff/工作区句柄释放。操作与自动回归见[房间编辑和动画预览](room-and-animation-editing.md)、[V2.10 交接](v210-handoff.md)；历史细节见[标签与会话](../editor-tabs.md)、[文件树操作](../file-operations.md)。

## 7. 改工作区前的最小验证集合

现有 [WorkspaceTest](../../pvf-workspace/src/test/java/studio/pvf/workspace/WorkspaceTest.java) 覆盖结构操作/重启/导出、二进制 ANI、编码失败、不同源包与锁、损坏 blob、备份恢复及失败保留。`BinaryScriptCodecTest`、`BinaryAniCodecTest`、`PvfTextEncodingTest`、`PvfTextSearchTest` 分别覆盖投影、二进制保真、编码选择和搜索边界。

```powershell
# 仓库根目录；JDK/Wrapper 前置见构建页。
.\gradlew.bat :pvf-workspace:test --console=plain
```

新增工作区操作时重点检查“失败前后 paths、dirtyPaths、读取字节、清单绑定身份是否一致”，再对成功输出做独立验证。UI 点击成功、草稿存在或 writer 退出码为零都不能单独证明客户端可加载。
