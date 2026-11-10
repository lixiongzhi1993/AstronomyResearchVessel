# 模拟器副本（随仓库携带）

- 建立时间：**2026-11-10**
- 目的：整个项目拷到另一台电脑就能直接开机调试，**不需要登录 PICO、不需要重下 3.4 GB 安装包**
- 来源机：Windows 11 26200 / 16 GB，仓库在 `E:\SpaceTraveler`

---

## 1. 这里有什么

| 目录 | 体积 | 文件数 | 是什么 | 入库 |
| --- | --- | --- | --- | --- |
| `pico-sdk/` | **7.30 GB** | 274 | PICO Emulator **6.1.0（build 2609020103）** + 系统镜像 + platform-tools | ❌ gitignore |
| `avd/` | **12.53 GB** | 37 | AVD `Pico`（`Pico.ini` + `Pico.avd/`，**userdata 里已装好本 app**） | ❌ gitignore |
| `installers/` | — | — | （可选）离线安装包 `pico_emulator_6.1.0_win.zip`，本次**没有**带 | ❌ gitignore |

`pico-sdk/` 的布局与官方 SDK 目录一致，可以直接当 `ANDROID_SDK_ROOT` 用：

```
pico-sdk/
├── emulator/            emulator.exe / qemu/ / lib64/ …（0.63 GB）
├── system-images/       系统镜像（6.65 GB，config.ini 里是相对路径）
├── platform-tools/      adb.exe（0.02 GB）
└── platforms/           只有 android-34，**不要**用它当构建用的 Android SDK
```

> **两份 SDK 不要混**：构建用的 Android SDK（Platform 35 / Sources 35）**没有**随仓库携带。
> `ANDROID_HOME` 指向 `pico-sdk` 会让 `pico-cli doctor` 之类工具误报"缺 Platform 35"（KB §1.3）。

`avd/` 里的绝对路径（`Pico.ini` 的 `path=`、`hardware-qemu.ini` 的 `kernel.path`，
以及 **`system/vendor.img.qcow2` 头里的 backing file**）已由
[`tools/emulator/relocate-avd-paths.ps1`](../../tools/emulator/relocate-avd-paths.ps1) 重写为
**本机当前位置**；换机器 / 换盘后再跑一次即可（qcow2 那段是 2026-11-10 补的，见
[BUG-0061](../bugs/BUG-0061-avd-qcow2-backing-old-sdk-path.md)）。

---

## 2. 怎么用（两条命令）

```powershell
# ① 换过机器 / 换过盘 / 改过文件夹名之后跑一次（幂等）
powershell -File tools/emulator/relocate-avd-paths.ps1

# ② 冷启动（脚本自己设 ANDROID_AVD_HOME / ANDROID_SDK_ROOT / ANDROID_HOME）
powershell -File tools/emulator/restart-clean.ps1
```

手动等价写法（`$repo` = 仓库根）：

```powershell
$repo = (Get-Location).Path
$env:ANDROID_AVD_HOME = "$repo\docs\emulator\avd"
$env:ANDROID_SDK_ROOT = "$repo\docs\emulator\pico-sdk"
$env:ANDROID_HOME     = "$repo\docs\emulator\pico-sdk"
& "$repo\docs\emulator\pico-sdk\emulator\emulator.exe" -avd Pico -gpu angle_indirect -allow-host-audio -writable-system
```

`adb` 用仓库内那份（新机器 PATH 上通常没有）：

```powershell
& "$repo\docs\emulator\pico-sdk\platform-tools\adb.exe" devices
```

---

## 3. 为什么连 AVD 一起带

| 好处 | 代价 |
| --- | --- |
| userdata 里**已经装好 `com.spacetraveler`**（`versionName=6.1.9`），新机改完路径就能直接看效果 | 12.53 GB |
| 系统里已有的设置（分辨率 2064×2208、`hw.ramSize=4096`、按键映射）原样保留 | 快照可能带旧状态 → **一律冷启动**（`-no-snapshot-load`） |
| 不用走官方插件 Device Manager 的建 AVD 流程（那几步要 GUI） | 换机后必须跑一次重定位脚本 |

实测（2026-11-10，本机从新路径冷启动）：`adb devices` → `emulator-5554 device`、
`sys.boot_completed=1`、`pm path com.spacetraveler` 有输出、
应用日志 `OPENING: 太阳系 · 轨道外侧 船位=(0.000000, 70.000000, -70.000000)AU`。

---

## 4. 怎么更新模拟器

三条路，按"要不要重下"排序：

| 场景 | 做法 | 代价 |
| --- | --- | --- |
| 只想更新**官方 CLI 语料**（不是模拟器） | `npx -y @picoxr/pico-cli@latest knowledge pull`，见 [`../pico-cli-corpus/README.md`](../pico-cli-corpus/README.md) | 几百 MB 下载 |
| PICO 插件提示有新模拟器 | IDE 里 `Settings → Languages & Frameworks → PICO Spatial Tools` 勾选 PICO Emulator → Apply。**装到的地方是 IDE 配置的 SDK 目录**，装完把新树整体覆盖到 `docs/emulator/pico-sdk/`，再跑一次重定位脚本 | 3.4 GB 下载 |
| 手上只有离线 zip | 解压 `pico_emulator_<版本>_win.zip` 覆盖 `docs/emulator/pico-sdk/`（保持 `emulator/` + `system-images/` 两层结构），再跑重定位脚本 | 无下载 |

**更新后必做**：

1. `powershell -File tools/emulator/relocate-avd-paths.ps1`
2. `powershell -File tools/emulator/restart-clean.ps1`（冷启动，避开旧快照）
3. 核对版本：`Get-Content docs/emulator/pico-sdk/emulator/source.properties` 里的
   `Pkg.Revision` / `Pkg.BuildId`，与 `docs/knowledge-base/pico-emulator/02-environment.md` §1 对齐
4. 若版本跨了 6.1 → 6.2，**插件与 SDK BOM 必须一起升**（见 KB §1.1：BOM 6.2.6 要插件 6.2.2，而它还没上市场）

---

## 5. 不要做

- ❌ 把 `pico-sdk/` 或 `avd/` 提交进 git（19.9 GB；`.gitignore` 已拦，判据 `git check-ignore -v docs/emulator/avd`）
- ❌ 在模拟器**运行中**拷贝 `avd/`（qcow2 正在写，拷出来是坏镜像）
- ❌ 拷完直接热启动（快照里是旧路径 + 可能已满的渲染池）→ 必须先重定位 + 冷启动
- ❌ 把 `ANDROID_HOME` 指向 `pico-sdk` 去构建（那里只有 android-34）
- ❌ 改 `config.ini` 的分辨率（PICO 侧按 2K 设计，改了布局会塌）
- ❌ 把这份副本当"可以对外分发"的东西 —— 是 PICO 官方工具，只在本机开发用
