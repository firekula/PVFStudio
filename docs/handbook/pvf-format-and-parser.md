# PVF 容器格式、解析调用链与脚本投影

本页给首次接手解析器的人使用。核对日期为 2026-11-17，源码基线为 `b47bb46e4e662cee316d959b64432e0f934f3da5`；[构建文件](../../build.gradle.kts)版本为 `0.13.5`。它描述当前代码接受的格式，不保证所有叫作 PVF 的文件都能打开，也不把历史样本验证当成本次游戏验收。

开始时执行 `git rev-parse HEAD`、`git status --short`。本次工作区已有大量 `pvf-product/` 跟踪文件删除，不能为了运行旧说明而恢复它们。本文链接的源码在核对时实际存在；`build/` 中的报告、外部游戏和 PVF 都不是取得源码后必有的依赖。

相关操作：[编辑与写回](editing-and-writing.md)、[CLI 与 Java API](cli-and-api.md)、[维护检查表与已知缺口](pvf-maintenance-checklist.md)。

## 1. 先分清三个层次

| 层次 | 实际入口 | 负责什么 |
| --- | --- | --- |
| PVF 容器 | [PvfArchive](../../pvf-core/src/main/java/studio/pvf/core/PvfArchive.java)、[PvfFormat](../../pvf-core/src/main/java/studio/pvf/core/PvfFormat.java) | 头、目录、路径、物理范围、解密、适用的 CRC、源文件快照 |
| 条目内容与草稿 | [PvfWorkspace](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfWorkspace.java) | 读原件或草稿，选择文本/二进制编解码器，原子提交关联草稿 |
| 内容表示 | [TextCodec](../../pvf-workspace/src/main/java/studio/pvf/workspace/TextCodec.java)、[BinaryScriptCodec](../../pvf-workspace/src/main/java/studio/pvf/workspace/BinaryScriptCodec.java)、[BinaryAniCodec](../../pvf-workspace/src/main/java/studio/pvf/workspace/BinaryAniCodec.java) | 严格字符编码、`B0 D0` token 与字符串表、已支持的经典 ANI |

容器类型不等于游戏章别，也不等于正文编码。`ACT1` 是本项目的格式枚举名；不要仅靠文件名或扩展名判断格式。容器内部可以同时有文本、二进制脚本和其他资源。

## 2. 从打开到读正文的调用链

```text
PvfArchive.open(path[, progress])
  -> toRealPath + READ FileChannel
  -> 记录文件属性、长度
  -> 识别头类型 / treeLength / treeKey / fileCount
  -> 读取目录 -> 解密并检查目录 CRC（Legacy 不做 CRC）
  -> 解析目录记录 -> CP949 路径 -> 规范化查询索引
  -> 检查条目物理范围、重叠、路径冲突
  -> 原通道 SHA-256 -> 复查头和目录 -> 当前路径另开通道 SHA-256
  -> 返回只读 archive

archive.readBytes(path)
  -> entry(path) -> readPlainPadded(entry)
  -> 按位置读数据 -> 解密 -> 检查条目 CRC（Legacy 无 CRC）
  -> 去掉对齐补齐，返回 length 个字节

workspace.readText(path, charset)
  -> workspace.readBytes（有草稿则读草稿）
  -> BinaryAniCodec.isBinary / decode
  -> 否则 BinaryScriptCodec.isScript / decode + 同工作区 stringtable.bin
  -> 否则 TextCodec.decode
```

`open` 已扫描整个文件做两次摘要，但没有解密、校验每个正文。因此 `info` 成功不等于所有条目 CRC 正确。需要遍历 `readBytes`，或使用会读取全部相关正文的导出和独立验证器。正文按位置读取，不被 archive 无限缓存；目录和索引常驻内存，单条目读取仍会分配字节数组。

## 3. 头部和版本字段

所有下列整数按 little-endian 读写。`uint32` 值进入 Java 时用 `Integer.toUnsignedLong`；CRC/key 保持 32 位原始位模式，负的 Java `int` 不表示坏 key。

### ACT1：固定 27 字节头

