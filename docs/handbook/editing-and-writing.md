# 修改、写回与保真验收

核对日期：2026-11-17；源码基线 `b47bb46e4e662cee316d959b64432e0f934f3da5`。本页说明当前核心写回与工作区接缝；格式细节读[格式与解析](pvf-format-and-parser.md)，命令和完整 Java 示例读[CLI/API](cli-and-api.md)。本轮为文档整理，不代表重新做过真实 PVF 或游戏加载验收。

## 1. 根据修改内容选入口

| 要做什么 | 入口 | 必须知道 |
| --- | --- | --- |
| 替换已有条目的原始逻辑字节 | [PvfWriter.export](../../pvf-core/src/main/java/studio/pvf/core/PvfWriter.java) | map 为虚拟路径→解密后的正文；不是密文，不含容器补齐；不会帮你编译脚本 |
| 编辑文本、`B0 D0` 投影或受支持 ANI | [PvfWorkspace.stageText](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfWorkspace.java) | 依据当前条目的原表示编译，传正确 Charset；`B0 D0` 连同字符串表提交 |
| 存放已准备好的原始正文草稿 | `PvfWorkspace.stageBytes` | 不做脚本语义或只读判断；调用者负责字节正确性 |
| 新建/改名/删除 | `createFile` / `createTextFile` / `createDirectory` / `rename` / `delete`，然后 `workspace.export` | 目录只包含文件记录；空文件夹只在工作区存在 |
| 已有完整最终文件集合 | `PvfWriter.exportStructure` | 传完整 origins，漏掉的源条目就是删除；适合底层工具，不适合随手只传一条变更 |
| 保留版本备份，并可更新已有导出文件 | [PvfBackupExport.export](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfBackupExport.java) | 单独的 workspace API；不是普通 writer 或 CLI 隐含功能，详见第 6 节 |

`pvf-core` 只理解容器，任意二进制正文都可作为 `byte[]` 传入。所谓“不支持的二进制只读”是内容编辑能力边界，不是 `stageBytes` 或 writer 的权限拦截。不要把十六进制预览文本或未编译的 `#PVF_File` 投影直接替换成原二进制条目。

## 2. 一次修改的完整顺序

1. 记录源码提交、源 PVF 绝对路径和 SHA-256、容器格式、目标条目和正文编码。选择稳定源文件与新的输出文件名，不使用正在被其他程序更新的资源。
2. 用 `readBytes` 检查原条目，文本用 `readText(path, charset)` 查看。先确认同一编码下无修改解码/编译能还原字节；对新支持格式先做最小合成夹具。
3. 文本走 `stageText`，原始字节走 `stageBytes`。改名/删除前查同包 LST、脚本里的引用；这些引用不会自动更新。
4. 检查 `dirtyPaths()` / CLI `status`。`B0 D0` 新增字符串可能同时出现 `stringtable.bin`。工作区关闭重开后再次核对草稿，这是持久化验证，不要只相信屏幕内容。
5. 输出到尚不存在的路径。`workspace.export` 在锁内拍下草稿与最终路径集合快照，然后交给 core 写回；之后发生的草稿修改不在本次导出内。导出不会自动清草稿。
6. 重新打开输出，读修改条目；用独立 Python 校验器比对全部预期字节、适用 CRC 和未修改布局；无修改回写要求整包相同。
7. 只有任务要求并具备匹配版本的客户端和隔离环境时，才继续游戏加载验证。记录输出 SHA-256；离线校验与游戏运行结论分别报告。

工作区绑定原包 SHA-256，使用锁限制一个持有者；草稿内容另做摘要。不要用改 manifest 中基准摘要的方式把旧草稿套在新包上。详细实现以 [PvfWorkspace](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfWorkspace.java) 的 `load`、`persist`、`readBlob` 为准。

