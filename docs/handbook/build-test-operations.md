# 构建、验证与运维接手

本页的命令默认在 **PVFStudio 仓库根目录**执行，不是在同级 DFLegacy。核对日期：2026-11-17；提交 `b47bb46e4e662cee316d959b64432e0f934f3da5`，根版本 `0.13.5`。运行前记录自己的实时 Git 状态；测试日志中的旧成功只属于当时提交、工具链和样本。

## 1. 当前可运行范围与阻塞

| 范围 | 当前源码事实 | 处理方式 |
| --- | --- | --- |
| core/workspace/cli/preview | 源码和 Gradle 子工程存在 | 可按下述默认构建检查；是否通过以本次输出为准 |
| 完整桌面/发行包 | `pvf-product/` 不存在，Git 有 57 项该目录跟踪删除 | 不能执行完整产品构建或声称已从当前源码发布 |
| `intellij-workbench/` | 只有忽略的 build/launcher 遗留，无跟踪源码、无当前 settings 引入 | 不作为替代产品工程，也不复制旧 JAR 掩盖缺失 |
| 可视化 MAP/DGN 编辑 | 只有[设计](../superpowers/specs/2026-10-26-map-dungeon-visual-editor-design.md)与[计划](../superpowers/plans/2026-10-26-map-dungeon-visual-editor.md)，无 `pvf-scene-edit` 模块 | 不将计划中的测试命令当当前任务 |
| 真实资源和客户端 | 不随仓库发布 | 输入路径、版本与 SHA-256 由本轮显式记录；缺失时完成合成测试并报告限制 |

上述删除是文档接手之前已有改动。本次未恢复，不运行 checkout/reset/clean。开始时先执行：

```powershell
Set-Location 'G:\Game\DNF_ACT1\PVFStudio' # 换机时改成实际仓库
Get-Location
git rev-parse HEAD
git status --short
git diff --stat
Get-Content settings.gradle.kts
Get-Content build.gradle.kts
Get-Command java, javac, python -ErrorAction SilentlyContinue
java -version
python --version
```

`git ls-files --deleted -- pvf-product` 可列出缺失清单。调查删除来源时用 `git diff -- pvf-product` / `git log -- pvf-product`；历史文件可只读查看，例如 `git show HEAD:pvf-product/build.gradle.kts`。实际恢复应保留现有工作，先明确恢复的提交与范围，不把本手册当恢复授权。

## 2. 工具链和默认构建

仓库 [Wrapper](../../gradle/wrapper/gradle-wrapper.properties) 固定 Gradle 9.5.0；优先使用 `gradlew.bat`，不要随意替换系统 Gradle。[根构建](../../build.gradle.kts) 给 Java 子工程配置 `release=17`、UTF-8、JUnit Platform；这表示输出字节码目标，不表示桌面产品可用任意 Java 17 构建。

本轮核心/CLI 检查使用 JDK 17.0.16 通过；历史桌面构建要求 JDK 21+，曾使用 JDK 25 验证。按本次构建范围选择实际安装的 JDK，将 `JAVA_HOME` 设为其根目录。首次 Wrapper/JUnit 依赖需要网络或已缓存内容；Python 脚本使用 3.11+（如 `hashlib.file_digest`）。默认构建不下载 IntelliJ SDK。

```powershell
# 仅在该目录确实存在时设置；不要原样复制占位路径。
$env:JAVA_HOME = 'C:\path\to\jdk'
& "$env:JAVA_HOME\bin\java.exe" -version
.\gradlew.bat --version
.\gradlew.bat check :pvf-cli:installDist --console=plain
if ($LASTEXITCODE -ne 0) { throw 'Gradle 检查失败，先读取日志。' }
python -B -m unittest discover -s validation -p 'test_*.py'
if ($LASTEXITCODE -ne 0) { throw '独立 Python 测试失败。' }
```

`check` 明确依赖四个默认模块的 check。CLI 安装输出在 `pvf-cli/build/install/pvf-studio/`，入口为 `bin/pvf-studio.bat`；运行至少需要 Java 17。命令示例见[CLI 与 API](cli-and-api.md)。

