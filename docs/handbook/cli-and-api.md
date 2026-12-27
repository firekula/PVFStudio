# CLI、Java API 与可执行验收

核对日期：2026-11-17；源码基线 `b47bb46e4e662cee316d959b64432e0f934f3da5`；根构建版本 `0.13.5`。命令行实现唯一入口是 [Main.java](../../pvf-cli/src/main/java/studio/pvf/cli/Main.java)。本文所有 shell 命令默认在 PVFStudio 仓库根执行。格式和写回原理分别见[解析](pvf-format-and-parser.md)、[编辑写回](editing-and-writing.md)。

## 1. 先建立可运行的 CLI

```powershell
Get-Location
git rev-parse HEAD
git status --short
java -version
$env:JAVA_HOME
.\gradlew.bat --version
.\gradlew.bat check :pvf-cli:installDist --console=plain
$cli = Join-Path (Get-Location) 'pvf-cli\build\install\pvf-studio\bin\pvf-studio.bat'
& $cli --help
```

当前 [wrapper](../../gradle/wrapper/gradle-wrapper.properties)使用 Gradle 9.5.0，[Java 编译配置](../../build.gradle.kts)为 release 17。设置 `JAVA_HOME` 时使用本机实际 JDK，不能照抄别人的盘符。首次构建可能需下载 Gradle/Maven 依赖，失败时保留实际错误，不能把下载失败表述为测试失败。

当前 [settings.gradle.kts](../../settings.gradle.kts) 默认含 `pvf-core`、`pvf-workspace`、`pvf-cli`、`pvf-preview`、`pvf-scene-edit`；`check` 检查这五个默认模块，**不是桌面产品构建或 UI 测试**。验证桌面时另行添加 `-PwithIntellij=true`，配置本地 SDK/JBR 后执行 `:pvf-product:test` 或 `:pvf-product:verifyProduct`，见[房间编辑和动画预览](room-and-animation-editing.md)。当前工作树含完整 `pvf-product` 源码。

CLI 标准输出/错误输出用 UTF-8。若终端显示乱码，先检查捕获/显示编码，不要因此改 PVF 编码。`build/install` 是本地生成物；换机先构建。

## 2. 所有实际参数

参数为位置参数，命令区分大小写；没有隐式 `--force`、编码探测、批量解包、结构编辑子命令或格式转换开关。

| 命令 | 参数 | 行为 |
| --- | --- | --- |
| 无参数、`help`、`--help` | 无必填参数 | 输出帮助；版本取 CLI jar manifest，类目录直接运行可能显示 `development` |
| `info` | `<archive>` | 输出 `source`、`bytes`、`entries`、`format`、`sha256`、`open_ms` |
| `list` | `<archive> [path-filter]` | 每行 `逻辑长度<TAB>规范路径`，按目录顺序；filter 转小写后做包含匹配，不是正则或 glob，不自动将反斜杠改成 `/` |
| `extract` | `<archive> <virtual-path> <new-file>` | 写解密后的逻辑正文，无容器补齐；目标 `CREATE_NEW`，父目录须存在 |
| `cat` | `<archive> <virtual-path> [charset=GBK]` | 已支持 ANI 投影→`B0 D0` 投影→严格文本解码；B0 D0 用同包 `stringtable.bin` |
| `export` | `<archive> <new.pvf> [--replace <virtual-path> <local-file>]...` | 无替换时保真重建；替换文件按原始字节读入；只可替换已存在路径 |
| `stage` | `<archive> <workspace-dir> <virtual-path> <local-file>` | 存已有条目的原始字节草稿，输出 `staged=脏路径数` |
| `stage-text` | `<archive> <workspace-dir> <virtual-path> <utf8-file> [charset=GBK]` | 输入文件始终 UTF-8；最后一个 charset 是 PVF 正文/字符串表编码，按条目原表示编译 |
| `status` | `<archive> <workspace-dir>` | 输出脏路径及 `changed=数量`；打开不存在的工作区也会创建其目录/锁，不是纯粹文件只读操作 |
| `revert` | `<archive> <workspace-dir> <virtual-path>` | 撤销仍存在条目的正文到源；新增条目会删除；不撤销改名，已删除路径会报找不到；不清理新增字符串表项 |
| `workspace-export` | `<archive> <workspace-dir> <new.pvf>` | 导出草稿与结构快照，输出目标和剩余脏路径数；导出不清草稿 |

