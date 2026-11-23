# 修改报告：调试入口不再用沉浸度 0 的 Progressive

- 日期：2026-11-14
- 触发：用户报「只看到房间，看不到舱内任何内容」（BUG-0095）
- 影响面：需求 · 设计 · 代码（`content`）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 行为修正 | 「调试：进入场景」用 `StageStyle.Progressive` 打开，沉浸度初值 0 | 与产品按钮一样走 `StageStyle.Mixed` | 官方模板对照，KB C64 |

## 2. 每条变更的展开

### 2.1 调试入口改回 Mixed

- **原来的设计**：`HomePage.kt` 的调试按钮显式传 `StageStyle.Progressive`，用来拖平台沉浸度滑块把房间渐隐。`Main.kt` 里 `Immersion(default = 0)`，所以一进来就是沉浸度 0。产品按钮「进入宇宙场景」本来就是 Mixed。
- **新的设计**：调试按钮不再传 style，走 `openUniverseStage` 的默认 Mixed。按钮文案不改，KB C57 的 `input tap 1214 544` 仍然点在这颗按钮上。沉浸度声明保持初值 0，因为 Mixed 不使用它；不要再把 Progressive 和这个初值组合起来当入口。
- **为什么改**：同一台模拟器、BOM 6.2.8。官方 stage 模板里只放一块 2 m 品红四边形：style=1 时 `screencap` 品红 2 123 156 px；只把清单改成 style=2、沉浸度 0（卸载重装，避免旧容器复用）后，日志仍打印已摆上，品红 0 px，画面只剩房间。官方模板清单注释写明 Progressive 在沉浸度 0 是「只有真实环境，没有虚拟内容」。本项目点产品按钮（Mixed）时信标绿 1 868 633、黄 835 884 px。空裁剪矩形在出图的那一轮里同样出现，排除「渲染目标 0×0」。
- **影响**：`content/HomePage.kt` 调试按钮；`Main.kt` 注释。调试时不能再靠这个按钮把真实房间渐隐。星空不透明度仍由首页「调试·星空」滑块控制。
- **没覆盖的**：没有把 Progressive 沉浸度抬到 0 以上再测「房间和舱内各占多少」。宿主 `PrintWindow` 没有在 Mixed 下复测。真机未测。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/bugs/BUG-0095-stage-content-invisible-on-emulator.md` | 根因写成 Progressive 沉浸度 0，状态改为已修复 |
| `docs/bugs/README.md` | 症状表与索引表该行 |
| `docs/knowledge-base/pico-emulator/05-observed-limits.md` | 新增 C64，§7 收窄 C63 |
| `docs/knowledge-base/CHANGELOG.md` | 追加一行 |
| `docs/changes/README.md` | 本报告一行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 官方模板 style=1 | 品红 2 123 156 px，房间中央一块方块 | `模拟器已验证` |
| 同一模板 style=2、沉浸度 0 | 品红 0 px，只剩房间 | `模拟器已验证` |
| 本项目产品按钮 Mixed | 绿 1 868 633、黄 835 884 px | `模拟器已验证` |
| 改完后再点「调试：进入场景」 | 日志 `style=Mixed`，容器 `stageStyle=1`；绿 1 868 633、黄 835 884 px | `模拟器已验证` |

## 5. 未决问题

无。沉浸度滑块这条调试能力按 ADR-0004（2026-11-05：不做沉浸度）本来就不应留在常驻入口上。要再做「房间渐隐」，必须把 Progressive 的初值抬到 0 以上，不能复用现在的 `Immersion(default = 0)`。
