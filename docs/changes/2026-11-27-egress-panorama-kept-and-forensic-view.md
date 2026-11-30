# 修改报告：出舱态保持全景（取消应用侧房间中心限制）+ 新增取证通道（虚拟平移 / 相机注入）

- 日期：2026-11-27
- 触发：用户反馈（"出舱后移动一定距离就脱离全景回到房间场景"）+ 用户要求补一条取证通道
- 影响面：需求 · 设计 · 代码（`locomotion/`、`surface/adapter/`、`debug/command/`、`content/`）
- 关联：[`avatar-and-locomotion.md`](../design/avatar-and-locomotion.md) §2.1 / §2.3、
  [`egress.md`](../design/egress.md) §5、KB C89

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 需求新增 | 出舱后"身体走"受房间尺度限制，现象是移动一段距离后画面退回房间（透视） | **出舱态要求：玩家移动后仍保持在出舱场全景里**（不做"移动就退回房间"） | 用户 2026-11-27 原话 |
| 2 | 设计修正 | `HoloportInput` 只有一条拒绝规则：离房间中心 > `1.2 m` ⇒ `ROOM_TOO_FAR`，出舱同样生效 | 新增开关 `enforceRoomCenterLimit`，**出舱态传 `false`**；舱内仍为 `true` | 出舱是整片星球、没有墙（`egress.md` §5），该拒绝在出舱态不成立 |
| 3 | 需求新增 | 没有"把玩家挪到飞船范围外"的确定性手段（只能物理走 / 摇杆走） | 新增调试指令 **`avatar travel <米> [yaw°]`**（单次 ≤ 400 m，可连续执行） | 用户 2026-11-27"补一条取证通道" |
| 4 | 平台事实修正 | 项目文档写"模拟器没有相机位姿 API"（指 `adb emu` 与窗口按钮，结论仍然正确） | 补充：**`pico-cli capture camera move` 可以注入相机位姿**（原地转向 / 平移），应用侧读到的头部前向逐位跟随 | 2026-11-27 实测，见 KB C89 |
| 5 | 判据修正 | 无 | 出舱"保持全景"的判据 = 世界累计平移持续增大，而 PICO OS `safeGuardOutOfBoundary` **保持 false**、画面仍是天空 + 地形 | 2026-11-27 实测 A/B，见 §4 |

## 2. 每条变更的展开

### 2.1 现象与根因：不是应用退出了全景，是平台的护界接管了合成

**现象**（用户原话）：出舱后玩家移动一定距离，就脱离全景范围回到房间场景。

**根因**（`模拟器已验证`，2026-11-27）：

- 应用侧没有任何"超过 N 米就切回房间 Stage"的逻辑；出舱后 Stage 一直是同一份地表世界。
- 真正发生的是 **PICO OS 的护界（safeGuard）**：头部物理位置越出安全区后，
  系统把 `needsPass` / `clearTexture` 打开、进入透视合成，应用画的东西被整体丢弃。
  实测日志（`SPR-SeeThroughRenderManager`，把头部**物理**前移 4 m）：

  ```
  [SeeThroughStateChanged] needsPass=true, clearTexture=true, safeGuardEnabled=true,
                          safeGuardProgress=1, safeGuardOutOfBoundary=true
  ```

  把头部移回原位后同一行变回 `safeGuardOutOfBoundary=false, safeGuardProgress=0.5`，画面恢复。

- 同一段日志还证明这**不是应用能取消的**：`safeGuardEnabled` 是系统态，
  应用侧没有对应 API（`SurfaceStage` 一直停留在 `StageStyle.Full`）。

**所以"取消出舱状态下的全景边界"应该这样落地**：

| 做法 | 结果 | 本项目的选择 |
| --- | --- | --- |
| 想办法关掉平台护界 | 没有 API；真机上也属于系统设置 | ❌ |
| 让玩家**物理**走出更远 | 一定触发护界（实测 4 m 即触发） | ❌ |
| **世界动、人不动**：玩家物理位置留在安全区，世界按位移反向平移 | 护界不触发，全景保持 | ✅ 已有机制（`applyWorldShift`） |

于是"保持全景"= **所有远距离移动都走世界平移**，而不是让人真的走远。
物理身体走仍只用于房间尺度（0–2 m），超过一档由摇杆走（`SETTLE` 一帧完成世界平移）。

### 2.2 `enforceRoomCenterLimit`：出舱态取消"离房间中心太远"的拒绝

- **原来的设计**：`HoloportDriver.settleToPlayer` 里，`headGround` 离 `roomCenter` 超过
  `ROOM_CENTER_MAX_OFFSET_M = 1.2 m` 就拒绝对齐（`HoloportSettleRefusal.ROOM_TOO_FAR`）。
  这条是为**舱内房间**写的：舱内玩家不该跑到虚拟房间外面去。
- **现在**：`HoloportInput` 增加 `enforceRoomCenterLimit: Boolean = true`；
  `SurfaceWorldRig.advanceLocomotion` 传 `false`（出舱地表无墙），舱内调用点保持默认 `true`。
- **为什么不直接删**：舱内仍需要这条拒绝（玩家在房间 Stage 里跑出 1.2 m 会看到舱壁穿帮）。
  一条开关比"两处复制一份 settle"更小。
- **不变式**（可断言）：出舱态下，`headGround` 距 Stage 原点任意远都不产生 `ROOM_TOO_FAR`；
  舱内态下，超过 `1.2 m` 仍产生。两条都有 JVM 单测（`HoloportDriverTest`）。

### 2.3 新增取证通道 `avatar travel <米> [yaw°]`