`dirtyPaths()` 是脏虚拟路径集合，不是编辑动作计数：改名一般同时列旧路径和新路径；只有空文件夹变更时可能仍为空。`revert(path)` 只还原仍存在文件的正文，新文件则删除；不会撤销改名，也不能通过已删除路径恢复文件。结构操作没有通用 undo API，执行前应保存完整计划，撤销改名可显式反向 `rename`，需要恢复源文件身份时重新建立干净工作区再重放保留的修改。

## 3. 文本和二进制内容的可编辑边界

- 普通文本：`TextCodec` 严格双向编码，不做换行规范化或 BOM 清理；编辑器/外部文件修改了换行，编译结果就会改变。正文编码与 CP949 虚拟路径编码独立。
- `B0 D0` 脚本：编辑可逆投影，`stageText` 调用 `BinaryScriptCodec.encode`，再用一次 `stageBatch` 提交脚本和 `stringtable.bin`。先写独立 blob，再一次原子替换 manifest；编译或提交前失败不会只提交其中一项。但 manifest 提交后清理旧 blob 仍可能抛异常，此时新草稿已生效。遇到写入错误先重新查看并关闭重开验证草稿，不能一概按“没有保存”重试；详情见[工作区事务](architecture-and-workspace.md)。
- 未知 token：保留 `@type(value)` 原始表示，不推断含义。同位置词项未改时复用原类型、值、重复字符串索引与 float 位模式。注释和排版只在投影中存在，重编译后不会成为二进制内注释。
- 新字符串：追加到旧表，旧索引和旧字符串原字节保留；字符不能按所选编码无损表示则失败。撤销脚本不自动删除已追加表项，字符串表仍可能是独立脏项。不要单独撤销字符串表却留下使用新索引的其他脚本。
- 经典二进制 ANI：由 [BinaryAniCodec](../../pvf-workspace/src/main/java/studio/pvf/workspace/BinaryAniCodec.java) 的受支持指令集合处理。识别启发式是 `.ani`、不是 `B0 D0`，且前 16 字节中有 NUL；识别成功仍可能因未支持指令/坏长度而拒绝解码。细节见[二进制 ANI](../binary-ani.md)。
- 未支持的二进制 MAP/TIL/ANI 或坏编码：内容编辑应停在只读查看或原始提取，不因 `TextCodec` 偶然能往返就认为是合法文本。[BinaryView](../../pvf-workspace/src/main/java/studio/pvf/workspace/BinaryView.java)只生成最多 64 KiB 的十六进制显示，不是导出原件，也没有写回解码器。当前删除状态的 `pvf-product/` 使本页不能据旧 UI 文档宣称现有界面已验证这一门禁。

`createTextFile` 的模板规则也不是通用格式转换：UUID 新 `.ani` 为 6 个零字节；UUID 已有 `stringtable.bin` 时，扩展名 `map, til, dgn, equ, stk, obj, mob, npc, chr, lst, etc, ptl, skl, qst, aic, cre, pet` 使用空 `B0 D0`；其他使用 `#PVF_File\n` 文本。这里只检查工作区存在字符串表路径，不预检表是否有效；下一次 `stageText` 才可能因坏表失败。确认目标游戏需要的头、标签和索引后再填内容。

直接编辑共享表时总是使用规范路径 `stringtable.bin`，完成后关闭重开再继续脚本编译。当前 `stageBatch` 缓存失效判断使用传入的原始路径；`/stringtable.bin` 等虽然能规范化并成功保存，已缓存的 `readText` 仍可能用旧表。所有脚本一起经当前表重解码，检查索引和旧内容后再导出；core writer 只查容器，不查脚本与表之间的引用。

## 4. 仅正文替换：PvfWriter 的实际过程

[PvfWriter.export](../../pvf-core/src/main/java/studio/pvf/core/PvfWriter.java)不改文件集合，步骤为：

```text
检查新目标路径及父目录 -> 克隆/规范化 changes -> 确认全部路径存在
  -> 与原正文一致的替换从 changes 去掉
  -> source.verifyUnchanged()
  -> Legacy 分流，或计算 ACT1/UUID 的新物理布局
  -> 同目标目录创建随机临时文件
  -> 按原物理顺序复制 gaps、写正文、复制 trailer
  -> 更新目录 offset/length/key -> 重算 treeKey -> 写头和目录 -> force(true)
  -> 再次检查源包 -> 重新打开临时输出并逐项验证 -> 再次检查源包
  -> 检查取消 -> Files.move(temporary, target)，不覆盖既有目标
  -> finally 清理本次临时文件
```