`export` 的 `--replace` 每次占三个参数，可重复多次；同一规范路径重复指定报参数错误。`export changed=` 是提交的替换 map 大小，即使其中内容与源相同被 writer 当 no-op，也可能显示 1；它不是最终字节差异计数。

工作区的 `changed=` 来自 `dirtyPaths().size()`：改名可占旧、新两条路径；只创建空目录也可能为 0。它不能代替完整结构计划或逐字节差异报告。`stage` / `stage-text` 在打开工作区之后才读输入文件/解释部分参数，因此输入错误也可能留下新工作区的目录、锁文件和初始 manifest。

正常/帮助返回 0；捕获的 `IllegalArgumentException`（未知命令、参数个数、未知编码等）返回 2；捕获的 `IOException`（坏包、找不到条目、不能写目标、校验失败等）返回 3。其他未捕获运行时错误不保证落入 2/3。每一步检查 `$LASTEXITCODE`，不要只看最后一句输出。

## 3. 查看与字节替换，使用全新的输出目录

下面 `$pvf` 和 `$entry` 是占位示例，先换成自己持有且已确认的源包、真实条目。不要把旧文档中的外部 `G:\...\Script.pvf` 当成 clone 附带文件。

```powershell
$pvf = 'C:\PvfSamples\Script.pvf'        # 替换为实际源文件
$entry = 'example/item.stk'               # 先通过 list 确认
$run = Join-Path (Get-Location) ('build\manual-' + [Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $run | Out-Null

& $cli info $pvf
& $cli list $pvf 'example/'
& $cli cat $pvf $entry GBK                # UUID/Legacy 按实际改 Big5/MS949
& $cli extract $pvf $entry (Join-Path $run 'original.bin')
& $cli export $pvf (Join-Path $run 'roundtrip.pvf')

# 先独立准备 replacement.bin：它必须是目标条目需要的原始逻辑正文。
# 二进制脚本的文本投影不能直接作为该文件，应改用下一节 stage-text。
& $cli export $pvf (Join-Path $run 'edited.pvf') `
  --replace $entry (Join-Path $run 'replacement.bin')
```

`info open_ms` 包括两次完整 SHA-256 和一致性检查，不是单纯目录解析速度。`info` / `list` 不会验证所有条目正文 CRC。`extract` 和 `cat` 会校验所读取条目的适用 CRC。所有导出到新目标，不覆盖源文件或已有输出。

`cat` 不是通用二进制十六进制查看命令：不支持的 ANI 或不能严格解码的数据会失败，也可能有二进制偶然可按字符集解码；不能仅凭输出能显示就认定该条目可按普通文本编辑。

`extract` 先完整读取并检查条目，再直接 `Files.write(..., CREATE_NEW)`，没有导出器的临时文件、`force`、回读或失败清理。源 CRC 失败时尚未创建目标，但磁盘写入中途失败可能留下部分目标；检查后另选新文件名，不要因为 `CREATE_NEW` 就把它当作原子提取。

## 4. 文本或二进制脚本的持久草稿

由正确 `cat`/API 解码结果制作 UTF-8 的 `edit.utf8.txt`，保持需要的换行、token 与转义；文件编码转换由你使用的编辑器完成。

`B0 D0` 投影保存为 UTF-8 **无 BOM**。不要假定当前 shell 的 `>` 会原样保存 CLI 的 UTF-8 输出；例如终端重定向可能再次编码文本。`stage-text` 只按 UTF-8 读取，不探测 UTF-16 或剥离 BOM；普通文本则按所选正文编码保留能往返的 BOM/换行。词项语法与失败定位见[格式页](pvf-format-and-parser.md)。

```powershell
$work = Join-Path $run 'workspace'
$textFile = Join-Path $run 'edit.utf8.txt'  # 已准备好的 UTF-8 投影/文本
& $cli stage-text $pvf $work $entry $textFile Big5
& $cli status $pvf $work
& $cli workspace-export $pvf $work (Join-Path $run 'workspace-edited.pvf')

