---
name: read-runtime-log
description: >-
  只读地拉取一台已在运行的设备 / 模拟器上的应用日志与进程状态，按关键字切片落盘，
  用于回答"运行时到底发生了什么"。在排查父项目行为、核对某条日志串是否出现时使用。
---

# 只读运行日志

> 前置：[`no-emulator-mutation.mdc`](../../rules/no-emulator-mutation.mdc)
> —— **不启动模拟器**，只读已经存在的实例；只用白名单命令。

## 前提检查

```powershell
.\gradlew.bat -p . run --args="doctor"
```

`doctor` 会报告：

- `adb` 是否解析到（优先 `ADB_PATH` → `ANDROID_HOME/platform-tools` → `PATH`）
- `adb devices` 是否有 `device` 状态（不是 `offline` / `unauthorized`）
- 应用进程是否在跑（`pidof com.spacetraveler`）

三种失败各有对策，**不要混着猜**：

| 现象 | 含义 | 动作 |
| --- | --- | --- |
| 没有任何 serial | 设备没起 | 停下来汇报，不要启动模拟器 |
| `unauthorized` | 授权弹窗没点 | 汇报，等用户处理 |
| 有 serial 但 `pidof` 空 | 应用没运行 | 汇报；本子项目不负责拉起应用 |

## 拉一次快照

```powershell
.\gradlew.bat -p . run --args="log --grep PORTHOLE-SPACE --lines 200"
```

- 只做 `logcat -d`（dump 一次），**不清空缓冲、不长驻订阅**。
- `--grep` 是字面量包含匹配，可用 `|` 分隔多个关键字（任一命中）。
- 产物：`out/log-<yyyyMMdd-HHmmss>.txt`，首行写采样条件（serial / 时间 / grep / 行数）。

## 读日志的四条纪律

1. **先看采样条件**：没有时间与设备的日志切片不能当证据。
2. **区分"没打印"与"没发生"**：日志开关可能关着（父项目大量日志有 `DEBUG_*` 开关）。
3. **一次只回答一个问题**：`光条数` 是多少 / 有没有 ANR / 有没有某条 warn，别在一份切片里下三个结论。
4. **日志只是现象**：根因要回源码（用 `parent-code-map` 定位）。

## 写结论

```markdown
事实：2026-11-07 22:10，serial=emulator-5554，grep=STAR-DUST，窗口 #5(id=6) 打印 `光条数=40`。
证据：out/log-20261107-221012.txt 第 12–18 行（父项目日志串见 `PortholeSpace.kt:NNN`）。
影响：数据层有 40 条 ⇒ 不能把"窗内没画面"归因为"粒子没生成"。
未验证：同一时刻的渲染侧读回（需要 `starDustRenderProbe`，本子项目不跑应用）。
```

## 不要做

- ❌ `adb logcat -c` 清空缓冲（会破坏别人正在做的验证）
- ❌ `adb shell am force-stop` / `adb install` 让自己"看得干净一点"
- ❌ 把日志当唯一证据下根因结论
- ❌ 把日志切片提交进仓库（`out/` 已被 gitignore；要保留结论就写 `docs/findings/`）