| 文件偏移 | 大小 | 含义 |
| ---: | ---: | --- |
| 0 | 15 | ASCII `DNF_SCRIPT_PACK`，无额外终止字节 |
| 15 | 4 | `treeLength` |
| 19 | 4 | `treeKey` |
| 23 | 4 | `fileCount` |
| 27 | `treeLength` | 加密目录 |

此头没有本实现单独解析的版本号；数据区起点为 `27 + treeLength`。

### UUID：变长标识头

设开头 4 字节整数为 `N`。

| 文件偏移 | 大小 | 含义 |
| ---: | ---: | --- |
| 0 | 4 | 标识字节数 `N` |
| 4 | `N` | 标识原字节 |
| `4 + N` | 4 | 通常称版本的字段；当前不解释、不限定取值 |
| `8 + N` | 4 | `treeLength` |
| `12 + N` | 4 | `treeKey` |
| `16 + N` | 4 | `fileCount` |
| `20 + N` | `treeLength` | 加密目录 |

识别条件是 `1 <= N <= 256` 且头能放进文件，不要求标识是标准 UUID 字符串。程序先判断 ACT1，再判断 Legacy，最后才尝试 UUID，随后靠目录结构和 CRC 拒绝误识别。标识、版本字段在导出中保留；不能把测试中 `66282` 或 `2` 的版本字段当成完整版本白名单。

还有一个先于分支识别的实现限制：`PvfArchive` 构造器先要求整文件至少 27 字节。因此按上述字段能组成的 `N=1`、4 字节空目录、总长 25 字节 UUID 空包，当前仍报 `Truncated PVF header`。2026-11-17 合成复核已确认；这不是 UUID 字段定义要求，也没有因此扩大现有格式支持。

### Legacy：固定 32 字节头

| 文件偏移 | 大小 | 当前要求 |
| ---: | ---: | --- |
| 0 | 4 | 必须为 `1` |
| 4 | 4 | 必须为目录槽大小 `1028` |
| 8 | 4 | `treeLength` |
| 12 | 4 | `fileCount` |
| 16 | 4 | 必须等于 `fileCount` |
| 20 | 12 | 保留的头字节，不推断语义 |
| 32 | `treeLength` | 未加密固定槽目录 |

`treeLength` 必须是 1028 的倍数，槽数可以大于文件数。只有前 `fileCount` 个槽解释为记录，其余是原样保留的目录预留区。

## 4. 目录与数据块

ACT1 / UUID 每条目录记录总长均为 `20 + pathLength`，记录之间不单独补齐。

| 类型 | 记录内字段顺序 |
| --- | --- |
| ACT1 | `u32 fileNumber, u32 relativeOffset, u32 length, u32 key, u32 pathLength, pathBytes` |
| UUID | `u32 fileNumber, u32 pathLength, pathBytes, u32 length, u32 key, u32 relativeOffset` |
| Legacy | `1024 bytes pathBytes, u32 absoluteBlockOffset` |

ACT1 / UUID 的 `relativeOffset` 从数据区起点算；数据存储长度为 `(length + 3) & ~3`，CRC 包括补齐。`length` 是返回用户的逻辑正文长度。目录剩余字节可能非零，不能顺手清空。

Legacy 数据位置由目录给出的绝对位置决定，位置处先有 24 字节块头：

| 块内偏移 | 4 字节字段 | 读取要求 |
| ---: | --- | --- |
| 0 | 状态字段 1 | 必须为 `1` |
| 4 | 状态字段 2 | 必须为 `1` |
| 8 | 当前块绝对位置 | 必须等于实际块位置 |
| 12 | 逻辑长度 | 必须等于下一个长度字段 |
| 16 | 存储正文长度 | 不支持与逻辑长度不同的压缩/其他表示 |
| 20 | 链接绝对位置 | 读取时保留；普通导出与结构导出的规则有差别，见写回页 |

正文从块内偏移 24 开始，不做 4 字节对齐。`PvfEntry.offset()` 对三种类型均返回相对于数据区的偏移；Legacy 指向块头而不是正文。其 `paddedLength()` 等于正文长度，内部 `storedLength()` 才加上 24。Legacy 没有持久文件编号，API 的 `fileNumber()` 是目录索引。

