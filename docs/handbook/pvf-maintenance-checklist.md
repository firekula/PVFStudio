# PVF 维护检查表与未闭合边界

基线：2026-11-17，`b47bb46e4e662cee316d959b64432e0f934f3da5`，版本 `0.13.5`。本页的格式/写回边界与当时独立复审观察保留为历史快照；2026-12-27 当前分支 `codex/pvf-core` 根版本为 `0.15.27`，已含完整 `pvf-product` / `pvf-scene-edit` 与对练修复，2026-11-17 记录的 57 项产品删除已由 V2.10 合并恢复，不是当前待办。开始先读 [START-HERE](../../START-HERE.md)，重新记录 HEAD、工作区差异和输入身份。

格式字段见[解析手册](pvf-format-and-parser.md)，导出规则见[写回手册](editing-and-writing.md)，命令见[CLI/API](cli-and-api.md)，持久草稿见[工作区手册](architecture-and-workspace.md)。

## 1. 从修改目标找到实现和验收

| 任务 | 先读的源码符号 | 必须验证的正例与反例 |
| --- | --- | --- |
| 新头或版本识别 | [PvfArchive](../../pvf-core/src/main/java/studio/pvf/core/PvfArchive.java) 构造器、`PvfFormat` | 三种头分支优先级；UUID 标识和版本保留；短头、坏容量、伪装成其他头不能误写；可读不代表可写 |
| 加解密/CRC | [PvfIo](../../pvf-core/src/main/java/studio/pvf/core/PvfIo.java) `crc32`、`encrypt/decrypt`、`legacyCrypt`；`PvfArchive.entrySeed` | zlib 已知 seed 向量；ACT1 offset 与 UUID fileNumber 不混淆；UUID 两种 mask；只破坏目录/只破坏正文两种负例；Legacy 零 word、奇数尾字节和不可表示字节对 |
| 目录/路径解析 | `PvfArchive.decodePath`、`normalizePath`、`encodeNewPath`、物理范围排序 | CP949 原始字节、尾 NUL、大小写/斜杠查找；重复规范路径、ACT1 重号、UUID 允许重号；越界/重叠、空正文、路径前缀冲突分别验证 |
| 替换已有正文 | [PvfWriter](../../pvf-core/src/main/java/studio/pvf/core/PvfWriter.java) `snapshotChanges`、`calculateLayout`、`writeBody`、`verifyOutput` | 无改动整包相同；提交相同正文保持非零补齐；同长、同一对齐块内变长、跨块变长、缩短、清空；后续偏移/CRC正确，间隙和尾部保留 |
| 新增/删除/改名 | [StructureWriter](../../pvf-core/src/main/java/studio/pvf/core/StructureWriter.java) `export`、`padded`、`block`；`PvfWorkspace` 结构 API | 完整 origins，保持存续编号/原路径字节；新编号、路径容量、空包、零长新增、既有前缀路径、新冲突；删除/改名后 LST 和正文引用另查 |
| Legacy 写入 | [LegacyPvfWriter](../../pvf-core/src/main/java/studio/pvf/core/LegacyPvfWriter.java) 与 `StructureWriter.block` | 自链接/跨块链接重定位；0、已删块、未知块在普通/结构分支的不同结果；压缩长度不等不支持，不能简单改成相等 |
| 普通文本/B0 D0 | [TextCodec](../../pvf-workspace/src/main/java/studio/pvf/workspace/TextCodec.java)；[BinaryScriptCodec](../../pvf-workspace/src/main/java/studio/pvf/workspace/BinaryScriptCodec.java) `StringTable`、`tokens`、`lex`、`encode` | 编码往返、BOM/换行；空表/字符串、重复索引、未知 type、浮点原始位；错索引/坏偏移/坏编码；追加字符串保持全部旧字节和索引 |
| 草稿一致性 | [PvfWorkspace](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfWorkspace.java) `stageBatch`、`persist`、`load`、`readBlob`、`scriptTable` | 脚本与表一次提交；关闭重开；锁冲突/原包变化/坏 blob；失败发生在提交前还是之后；共享表缓存失效；导出快照与并发关闭 |
| 备份/最终发布 | [PvfBackupExport](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfBackupExport.java) `export`、`backup`；三种 writer 的最终 move | 首次备份源、再次备份旧目标；源别名/已有符号链接拒绝；备份失败/目标竞争/不支持原子替换/清理失败；源、旧目标和完成的备份保持情况 |
| CLI / Java 调用 | [Main](../../pvf-cli/src/main/java/studio/pvf/cli/Main.java) `run`、`export` | UTF-8 输出、位置参数、退出码0/2/3；GBK默认值显式选择；新目标约束；`extract` 中途失败不是原子导出；原始字节与投影不能混传 |