# 命令之间已关闭并重新打开工作区，可检查持久草稿是否恢复。
& $cli status $pvf $work
# 确实要撤销该正文时才执行：
# & $cli revert $pvf $work $entry
```

最后一个 `Big5` 仅是例子，应与实际条目匹配。`stage` 不转码；`stage-text` 才将 UTF-8 输入解释为文字并编译到指定编码/二进制表示。两者均要求已有工作区路径项；CLI 没有 create/rename/delete 命令，这些使用下方 Java API。

重新打开工作区时原包摘要不符、blob 损坏或锁被占用会拒绝。长生命周期 API 会话的单次 `stageBytes` 不会重新哈希整个源包，最终由导出前后 `verifyUnchanged` 把关。不要删其他进程正在使用的锁或修改基准摘要以绕过检查。对于新字符串，检查 `status` 中的 `stringtable.bin`；脚本与表要在同一导出中使用。提交后清理报错可能仍已保存新草稿，恢复判断见[写回失败边界](editing-and-writing.md)。

## 5. Java API：最小可编译字节导出器

核心只需 `pvf-core` 类目录。把下面程序保存在新建测试目录的 `BytesExport.java`，输入/输出由参数提供；没有硬编码游戏资源位置。

```java
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import studio.pvf.core.PvfArchive;
import studio.pvf.core.PvfWriter;

public final class BytesExport {
    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            throw new IllegalArgumentException(
                "BytesExport <source.pvf> <virtual-path> <replacement.bin> <new-output.pvf>");
        }
        try (PvfArchive archive = PvfArchive.open(Path.of(args[0]))) {
            String path = archive.entry(args[1]).path();
            byte[] before = archive.readBytes(path); // 读取并核验原条目
            byte[] after = Files.readAllBytes(Path.of(args[2]));
            System.out.println(archive.format() + " " + archive.sha256());
            System.out.println(path + ": " + before.length + " -> " + after.length);
            PvfWriter.export(archive, Map.of(path, after), Path.of(args[3]));
        }
    }
}
```

```powershell
.\gradlew.bat :pvf-core:classes --console=plain
$core = Join-Path (Get-Location) 'pvf-core\build\classes\java\main'
# $run 来自前面新建目录；先把 BytesExport.java 放到该目录。
& "$env:JAVA_HOME\bin\javac.exe" -encoding UTF-8 --release 17 -cp $core -d $run (Join-Path $run 'BytesExport.java')
& "$env:JAVA_HOME\bin\java.exe" -cp "$run;$core" BytesExport `
  $pvf $entry (Join-Path $run 'replacement.bin') (Join-Path $run 'api-edited.pvf')
```

Java 项目中使用 Gradle `implementation(project(":pvf-core"))`；需要工作区/编解码器时改用 `implementation(project(":pvf-workspace"))`，它通过 `api` 暴露 core。不要直接调用包内 `PvfIo`、`StructureWriter` 或把 `PvfEntry` 从另一 archive 传来。

## 6. Java API：文本编译与结构修改

以下是可嵌入 `main` 的调用片段；变量必须由你自己的参数/配置给出，不是可以独立编译的完整类。