测试 XML 在各模块 `build/test-results/test/TEST-*.xml`，HTML 在 `build/reports/tests/test/`。必须核对实际测试数、失败/错误/跳过与任务结果。`UP-TO-DATE` / `FROM-CACHE` 应在报告中说明；若任务要求本轮重新执行测试，使用 `--rerun-tasks`，不要把旧 XML 的存在说成本轮新跑。

| 修改类型 | 首轮针对性命令 | 扩大范围的条件 |
| --- | --- | --- |
| 容器 reader/writer | `:pvf-core:test` | 影响草稿/CLI 时跑默认 check 与独立对照 |
| 草稿/编码/搜索 | `:pvf-workspace:test` | 输出改变时加入 core/CLI 与真实包验证 |
| 预览解析/渲染 | `:pvf-preview:test` | 加入受影响格式的真实资源探针；GUI 恢复后再跑面板冒烟 |
| CLI 参数 | `:pvf-cli:test :pvf-cli:installDist` | 用新安装入口核对 help 与隔离输入输出 |
| 产品 GUI/装配 | 当前阻塞 | 恢复产品源码后才执行第 5 节 |

## 3. 真实 PVF 的独立验证

[verify_pvf.py](../../validation/verify_pvf.py) 独立检查格式、目录/条目 CRC、内容及布局；[verify_structure.py](../../validation/verify_structure.py) 检查带结构变化的输出。仅以 Java reader 回读不够，因为 reader 和 writer 可能共享同一错误。

```powershell
# 只读比较两个已有文件；报告文件必须为新文件。
python -B validation/verify_pvf.py --input 'C:\Samples\original.pvf' `
  --output 'C:\Runs\edited.pvf' --changes 'C:\Runs\changes.json' `
  --report 'C:\Runs\verify-new.json'
```

无修改重建省略 `--changes`；修改清单路径/替换字节语义见[修改与写回](editing-and-writing.md)。所有输入输出必须是本轮实际文件，不要原样使用旧文档的 G 盘样本路径。

| 工具 | 前置与适用范围 | 输出/限制 |
| --- | --- | --- |
| [run_real_pvf.py](../../validation/run_real_pvf.py) | 已构建 CLI；ACT1 样本必须含脚本内指定的物品/列表路径，默认测试 GBK 修改 | 自动新建 `build/validation/<运行标识>/`；无修改、改物品名/注释、工作区跨进程恢复；不运行客户端 |
| [run_compatibility.py](../../validation/run_compatibility.py) | Windows `.bat` CLI 已安装；针对脚本现有 ACT1/LEGACY/UUID 样本假设 | 新建 `build/compatibility/<运行标识>/`；UUID 分支使用 Big5 与指定 token 形态，不是任意版本自动测试 |
| [StructureAudit.java](../../validation/StructureAudit.java) | core/workspace classes；指定 PVF 与新输出目录 | 新增/重命名/删除、重启、导出和结构计划；之后交给独立结构验证器 |
| [BinaryAniAudit.java](../../validation/BinaryAniAudit.java) | core/workspace classes；PVF、新输出目录、可选编码（默认 Big5） | 枚举经典 ANI 的投影与重编译；不证明每种效果在客户端正确显示 |

```powershell
python -B validation/run_real_pvf.py --input 'C:\Samples\act1.pvf' `
  --java "$env:JAVA_HOME\bin\java.exe"
python -B validation/run_compatibility.py 'C:\Samples\known-compatible.pvf'
```

可选 C# 宿主 [ServerReader.csproj](../../validation/server-reader/ServerReader.csproj) 需要 .NET 10 SDK，直接编入同级 DFLegacy 的 `src/DFLegacy.Protocol/PvfArchiveReader.cs`，不启动服务器。换目录布局时传 `DFLegacyRoot`：

```powershell
dotnet build validation/server-reader/ServerReader.csproj -c Release `
  -p:DFLegacyRoot='C:\Source\DFLegacy' -o build/validation-tools/server-reader
python -B validation/run_real_pvf.py --input 'C:\Samples\act1.pvf' `
  --java "$env:JAVA_HOME\bin\java.exe" `
  --server-reader build/validation-tools/server-reader/ServerReader.dll
```