目标父目录必须已存在。目标文件、已有符号链接和硬链接别名不被覆盖。使用同目录 `Files.move` 且不传 `REPLACE_EXISTING`；**没有请求 `ATOMIC_MOVE`**，不能声称所有文件系统上的原子提交都已保证。源包没有写通道。已有输出需要版本备份时，独立功能是 [PvfBackupExport](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfBackupExport.java)；不要将它与 core/CLI 的“目标必须新建”混淆。

### ACT1 / UUID 的保真规则

| 项目 | 实际规则 |
| --- | --- |
| 头和目录身份 | 原头字节保留，更新 treeKey；目录长和文件数不变；记录顺序、编号、路径原字节和目录剩余字节不变 |
| 物理顺序 | 保留源物理顺序；原 gaps 原样复制；正文变长/变短会平移后续条目；原 trailer 原样复制 |
| 未改正文 | 解密明文及原补齐必须相同；即使可直接复制密文，也先解密校验原 CRC，坏源不能无修改转发 |
| 未改且相对偏移不变 | 直接复制正文密文与原 key |
| 未改但相对偏移变化 | 用原补齐明文重新算 key 并加密；ACT1 的 seed 改成新 offset，UUID seed 仍为原 fileNumber，所以 UUID 的 key/密文可保持相同 |
| 改内容但长度相同 | 替换逻辑内容，保留原补齐字节，包括非零补齐 |
| 逻辑长度不同 | 分配新对齐数组，使用零补齐，即使新旧对齐后总长碰巧相同 |
| 显式提交原内容 | `snapshotChanges` 当作未改，原非零补齐不会被清掉 |

ACT1 / UUID 新相对偏移必须能放进 uint32；普通 writer 并未统一限制整文件大小小于 4 GiB。实际仍有单条目 Java 数组、目录上限和内存限制。不要把下面结构 writer 的总大小限制反推给这条路径。

`verifyOutput` 重新打开临时包，校验期望头、总长、记录 offset/length/key/编号/原路径、完整目录明文、所有正文及补齐、未移动未改正文密文、所有 gaps/trailer。无修改回写仍走重建和检查流程，最终应逐字节等于源，不是直接拷贝源文件假装完成格式验证。

### Legacy 正文替换

[LegacyPvfWriter](../../pvf-core/src/main/java/studio/pvf/core/LegacyPvfWriter.java)保持头、目录预留槽、未改路径原字节和正文密文，正文无需 4 对齐。按新长度重算块位置，更新目录绝对位置和块头中的当前位置、两份长度、链接位置。普通导出要求每个旧链接指向某个已知源块，**包括值为 0 的链接也拒绝**，否则报 `Unsupported legacy block link`；reader 打开时没有这个额外链接要求，所以“可读”不保证“可导出”。未知链接不能仅为导出方便而改成自链接，应先确定其格式语义。

改正文先加密再解密验证可逆，不可表示的字节对拒绝。新总长度不得超过 `0xffffffff`。回读比对完整头/目录、正文、块头/链接、未改正文密文、gaps 和 trailer。奇数末字节照 Legacy 规则保留。

## 5. 文件集合改变：StructureWriter

公共入口仍是 `PvfWriter.exportStructure(archive, origins, changes, output)`；[StructureWriter](../../pvf-core/src/main/java/studio/pvf/core/StructureWriter.java)为包内实现。`origins` 的键是最终规范路径，值是源路径；空字符串表示新条目。`changes` 的键也是最终路径。

例如原包有 `a.etc`、`b.etc`、`c.etc`：