目录顺序和正文物理顺序可以不同。[PvfEntry](../../pvf-core/src/main/java/studio/pvf/core/PvfEntry.java)保留目录索引；archive 另外按 `offset`、`paddedLength`、目录索引排序处理正文。允许前导间隙、条目间间隙、尾部数据。ACT1 / UUID 的零长度条目可共享起点；落在此前非空范围内部的零长度条目仍被判为重叠。

## 5. 加解密及 CRC，不能省略初值

实现：[PvfIo](../../pvf-core/src/main/java/studio/pvf/core/PvfIo.java)。

ACT1 / UUID 每个 4 字节小端 word：

```text
plainWord  = ROR32(cipherWord XOR effectiveKey, 6)
cipherWord = ROL32(plainWord, 6) XOR effectiveKey

treeKey = zlib.crc32(完整目录明文, fileCount) & 0xffffffff
ACT1 entryKey = zlib.crc32(含补齐的条目明文, relativeOffset) & 0xffffffff
UUID entryKey = zlib.crc32(含补齐的条目明文, fileNumber) & 0xffffffff
effectiveKey = storedKey XOR keyMask
```

CRC 使用 reflected 多项式 `0xedb88320`、初始及最终按位取反，与 Python `zlib.crc32(bytes, seed)` 的第二参数语义一致；不是默认 CRC 再异或 seed。

ACT1 的 `keyMask` 固定为 0。UUID 首先用 0 解密目录，只有完整目录 CRC 不符合时才试 `0x81a79011`；两种都失败就拒绝。选定的 mask 同时用于正文和导出。**mask 只改变加密 key，不异或存储的 CRC，也不改变 CRC 初值。** UUID 允许重复文件编号；ACT1 拒绝重复文件编号。两者都拒绝规范化后的重复路径。

Legacy 逐 16 位小端 word 处理：原 word 为 0 则保持 0；否则解密为 `swap16(cipherWord) - 0x0c74`，加密为 `swap16(plainWord + 0x0c74)`，算术截断到 16 位。奇数长度的末字节保持原样。没有 ACT1 / UUID 式 CRC。因为 0 word 特判，该变换不是所有明文字节对都可逆，例如小端 word `0xf38c` 加上常数变成 0；writer 会实际解密加密结果，不一致就拒绝，不能强行写出。

## 6. 路径编码和正文编码是两回事

路径始终使用 Java `MS949`（CP949）。`decodePath` 先从参与解码的范围排除末尾 NUL，再严格解码并重编码比对该范围；NUL 不是记录边界，路径中间的 NUL 仍拒绝。未改路径的原字节（包括尾 NUL、大小写和斜杠形式）完整保存，API 返回的查询路径则已经规范化。

`normalizePath` 的次序：反斜杠转 `/` → `Locale.ROOT` 小写 → 去掉所有开头 `/` → 拒绝空结果、内部 NUL、冒号、空路径段、`.`、`..`。它不修剪空格、不消除中间重复斜杠。新增/重命名路径必须能无损编码到 CP949；ACT1 / UUID 最多 1 MiB 路径字节，Legacy 最多 1024 字节。

正文由调用者明确传 `Charset`。[PvfTextEncoding](../../pvf-workspace/src/main/java/studio/pvf/workspace/PvfTextEncoding.java)提供的界面默认值是 ACT1→GBK、UUID→Big5、Legacy→MS949，依据已知样本而不是通用编码探测。**CLI `cat` 和 `stage-text` 默认始终是 GBK**，需要显式传 `Big5` / `MS949`。`TextCodec` 不替换坏字符，不转换换行，不主动剥离 BOM；编码和解码都做往返检查，但不能保证两个都能解码的字符集中哪一个语义正确。

## 7. `stringtable.bin` 与 `B0 D0` 脚本

这是条目内容层，代码在 `pvf-workspace`，不在 `pvf-core`。读取同一工作区内的 `stringtable.bin`，不要从别的 PVF 借用字符串表。

### 字符串表