这个 C# reader 接受文件不等于原生客户端接受 CRC。每次保留 `summary.json`、样本 SHA-256、替换清单、原包未变化结果及 stdout/退出码。

## 4. 真实资源预览探针

探针由 Java 源文件方式启动即可，先构建 classes/resources；将 `pvf-preview/build/resources/main` 放入 classpath，保证隐式装备 TSV 可读。输出目录须是不存在的新目录，父目录 `build` 由构建生成。

```powershell
.\gradlew.bat :pvf-core:classes :pvf-workspace:classes :pvf-preview:classes --console=plain
$previewCp = 'pvf-core/build/classes/java/main;pvf-workspace/build/classes/java/main;pvf-preview/build/classes/java/main;pvf-preview/build/resources/main'
& "$env:JAVA_HOME\bin\java.exe" '-Djava.awt.headless=true' -Xmx2g `
  -cp $previewCp validation/DungeonCompatibilityAudit.java `
  'C:\Samples\game86.pvf' 'build/dgn-audit-new' Big5
& "$env:JAVA_HOME\bin\java.exe" '-Djava.awt.headless=true' -Xmx2g `
  -cp $previewCp validation/PreviewProbe.java `
  'C:\Samples\act1.pvf' 'C:\Samples\ACT1\ImagePacks2' 'build/preview-new'
```

这些探针有版本/路径假设，执行前读文件开头、编码和代表样本列表。不能把 ACT1 的直接 GBK 解码探针用于 UUID 二进制脚本后宣称格式不支持。

每条 Gradle/Java 命令后单独检查 `$LASTEXITCODE`，失败就停止当前链路；PowerShell 默认不会因外部程序非零退出而自动中断整段脚本。`SceneProbe` 等旧探针还含 MS949 直接解码逻辑，不要把“ACT1”当作所有探针都统一使用 GBK 的保证。

| 探针 | 位置参数顺序 | 检查重点 |
| --- | --- | --- |
| [PreviewProbe](../../validation/PreviewProbe.java) | PVF，资源目录，新输出目录 | ACT1 ANI 遍历、代表帧/图标 |
| [SceneProbe](../../validation/SceneProbe.java) | PVF，资源目录，新输出目录 | ACT1 MAP/TIL、实体/图层/碰撞 |
| [ParticleProbe](../../validation/ParticleProbe.java)、[MultipartProbe](../../validation/MultipartProbe.java) | PVF，资源目录，新输出目录 | 粒子工厂、隐式多部件 |
| [CoordinateProbe](../../validation/CoordinateProbe.java) | PVF，资源目录，MAP 路径，新输出目录 | 指定地图坐标与渲染 |
| [MapRegressionProbe](../../validation/MapRegressionProbe.java) | PVF，资源目录，新输出目录 | 既定 ACT1 场景回归 |
| [DungeonRegressionProbe](../../validation/DungeonRegressionProbe.java) | PVF，新输出目录，可选资源目录 | ACT1 DGN 候选；有资源时绘门状态 |
| [DungeonCompatibilityAudit](../../validation/DungeonCompatibilityAudit.java) | PVF，新输出目录，可选编码 | workspace 解码后的多版本 DGN |
| [EntityCompatibilityAudit](../../validation/EntityCompatibilityAudit.java) | PVF，资源目录，新输出目录，可选 MAP 前缀 | Big5/86 放置、ACT 初始视觉，默认普鲁兹前缀 |
| [MapAlignmentAudit](../../validation/MapAlignmentAudit.java) | PVF，资源目录，新输出目录，MAP 前缀 | 固定 Big5 解码；地块偏移、平铺、相机与多个采样时间 |

输出图和报告须一起检查：解析成功不代表画面没遮挡，PNG 生成也不代表没有 warnings。需要客户端像素对照时使用记录过身份的客户端与相同场景，见[客户端预览证据](../client-preview-evidence.md)。[inspect_client_coordinates.py](../../validation/inspect_client_coordinates.py) 依赖 IDA 的 `ida_*`/`idc` 环境和具体二进制，不是普通 Python 脚本入口。

### 探针结果判定

以下是源码当前的退出/报告语义，不能只检查退出码或搜索 `PASS`：