```java
var origins = new java.util.LinkedHashMap<String, String>();
origins.put("renamed/a.etc", "a.etc"); // 保留 a 的身份，换路径
origins.put("c.etc", "c.etc");         // 保留 c
origins.put("new.etc", "");           // 新条目必须在 changes 中有内容
// b.etc 未列出，因此删除；正式代码应先从 archive.entries() 填完整保留集合。
PvfWriter.exportStructure(archive, origins,
    java.util.Map.of("new.etc", new byte[] {65, 66, 33}), output);
```

若最终集合完全等于原集合、每项键等于值，入口自动回到普通 `export`，也沿用普通 Legacy 链接限制。否则走下面的结构分支；`origins` 与 `changes` 均请使用规范路径，结构分支不会像普通 writer 一样规范化 `changes` 的键。对于存续文件，`changes` 中不存在或值为 null 都被当成不替换；新文件必须有非 null 字节。调用者不要依赖 null 表达删除或失败，删除由省略 `origins` 表达。

1. 校验最终路径已规范化、CP949 可表示、Legacy 长度限制；一个源身份不能被映射两次，新条目必须有内容，changes 不能指向已删除条目。
2. 存续记录按原目录索引排列，新记录随后追加。新 ACT1/UUID 编号从原最大编号后寻找未使用的 uint32（回绕后也检查占用）；改名保留编号。UUID 原重复编号不被修复。Legacy API 编号只是新目录索引，不能作为持久身份。
3. 存续正文按原物理顺序重排，移除删除条目的存储区但仍保留原间隙。新增正文写在所有存续正文和间隙之后、原 trailer 之前。
4. 取原目录有效记录之后的全部字节作为不透明尾部，接在新记录之后；重算目录大小并补零到 4 对齐。Legacy 以槽为单位、最少 1028 字节；其他最少 4 字节，所以删除全部文件仍可导出空包。
5. 更新目录长度、文件数和适用 treeKey；保留其他头字段、未改路径原字节。存续条目原长不变时保留原补齐；变长或新增用零补齐。ACT1 按新相对偏移，UUID 按编号计算 CRC，再加密。
6. Legacy 存续块重新计算绝对位置、长度、链接：指向存续块则重定位，0 继续为 0，指向已删或未知块则回指自身；新块回指自身。它与普通 Legacy writer 的“未知链接即拒绝”不同，不要混用结论。
7. `force(true)`、源包复核、临时输出重开，校验新头/完整目录、最终路径和内容/补齐、Legacy 块头、gaps/trailer，复核源包后移动到新目标。

结构 writer 限制目录 ≤256 MiB、**总文件大小 ≤`0xffffffff`**。它重加密 ACT1 / UUID 存续正文，不承诺所有未改正文密文一律不变；应验收内容、补齐、CRC 规则和布局。`padded` 读取原正文的条件是存续条目的新旧长度相同；删除条目和**被变长替换的条目**均不会解密原正文。2026-11-17 合成复核确认：原条目 CRC 已坏时，普通 export 或结构同长替换会拒绝，结构删除或变长替换可以成功。源 SHA-256 一致仅证明输入没有在操作中变化，不能证明其原有 CRC 正确。要验证整个源包，结构操作前显式遍历 `archive.readBytes(entry)`，并保留独立检查结果。

现有包偶尔含“某文件路径也是另一文件的父前缀”的特殊集合。结构 writer 允许保留符合源身份关系的既有情况，拒绝新造成的文件/目录冲突。不要据此放宽工作区新建路径检查。

## 6. 备份导出与已有目标更新

`PvfBackupExport.export(workspace, output)` 返回 `Result(output, backup)`。其行为与普通 `workspace.export` 分开：

