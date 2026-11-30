# BUG-0226 云层全部消失（取证残留的图层开关 + 读数把三种原因折成 0）

- 状态：已修复 · 模拟器已验证
- 首次记录：2026-11-29
- 复现次数：1（用户 2026-11-29 报告）
- 模块：`surface/cloud`（状态读数）· `tools/debug`（取证脚本收尾）

## 1. 现象

用户原话：**「云层全部消失」**（附一张贴地截图：蓝天 + 星点 + 地面，天际线以上一朵云也没有）。

关键词：云全没了 / 云层消失 / 一朵云都没有 / `cloud status` 云量=0.00 /
`surface world cloud off` / `cloud coverage off` / 取证残留 / A/B 收尾。

可观察行为：

| 量 | 读数 |
| --- | --- |
| `cloud status` | `云量=0.00` |
| `cloud coverage off`（"回到行星云量"）之后 | `云量=0.00`（**没恢复**） |
| `surface world cloud on` 之后 | `云量=0.44`，画面立刻有云 |
| 着色器 / bundle | 正常（`SurfaceSkyMaterial` 在包内，`NO_ENTRY` 未出现） |

**不成立的行为**（用来排除误解）：不是 `spatialbundle` 丢材质（bundle 条目齐、日志无 `NO_ENTRY`）、
不是高光肩部把云算没了（云量恢复后同机位开云/关云差分 max=131 级）、
不是天体没有大气（地球，`hasAtmosphere=true`）。

## 2. 复现条件

- 环境：PICO 模拟器，贴地 Stage（`ground-shoot.ps1` 的确定性机位）
- 前置：跑过一次云量 / 云面积 A/B 取证（脚本里会 `surface world cloud off` 拍参照帧）
- 步骤：脚本中途退出（或最后一次 A/B 之后没有 `surface world cloud on`）→ 直接看画面
- 必现：是（图层开关在进程内一直保持关闭）

## 3. 根因

两条同时成立：

### 3.1 云量读数是三个原因的**合成**，却只印一个数

`SurfaceWorldRig` 里有效云量的取值是：

```
coverage = if (body.hasAtmosphere && debugCloudVisible) (覆盖 ?? 行星云量) else 0.0
```

所以 `云量=0.00` 能对应三种完全不同的情况：

| 实际原因 | 恢复动作 | 读数 |
| --- | --- | --- |
| 取证把图层关了（`surface world cloud off`） | `surface world cloud on` | 0.00 |
| 覆盖度被压成 0（`cloud coverage 0`） | `cloud coverage off` | 0.00 |
| 天体没有大气 | 无 | 0.00 |

现场看到"云全没了 + 云量 0.00"，最自然的推断是"着色器 / 标定坏了"，
而真正的开关在另一条命令里 —— 这与 [BUG-0220](BUG-0220-cloud-area-readings-not-comparable.md)
同族（读数不可比），但这一次的后果是**画面内容消失**，不是数字偏差。

### 3.2 `cloud coverage off` **不会**恢复图层可见性

`cloud coverage off` 只清 `DebugSwitches.cloudCoverageOverride`；图层开关是
`SurfaceWorldRig.debugCloudVisible`，两者互不相干。而取证纪律（BUG-0220 定下的）
要求"参照帧一律 `surface world cloud off`"，于是**每次取证都会把云关掉，且关掉之后
没有任何一条"恢复云量"的命令能把它打开**。

### 3.3 为什么脚本收尾没兜住

`cloud-coverage-point.ps1` / `cloud-coverage-sweep-bright.ps1` / `cloud_cover_sweep.py`
各自写"收尾"，但都只恢复**自己改过的那一项**（覆盖度或图层），并且是**正常退出路径**上的
一段语句 —— 中途抛异常 / Ctrl-C / 人工中断就停在"关云"状态。三份脚本、三套收尾 = 必然漏。

## 4. 修复

不变式（可断言）：

> 任何改动云状态的取证脚本退出后，`cloud status` 必须读到 `图层=on 覆盖=行星`，
> 且 `云量` 等于行星云量（地球 0.44）。

| # | 改动 | 位置 |
| --- | --- | --- |
| 1 | `cloud status` 把两个原始开关各自印出来：`图层=on/off（恢复指令）`、`覆盖=行星/0.xx` | `content/SurfaceStage.kt` `cloudStatusLine()` |
| 2 | `surface world cloud off/on` 的回执说明"云量读数随之变 0 / `cloud coverage off` 不会恢复" | 同上 `setSurfaceLayerLine()` |
| 3 | `cloud coverage <x>` 在图层关着时，回执追加"云图层当前是 off，改了也看不见" | 同上 `SetCloudCoverage` 分支 |
| 4 | 新增 **单一收尾入口** `tools/debug/cloud-restore.ps1`：一次恢复三项（图层 / 覆盖 / 冻结）并回读 `cloud status` | `tools/debug/cloud-restore.ps1` |
| 5 | 两份 PowerShell 扫点脚本收尾改为调它；Python 扫点脚本用 `atexit` 注册同一入口（异常路径也执行） | `cloud-coverage-point.ps1`、`cloud-coverage-sweep-bright.ps1`、`cloud_cover_sweep.py` |

新读数（同一台模拟器）：

```
CLOUD · 实现=GPU 调试档=0 图层=on 覆盖=行星 眼高=1.6m GPU 天空+云（合成）=… 云量=0.44 …
surface world：云 -> 隐藏（云量读数随之变 0；用 `surface world cloud on` 恢复，`cloud coverage off` 不会恢复）
```

## 5. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器：`surface world cloud off` → `cloud status` | 读 `图层=off（`surface world cloud on` 恢复）… 云量=0.00` | 模拟器已验证 |
| 模拟器：`cloud coverage off`（图层关着） | 回执带提示；`云量` 仍 0.00（确认"不会恢复"这条事实） | 模拟器已验证 |
| 模拟器：`cloud-restore.ps1` | 三项一次恢复，回读 `图层=on 覆盖=行星 云量=0.44` | 模拟器已验证 |
| 模拟器：恢复后同机位开/关云差分 | max = 131 级、行覆盖 134–1708（云确实在画） | 模拟器已验证 |
| 云亮度（`sky_cloud_acceptance.py`） | 云 p95 **226.3**、蓝 − 红 **+8.0**、≥250 像素 **0.0%**（不再发光） | 模拟器已验证 |

## 6. 复测清单

1. 模拟器贴地后：`cloud status` → 必须出现 `图层=` 与 `覆盖=` 两个字段
2. `surface world cloud off` → 回执必须带"用 `surface world cloud on` 恢复"
3. 跑 `cloud-restore.ps1` → 回读 `图层=on 覆盖=行星`，且 `云量` = 行星值
4. 任何云取证脚本结束后**第一件事**跑第 3 条，再看画面

## 7. 踩坑教训

- **一个读数只印合成结果，就等于三种故障长得一模一样**。只要某个量的取值是
  `开关 && 有大气 ? (覆盖 ?? 默认) : 0`，读数就必须把三个输入各自印出来。
- **"恢复"必须是一个入口**。三份脚本各写三行收尾，等于三份都会漏；收尾入口要能被
  正常退出以外的路径调用（PowerShell 在脚本尾部、Python 用 `atexit`）。
- 现场判据顺序：先 `cloud status` 看**图层**，再看覆盖，最后才怀疑着色器 ——
  本轮若先按"着色器被我的改动弄坏了"去查，会白跑一次 bundle 重建。

**如果只能留一句**：云没了先打 `cloud status` 看 `图层=`，别先怀疑着色器。