| 探针 | 正常退出仍可能存在什么 | 本次必须核对 |
| --- | --- | --- |
| `PreviewProbe` / `SceneProbe` | 遍历中的解析失败被记入报告后继续 | `result.properties` 的 `parseFailures`、`parse-failures.txt`、目标样本及 warnings；SceneProbe 还要看实体问题 |
| `DungeonCompatibilityAudit` | `status=COMPLETED`，但 `unsupported>0`，或代表 DGN 一项也未命中 | `parsed/layouts/unsupported/selectedDungeons`、`parse-errors.txt`、`rooms.txt` 中解析到的 MAP 与门诊断 |
| `DungeonRegressionProbe` | 单个 DGN 异常记为 `ERROR` 后继续，无最终失败断言 | `audit.txt`、stdout 的 `failures/combinations/rendered` 和本次应覆盖的 DGN |
| `EntityCompatibilityAudit` | `status=COMPLETED` 可伴随零地图、问题实体或 warnings | `maps/visualEntities/entitiesWithIssues`、`scenes.txt`、`diagnostics.txt`，确认指定 MAP 前缀有命中 |
| `MapAlignmentAudit` | 错误前缀也能输出 `PASS maps=0`；普通 warnings 不导致失败 | `alignment-audit.txt` 的 `maps/basicTiles/seaFrameChecks`、目标路径和 diagnostics；不含海景的样本不能要求海景计数为正 |
| `BinaryAniAudit` | `status=PASS` 只表示已支持条目的字节往返 `mismatches=0`，允许 `unsupported>0` 甚至 `supported=0` | `supported/otherOrEmpty/unsupported/mismatches`、错误分类与本次明确要求支持的 ANI |

先列出任务预期命中的具体路径，再检查它们确实进入结果；保留已知不支持项而不是把它们删去。需要用这些探针作为自动验收门槛时，调用方必须对本次目标数量/失败集合另作断言。这里没有把报告型工具升级为全库测试。

## 5. 桌面产品恢复后的构建与发布链

**本节是源码恢复后的操作说明，当前缺失 `pvf-product` 时不可执行。** 恢复后先重新核对其 `build.gradle.kts`、`platform.lock.json`、`platform-roots.txt` 和资源描述符；下述固定依赖来自当前 tools 和历史产品约定，不是在线最新版推荐。

依赖包括 JDK 21+（项目历史用 JDK 25）、固定 Community 2025.2.6.3 SDK、无 JCEF 的 JBR 21.0.9-b1038.78、Python 3.11+、x64 MinGW-w64 `gcc.exe`/同目录 `windres.exe`；制作安装器还需 Inno Setup 6.3+。

[fetch_community.py](../../tools/fetch_community.py) 下载固定 SDK 并核对官方 SHA-256；[fetch_runtime.py](../../tools/fetch_runtime.py) 下载固定 JBR 并核对嵌入 SHA-512。[build-launcher.ps1](../../tools/build-launcher.ps1) 要求 `gcc -dumpmachine` 为 `x86_64-w64-mingw32`，生成带图标、manifest 和版本资源的 GUI EXE；只编出 EXE 并不包含产品 Java/平台库。

[build-release.ps1](../../tools/build-release.ps1) 的顺序为依赖准备 → 带 `withIntellij` 的 `check :pvf-product:productZip` → 读取产品位置及身份 → 可选 Inno 安装器 → SHA-256 清单。`-ZipOnly` 只省去安装器，仍然需要全部产品源码、平台和原生工具链。

注意 Gradle 的未限定 `check` 是任务选择器；产品模块被包含后会选中它的 `check`，不能把它等同于只按根项目依赖运行的 `:check`。恢复后修改 GUI 时可显式执行 `-PwithIntellij=true :pvf-product:test` 并查看产品 JUnit XML；根 `:check` 的依赖表只列四个默认模块。当前缺产品源码，不能用这条说明声称本次执行过产品单测。

```powershell
# 仅完整产品源码恢复后执行；输出使用独立的新目录。
powershell -NoProfile -ExecutionPolicy Bypass -File tools/build-release.ps1 -ZipOnly
# 可用 -IntellijLocalPath / -RuntimePath 复用已核对固定依赖。
# 需要安装器时省略 -ZipOnly，可用 -IsccPath 指定 ISCC.exe。
```