```java
// source、workspaceDir、output、utf8File 是 Path；virtualPath 是真实已有路径。
var charset = java.nio.charset.Charset.forName("Big5");
try (var workspace = studio.pvf.workspace.PvfWorkspace.open(source, workspaceDir)) {
    String before = workspace.readText(virtualPath, charset);
    String edited = java.nio.file.Files.readString(utf8File,
        java.nio.charset.StandardCharsets.UTF_8);
    workspace.stageText(virtualPath, edited, charset);
    System.out.println(workspace.dirtyPaths());
    workspace.export(output); // output 必须尚不存在
}
```

工作区自动以当前草稿字符串表编译 `B0 D0` 并一起持久化，通常优于直接调用 codec。如果确需在内存直接编译，必须同时写回返回的两个数组：

```java
// archive 是已打开的 PvfArchive，path 为 B0 D0 条目，edited 是编辑后投影。
var table = new studio.pvf.workspace.BinaryScriptCodec.StringTable(
    archive.readBytes("stringtable.bin"), charset);
byte[] original = archive.readBytes(path);
var compiled = studio.pvf.workspace.BinaryScriptCodec.encode(edited, original, table);
studio.pvf.core.PvfWriter.export(archive, java.util.Map.of(
    path, compiled.script(), "stringtable.bin", compiled.stringTable()), output);
```

路径结构变动用工作区 API；代码只修改虚拟文件集合，不改脚本中的引用：

```java
try (var workspace = studio.pvf.workspace.PvfWorkspace.open(source, workspaceDir)) {
    workspace.createDirectory("newfolder");
    workspace.createTextFile("newfolder/new.etc", charset);
    workspace.stageText("newfolder/new.etc", "#PVF_File\n[name]\n`example`\n", charset);
    workspace.rename(existingPath, "renamed/item.etc");
    // 确定要从输出中移除时才调用 workspace.delete(pathToRemove)。
    workspace.export(output);
}
```

名字冲突会报错，不能静默覆盖。对同一新路径重复运行这段示例会失败；每次使用新工作区或按当前状态调整操作。空目录不进入最终 PVF；新脚本不会自动登记进游戏 LST。底层 `exportStructure` 的完整 origins 语义见[写回页](editing-and-writing.md)。

其他常用 public API 的语义：

| API | 返回/约束 |
| --- | --- |
| `archive.entries()` / `entry(path)` | 目录顺序的不可变条目列表 / 规范化路径查找；`PvfEntry` 绑定产生它的 archive，不能混用其他实例的 entry |
| `archive.readBytes(entry)` / `verifyUnchanged()` | 前者校验该条目的适用 CRC 并返回逻辑正文；后者验证源文件属性和两次整包摘要，不替代逐条目 CRC |
| `workspace.paths()` / `folders()` | 当前虚拟文件路径 / 显式创建的空目录等工作区目录集合；结果是副本，不是供调用者原地修改的内部索引 |
| `workspace.readOriginalBytes(path)` / `readOriginalText(path, charset)` | 通过当前路径追溯源身份，改名后仍可读原件；新文件返回空原字节，已删除文件没有可查询的当前路径；原脚本使用源字符串表 |
| `workspace.archive()` | 借用工作区拥有的只读 archive；不要提前关闭，否则后续工作区读写失败 |
| `PvfBackupExport.export(workspace, output)` | 单独的备份与已有导出更新 API；返回备份路径，CLI 没有对应命令 |

若任务确需版本备份，可把上述 `workspace.export(output)` 改为以下调用；它会写备份并可能替换已有输出，应按任务明确选择，不与“全新输出”示例同时执行：

```java
var result = studio.pvf.workspace.PvfBackupExport.export(workspace, output);
System.out.println("output=" + result.output());
System.out.println("backup=" + result.backup());
```

没有持有 workspace 锁的整个导出期间，另一个线程仍可编辑草稿；导出使用其开始时的快照。调用者必须让 workspace 保持打开至导出返回，避免在后台导出中 `close()`。原始字节 API 不验证游戏语义，也不会同步 LST、正文路径引用或共享字符串索引。

## 7. 离线验收入口及前置条件

### 合成测试

