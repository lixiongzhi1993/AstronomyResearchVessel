# 修改报告：T3 天空穹顶改逐通道份额（天顶真的变蓝）

- 日期：2026-11-28
- 触发：视觉优化待办 V3（`docs/plans/2026-11-27-visual-optimization-backlog.md` §2，负责人选定为本轮第一项）
- 影响面：设计（贴地天空的色相定义）· 代码（`surface`、`surface/adapter`、`tablet/surface`、`math`）
- 档位：**JVM 已验证** · **模拟器已验证**（地球 / 火星）· 真机 `未验证`

## 1. 变更清单（一条一行）

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 设计 | 天顶份额是**一个标量** `AtmosphereSky.brightnessShare`：整颗穹顶只按亮度压暗，天顶与地平线**同色相** | 天顶份额是**逐通道** `AtmosphereSky.zenithShares`：按该天体 `τRayleigh_c + τMie` 给三通道权重，再锚回同一亮度 `0.18` | 真实天空天顶是深蓝、地平线是发白浅蓝；标量份额等于"把地平线色调暗五倍"（V3 原判据） |
| 2 | 接口 | `AtmosphereSky.brightnessShare(elevationRad): Float` 是唯一入口 | 新增 `AtmosphereSky.shareAt(elevationRad, zenithShares): LinearRgb`；`brightnessShare` 保留为 `shareAt(..., uniformZenithShares()).red`（逐值不变） | 旧入口语义只够"亮度"，新入口要带色相；保留别名让既有锁与调用点逐值不变 |
| 3 | 接口 | `groundSkyLook(...)` 无大气剖面参数；返回 `horizon` | 新增可选参数 `profile: AtmosphereProfile? = null`；`GroundSkyLook` 新增字段 `zenithShares` 与派生属性 `zenith` | 份额由天体剖面决定；缺省值让所有旧调用点逐值退回旧行为 |
| 4 | 代码 | `AtmosphereDomeMesh` 顶点色写 `Color4(share, share, share, 1f)` | 写 `Color4(share.red, share.green, share.blue, 1f)` | 顶点色是份额唯一的载体（基色每帧写、昼夜不重建网格） |
| 5 | 代码 | 穹顶网格只在半径变化时重建 | 半径 **或** 天顶份额变化时重建（`1e-3` 浮点容差）；份额是会话级常量 | 份额被烘进顶点色；不重建就会"换天体不换天顶色" |
| 6 | 代码 | `SurfaceAmbientLight` 的上半球按标量 `brightnessShare` 压暗 | 上半球按 `shareAt(elevationRad, zenithShares)` 逐通道调制；`SurfaceAmbientRig.signatureOf` 纳入份额 | I2 不变式：地面物体收到的环境光必须与穹顶同色相，否则"天蓝、机身泛灰" |
| 7 | 新增能力 | — | `LinearRgb.modulate(share)`：逐分量相乘（线性光） | 天顶色 = 地平线色 × 份额，语义与 `lerp` 不同，写成函数避免各处手写三个乘法 |

## 2. 每条变更的展开

### 2.1 天顶份额从标量变逐通道

- **原来的设计**（`AtmosphereSky.kt` 旧版 `brightnessShare`，本报告落地前的原文）：
  「天顶亮度占"地平线亮度"的份额 0.18」—— 一个 `Float` 同时被写进三个颜色通道。
  穹顶顶点色因此是 `(0.18, 0.18, 0.18)` 这类灰阶，天顶的方向只是"更暗的地平线"。
- **新的设计**：

  ```
  w_c     = τRayleigh_c + τMie                 // 该通道的散射效率（一阶代理）
  share_c = 0.18 × w_c / luminance(w)          // 锚回 ZENITH_BRIGHTNESS_SHARE
  shareAt(仰角, zenithShares)                   // 地平线 (1,1,1) → 12° 以上落到 share_c
  ```

  - 地球：`τRayleigh = (0.049, 0.115, 0.281)`、`τMie = 0.028` ⇒ 份额 `(0.105, 0.182, 0.378)`
    —— **B/R = 3.6**，即天顶蓝分量是红分量的 3.6 倍。
  - 火星：`τMie = 0.90` 远大于 Rayleigh ⇒ 份额 `(0.179, 0.180, 0.181)` —— 三通道几乎相等，
    天顶保持奶油色，**不会**出现地球蓝。
  - 无大气 / 缺剖面 / 总权重 ≈ 0：逐值退回 `(0.18, 0.18, 0.18)`。
  - 亮度锚不变：份额的 Rec.709 亮度恒等于 `ZENITH_BRIGHTNESS_SHARE = 0.18`，
    所以「天顶比地平线暗五倍」这条观感判据不被破坏，只多出"更蓝"。
- **为什么改**：V3 的缺口 —— 臭氧 / Rayleigh 的"天顶更蓝"此前只在 T2 CPU 与深空窗面生效，
  贴地抬头看到的天顶仍是地平线同色相。
- **和原计划的一处偏离**：计划里写的是 `skyShareColor(elevationRad, sunUp, ozoneTau)`，
  把太阳高度角也作为份额输入。实现改成**只跟天体剖面有关、与昼夜无关**，理由是
  份额要烘进顶点色，而平台建网格一次 0.5–1 s（KB 06 §7.4），不能逐帧重建；
  昼夜与暮光的色相变化已经由**地平线基色**（`horizonColor`）承担。
  这一条写进 §5「没覆盖的」。