```text
u32/int32 count                    // 当前实现要求非负
int32 offsets[count + 1]           // 小端；相对于文件偏移 4
... 原始字符串字节、可能的不透明区域 ...
字符串 i = bytes[4 + offsets[i] : 4 + offsets[i + 1]]
```

最小长度 8。`count <= (bytes.length - 8) / 4`；偏移不得小于索引区末尾 `(count + 1) * 4`，必须非递减且不超过 `bytes.length - 4`。允许空字符串、索引区后的间隙、最终偏移后的尾部。仅访问到的字符串必须能用所选编码严格解码。

追加字符串时，旧索引不重排；全部旧 offset 加上新增索引占用的字节数，保留旧字符串、索引后的不透明字节和原尾部，在旧字符串区末尾插入新字符串。查找已有字符串时保留首次匹配索引，无法解码的其他字符串跳过查找而保留原字节。没有追加时返回原字符串表副本。

### token 布局及显示

脚本以两字节 `B0 D0` 开头，后面每个 token 为 `u8 type + i32 value`，小端，总长度必须满足 `(length - 2) % 5 == 0`。`isScript` 只检查魔数，真正 decode/encode 才检查完整长度。

| type | 当前解释 | 文本投影 |
| ---: | --- | --- |
| 2 | 32 位有符号整数 | `400` |
| 4 | IEEE 754 float 原始位 | 有限值显示 `1.5f`、`-0.0f`；非有限值保留为 `@4(原始有符号整数)` |
| 5 | 字符串表索引，通常为标签 | 合法单行方括号标签显示 `[name]`；其他可解码字符串显示 `@5(索引)` |
| 7 | 字符串表索引 | 反引号字符串，例如 `` `名称` `` |
| 其他 | 不解释语义，保留类型和值 | `@9(12)` 等 |

投影以 `#PVF_File` 开头，标签换行，普通 token 用制表符分隔。这不是原二进制内的格式化文本。编译器忽略空白、`#` 和 `//` 行注释；不承诺保留投影中的注释、排版。字符串支持 `\\`、反斜杠加反引号、`\r`、`\n`、`\t`、`\0`，未知转义报错。

encode 比较**同一 token 序号**的投影词项；相同则复用原 type/value，所以不改动重编译保留重复字符串索引、未知 token 和 float 位模式。词项移动或改变后会按新内容解释，不能把“同序号相同词项保真”扩展成任意重排都保留原索引。新增字符串只能追加；`Compiled` 同时返回新脚本与新表，必须一起提交。未经解释的 `@type(value)` 只保存原始位，不证明该指令或链接在游戏中有效。

编译语法的实际边界由 `BinaryScriptCodec.lex`、`tokens`、`encode` 决定：

- 整数和值域使用 Java 有符号十进制 `int`；`@type(value)` 的 type 为 0–255。不是十六进制编辑语法。普通浮点词项要有小写 `f` 后缀，溢出到无穷也拒绝；NaN/无穷位模式用 `@4(...)` 保存。
- `@5(index)` / `@7(index)` 也会访问并严格解码字符串表；不能用这种写法绕过坏索引或不可解码字符串。其他 type 保持不透明，当前 codec 不解析 type 9 等可能涉及的跨表/游戏语义引用。
- 注释只在扫描到新词项的起点识别，`400 // note` 可用，`400//note` 会作为一个坏词项。`#PVF_File` 是投影惯例，不是必需的编译魔数；它按注释处理。
- 投影开头的 U+FEFF 不会被去除，也不属于这里的空白；带 UTF-8 BOM 的外部文本可能报首个词项无法编译。普通文本的 BOM 保留规则不能推导为二进制脚本投影也接受 BOM。
- 追加字符串会复制旧表、生成完整新表，首次查找还会遍历旧字符串；没有流式追加、索引压缩或字符串垃圾回收。大量表项/正文仍受 Java 数组及堆内存限制。

## 8. 拒绝条件、限制与排查顺序