```powershell
.\gradlew.bat check :pvf-cli:installDist --console=plain
python -B -m unittest discover -s validation -p 'test_*.py'
```

JUnit XML 位于各模块 `build/test-results/test/`，HTML 位于 `build/reports/tests/test/`。`UP-TO-DATE` / `FROM-CACHE` 说明这次未重新执行该任务，不能报成新跑了一遍；需要验证当前测试执行本身时对相关测试使用 `--rerun-tasks`。`pvf-cli` 当前没有独立测试源文件，`NO-SOURCE` 不等于 CLI 行为全覆盖，至少实际运行帮助及参数错误分支。

### 普通回写独立校验

需要已准备的源/输出；脚本只读这两个包，报告要求新路径：

```powershell
python -B validation/verify_pvf.py --input $pvf `
  --output (Join-Path $run 'roundtrip.pvf') `
  --report (Join-Path $run 'roundtrip-report.json')
```

省略 `--changes` 意味着预期整包逐字节相同。修改包增加 `--changes changes.json`；JSON 是 `{"example/item.stk":"replacement.bin"}` 形式的**原始期望正文**映射，相对替换文件路径按 JSON 所在目录解析。B0 D0 新字符串要同时给脚本和字符串表期望字节，不能把 UTF-8 投影作为二进制期望值。独立算法在 [verify_pvf.py](../../validation/verify_pvf.py)，当前覆盖 ACT1/UUID/Legacy，但它一次读整包到内存，需预留源包、输出包和中间对象空间。

### 结构回写独立校验

[StructureAudit.java](../../validation/StructureAudit.java)选择源包前两个小于 1 MiB 的条目，执行改名、删除、新建、关闭重开和导出。它要求至少两个可选条目、测试路径不冲突，且输出目录必须不存在；它不是任意 PVF 都能成功的通用修复命令。

```powershell
.\gradlew.bat :pvf-core:classes :pvf-workspace:classes --console=plain
$audit = Join-Path $run 'structure-audit' # 不要预先创建这一层
& "$env:JAVA_HOME\bin\java.exe" -Xmx2g `
  -cp 'pvf-core/build/classes/java/main;pvf-workspace/build/classes/java/main' `
  validation/StructureAudit.java $pvf $audit
python -B validation/verify_structure.py --input $pvf `
  --output (Join-Path $audit 'edited.pvf') --plan (Join-Path $audit 'plan.json') `
  --report (Join-Path $audit 'independent.json')
```

`verify_structure.py --plan` 使用 `rename`（旧→新）、`remove`（旧路径数组）、`add`（新路径→原始正文文件）字段，相对文件按 plan 目录解析。该脚本用于这些结构变化的预期，不是任意存续正文修改的通用计划格式；不要用 `add` 同名覆盖存续条目来绕过这一限制。它在跳过已删条目之前先读其原正文，能发现 Java 结构 writer 不读取的已删源正文 CRC 错误。源码：[verify_structure.py](../../validation/verify_structure.py)。现有 Python 单元测试主要覆盖普通 ACT1 写回和客户端沙箱，不等于 UUID/Legacy/结构校验器各分支已有独立负例，详见[维护矩阵](pvf-maintenance-checklist.md)。

### 真实样本兼容回归

```powershell
python -B validation/run_compatibility.py $pvf
```

[run_compatibility.py](../../validation/run_compatibility.py)生成新的 `build/compatibility/<时间-随机标识>/`，做全量读取、无修改回写、草稿重开、编辑导出和独立比较。它有样本假设：ACT1 需要 `creature/script/creature.lst`，Legacy 需要 `character/character.lst`，UUID 需要有字符串 token 和整数 token 的 `B0 D0` `.equ` 及 Big5 字符串表。缺少这些条目时先判断夹具不适配，不能直接宣布容器格式不支持。

