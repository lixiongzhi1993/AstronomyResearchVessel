# 星舰浏览器：3D / 180° / 360° 视频与网页的集成调研（2026-12-06）

- 状态：**调研 + 方案**（未实施；平台能力有 3 个必须实测的问号，见 §4）
- 触发：Full Stage 是全屏独占，玩家用不了别的 app（看视频 / 查资料必须摘头显退出），
  需要一个**应用内**的浏览能力来部分弥补
- 影响面：需求 · 设计 · 后续新增模块 `browser`（不改现有模块内部）
- 档位：本文件里所有平台结论都标了档位；`未验证` 的部分集中在 §4，必须实测后才能开工

> ⚠️ **2026-12-06 更新（先读这条）**：§4 的 **Q1（"视频帧能否变成 `TextureResource`"）已作废**。
> 本项目 BOM `6.2.8` 里有平台自带的 `CypressMediaPlayer` + `VideoPlayerComponent`
> （`本机核实`，签名见 [KB 07](../knowledge-base/pico-spatial-runtime/07-window-and-video.md) §5），
> 视频直接由 SDK 内部解码并贴到网格，**不需要**"解码成 Bitmap 再上传"（那条路每帧 800–919 ms 只够看静帧）。
> 因此 **S2 之后的实施路径改为走平台播放器**，投影几何 / 眼别拆分这件事也从"自建球面 + 自建 UV"
> 变成"选 `VideoDimensionMode` + 选网格形状"。
> 现行方案（含平板多媒体 App 与系统显示屏）以
> [**media-player-app.md**](media-player-app.md) 为准；本文件保留"网页浏览"那半边（Q2）与选型论证。

---

## 0. 一句话结论

**分两件事做，别混成一件**：

1. **视频播放**（2D / 3D SBS·TB / 180° / 360°，含立体）—— 这是本项目能自己做完的：
   媒体解码交给 `Media3`（Apache-2.0），投影（球 / 半球 / 平面）与双眼拆分是**纯函数 + 自建网格**，
   JVM 可测，不依赖浏览器引擎。
2. **网页浏览**（HTML / 在线视频站）—— 这需要浏览器引擎。**不要在项目里从零写**，
   两条候选：`Wolvic`（MPL-2.0，已有 Pico 支持）或系统 `WebView` 渲染到纹理。
   后者有一条**必须先验证的平台问号**（§4 Q1），验不通就只能走 Wolvic 的路子。

---

## 1. 需求拆解（可验收的四条）

| # | 能力 | 判据 |
| --- | --- | --- |
| B1 | 2D 视频 / 网页 | 一块可调距离与尺寸的平面屏，左右眼看到同一幅 |
| B2 | 3D 视频（SBS / TB） | 左右眼分别取左右半幅，**没有串眼**，合像后深度正确 |
| B3 | 180° 立体视频 | 半球贴图，左右各半幅，视点固定在半球中心，转头不露黑边 |
| B4 | 360° 全景（单目 / 立体 LR） | 整球贴图，接缝不可见；立体时按经度对半拆 |

**不属于本轮**：DRM 流媒体、弹幕、多标签、书签同步、扩展。

---

## 2. 可借鉴的开源项目（许可已核对）