独立校验要同时看 [verify_pvf.py](../../validation/verify_pvf.py) 的 `Archive.read`、`padded_plaintext`、`verify` 和 [verify_structure.py](../../validation/verify_structure.py)。二者有自己的实现，也有不同的容量/路径拒绝规则；修改 Java 后不能通过放宽 Python 断言“修复”测试。

## 2. 当前可直接运行的合成回归

以下命令不需要游戏 PVF。先确认没有另一个任务使用同一 Gradle 输出目录。只要实际任务成功，按 XML 计数，不把 `NO-SOURCE` 或 `UP-TO-DATE` 算成新测试。

```powershell
.\gradlew.bat :pvf-core:test :pvf-workspace:test :pvf-cli:installDist --rerun-tasks --console=plain
python -B -m unittest discover -s validation -p 'test_*.py'
```

要缩小到修改点，例如：

```powershell
.\gradlew.bat :pvf-core:test --tests 'studio.pvf.core.PvfCoreTest' --rerun-tasks --console=plain
.\gradlew.bat :pvf-core:test --tests 'studio.pvf.core.PvfCompatibilityTest' --tests 'studio.pvf.core.StructureWriterTest' --rerun-tasks --console=plain
.\gradlew.bat :pvf-workspace:test --tests 'studio.pvf.workspace.BinaryScriptCodecTest' --tests 'studio.pvf.workspace.WorkspaceTest' --rerun-tasks --console=plain
```

| 已跟踪测试入口 | 已有证据 | 不能据此声称已覆盖 |
| --- | --- | --- |
| [PvfCoreTest](../../pvf-core/src/test/java/studio/pvf/core/PvfCoreTest.java) | 普通 ACT1 读写、seed 向量、非零补齐/间隙/尾部、零长度、损坏/边界、禁止覆盖、恢复 mtime 后源变化 | 任意多 GB 输入、断电持久性、所有并发竞争、中断清理 |
| [PvfCompatibilityTest](../../pvf-core/src/test/java/studio/pvf/core/PvfCompatibilityTest.java) | UUID mask 0/`0x81a79011`、重复编号、编号 seed；Legacy 预留目录、奇数长、链接重定位 | UUID 每一种版本含义；Legacy 零/未知链接或所有压缩表示 |
| [StructureWriterTest](../../pvf-core/src/test/java/studio/pvf/core/StructureWriterTest.java) | 三容器改名/增删、目录增长、零长新增、删空、源保持；既有文件前缀集合 | 名为 `preservesExistingFilePrefixPathsWhileRejectingNewCollisions` 的测试当前只断言保留既有集合，没有新冲突拒绝断言；也没有坏源正文被变长替换的用例 |
| [BinaryScriptCodecTest](../../pvf-workspace/src/test/java/studio/pvf/workspace/BinaryScriptCodecTest.java) | 重复索引、type 9 保留、负零、数字修改、新字符串、部分坏 token/表偏移/不可编码字符 | 所有 token 语义、NaN payload、表间隙/尾部保持的专门断言、共享表跨两份脚本的事务和缓存 |
| [WorkspaceTest](../../pvf-workspace/src/test/java/studio/pvf/workspace/WorkspaceTest.java) | 普通草稿、结构操作、ANI、锁/源摘要/坏 blob、编码往返、备份主流程 | B0 D0 脚本+表的完整持久事务、非规范表路径缓存、提交后清理失败、导出中关闭 |
| [test_verify_pvf.py](../../validation/test_verify_pvf.py) | 10 个普通 ACT1 正负例；另有4个客户端沙箱测试 | Python 总共14项不代表 UUID/Legacy/结构验证器均有专门回归 |
| `pvf-cli` | [AutomationCliTest](../../pvf-cli/src/test/java/studio/pvf/cli/AutomationCliTest.java) 4 项：JSON 参数/错误信封、分页/搜索/换行、草稿编辑导出与目标保护 | 真实游戏资源流程仍需独立运行；不能把构建成功或 4 项单测当作全部命令已执行 |