有外部客户端/PVF 才能执行上述真实资源步骤，本轮未执行。历史结果在[开发验证](../development-validation.md)、[兼容记录](../pvf-compatibility.md)、[客户端记录](../client-validation-2026-10-24.md)；其中本机 `build/` 报告和外部截图不是 Git 附带承诺。当前源码存在的验证工具也不意味着指定外部资产存在。

## 8. 本次实际验证记录

2026-11-17 在本页记录的源码基线上执行，Java 使用本机 `ms-17.0.16`，Python 为本机 Python 3.12。以下是本次实际结果，不沿用历史版本的测试数量：

| 命令/检查 | 本次结果 |
| --- | --- |
| `.\gradlew.bat :pvf-core:test :pvf-workspace:test :pvf-cli:installDist --console=plain` | 退出 0；12 个任务实际执行，core/workspace 测试本轮运行 |
| `.\gradlew.bat check --console=plain` | 退出 0；3 个任务执行、10 个 UP-TO-DATE；新增执行 preview 测试，未重复 core/workspace |
| JUnit XML 汇总 | core 33 项/3 套，workspace 24 项/5 套，preview 98 项/12 套，共 155 项；失败、错误、跳过均为 0 |
| CLI 测试任务 | `NO-SOURCE`，没有独立 CLI JUnit 测试，不能把它计为有用例执行 |
| `python -B -m unittest discover -s validation -p 'test_*.py'` | 退出 0；14 项通过 |
| 安装后的 `pvf-studio.bat --help` | 退出 0；版本 0.13.5；帮助参数与本页表格一致 |
| 安装后的 `pvf-studio.bat unknown` | 退出 2；`Invalid argument: Unknown command: unknown` |
| 本页 4 段 Java 示例 | 完整类直接编译，其余片段补方法参数包装；`javac -encoding UTF-8 --release 17` 退出 0，仅编译，没有读取真实资源 |
| 本专题三页相对文件链接 | 57 个引用实际存在，0 个断链 |

XML 证据在本机各模块 `build/test-results/test/TEST-*.xml`；示例编译产物在本机 `build/handbook-code-check/`。终端输出未另存日志文件。这些是本地生成物，不是 Git 附带依赖。真实 PVF 导出、实际客户端加载、IntelliJ 产品构建及 UI 操作本轮均未执行；接手前已有的 `pvf-product/` 跟踪删除未恢复或修改。

### 同日独立复审补充

本次重新执行 `.\gradlew.bat :pvf-core:test :pvf-workspace:test :pvf-cli:installDist --rerun-tasks --console=plain`，退出 0，12 个任务实际执行；core 33 项、workspace 24 项合计 57 项，失败/错误/跳过均为 0。没有重新执行 preview。Python 上述 unittest 14 项通过；安装后帮助退出 0、未知命令退出 2。

另在全新隔离目录生成并运行合成 `HandbookProbe.java`，20 个断言通过，覆盖源坏 CRC 的不同 writer 路径、Legacy 零链接、短 UUID、字符串表缓存、空目录与撤销语义、提交后 blob 清理失败和投影 BOM；这些是**现状描述探针，不是修复，也尚未纳入仓库回归套件**。合成 ACT1 无修改输出另经 `verify_pvf.py` 校验，4 个条目、整包字节一致。

本机日志目录为 `build/handbook-reaudit-39aed34af299462c8532f73c6cbc4bd1/`：`gradle.log`、`python-unittest.log`、`cli-help.log`、`cli-unknown.log`、`probe.log`、`synthetic/noop-report.json`。`doc-check.json` 另记录四页90个相对链接均存在、7段Java示例（片段补参数包装）编译通过、生产源码无改动、57个既有删除保持。示例编译不代表其中每种资源操作已经运行。

工具链仍为 `ms-17.0.16` / Python 3.12.10。这些 ignored 产物不会随 clone 提供；不依赖其存在的复现步骤、源码定位和应补回归用例见[维护检查表](pvf-maintenance-checklist.md)。未读取或写回真实游戏 PVF，未做游戏加载及 GUI 验收。