- **影响**：
  - `AtmosphereDomeMesh.kt`（顶点色）、`SurfaceBandAssembly.kt`（网格缓存签名）、
    `SurfaceAmbientLight.kt` / `SurfaceAmbientRig.kt`（环境光贴图）、
    `SurfaceWorldRig.kt` / `PortholeEditorHost.kt`（组合根传剖面）；
  - 既有锁逐值不变：`uniformZenithShares` 路径下 `shareAt` 的三通道恒等于旧 `brightnessShare`。
- **没覆盖的**：暮光时段臭氧沿太阳长斜程抽走红光这一**逐帧**成分；真机验证。

## 3. 文档同步

| 文档 | 改了什么 |
| --- | --- |
| `docs/plans/2026-11-27-visual-optimization-backlog.md` | V3 由「未开始」改为 ✅ 已结案，写入判据读数与取证姿势；§"下一步"改为 V6 剩余 / V7 / V10 / V12 |
| `docs/changes/README.md` | 新增本报告一行 |
| `app/src/main/java/com/spacetraveler/surface/AtmosphereSky.kt` | 类注释与 `zenithShares` / `shareAt` 的 KDoc 直接写公式、依据与"不随昼夜变化"的理由 |
| `app/src/main/java/com/spacetraveler/surface/adapter/AtmosphereDomeMesh.kt` | 文件头注释补 V3 与"份额尚未在窗内证实"的指针（BUG-0164 已修，但窗内取证另案） |

## 4. 验证

| 手段 | 结论 | 档位 |
| --- | --- | --- |
| `AtmosphereSkyTest` 新增 6 例 | 地球份额偏蓝且亮度锚 0.18 / 火星近中性 / 无剖面逐值退回 / 地平线三通道为 1 / 天顶 B−R 为正 / 顶点色逐通道烘焙 —— 全绿 | JVM 已验证 |
| `SurfaceAmbientLightTest` 新增 1 例 | 环境光贴图上半球与穹顶同一曲线、天顶偏蓝 | JVM 已验证 |
| `.\gradlew.bat :app:testDebugUnitTest` | 全量 0 失败 | JVM 已验证 |
| 模拟器 · 地球（45°N 0°E，贴地出舱，`surface world ship off` + `terrain off`） | 穹顶自身贡献：天顶 `(34.1, 63.0, 110.0)`，**B/R = 3.23**；近地平线 `(139.9, 156.1, 171.6)`，**B/R = 1.23**；关掉穹顶后**地平线以上**逐条带均值 ≤ 0.4/255
⇒ 这些像素全部来自穹顶。份额日志 `天顶份额=(0.105, 0.182, 0.378)` | 模拟器已验证 |
| 模拟器 · 火星（贴地出舱，同一姿势） | 份额 `(0.179, 0.180, 0.181)`；天顶 `(63.1, 42.1, 18.1)` B/R=0.29，地平线 `(147.5, 102.6, 51.7)` B/R=0.35 ⇒ **同色相压暗，没有地球蓝** | 模拟器已验证 |
| 真机 | 未做 | 未验证 |

### 取证姿势（重要，否则判读会被船体挡住）

贴地出舱后**飞船船体占满画面上半部分**。第一次按"看天顶"取景时，天顶像素其实是深绿近黑的船壳
（`(7.5, 10.8, 6.4)`），把穹顶关掉画面也不变 —— 差点误判成"穹顶没画"。
判读天顶必须：

```powershell
.\tools\debug\send-command.ps1 "surface world ship off"
.\tools\debug\send-command.ps1 "surface world terrain off"   # 只留穹顶，地平线以下也看得见
.\tools\debug\send-command.ps1 "surface world dome off"      # A/B 的对照帧
```

`surface world` 这几个开关只改 `debug*` 字段，产品路径恒为 `true`（见 `SurfaceWorldRig.applySky`）。

## 5. 没覆盖的

| 项 | 为什么可以没有 |
| --- | --- |
| 暮光时段臭氧沿太阳斜程抽红（逐帧成分） | 需求是"落地抬头天顶更蓝"；份额烘死在顶点色里，逐帧色相变化会逼出每帧重建网格（0.5–1 s/次，KB 06 §7.4）。留给 T2 GPU 两档与后续"臭氧层"项 |
| 窗内（舷窗）天顶读数 | 100 m 地球窗内画的是 T2，不是这层穹顶；T3 窗内的穹顶取证是 BUG-0164 的复测项，不在本轮判据里。本轮判据用**地表 Stage 整幅**，那是穹顶唯一大面积可见的出口 |
| 真机 | 本轮没有真机；份额是纯 Kotlin 常量，与设备无关，真机风险集中在渲染管线（同一材质路径） |

## 6. 未决问题

1. `HORIZON_BAND_DEG = 12°` 是否在有逐通道份额后仍然合适：12° 是当年按"窗内竖直半视场 5°"
   定的；地表 Stage 的全景视角下这段亮带只占屏幕约 1/6，人眼判据尚未采集。
2. 火星的 `τMie` 目前让三通道差 1%（0.179/0.180/0.181）。真实火星天空**日落时**会偏蓝
   （前向散射），但那属于 T2 逐像素路径，不在本层的表达式里。