| 项 | 内容 |
| --- | --- |
| 语义 | 沿当前头部偏航（或用给的 `yaw°`）**一次世界平移**到目标落点；采样落点地形高度，把脚下地面钉到 Stage `Y = 0` |
| 边界 | 距离必须 `> 0` 且 `≤ 400 m`（`DebugCommandParser.AVATAR_TRAVEL_MAX_M`）；可连续执行叠加 |
| 它不是什么 | **不是行走**：不播走路片段、不是连续运动学。因此只作调试后门，产品航段不使用（`first-principles.mdc` §四） |
| 落点无效时 | 采样不到地形就**拒绝执行**并回一行原因，不做"尽力摆" |
| 读数 | `avatar status` 的 `累计平移=`（东西, 南北，米）与 `脚下地面=` |

实测：`land 5 2 23 10` → `landing start` → `egress` → `avatar travel 120 0` → `avatar travel 300 0` ×2
⇒ `累计平移=(0.00, 723.47)`，即离飞船约 723 m，`safeGuardOutOfBoundary=false`，画面仍是天空 + 地形。

### 2.4 相机角度：不需要人工辅助

`pico-cli capture camera move` 接受一份"相机意图"JSON，两种用法都实测可用
（`tool_status=SUCCESS`，并且**应用侧读到的头部前向同步变化**）：

```json
{"version":1,"intent":{"kind":"in-place","view":{"horizontalDegrees":0,"verticalDegrees":35}}}
```

```json
{"version":1,"intent":{"kind":"move","direction":"forward","distanceMeters":3}}
```

- `in-place` 的 `verticalDegrees` / `horizontalDegrees` 是**增量**（不是绝对值）：
  从俯视 −65° 注入 `+65` 得到水平（`surface world` 的 `forward=(0.87,-0.01,-0.50)`，俯仰 ≈ 0°），
  再注入 `+35` 得到 `forward=(0.72,0.56,-0.41)`（俯仰 ≈ +34°）。
- **注意**：`kind=move` 改的是**头部的物理位置**（实测 3 m 前移后 Stage 位姿 z 从 −0.02 变成 2.886）。
  它会把玩家推出护界 ⇒ 取证时**只用 `in-place` 转向**，位移一律用 `avatar travel`。
  这条是本次踩到的坑：先用 `move 3` 取证，拿到的是一整片被清掉的平画面（3 次连拍 MD5 完全相同）。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| [`design/avatar-and-locomotion.md`](../design/avatar-and-locomotion.md) §2.1 | 补"平台护界"事实与新需求：出舱态远距离移动一律走世界平移；身体走只用于房间尺度 |
| [`knowledge-base/pico-emulator/05-observed-limits.md`](../knowledge-base/pico-emulator/05-observed-limits.md) | 新增 **C89**（护界接管合成 + `pico-cli capture camera move` 可用） |
| [`knowledge-base/CHANGELOG.md`](../knowledge-base/CHANGELOG.md) | 追加一行 |
| [`skills/emulator-screenshot/SKILL.md`](../../.cursor/skills/emulator-screenshot/SKILL.md) §4 | 把"模拟器没有相机位姿 API"细化为"adb / 窗口按钮没有，`pico-cli capture camera move` 有"，并写明 `move` 会触发护界 |
| `docs/index/` | 新增 `DebugCommand.AvatarTravel` / `SurfaceWorldRig.debugTravel` 等符号的探针（脚本重生成） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| JVM：`HoloportDriverTest`「出舱地表不执行房间中心限制」+ `DebugCommandAvatarParseTest` | 出舱不拒绝、舱内仍拒绝；`avatar travel` 的合法 / 越界 / 非正数解析 | `JVM 已验证` |
| 模拟器：物理头部前移 4 m（`capture camera move kind=move`） | `safeGuardOutOfBoundary=true` → 画面被清（`均值=70.78 方差=26.88`，三次连拍 MD5 完全相同）；移回后 `safeGuardOutOfBoundary=false` → `均值=128.83 方差=61.58` | `模拟器已验证` |
| 模拟器：`avatar travel` 累计 723.47 m | 画面仍是天空 + 地形（ASCII 预览有天际线与地面分带），护界始终保持 false | `模拟器已验证` |
| 模拟器：`avatar stick 0.8 0` 走 6 s | 世界平移 +6.12 m（723.47 → 729.59），护界保持 false | `模拟器已验证` |
| 模拟器：相机注入 `in-place` ±35° / 60° | `tool_status=SUCCESS`；`surface world` 的 `forward` 逐次跟随（y=−0.01 → +0.56） | `模拟器已验证` |
| 真机 | 未做。护界半径、真机上"世界平移时护界是否仍由物理位置决定"需实测 | `未验证` |

取证帧：`.tmp-shots/egress-travel/`（`23-back-at-origin.png` 723 m 平视、`24-720m-up35-cloud.png`
抬头 34°、`30-head-moved4m.png` 护界被触发、`31-head-back.png` 移回后恢复）。

## 5. 未决问题

1. **真机护界半径与判定**：模拟器上"物理前移 4 m"触发；真机的安全区可能是用户画的边界而非 1.5 m 球。
2. **世界平移时物理位置是否会被"拉回"**：模拟器上头部读数不随世界平移变化（世界动、人不动），
   真机上是否同样不参与护界判定，未验证。
3. **`avatar travel` 是不是该给产品用**：当前只作调试后门。若以后要做"快速旅行"，
   必须按 `first-principles.mdc` §四 换成连续运动学（可见中间帧），不能直接摆位。
4. **相机注入的持久性**：`pico-cli` 的注入在应用重启 / 模拟器重启后是否复位未验证；
   取证脚本不能假设它一直是水平。
