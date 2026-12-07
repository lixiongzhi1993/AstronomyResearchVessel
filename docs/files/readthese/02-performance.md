# 真机（PICO Space Pro）地表渲染性能基线

- 建立时间：**2026-12-06**
- 适用设备：PICO Space Pro（OS 6.3.0，`ro.serialno=PB3110MGLB140225B`，无线调试 `192.168.31.124:8091`）
- 档位：**全部为真机实测**（`res` 读数，非模拟器）
- 读法：`res reset` → 等 8–12 s → `res`。**只信帧率与帧体**；
  `gpubusy` 的 1 s 窗口噪声很大（同版本连测可读到 51.7% / 90.6% / 99.1%）。

---

## 0. 一句话结论

**地表的主要 GPU 成本不是云，而是「合成天空着色器」和「地形」两条。**
关掉云之后帧率几乎不回来（10.7 fps），关掉地形才能把 GPU 从 99% 降到 64%。

---

## 1. 三层天空的成本（地球 DOCKED，同一落点）

| 配置 | fps | 帧体 | GPU | 说明 |
| --- | --- | --- | --- | --- |
| 合成天空 + 体积云（`cloud mode gpu`） | **2.4** | 24.2 ms | 99.5% | 默认档（改动前） |
| 合成天空 + 云量 0（`cloud coverage 0`） | **3.4** | — | 99.3% | **云没了，帧率没回来** |
| 合成天空 + 关云（`surface world cloud off`） | **10.7** | 64.9 ms | 99.4% | **仍是全屏片元** |
| 顶点色云 + 无云（`cloud mode vertex`） | 32.7 | 21.8 ms | — | 顶点色路径 |
| **贴图云（`cloud mode texture`，新默认）** | **27.3–35.8** | 21.5–24.0 ms | 99% | 一次纹理采样 |
| 贴图云 + 关地形 | 28.5 | 27.2 ms | **64.0%** | 地形是第二道瓶颈 |

**结论**：

1. 「合成天空」（`ShaderDomeGpu`：大气散射 + 空气透视 + 体积云同一个片元）**单独就吃满 GPU**。
   关云只缩了步进循环，片元成本还在 ⇒ 用户说的「无云层也卡顿」。
2. 用户说的「雾」就是这一层大气渐变（读作"雾"），不是 `airDome` 空气透视层。
   `airDome` 是 3 185 顶点的顶点色薄片，实测开/关对帧率**无显著影响**（27.2 vs 27.3 fps）。
3. 贴图云（顶点色天空 + 768×193 预烘位图）回到 27–36 fps，是当前可用的默认档。

---

## 2. 地形的成本（贴图云下隔离）

| 配置 | fps | GPU |
| --- | --- | --- |
| 贴图云 + 地形（63 tile） | 27.3–27.5 | 99.1–99.2% |
| 贴图云 + 关地形（`surface world terrain off`） | 28.5 | 64.0% |

⇒ 地形把 GPU 推到饱和。**继续提帧率要动地形（tile 预算 / 片元成本），不是动云。**

---

## 3. 烘焙成本（贴图云）

| 项 | 读数 |
| --- | --- |
| 位图尺寸 | 768 × 193（`0.47°/px`） |
| 真机烘焙 | **17.4–20.8 s**（`CloudDomeTexture.bake`，后台线程） |
| `TextureResource.create` | 与烘焙合计计入上述时间（主线程外） |
| 结论 | 20 s 必须先于穿门跑完 ⇒ **预装期（停靠）起烘** |

**踩坑**：`CloudDomeTextureLayer.idle()` 原来会 `cancel()` 进行中的烘焙；
预装期 `pumpTerrainCover` 起烘、`update` 因图层不可见而 `idle`，两者交替 ⇒
同一份烘焙被反复取消，日志表现为"永远在开始烘焙、永远没有就绪"（实测白付 8 s）。

---

## 4. 判据写法（可复用）

```powershell
$base = "http://192.168.31.124:8766/cmd?c="
# 1) 重新开始统计
Invoke-WebRequest ($base + "res%20reset") -UseBasicParsing | Out-Null
# 2) 等 10 s（不要更短：样本太少，gpubusy 噪声大）
Start-Sleep -Seconds 10
# 3) 读
(Invoke-WebRequest ($base + "res") -UseBasicParsing).Content
```

- **只信** `帧 样本=… 间隔均=… 帧体均=… → Nfps` 与 `帧体均`。
- `GPU 占用` 只用作"是不是 GPU 端饱和"的粗判（99% = 饱和，60% 头 = 未饱和）。
- 换档后**至少等 6 s** 再 `res reset`（脚本切换有延迟）。

---

## 5. 相关

- 缺陷记录：[`docs/bugs/BUG-0280`](../../bugs/BUG-0280-surface-egress-stutter-volumetric-sky-shader.md)
- 修改报告：[`docs/changes/2026-12-06-surface-cloud-texture-mode.md`](../../changes/2026-12-06-surface-cloud-texture-mode.md)
- 连接 / 取日志 / 截图：本目录 [`00-index.md`](00-index.md)、[`01-hardware.md`](01-hardware.md)
