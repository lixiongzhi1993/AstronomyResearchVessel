# SpaceTraveler 并行开发包（{{DATE}}）

- 条目：**{{FILE_COUNT}}** 个文件 / 解开后约 **{{TOTAL_MB}} MB**
- 包内布局：解压得到**一个仓库目录** `SpaceTraveler/`（里面有 `DEVPACK-README.md`（本文）、
  `DEVPACK-MANIFEST.txt`（逐文件清单）、以及全部源码 / 文档 / skill / rule）
- **不含**：PICO 模拟器运行时、AVD、Android SDK、Android Studio、Gradle 缓存、`local.properties`、任何 API key。
  这些东西新机器**必须自己装**，步骤见 §2 的「环境构建提示词」。

## 0. 解压（先看这条，否则可能解不全）

```powershell
# 解到**短路径**：不要 `D:\projects\2026\tools\vr\...` 这种深目录
tar.exe -x -f SpaceTraveler-devpack-{{DATE}}.zip -C D:\
# 结果：D:\SpaceTraveler\
```

两个理由，都是实测过的：

1. 官方 CLI 语料（`docs/pico-cli-corpus/.../documentation/`）里有 200+ 字符的文件名。
   加上解压目录的绝对路径后很容易越过 Windows 默认的 **MAX_PATH = 260**。
   本包已把包内前缀压到最短（`SpaceTraveler/`），最长相对路径 249 字符 ——
   **解压到 `D:\` 这种一级目录是安全的，解到深目录不保证**。
2. 用 PowerShell 的 `Expand-Archive` 也不保证长路径；`tar.exe`（Windows 自带）与 7-Zip 可以。

解完先核对：`SpaceTraveler\DEVPACK-MANIFEST.txt` 里的条目数应与 `SpaceTraveler\` 下实际文件数接近
（差的是 `.git` 内部文件与空目录）。

> 与 [`docs/handover/portable-dev-environment.md`](docs/handover/portable-dev-environment.md) 的区别：
> 那份是**整包搬机**包（19 GB，含模拟器 + AVD，拷过去直接开机）；
> 本包是**并行开发**包（小，只带源码 / 文档 / skill / rule / 平台知识），新机器自己装工具链。
> 两份不要混用：本包**没有** `docs/emulator/pico-sdk`、`docs/emulator/avd`。

---

## 1. 包里有什么

| 内容 | 路径 | 为什么带 |
| --- | --- | --- |
| 应用源码与资源 | `SpaceTraveler/app/` | 主工程（含 `assets/` 里的 GLB / 贴图 / 星表，缺一个都构建不出同样的包） |
| 空间资产模块 | `SpaceTraveler/editor-asset/` | `:app` 的 `debugImplementation`；它的 `res3d/` 由 `spatialbundle.exe` 打成 bundle |
| 构建脚本 | `gradlew*`、`build.gradle.kts`、`settings.gradle.kts`、`gradle/` | 版本全部锁在 `gradle/libs.versions.toml` |
| 工具脚本 | `SpaceTraveler/tools/` | 索引生成、模拟器启停、截图取证、调试通道、资产构建 |
| 项目文档 | `SpaceTraveler/docs/`（除模拟器目录） | 需求 / 设计 / 缺陷库 / 交接 / 方案 / 变更报告 |
| **平台知识库** | `SpaceTraveler/docs/knowledge-base/` | **模拟器能力、环境、输入、感知、实测限制、API 面**（19 篇，`pico-emulator/` + `pico-spatial-runtime/` + `references/` + `competition/`） |
| **官方 CLI 语料** | `SpaceTraveler/docs/pico-cli-corpus/pico-sdk/6.1/` | 544 篇官方文档 + 32 条经验 + API 索引（187 MB；`6.2` 那层是目录联接，未打包） |
| skill / rule | `SpaceTraveler/.cursor/` | 7 个 skill + 15 条 rule，含触发词表 |
| skill 副本 | `SpaceTraveler/.agents/skills/` | **已在包内同步为 `.cursor/skills` 的内容**（工作区里那份是 2026-11-20/24 的旧副本） |
| git 历史 | `SpaceTraveler/.git/` | 能 `git log` / `git diff` 出基线；**remote 指向旧机器的网络盘，必须重指**（§6） |

### 包里**没有**的东西（不是漏了）

| 缺的东西 | 为什么 | 怎么补 |
| --- | --- | --- |
| `docs/emulator/pico-sdk/`（7.30 GB） | 模拟器运行时；新机器要装**自己那份** | §2 步骤 5 |
| `docs/emulator/avd/`（12.53 GB） | AVD 里全是绝对路径（`Pico.ini`、`hardware-qemu.ini`、qcow2 头），拷过去必须重写 | 新机器新建 AVD（§2 步骤 6） |
| `docs/example/`、`REASource/` | 商业软件安装副本与提取资源，EULA 禁止再分发 | 永远不带 |
| `docs/pico-cli-corpus/pico-sdk/6.2/` | 它是指向 `%USERPROFILE%\.pico\6.2` 的**目录联接**（实测 9.87 GB） | 新机器上重建联接（§5.4） |
| `local.properties` | 写的是本机 SDK / `.pico` 绝对路径 | §2 步骤 3 重写 |
| `tools/tripo3d/.env` | 真实 API key | 只在需要生成新资产时自己配 |
| `build/`、`.gradle/`、`.tmp-shots/` 等 | 生成物 / 取证垃圾（`.tmp-shots` 单目录 17.4 GB） | 构建时自然产生 |
| `labs/pre_dev_*` | 五个预研工程**不在本仓库内**（各自独立 git） | 需要时另行要 |

---

## 2. 新电脑环境构建提示词（复制给 AI）

把下面整块粘给新机器上的 AI 助手。它足够自足：版本号、判据、禁止项都在里面。

````markdown
# 任务：在这台 Windows 机器上把 SpaceTraveler 开发环境搭起来

## 目标
把已解压的开发包变成四种能力，缺一不算完成：
① `:app` 能出 debug APK；② 单测 0 失败；③ 索引 `--check` 退出码 0；④ PICO 模拟器能起、能装包、能截图。

## 先读（不要靠猜）
- `SpaceTraveler/docs/knowledge-base/pico-emulator/02-environment.md`（安装链、两份 SDK 别混用、启动参数）
- `SpaceTraveler/docs/knowledge-base/pico-emulator/05-observed-limits.md`（C52 内存、C30 渲染池、C93 screencap 冻结）
- `SpaceTraveler/docs/handover/portable-dev-environment.md` §4（新机器 10 步）、§8（故障排查）
- `SpaceTraveler/README.md` 第 6 节（本机环境事实）

## 版本锁定（照这个装，不要"顺手升到最新"）
| 项 | 版本 | 依据 |
| --- | --- | --- |
| Android Studio | **2025.1.4.8**（`AI-251.27812.49.2514.14217341`，`251.*`） | 旧机器实测；2026.x 装不上 6.1.1 插件（`idea-version=251.*`） |
| 构建用 JDK | AS 自带 **JBR 21.0.8**（`<AS>\jbr`） | 插件要求 `jdk.minMajor=21`；**PATH 上的 JDK 8/17 不能用** |
| PICO Spatial Plugin | **6.1.1** | 旧机器实测可用（zip 装，`idea-version 251.*`） |
| PICO Spatial SDK BOM | **6.2.8** | `gradle/libs.versions.toml`；改它等于改产品行为 |
| Spatial Tools Gradle 插件 | **6.2.2** | `editor-asset/build.gradle` |
| Spatial Editor（出 `spatialbundle.exe`） | **6.2** | `:editor-asset` 打包必需，不是可选 |
| PICO Emulator | **6.2.1（build 2611101711）** | `source.properties`；与 BOM 6.2.8 同线 |
| Gradle | **8.10.2** | `gradle/wrapper/gradle-wrapper.properties` |
| AGP / Kotlin | **8.8.2 / 2.0.0** | 同上 |
| compileSdk / minSdk / targetSdk | **35 / 35 / 35**（`:editor-asset` minSdk 26） | `app/build.gradle.kts` |
| Android SDK 包 | `platforms;android-35`、`sources;android-35`、`build-tools;36.0.0`、`platform-tools` | 构建必需 |

## 步骤（每步都有判据，不通过就停下来报告，不要跳到下一步）

1. **装 Android Studio 2025.1.4.8**（便携 zip 解压即用也可以）。
   判据：`<AS>\jbr\bin\java.exe -version` 打印 21.0.8。
2. **装 PICO Spatial Plugin 6.1.1**：`Settings → Plugins → ⚙ → Install Plugin from Disk` 选 zip（**不要解压**）。
   手工装的等价做法：把 zip 解到 `<AS>\plugins\PICOSpatial`，并**加 `--strip-components=1`**，
   否则会多出一层 `SpatialPlugin\`。
   判据：`<AS>\plugins\PICOSpatial\lib\SpatialPlugin-6.1.1.jar` 存在；AS 启动后 `idea.log` 的
   `Loaded bundled plugins:` 里有 `PICO Spatial`。
3. **装 Android SDK**（用 `sdkmanager`，`--licenses` 先过）。
   判据：`<SDK>\platforms\android-35\android.jar` 存在。
4. **建 `SpaceTraveler\local.properties`**（已 gitignore，包里没有）。两行都要写，冒号和反斜杠要转义：
   ```
   sdk.dir=D\:\\AndroidDev\\sdk
   spatial.tools.dir=C\:\\Users\\<用户名>\\.pico
   ```
   - `sdk.dir` = 步骤 3 的 Android SDK（**不要**指向模拟器目录，`pico-sdk` 只有 android-34，会误报缺 Platform 35）。
   - `spatial.tools.dir` = PICO 工具链根（步骤 5、6 装完才有）。
   判据：`.\gradlew.bat :app:properties -q | findstr sdk.dir` 不报 `SDK location not found`。
5. **装 PICO 工具链（模拟器 + Spatial Editor 6.2）**：
   `Settings → Languages & Frameworks → PICO Spatial Tools` → 勾选 PICO Emulator → Apply。
   *如果编辑器没跟着装*：`npx -y @picoxr/pico-cli@latest editor install --editor-version 6.2`。
   ⚠️ 这个命令会**假失败**：先打印 `Successfully installed editor to ...\\.pico\\6.2\\editor`，
   再报 `version 6.2 was not discovered under PICO_HOME` 并退出码 3。**已装好，不要重装**。
   判据：`%USERPROFILE%\.pico\6.2\editor\spatialbundle\spatialbundle.exe` 存在（约 61.6 MB）。
6. **建 AVD**：`Device Manager → + → Create PICO Emulator`（这一步必须人工点，命令行
   `emulator list` 只认 `%USERPROFILE%\.pico\avd`，认不到别处的 AVD）。
   建完把 `%USERPROFILE%\.pico\avd\<名字>.avd\config.ini` 的 **`hw.ramSize` 改成 16384**，
   **无 BOM** 写回。4 GB 会让 LMK 连杀 `com.picoxr.launcher`，表现为"点 app 图标打不开"（KB C52）。
   判据：`%USERPROFILE%\.pico\avd\` 下有 `*.ini` + `*.avd\`。
7. **冷启动模拟器**（三个参数按你机器上的实际名字替换）：
   ```powershell
   cd SpaceTraveler
   $emu = "$env:USERPROFILE\.pico\6.2\emulator\emulator.exe"
   $avd = (Get-ChildItem "$env:USERPROFILE\.pico\avd\*.ini" | Select-Object -First 1).BaseName
   powershell -File tools/emulator/restart-clean.ps1 -EmulatorExe $emu -AvdHome "$env:USERPROFILE\.pico\avd" -Avd $avd
   ```
   > 本仓库脚本默认找 `<仓库>\docs\emulator\pico-sdk\emulator\emulator.exe` 与 `<仓库>\docs\emulator\avd`
   > （"便携副本"布局）。本包**不带**那两棵，所以**必须**传 `-EmulatorExe` / `-AvdHome` / `-Avd`。
   判据：脚本打印 `完成：空间渲染资源池已随冷启动清零。`；`adb devices` 有 `emulator-5554 device`；
   `adb shell getprop sys.boot_completed` 是 `1`。
   ⚠️ `restart-clean.ps1` 会把 `ANDROID_SDK_ROOT` 指到 `<仓库>\docs\emulator\pico-sdk`（本包里不存在）。
   这只影响它顺手用的 adb：**先确保 PATH 上有 adb**（`<SDK>\platform-tools\adb.exe`），否则脚本会报
   `找不到 adb`。**不要把 `ANDROID_HOME` 全局指向模拟器目录去构建。**
8. **设 `GRADLE_USER_HOME` 为用户级环境变量**（例如 `D:\AndroidDev\gradle-home`）。
   只在当前 shell 设的话，AS 从图标启动读不到，会重新下 136 MB。
   判据：同步后 `Test-Path ~\.gradle` 为 `False`。
9. **Gradle wrapper 缓存**（只在 `gradlew` 报 `Downloading https://services.gradle.org/... failed: timeout` 时做）：
   从 `https://mirrors.cloud.tencent.com/gradle/gradle-8.10.2-bin.zip` 下（**136,715,430 字节**），
   解到 `%GRADLE_USER_HOME%\wrapper\dists\gradle-8.10.2-bin\a04bxjujx95o3nb99gddekhwo\`，
   同目录放一份 zip 与空文件 `gradle-8.10.2-bin.zip.ok`。
   判据：`.\gradlew.bat --version` 打印 `Gradle 8.10.2` 且无 `Downloading` 行。
10. **构建**：`$env:JAVA_HOME="<AS>\jbr"; .\gradlew.bat :app:assembleDebug`
    判据：`BUILD SUCCESSFUL`；`app\build\outputs\apk\debug\app-debug.apk` 存在。
    实测参考（2026-12-02，把本包解到另一个路径独立跑）：**BUILD SUCCESSFUL in 2m 16s**
    （`assembleDebug` + `testDebugUnitTest` 一起，61 个任务全部执行）、
    `app-debug.apk` **94,870,908 B（约 90.5 MB）**。两次独立构建的 APK 差 68 B（签名/时间戳噪声），
    所以体积只当量级看，判据是"文件存在 + 装得上"。
    > 第一次会很慢（要拉 AGP / Kotlin / BOM）。**不要**因为慢就改版本号或删模块。
11. **单测**：`.\gradlew.bat :app:testDebugUnitTest`
    判据：**0 失败**。（同一次独立构建实测：**4879 例 / 0 失败 / 1 跳过 / 520 套**，与源仓库基线一致。
    数字会随代码增长，唯一判据是"失败 0"且跳过只有已知那 1 个。）
12. **索引校验**：`python tools/index/build_index.py --check`
    判据：退出码 **0**（输出 `[ok] 索引校验通过`）。
13. **装包并起 app**：
    ```powershell
    $adb = "<SDK>\platform-tools\adb.exe"
    & $adb install -r app\build\outputs\apk\debug\app-debug.apk
    & $adb forward tcp:8766 tcp:8766
    & $adb shell am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -p com.spacetraveler
    ```
    `INSTALL_FAILED_UPDATE_INCOMPATIBLE` = AVD 里那份是旧 keystore 签的：先 `adb uninstall com.spacetraveler`。
    判据：`logcat` 出现 `OPENING:` 行，进程 30 s 仍在。
14. **截图取证**：`python tools/emulator/shot.py .tmp-shots/first.png --burst 6 --hide-panels`
    判据：非全黑全白（脚本会打印 `mean` / `var`）。⚠️ 直接 `adb shell screencap` 连拍两张可能 **MD5 相同**
    （模拟器冻结，KB C93），**一律用 `shot.py --burst`**。

## 完了要报告什么
四条判据各自的实际输出（构建耗时 / 测试总数与失败数 / 索引退出码 / 设备与 `getprop` 读数），
以及"哪一步用了替代做法"。**没验证的写未验证，不要写成通过。**

## 不要做
- ❌ 改 `libs.versions.toml` 的 BOM / AGP / Kotlin 版本"让它装得上"
- ❌ 把 `ANDROID_HOME` 指到模拟器目录当构建 SDK
- ❌ 因为 `editor install` 退出码 3 就重装 Editor
- ❌ 用 `-avd` 之外的路径猜测 AVD 名（`emulator list` 只扫 `~/.pico/avd`）
- ❌ 把 `.pico\avd` 的 `config.ini` 用 `Set-Content -Encoding UTF8` 写（会带 BOM，模拟器读不了）
- ❌ 用 `Compress-Archive` 打这种大小的包（单文件 >2 GB 失败）
- ❌ 在模拟器运行中拷贝 / 备份 `*.qcow2`（正在被 guest 写，拷出来是坏镜像）
````

---

## 3. 装完后的三条验证（人工，不看 AI 的自述）

```powershell
cd SpaceTraveler
.\gradlew.bat :app:testDebugUnitTest          # 0 失败
python tools/index/build_index.py --check     # 退出码 0
python tools/emulator/shot.py .tmp-shots/health.png --burst 6 --hide-panels   # mean/var 正常
```

> **本包自身验证到哪一步了**（2026-12-02，打完后立刻做的）：把 zip 解到另一个路径、只补了
> `local.properties`，就独立跑通了 `:app:assembleDebug` + `:app:testDebugUnitTest`
> （**2m 16s / 61 任务 / APK 约 90.5 MB**；**4879 例 / 0 失败 / 1 跳过**），
> 并用 `verify_devpack.py` 过了禁止项、必备条目、CRC、skill 同步四类断言；解压 0 缺失、最长绝对路径 242 字符。
> **没有验证的**：模拟器从零安装那条链路（§2 步骤 5–7）。本机只有"两份 `emulator.exe` 都存在、
> 便携副本能冷启"这一层证据；布局 B（插件默认目录）的完整链路在本包上是**未验证**。

---

## 4. 模拟器两种布局（本包只支持第二种，第一种是旧机器的历史布局）

| 布局 | 模拟器 | AVD | 怎么起 |
| --- | --- | --- | --- |
| **A. 便携副本**（旧机器） | `<仓库>\docs\emulator\pico-sdk\` | `<仓库>\docs\emulator\avd\`，名 `Pico` | `relocate-avd-paths.ps1` → `restart-clean.ps1`（零参数） |
| **B. 插件默认**（本包推荐） | `%USERPROFILE%\.pico\6.2\emulator\` | `%USERPROFILE%\.pico\avd\`，名 `Pico_Emulator_6_2` 之类 | `restart-clean.ps1 -EmulatorExe <emu> -AvdHome <avd> -Avd <名字>` |

- 布局 A 需要**手工把下载包重排**成 `pico-sdk\{emulator,platform-tools,platforms,system-images}` 四层，
  并准备 10 GB 以上的 AVD；判据见 `docs/handover/portable-dev-environment.md` §2/§9。
- 布局 B 没有 AVD 绝对路径问题（AVD 是 PICO Spatial Tools 在本机新建的），**不需要**跑 `relocate-avd-paths.ps1`。
- 实测事实（2026-12-02，本机）：`.pico\6.2\emulator\emulator.exe` 是 6.2.1；但 `.pico\6.2\emulator\`
  里**没有 adb**，adb 来自 Android SDK 的 `platform-tools` 或仓库内的 `pico-sdk\platform-tools`。
- **未验证**：布局 B 在本包里"从零到能截图"是**未实测**的完整链路（本机只有"两份 exe 都存在"这一层证据）。
  装完必须按 §3 的三条自己验一遍。

---

## 5. 日常命令

### 5.1 构建 / 测试 / 索引

```powershell
$env:JAVA_HOME = "<AS>\jbr"
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
python tools/index/build_index.py --check
```

### 5.2 调试通道（HTTP，单端口 8766）

```powershell
& adb forward tcp:8766 tcp:8766
.\tools\debug\send-command.ps1 "telescope"
.\tools\debug\send-command.ps1 "status"
```

- **8766 是单端口、双宿主抢绑**：舱内 `PortholeEditorHost` 与地表 `SurfaceStage` 各起一个，
  后起的会**静默失聪**。出舱 / 回舱后如果指令没反应，先 `send-command.ps1 "status"` 探通。
- 舱内发 `avatar` 类指令目前回「不属于飞行类」（`BUG-0246`，未修；见 `docs/bugs/`）。

### 5.3 截图 / 录像

```powershell
python tools/emulator/shot.py .tmp-shots/a.png --burst 6 --hide-panels
python tools/emulator/record.py --help          # 录演示视频（只给人看，AI 不得读帧）
```

### 5.4 重建官方语料联接（让 `pico-cli` 认仓库内那份）

```powershell
cmd /c mklink /J "$env:LOCALAPPDATA\PICO\sdk" "<仓库根>\docs\pico-cli-corpus\pico-sdk"
Test-Path "$env:LOCALAPPDATA\PICO\sdk\6.1\agent-vault\spatial\experience\index.md"   # True
```

`docs/pico-cli-corpus/pico-sdk/6.2` 在包里**不存在**（打包时是联接，被跳过）。
需要它的时候在新机器上建：`cmd /c mklink /J "...\pico-cli-corpus\pico-sdk\6.2" "%USERPROFILE%\.pico\6.2"`。

---

## 6. 并行开发怎么对账

`.git` 带过来了，**但它的 remote 指向旧机器的网络盘**（`F:/gitsave/.git_SpaceTraveler`），
新机器上 `git push save` 会失败。三件事先做：

```powershell
git remote -v                                   # 确认只有 save
git remote remove save                          # 或者改成一个两边都能访问的裸库
git status                                      # 旧机器上有大量未提交改动，包内就是那批工作区文件
git log --oneline -5                            # 基线：最近两个提交
```

- **先打基线，再并行**：在新机器 `git add -A && git commit`，得到一个"包到货时的状态"提交。
  旧机器也做一次同样的事。之后两边的 diff 才有共同祖先，能 `git diff` / `merge`。
- 对账方式二选一：① 共享裸库（`git init --bare` 到两边都可达的位置，互加 remote）；
  ② 各自导出 `git format-patch` / `git bundle` 交换。
- **不要**两边同时改同一个文件再指望自动 merge；本项目的改动高度集中在
  `app/src/main/java/com/spacetraveler/`，按**包 / 功能面**切分工更省事
  （例：一台改 `telescope/`，另一台改 `portal/`）。
- 提交信息不要用 `Out-File -Encoding utf8` 写（PowerShell 5.1 会加 BOM，`git log` 主题会多一个怪字符）。
  用 `[IO.File]::WriteAllText(<path>, $msg, (New-Object Text.UTF8Encoding($false)))`。

---

## 7. 故障排查（按现象找）

| 现象 | 原因 | 处理 |
| --- | --- | --- |
| `SDK location not found` | 没写 `local.properties` | §2 步骤 4 |
| 构建报找不到 `com.pico.spatial` | 少了 Volcengine 仓库，或 BOM 版本被改 | 检查 `settings.gradle.kts` / `libs.versions.toml`，**不要猜版本号** |
| `:editor-asset` 失败 / 找不到 `spatialbundle` | 没装 Spatial Editor 6.2，或 `spatial.tools.dir` 指错 | §2 步骤 5；插件默认找 `%LOCALAPPDATA%\PICO\sdk\6.2`，Editor 实际在 `%USERPROFILE%\.pico\6.2\editor` |
| `Unknown AVD name [...]` | `-AvdHome` / `-Avd` 不对，或 AVD 在别处（`emulator list` 只扫 `~/.pico/avd`） | 用 `Get-ChildItem "$env:USERPROFILE\.pico\avd\*.ini"` 取真名 |
| 冷启动报 `Could not open backing file` | AVD 的 qcow2 头里写死了旧路径 | 布局 A 跑 `relocate-avd-paths.ps1`；布局 B 重建 AVD |
| 点 app 图标打不开（几秒进程消失） | AVD `hw.ramSize` 太小（4 GB） | 改 16384（无 BOM 写回），冷启动 |
| `restart-clean.ps1` 跑完不返回 | qemu 继承了输出句柄（只在接管道/重定向时出现，`BUG-0062`） | 不接管道；或 `Start-Process ... -Wait` |
| `adb devices` 空 | PATH 没 adb，或用了旧版 adb server | 用 `<SDK>\platform-tools\adb.exe` |
| 两张截图 MD5 相同 | 模拟器 `screencap` 冻结（KB C93） | 用 `shot.py --burst` |
| `git` 报 `dubious ownership` | 目录来自别的用户 SID（网盘 / 共享） | `git config --global --add safe.directory <路径>` |
| MCP 报 blender 启动失败 | 包内 `.cursor/mcp.json` / `.codex/config.toml` 里是**旧机器**的绝对路径（`C:\Users\MSI1\...`） | 改成本机路径，或删掉这一段（不影响构建与模拟器） |

---

## 8. 不要做

- ❌ 把模拟器运行时 / AVD / `docs/example` 塞回这个包（前者让包变 20 GB，后者 EULA 禁止再分发）
- ❌ 把 `local.properties`、`tools/tripo3d/.env` 复制给别人（机器特定 / 密钥）
- ❌ 在模拟器运行中打包或拷贝 `*.qcow2`
- ❌ 改 BOM / 插件 / 模拟器版本"让它跑起来"——版本组合是实测过的，改一处要重新验一遍
- ❌ 把"AI 说装好了"当成验证；只认 §3 三条命令的实际输出
- ❌ 把未验证的步骤写成已验证（知识库的档位规矩：`模拟器已验证` / `真机已验证` / `未验证`）