注意 `PvfCoreTest.rejectsLegacyPreservedEntryKeyOnReadAndNoOpExport` 名中的 Legacy 指历史“保留旧 key”的错误写法，夹具仍是 ACT1；它不是 `PvfFormat.LEGACY` 的 CRC 测试。

## 3. 已复核的边界及无外部资源的复现方式

下表均是当前行为，除最后一行静态对照外已在 2026-11-17 全新 `build/handbook-reaudit-*` 目录用合成资源复核。临时探针不在 Git，**这些发现尚未转成正式回归用例**。下列构造步骤与跟踪夹具足以在新 clone 重建；修复时把期望的新行为写进相应测试，不依赖本机附件。

| 边界 | 最小构造/API 顺序与当前结果 | 操作约束 / 正式测试应放哪里 |
| --- | --- | --- |
| 结构变长替换绕过原正文 CRC | 沿 `PvfCoreTest.rejectsLegacyPreservedEntryKeyOnReadAndNoOpExport` 制作“目录合法、一个正文坏CRC”的 ACT1 副本。普通 `export` 替换该条目拒绝；`exportStructure` 完整 origins 中将它改名，changes同长拒绝，changes改为更长则成功；从 origins 删除该项也成功 | 结构操作前遍历原包全部 `readBytes`；加到 `StructureWriterTest`。不能把成功导出说成坏源已通过检查 |
| 共享表非规范路径缓存 | 合成表内容为1个 ASCII字符串 `old`，脚本为 `B0 D0 07 00 00 00 00`；`readText(script)` 预热表缓存，`stageBytes("/stringtable.bin", 含new的表)`；`readBytes("stringtable.bin")` 是新表，但再次 `readText(script)` 仍为 `old`；重开工作区变为 `new` | 始终用 `stringtable.bin`；直接换表后重开；加到 `WorkspaceTest`。这是API缓存缺口，不是文件编码问题 |
| 草稿提交后清理失败 | Windows先 `stageBytes(path,"first")`，找到 manifest 引用的旧 blob；以 `FileChannel.open(blob, READ, com.sun.nio.file.ExtendedOpenOption.NOSHARE_DELETE)` 持有允许读取但禁止删除的句柄；再stage为`second`。调用因删旧blob抛 `FileSystemException`，但当前及重开后正文均为`second` | 检查实际草稿，不按异常盲目重试；加平台适配故障注入到 `WorkspaceTest`。持有的测试句柄必须关闭 |
| Legacy 零链接 | 复制 `PvfCompatibilityTest.legacyPreservesReservedTreeAndLinksAndResizesUnalignedBlocks` 的合成构造，将任一块头 `+20` 的4字节改为0；不涉及CRC。reader可打开，普通无修改export拒绝；完整结构改名导出成功并保留0 | 不用改名当作“修复”零链接；先判定目标格式要求；分别为两个writer补正负例 |
| UUID短空包 | `N=1`、标识`x`、版本2、treeLength4、fileCount0，目录明文4个0，用 `zlib.crc32(tree,0)` 作key加密；全包25字节。`open`在识别分支前报短头 | `PvfArchive`全局27字节门限；加到 `PvfCompatibilityTest`，决定是否支持前要说明格式依据 |
| 空目录与撤销 | 干净工作区 `createDirectory("empty")` 后 folders包含它，dirtyPaths仍空；`rename("a.etc","renamed/a.etc")` 再 `revert("renamed/a.etc")`，旧新两路径仍脏；delete后revert旧路径报找不到 | 按结构计划验收，不能只看`changed=0`；加到 `WorkspaceTest` |
| 投影BOM | 用任意有效脚本和同包表，`BinaryScriptCodec.encode("\uFEFF" + decode(...), original, table)` 报首个词项无法编译 | UTF-8无BOM保存投影；加到 `BinaryScriptCodecTest`。普通TextCodec保留BOM是另一合同 |
| Java/Python负例不等价（静态对照） | `verify_pvf.Archive.read` 未实现Java的目录/路径/数组上限及完整路径规范检查，重叠循环跳过stored_length为0的条目；Java对落在非空正文内部的零长条目拒绝 | Python通过不是Java应接受的依据；在两个测试集中分别构造坏路径、零长内嵌、容量边界，记录期望差异 |