输出以 `pvf-product/build/product-location.txt` 为准，默认产品在 `pvf-product/build/product/PVFStudio-<版本>/`，包在 `pvf-product/build/distributions/`。产品应同时包含 `PVFStudio.exe` 和 `app/`；用户不能只移动 EXE。版本来自根 Gradle，发行脚本要求 `major.minor.patch`。

脚本会拒绝游戏 PVF 混入产品，也拒绝旧式 `app/runtime`、`app/plugins` 等遗留宿主目录。`-StandaloneDirectory` 是定制装配输出，不是用于覆盖已运行安装目录的升级方式。发行前重新核对文件属性、产品身份、ZIP 内容/CRC、摘要和实际启动；打包成功与线上发布是两步，本页没有执行发布。

### 产品身份与实际 GUI 冒烟

[check_product.py](../../tools/check_product.py) 必须拿到**已装配的完整产品目录**。不传资源仅 headless 身份检查；传 `--archive` 会启动真实 GUI 冒烟，可能编辑隔离草稿、导出和恢复，不是纯读取原包头。

```powershell
python -B tools/check_product.py --product 'C:\Runs\PVFStudio-0.13.5'
python -B tools/check_product.py --product 'C:\Runs\PVFStudio-0.13.5' `
  --archive 'C:\Samples\act1.pvf' --npk 'C:\Samples\ACT1\ImagePacks2'