| 阶段 | 实际行为及失败处置 |
| --- | --- |
| 目标检查 | 父目录须存在；拒绝源文件本身及其硬链接别名；已有目标必须是普通文件且不是符号链接 |
| 选择备份 | 目标不存在时备份源 PVF；目标存在时备份该目标的当前字节。已有目标不要求本身是可解析 PVF |
| 落盘备份 | 在目标同级 `backups/` 中写独立副本，命名为 `<目标名去.pvf>.before-export-<时间>-<随机值>.pvf`；复制后 `force(true)`，校验副本与原文件的 SHA-256，再无覆盖移动为备份名 |
| 构建新版本 | 新建目标同级 `.pvf-version-export-*` 目录，在其中调用 `workspace.export(verified.pvf)`，包含 core 的源身份和回读检查 |
| 已有目标更新 | 再次确认目标仍为普通文件且摘要等于备份前摘要，随后要求 `ATOMIC_MOVE + REPLACE_EXISTING`；文件系统不支持则拒绝，不退化为普通覆盖 |
| 新目标发布 | 无 `REPLACE_EXISTING` 的 move；操作期间若有人创建同名目标，发布失败并保留对方文件 |
| 失败与清理 | 已成功生成的备份不自动删除；清理本次 staging。错误可能附带备份路径；备份成功后创建 staging 失败发生在包装 catch 之外，仍应检查 `backups/` |

目标摘要检查与替换不是文件系统 compare-and-swap；两者之间仍有竞争窗口，未给目标加排他锁。不要把现有保护描述成能抵御任意并发写入的事务。操作完成后的清理错误也可能导致方法抛错，因此看到异常后应检查目标是否已更新、比较摘要并重开，而不是只看是否返回 `Result`。

回滚时先保留现有目标，从 `Result.backup` 或记录的备份路径复制到新的恢复文件，核对 SHA-256/容器内容，再按明确的资源部署流程选择加载文件。此类不自动回滚，也不清空工作区草稿。`WorkspaceTest` 已覆盖初次备份、连续版本、备份失败、源硬链接、导出失败保留旧目标；目前没有自动化模拟最后一次摘要检查后的目标竞争、原子替换不支持或清理失败，须按具体平台增加故障注入。

## 7. 改动后具体测什么

| 修改区域 | 最小验证 |
| --- | --- |
| CRC/布局 | [PvfCoreTest](../../pvf-core/src/test/java/studio/pvf/core/PvfCoreTest.java)，尤其已知 seed 向量、同长修改、前项变长导致后项移位、错 CRC 负例 |
| UUID/Legacy | [PvfCompatibilityTest](../../pvf-core/src/test/java/studio/pvf/core/PvfCompatibilityTest.java)，两种 mask、重复编号、Legacy 链接和奇数尾字节 |
| 结构写回 | [StructureWriterTest](../../pvf-core/src/test/java/studio/pvf/core/StructureWriterTest.java)，三类新建/删除/改名、空包、非零补齐、目录尾部 |
| 文本/草稿事务 | [WorkspaceTest](../../pvf-workspace/src/test/java/studio/pvf/workspace/WorkspaceTest.java)、[BinaryScriptCodecTest](../../pvf-workspace/src/test/java/studio/pvf/workspace/BinaryScriptCodecTest.java)，重开、字符串追加、失败保留草稿、原包保护 |

```powershell
.\gradlew.bat :pvf-core:test :pvf-workspace:test --console=plain
python -B -m unittest discover -s validation -p 'test_*.py'
```

真实资源要另备样本，在新目录跑 [StructureAudit](../../validation/StructureAudit.java) 及 [verify_structure.py](../../validation/verify_structure.py)，或普通写回的 [verify_pvf.py](../../validation/verify_pvf.py)；具体命令和前置条件在[CLI/API 页](cli-and-api.md)。独立 Python 校验器一次读整包到内存，所需内存会明显大于 Java 的目录加按条目读取方式。

具体到修改点的正反用例、源码符号、尚未落为回归测试的限制，见[维护检查表](pvf-maintenance-checklist.md)。现有测试通过不等于上文每一种失败窗口都已被测试覆盖。

交接应写出：源/输出摘要、容器与编码、变更的虚拟路径、实际测试命令/退出码/报告路径、是否使用外部样本、是否执行游戏加载。历史 [文件操作验收](../file-operations.md)属于其记录日期和样本；本次 `pvf-product/` 跟踪删除没有恢复，不能据此宣称当前产品可构建或 UI 流程已跑通。