| 现象/边界 | 先看什么 |
| --- | --- |
| `Unsupported PVF header` / 截断 | 比较前三种头的实际字节，不改魔数去迎合解析器 |
| `Invalid or unsupported directory size` | 目录必须正数、4 对齐、≤256 MiB、处于文件内；所有类型先做 `fileCount <= treeLength / 21` 的容量检查 |
| `Directory CRC32 mismatch` | 检查完整目录、fileCount 初值、UUID mask；不能跳过 CRC 当“兼容修复” |
| `Entry CRC32 mismatch` | 先确认类型初值、相对偏移/编号及补齐，再看正文；`open` 成功不排除该错误 |
| 路径错误、重复路径 | 检查 CP949、尾 NUL、规范化后的碰撞；不要改为宽松替换字符解码 |
| 条目越界或重叠 | 区分逻辑长度、补齐、Legacy 24 字节头；不假定目录顺序等于物理顺序 |
| `Entries above 2 GiB...` / 数组容量 | 目录解析接受的逻辑长度最多 `Integer.MAX_VALUE`；读取 ACT1 / UUID 时补齐数组也须放进 `int`，故其逻辑长度须 ≤`2147483644` 才能过该检查，且远未保证堆内存足够 |
| 源包变化 | 使用稳定副本重开；不要仅刷新 mtime 或改存储的 SHA-256 |
| token 或字符串表错误 | 确认使用同包表、正确正文编码、5 字节 token 对齐、索引范围 |
| ANI 不支持 | 见[二进制 ANI](../binary-ani.md)和实际 codec；其独立格式不等于 `B0 D0` token |

打开时记录文件标识、大小、mtime；原通道和当前路径都重新摘要，头与目录还单独逐字节复查。`verifyUnchanged()` 再做属性和两个摘要检查。普通读正文不是每次都做整包快照核对；长任务应管理 archive 生命周期并在提交前使用既有 writer 的检查。

IO 循环和部分大循环检查线程中断。共享 `FileChannel` 被中断可能关闭通道，所以 UI 工作不应直接对共用 archive 的任务调用 `Future.cancel(true)`；需要协作取消或独立短期通道。使用完必须 `close()`，首选 try-with-resources。

## 9. 可运行的证据入口

独立合成测试不需要外部游戏：

```powershell
.\gradlew.bat :pvf-core:test :pvf-workspace:test --console=plain
```

- [PvfCoreTest](../../pvf-core/src/test/java/studio/pvf/core/PvfCoreTest.java)：CRC 已知向量、错 CRC、畸形头/路径/偏移、零长度、目录和物理顺序、补齐/间隙/尾部、快照变化和禁止覆盖。
- [PvfCompatibilityTest](../../pvf-core/src/test/java/studio/pvf/core/PvfCompatibilityTest.java)：UUID 两种 mask、重复编号、编号初值；Legacy 奇数长度、预留目录和链接重定位。
- [StructureWriterTest](../../pvf-core/src/test/java/studio/pvf/core/StructureWriterTest.java)：三类容器结构变更、目录增长、空包、零长度新增和既有前缀路径。
- [BinaryScriptCodecTest](../../pvf-workspace/src/test/java/studio/pvf/workspace/BinaryScriptCodecTest.java)：重复索引、未知 token、float 位、追加字符串、无法编码及畸形输入。
- [verify_pvf.py](../../validation/verify_pvf.py)：独立 Python 读写后比对入口，三种容器均有分支；使用方式及本次实际执行结果见[CLI 页](cli-and-api.md)。

独立 Python 验证器并不是 Java reader 的所有拒绝规则的副本：它没有 Java 的 256 MiB 目录/1 MiB 路径/数组上限，也没有完整的路径分段验证及 CP949 再编码比较；它的重叠检查跳过零存储长度条目，而 Java 会拒绝落在已有正文内部的零长度条目。它适合验证输出内容与布局，不能仅凭 Python 能读就宣布 Java 应接受该包。新增负例要分别检查两边，见[维护矩阵](pvf-maintenance-checklist.md)。

这些测试不能代替新增格式的真实独立样本，也不能证明改过的资源能在某一章客户端加载。历史原生调用地址、样本数量见[原格式记录](../pvf-format.md)和[兼容记录](../pvf-compatibility.md)，只作为追溯线索。
