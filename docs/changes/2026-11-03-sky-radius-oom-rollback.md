# 修改报告：天球半径 2000 m 回退（LowMemory 闪退）

- 日期：2026-11-03
- 触发：用户反馈 app 运行一会儿闪退
- 影响面：设计 · 代码（`universe/PortholeSpec`）

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 缺陷修复 / 设计回退 | `PORTHOLE_SKY_RADIUS_M = 2000` | **10 m**；大半径仅 `DEBUG_SKY_RADIUS_M` | 日志 `Kill self because of LowMemory` |

## 2. 展开

- **原来的设计**：跟死后默认 2 km 消侧头视差
- **新的设计**：产品 10 m；2 km / 60 km 仍 debug 探针
- **为什么改**：pid 31012 在装上天球后约 5 s 被 SpatialInstance 以 LowMemory 自杀；闪光壳已到 1840 m
- **影响**：视差墙感暂时回退；跟死眼位保留
- **没覆盖的**：真机上可承受的最大半径（待 P0）

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `PortholeSpec` 注释 | 回退理由 |
| `sky-backdrop-and-approach.md` §2.2 | 产品默认仍 10 m |
| KB `05-observed-limits` + CHANGELOG | 新结论行 |
| `docs/changes/README.md` | 本行 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| 模拟器日志 | `Kill self because of LowMemory` + 半径=2000/1840（pid 31012） | 模拟器已验证 |
| 仅回退 10 m 立刻重装 | **仍闪退**（pid 31684）：`NO_MEMORY, Required 128MB, 15.07MB remaining` → 池子被 2 km 实验 + 连着重启耗尽（KB C30），不是 10 m 本身 | 模拟器已验证 |
| `restart-clean.ps1` 后装包进 Stage | `天球半径=10.00m` / `闪光壳…9.20m`；跃迁窗口 / 程序化天交接 / 中心天体球正常；进程存活 >90 s，无 `Kill self` / `NO_MEMORY` | 模拟器已验证 |

## 5. 未决问题

- 真机远平面与可承受天球半径的交叉点。
- 大半径实验后**必须**无快照冷启清 SPR 池，否则回退后的装包仍会被 C30 误杀；产品路径是否要在启动时打出池余量警告（SDK 无读 API，目前只能靠日志里的 `NO_MEMORY`）。