单字符串表的独立构造为：`struct.pack("<III", 1, 8, 8 + len(raw)) + raw`。测试可用 ASCII 的 `old`/`new`，不需要游戏文字或真实表。`PvfCoreTest.fixture(List<Definition>, int[] physicalOrder, boolean gaps)` 已提供多条目 ACT1、独立逐bit CRC和加密器；可参考该构造组合 `stringtable.bin`、`script.equ` 和普通条目。该 helper 是测试类私有方法，跨模块复现时把最小夹具构造放到 workspace 测试或独立探针中，不能直接导入它。不要把生产 `PvfIo.crc32` 当作唯一夹具 oracle。

### 可复制的缓存复现调用段

以下段落放入测试方法；`source` 是按上一段生成并含表/脚本的合成ACT1，`drafts` 是全新临时目录。它检验当前缺口，生产修复后应把第二次读取的期望改为新内容。

```java
var ascii = java.nio.charset.StandardCharsets.US_ASCII;
byte[] newTable = java.nio.ByteBuffer.allocate(15)
    .order(java.nio.ByteOrder.LITTLE_ENDIAN)
    .putInt(1).putInt(8).putInt(11).put("new".getBytes(ascii)).array();
try (var workspace = studio.pvf.workspace.PvfWorkspace.open(source, drafts)) {
    if (!workspace.readText("script.equ", ascii).contains("`old`")) throw new AssertionError();
    workspace.stageBytes("/stringtable.bin", newTable);
    if (!java.util.Arrays.equals(workspace.readBytes("stringtable.bin"), newTable)) throw new AssertionError();
    if (!workspace.readText("script.equ", ascii).contains("`old`")) throw new AssertionError("Behavior changed: re-audit cache");
}
try (var reopened = studio.pvf.workspace.PvfWorkspace.open(source, drafts)) {
    if (!reopened.readText("script.equ", ascii).contains("`new`")) throw new AssertionError();
}
```

## 4. 导出验收和报告必须包含什么

1. **输入身份**：HEAD和初始差异；源PVF绝对路径、大小、SHA-256、识别格式/UUID标识与版本（若适用）、正文编码选择依据；所有工作只对稳定副本操作。
2. **修改合同**：完整保留/改名/删除/新增集合，正文允许改变的字段、共享表新增字符串及其引用。文件名相同不能代替身份相同。
3. **回读与保持**：目标新路径、输出摘要；逐条逻辑内容、补齐、编号/路径原字节、目录预留、gaps/trailer；Legacy块链接；无修改任务整包逐字节相等。有删除时不要把保留间隙称为安全擦除。
4. **错误路径**：源/既有目标/备份是否保持；失败后有没有目标、半文件、仍可恢复的草稿或残留临时目录；提交前失败和提交后清理失败分开报告。
5. **分层证据**：构建、实际运行的JUnit数量、独立Python报告、样本来源与限制、真实客户端验收分别写。Java与Python都能解析不等于游戏认可脚本语义。
6. **交接动作**：若发现不支持字段或当前缺口，记录最小合成构造、实际/预期结果、源码方法、建议补到的测试类；不要删校验、自动补CRC或改版本号来掩盖问题。

同日复审实际结果及本机日志位置见 [CLI/API验证记录](cli-and-api.md)。本轮没有真实PVF编辑、发布或游戏加载证据。
