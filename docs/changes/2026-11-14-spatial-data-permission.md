# 修改报告：SDK 6.2 读房间网格前先要空间数据权限

- 日期：2026-11-14
- 触发：用户问「模拟器 6.1.0 能读 mesh，当前版本为什么不能」
- 影响面：需求 · 设计 · 代码（`room` 适配层、清单）

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 平台前提 | 进 Mixed 场景后直接 `MeshTrackingManager.start()`，不申请权限 | 先要运行时权限 `com.picovr.permission.SPATIAL_DATA`，拿到再开网格和平面检测 | 官方 agent-vault 6.2.1《升级 SDK》6.1.9 → 6.2.8；本机对照见 KB C66 |

## 2. 每条变更的展开

### 2.1 空间网格和平面检测要先授权

- **原来的设计**（`docs/architecture/ADR-0005-emulator-environment-and-test-room.md`，以及 2026-10-30 的实测）：模拟器场景网格由 `MeshTrackingManager` 直接读。当时状态约 2 s 内到 `RUNNING`，一次能拿到几十个网格锚点。6.1 官方《空间网格》的前提只有「应用处于 Full Space」。
- **新的设计**：SDK 6.2 起，空间网格、平面检测、键盘追踪共用运行时权限 `com.picovr.permission.SPATIAL_DATA`。只写进清单不够。进宇宙场景、调用 `loadRoomScan` 之前：
  - 已授权：立刻 `start()`，轮询方式不变。
  - 未授权：向当前 Activity 请求一次，在 10 s 内每 250 ms 看一次授权状态。
  - 超时仍未授权：返回来源 `none://spatial-data-denied` 的空扫描，不再空转去 `start()`。
- **为什么改**：6.2.1 语料把这条写成 6.1.9 → 6.2.8 的升级项。本机撤权后系统弹出「允许 SpaceTraveler 获取空间数据？」。点「允许」后再进场景，1–3 s 内拿到 48 个网格锚点、11 面墙。未授权时管理器停在 `PAUSED`（KB C65）。
- **影响**：`AndroidManifest.xml` 增加该权限；`loadRoomScan` 增加 `Context` 参数；`UniverseStage` 把舞台上下文传进去。舷窗、锚点模型、星图沙盘仍然要等扫描出墙之后才建，这条没改。
- **没覆盖的**：真机上的弹窗和拒绝后的文案。拒绝后仍是空扫描，没有单独的「去系统设置打开」引导。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/knowledge-base/pico-emulator/05-observed-limits.md` | 新增 C66，并在 C65 末尾指向它 |
| `docs/knowledge-base/pico-emulator/04-scene-and-sense.md` | §3 写明 6.2 要先授权 |
| `docs/knowledge-base/pico-emulator/02-environment.md` | 「公开 API 没删方法」保留；补上这条运行时权限 |
| `docs/knowledge-base/pico-spatial-runtime/05-toolchain.md` | 记下本机已拉到 agent-vault 6.2.1，正文不抄进仓库 |
| `docs/knowledge-base/CHANGELOG.md` | 追加 C66 |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `pm revoke` 后进场景 | 日志 `已请求 SPATIAL_DATA`；系统窗「允许 SpaceTraveler 获取空间数据？」 | 模拟器已验证 |
| 点弹窗「允许」后再进场景 | `SPATIAL_DATA 已授权`；`MESH-SCAN: got 48 mesh anchors after 3000ms`；`walls=11` | 模拟器已验证 |
| `pm grant` 后进场景（对照） | 1000 ms 内同样 48 个锚点；随后有舷窗、锚点模型、星图建件日志 | 模拟器已验证 |
| 真机 | 未做 | 未验证 |

## 5. 未决问题

无。拒绝授权之后要不要做设置引导，这次不需要：空扫描和原来「没有墙」是同一条退路，日志已经写明是权限没拿到。