| 项目 | 许可 | 覆盖 | 可直接借鉴什么 | 结论 |
| --- | --- | --- | --- | --- |
| [Igalia/wolvic](https://github.com/Igalia/wolvic)（984★） | **MPL-2.0**（文件级 copyleft） | 完整 XR 浏览器，Gecko 与 Chromium 双版本；官方支持 **Pico Neo3 / Pico4 / Pico4E** | 投影模式枚举、全屏视频接管、双眼拆分策略、`mozVideoProjection` 那套"用 URL 参数声明投影"的约定 | **首选参考**；若真要内嵌引擎，优先拿它 |
| Wolvic 的投影模式表 | 同上 | `2D / 360 / 360s / 180 / 180lr / 180tb / 3d` | 七种模式的**命名与语义**直接照抄（用户可预期） | 直接采用这套枚举 |
| [Media3 / ExoPlayer](https://developer.android.com/media/media3/ui/surface) | **Apache-2.0** | 解码 + 输出到 `Surface` | `SphericalGLSurfaceView` 的**思路**（SurfaceTexture → GL 球面），以及 `CameraMotionListener` 的元数据通路 | 思路可用；**代码不能直接用**（它是 GLSurfaceView，平台没有 GL 入口） |
| [Google VR Video360 示例](https://developers.google.com/vr/android/samples/video360) | Apache-2.0 | 360 单目球面播放 | "球面网格 + `GL_TEXTURE_EXTERNAL_OES`"的完整链路说明 | 已归档（2019），只当原理参考 |
| Android `WebView`（系统组件） | Apache-2.0 | 网页渲染 | 若能渲染到纹理，是最省事的一条 | 见 §4 Q1 |

**明确不用**：任何 GPL 系播放器内核（mpv / VLC 的 GPL 部分）—— 会传染整包；
有 LGPL 的用法但需要动态链接与可替换性证明，赛事仓库要公开，代价不划算。

---

## 3. 方案

### 3.1 模块边界（删掉它不影响其它模块）

```
com.spacetraveler.browser
├─ BrowserProjection.kt      // 纯函数：投影模式 → UV / 眼别映射（JVM 可测）
├─ BrowserGeometry.kt        // 纯数据：球 / 半球 / 平面的顶点（单位球）
├─ BrowserSurfaceSpec.kt     // 屏幕尺寸 / 距离 / 曲率（玩家可调）
├─ VideoTextureSource.kt     // 接口：谁把一帧变成 TextureResource
└─ adapter/
   ├─ BrowserScreenRig.kt    // 平台：建网格 + UnlitMaterial + 贴图替换
   └─ Media3TextureSource.kt // Media3 解码 → 位图 → TextureResource（若可行）
```

- 领域层（前 4 个文件）**不 import `com.pico.spatial.*`**（`modular-decoupling.mdc`）。
- 新增一种输入 / 解码方式 = 新增一个 `VideoTextureSource` 实现 + 组合根一行。

> **2026-12-06 修订**：视频这半边不再走 `VideoTextureSource`（平台自带播放器，见顶部修订块）。
> 现行模块名是 `com.spacetraveler.media`（`MediaProjection` / `MediaPanelSpec` / `MediaSessionState`
> + `adapter/MediaScreenRig` / `MediaPlayerRig` / `MediaImmersiveStage`），见
> [media-player-app.md](media-player-app.md) §3.1。本节的 `browser` 骨架只留给**网页浏览**那半边
> （一旦 Q2 验通才会用到）。

### 3.2 投影的纯函数契约（先把这块做掉，与平台无关）

```kotlin
/** 投影模式：命名照抄 Wolvic，玩家可预期。 */
enum class BrowserProjection { FLAT_2D, FLAT_3D_SBS, FLAT_3D_TB, SPHERE_360, SPHERE_360_SBS, HEMI_180, HEMI_180_LR, HEMI_180_TB }

/**
 * 一只眼睛在某个投影下的 UV 采样。
 *
 * @param directionUnit 眼睛 → 屏幕上这一点（单位向量，屏幕坐标系：-Z 为正前）
 * @param projection 投影模式
 * @param eye 0 = 左眼，1 = 右眼（单目模式忽略）
 * @return uv（u 已含左右半幅偏移）；方向不可见（半球背面）时返回 null
 */
fun sampleUv(directionUnit: Vec3, projection: BrowserProjection, eye: Int): Vec2?
```

**可测的判据（纯函数，直接写 JVM 测试）**：

| 判据 | 断言 |
| --- | --- |
| 单目不串眼 | `SPHERE_360` 下两眼 uv 相同 |
| SBS 不串眼 | 左眼 u ∈ [0,0.5)，右眼 u ∈ [0.5,1) |
| TB 不串眼 | 左眼 v ∈ [0,0.5)，右眼 v ∈ [0.5,1) |
| 半球背面 | `HEMI_180` 下 `directionUnit.z > 0` 返回 null（不画成拉丝） |
| 接缝连续 | 360° 在 ±180° 处 u 差 < 1 像素（`u` 环绕 0/1 归一） |

### 3.3 平台侧（网格 + 无光照材质）

- 球 / 半球网格：`UnlitMaterial` + `CULLING_NONE`，双面可见（转头看到内壁）。
- 贴图替换：每帧 `setBaseColorTexture(新图)` + `close(旧图)`（KB C50：**不能在主线程建图**）。
- 屏幕摆放：可调距离 1.5–6 m、尺寸 1–8 m，锚定在飞船坐标系（转身不会跟着脑袋飘）。

---

## 4. 开工前必须实测的三个问号（`未验证`）

| # | 问题 | 为什么是硬阻塞 | 怎么验 | 验不通的退路 |
| --- | --- | --- | --- | --- |
| Q1 | ~~能否把 Android `Surface` / `SurfaceTexture` 的**视频帧**变成 `TextureResource`？~~ **2026-12-06 作废**：平台自带 `CypressMediaPlayer` + `VideoPlayerComponent`，直接解码上网格，不必走 Bitmap 上传 | —— | 只需实测「模拟器能否出第一帧」（改到 [media-player-app.md](media-player-app.md) §5 的 Q-A） | 降分辨率 / 低帧率；或只在真机播，模拟器只验状态机 |
| Q2 | 在 Full Stage 里能否创建**2D Android 窗口**（`WebView` 放进去）？ | 这是"网页浏览"最省事的路；能就能用系统 WebView，不能就要内嵌引擎 | 探针：起一个 `WebView` 装进 2D 容器 / `WindowContainer`，看是否上屏、是否被 Stage 顶掉 | 走 Wolvic 路线（内嵌 GeckoView / Chromium），**工作量按月计** |
| Q3 | 真机解码上限 | 4K/8K 全景视频能否硬解，决定"能放什么" | `Media3` 试播 4K / 8K 各一段，看 `MediaCodec` 是否回落软解、帧率与温度 | 规格上限写进 UI（"本站支持到 4K"），不做超限播放 |

> **纪律**：Q1/Q2 是"平台能不能"的问题，属 `research-before-decide.mdc` 的范围 ——
> **实测前不许动工**，也不许在文档里写成"已支持"。

---

## 5. 实施顺序（每步独立可验收）

| 步 | 内容 | 依赖 | 验收 |
| --- | --- | --- | --- |
| S0 | `BrowserProjection` + `BrowserGeometry` 纯函数与单测 | 无 | 5 条判据全绿（§3.2） |
| S1 | `BrowserScreenRig`：屏幕上屏，贴一张静态 360 图 | 无 | 转头能看到完整球面，接缝不可见 |
| S2 | `VideoTextureSource` 探针（Q1） | Q1 | 单帧耗时 + 能否连续播放 |
| S3 | 播放 2D / SBS / TB | S2 可行 | B1 / B2 |
| S4 | 播放 180 / 360 | S2 可行 | B3 / B4 |
| S5 | 网页浏览（Q2 决定走 WebView 还是引擎） | Q2 | B1 的网页分支 |

**S0 + S1 与平台问号无关，可以立刻做**；S2 之后全部取决于 Q1。

> **2026-12-06 修订**：S2 的"探针"已换成交付路径 —— 播放走 `CypressMediaPlayer` +
> `VideoPlayerComponent`，投影走 `VideoDimensionMode` + 球/半球网格，不再自建
> `VideoTextureSource`。新的实施顺序见 [media-player-app.md](media-player-app.md) §6。

---

## 6. 与 Full Stage 限制的关系（说清楚"弥补到什么程度"）

| 能做 | 不能做 |
| --- | --- |
| 看本地 / 直链的 2D、3D、180°、360° 视频 | 任意网站的完整交互（除非 Q2 通） |
| 看 360° 全景图、球面照片 | DRM 流媒体 |
| 在飞船里留一块"信息屏"（可作为后续星图 / 手册的载体） | 多标签、扩展、书签同步 |

**不要把这条写成"替代浏览器"**：它替代的是"为了看一段视频必须摘头显退出"这一个痛点。

---

## 7. 未决问题（需要负责人拍板）

1. **视频优先还是网页优先**？本文件按"视频优先"排（S0–S4 先做），因为它的平台风险最小。
2. **要不要内嵌完整引擎**（Wolvic/GeckoView）？代价是包体 +150 MB 量级与长期维护，
   只有在 Q2 验不通、且"必须能上任意网站"时才值得。
3. **屏幕是否跟随飞船**：锚定在飞船上（转身会离开视野）还是"可召唤的面板"（默认藏起来）？
   倾向后者（与平板 / HUD 的交互一致），但会多一套召唤手势。
4. **音频**：平台的空间音频接口未核实；先做 2D 立体声，不做 HRTF。

---

## 8. 与其它文档的关系

- 平台能力与限制：`docs/knowledge-base/pico-emulator/06-api-surface.md`（KB C50 的 `TextureResource.create` 成本）
- 交互与指针：`.cursor/rules/pointer-cursor.mdc`
- 双路径与降级：`.cursor/rules/gpu-dual-path.mdc`
- 资产与许可：`.cursor/rules/asset-sourcing.mdc`