```

输出为新 `build/product-checks/<运行标识>/`，包含隔离配置/系统/日志目录、check/smoke 日志及 `smoke-results`。本工具调用产品自带 JBR 和 `PvfStudioMain`，不能用系统 JDK 启动成功替代随包运行时验收。

`--progress-only` 单测加载；`--binary-ani` 用 86 经典 ANI；`--map-files`、`--dungeon-86`、`--entities-86`、`--dungeon-100` 要求相应版本的 PVF/资源，并且这些专用模式互斥。阅读脚本参数检查和历史 smoke 指定路径后再选择样本，不要用全部 flags 一次覆盖所有功能。

## 6. 用户数据、日志与现场恢复

历史产品数据位于 `%USERPROFILE%\.pvf-studio\`：`workspaces` 为草稿/会话/资源关联，`platform/product` 为平台配置/缓存/日志。遇到启动或打开问题先保存日志和目录身份，不能通过删除整个用户目录抹掉草稿。

| 现象 | 先检查 | 避免的误判 |
| --- | --- | --- |
| Workspace already open | 持锁进程、实际工作区目录与规范源路径 | 删锁文件不等于释放 OS 文件锁 |
| different source archive | 源 SHA-256 与 `workspace.properties` | 相同文件名不代表同一输入，不能手改摘要 |
| draft checksum mismatch | 受损 blob、磁盘/复制情况、备份 | 不把损坏 blob 按普通文本转存后继续发布 |
| IMG 找不到/重复/已变化 | 同版本资源根、重复补丁、重新索引 | 不是先改 ANI 路径“修复”环境问题 |
| 导出失败 | 源变化、备份目录权限、原子替换支持、目标被外部修改 | 备份可能已成功保留，先记录错误给出的路径 |
| GUI 构建缺模块 | Git 删除与产品构建文件 | 不把 intellij-workbench 旧输出复制成新构建 |

客户端隔离脚本 [client_sandbox.py](../../validation/client_sandbox.py)、[prepare_client_cases.py](../../validation/prepare_client_cases.py) 含历史路径、进程/端口及场景假设；前者默认原服务 PID 为历史值。先阅读[隔离说明](../client-isolation-notes.md)，确认本轮允许的客户端/服务端副本与端口，再按当前环境调整调用。它们不属于默认单元测试，不应对真实存档/账号配置直接运行。

## 7. 验证记录与交接格式

首轮文档维护核对了源码、Gradle 配置、脚本参数和既有删除；没有恢复产品、启动 UI、运行真实资源探针、改真实 PVF 或发布。首轮使用 JDK `ms-17.0.16`、Python 3.12 统一执行了下列检查；下表保留为历史记录，同日后续复核另记在下方：

| 2026-11-17 实际命令 | 结果与范围 |
| --- | --- |
| `.\gradlew.bat :pvf-core:test :pvf-workspace:test :pvf-cli:installDist --console=plain` | 退出 0，12 个 task executed；core/workspace 本轮实际测试，生成 CLI 安装目录 |
| `.\gradlew.bat check --console=plain` | 退出 0，3 个 task executed、10 个 UP-TO-DATE；补跑 preview，未重复 core/workspace |
| `python -B -m unittest discover -s validation -p 'test_*.py'` | 退出 0，14 项通过 |
| 安装后的 CLI `--help` / 未知命令 `unknown` | 分别退出 0 / 2，帮助显示版本 0.13.5 |
| [CLI/API 页](cli-and-api.md)的四段 Java 示例 `javac --release 17` 编译 | 编译通过，生成物在 `build/handbook-code-check/`；未使用真实资源执行这些示例 |

JUnit XML 位于各模块 `build/test-results/test/`：core 33 项/3 个 suite，workspace 24 项/5 个 suite，preview 98 项/12 个 suite，合计 **155 项，失败/错误/跳过均为 0**。CLI `test` 为 `NO-SOURCE`，不能额外计作测试通过。上述终端输出未单独保存日志文件；XML 是本次本机生成的测试证据，不能伪填不存在的日志路径，也不随 Git 提交生成目录。此结果只验证保留的库和 CLI，不验证缺失的桌面源码或历史发行包。

历史 [开发验证](../development-validation.md)、[客户端验证](../client-validation-2026-10-24.md)、[兼容说明](../pvf-compatibility.md)、[CHANGELOG](../../CHANGELOG.md) 包含 0.1.x–0.13.5 的不同测试数量与样本，不可求和或统一视为当前全部通过。特别是 0.1.0 旧 reader 缺少原生 CRC 校验，其成功不能证明客户端兼容；100 级读取/预览记录也不能证明结构导出或游戏加载。

### 同日交接复核

2026-11-17 以相同源码提交、JDK `ms-17.0.16`、Python 3.12.10 重新执行，日志根为忽略目录 `build/handbook-reaudit-39aed34af299462c8532f73c6cbc4bd1/`：

| 实际命令/操作 | 本轮结果与证据 |
| --- | --- |
| `.\gradlew.bat :pvf-core:test :pvf-workspace:test :pvf-cli:installDist --rerun-tasks --console=plain` | 退出 0，12 个 task executed；`gradle.log`；core 33、workspace 24 项，失败/错误/跳过均为 0 |
| `.\gradlew.bat :pvf-preview:test --rerun-tasks --console=plain` | 退出 0，4 个 task executed；`preview-gradle.log`；98 项，失败/错误/跳过均为 0 |
| `python -B -m unittest discover -s validation -p 'test_*.py'` | 退出 0，14 项通过；`python-unittest.log` |
| 新安装 CLI 的 `--help` / `unknown` | 退出 0 / 2，版本 0.13.5；`cli-help.log` / `cli-unknown.log` |
| 隔离 `HandbookProbe.java` 编译及运行 | 20 项合成断言通过；`probe.log`；覆盖原始坏条目、字符串表缓存、提交后清理异常、空目录和 revert 等当前行为 |
| 合成 ACT1 无修改导出后独立 `verify_pvf.py` | 4 条目、`byte_exact=true`，`synthetic/noop-report.json` |

三模块共 155 项 JUnit 为此次强制重跑结果，不是引用首轮缓存。合成探针验证的是当前限制和行为，有些 `PASS` 表示成功复现已知缺口，并不表示缺口已修复；复现材料在上述本地忽略目录，不是默认回归套件或随 clone 提供的资源。产品/UI、外部真实资源、客户端加载和发布仍未执行；57 项既有产品删除保持原状。

交接时填写：

```text
源码提交/已有改动：
涉及模块/样本格式：
JDK、Gradle、Python、可选原生工具链：
实际命令/退出码/日志路径：
实际测试数与失败/跳过、缓存或本轮执行：
PVF/资源/客户端身份与摘要：
生成产物和独立验证报告：
本轮未验证项及缺失前置：
用户数据/进程/原包是否保持原状：
下一步一个具体动作：
```
