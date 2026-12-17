# 修改报告 · 异星系背景与星云配色

2026-12-15 · 用户反馈上一版星云偏亮、颜色变化不足。影响天空背景设计与 `universe` 烘焙代码。

## 1. 变更清单

| # | 类别 | 原来 | 现在 | 依据 |
| --- | --- | --- | --- | --- |
| 1 | 盘面映射 | 未分辨星光形成灰底，暖核周围偏白 | 深蓝暗空、靛蓝与淡紫过渡、暖核 | 核球正对舷窗时占据大面积视野 |
| 2 | 云层着色 | 近景按方向取单一混合谱色 | 区分云团主色与内部受光边缘 | 用户指定参考 SkyboxEditor |

## 2. 变更细节

### 2.1 限制盘面亮度

[背景球设计 §1.5.1](../design/sky-backdrop-and-approach.md#151-星云与天图的同步口径2026-12-06需求-3b) 原有的「前景透射率衰减盘面和远景」仍然成立。对有体积层的网格，`GalaxySkyTexture.kt` 先把显示亮度送入 `NebulaVolume.diskArgb`，扣除 0.05 的灰底，以 RGB(3,4,10) 为暗场基色，保留光源的通道比例并随亮度渐变。再做前景消光和加色。明暗关系与冷暖过渡参考 [Galaxy Explorer 的盘面配色](https://github.com/zjoooooo/galaxy-explorer/blob/2df71512c45e6de15a50f5e36dfd5dbe5e462ecd/index.html#L817)。

### 2.2 同一朵云内有色差

[上一版体积层](2026-12-15-nebula-volume.md) 已沿每个方向积分 12 步。新版在同一循环内积累经过尘埃衰减的亮边贡献。借鉴 [SkyboxEditor 的双色云与独立色相噪声](https://github.com/BinaryConstruct/skyboxeditor/blob/64dbf03b36056d81932523a8c1ac4a4acd69dd93/src/gen/nebulaGen.ts#L187-L221) 及 [Plasma Reef 的内外色](https://github.com/BinaryConstruct/skyboxeditor/blob/64dbf03b36056d81932523a8c1ac4a4acd69dd93/presets/plasma-reef.json)，在扰动后的单位球方向上以 3.6 和 12 两个空间频率采样。前者决定冷暖，后者与亮边一起控制局部变色。暖区从莓红过渡到珊瑚，冷区从蓝紫过渡到冰蓝与局部青色。远云保留部分原始谱色，共同压缩发光峰值。

仅借鉴设计思路，未引入外部源码或纹理。配色为美术处理。未改银河系参考图、独立星核、几何星点位置、飞行姿态逻辑或每帧的材质采样数。

## 3. 文档同步

| 文档 | 内容 |
| --- | --- |
| [天空背景球 §1.5.1](../design/sky-backdrop-and-approach.md) | 补充异星系调色范围与顺序 |
| [修改报告索引](README.md) | 登记本次调整 |

## 4. 验证

| 手段 | 结果 | 范围 |
| --- | --- | --- |
| 模拟器 5064336 号星系 | [舷窗对照](../handover/iterations/2026-12-15-0853-nebula-color/window.png)上旧下新，区域平均码值 120.88 → 50.21，平均 HSV 饱和度 0.155 → 0.467 | 程序化档，偏航 −90°，四连拍，原帧 2064 × 2208，取左上角 (200,605)、1560 × 330 的同一片舷窗，未改曝光 |
| 模拟器 166084 号星系 | [设备烘焙对照](../handover/iterations/2026-12-15-0853-nebula-color/device166.png)上旧下新，全图亮度码值 p99 从 135 降至 56，峰值 232 → 127 | 从应用导出 2048 × 1024 原图，无独立几何星点。旧包与上轮离线图分开统计 |
| JVM 12 步烘焙 | [166084](../handover/iterations/2026-12-15-0853-nebula-color/bands166.png) 与 [5064336](../handover/iterations/2026-12-15-0853-nebula-color/bands506.png) 全图 p99 分别从 137、141 降到 56、61 | 上一轮 12 步与本轮 12 步对照。两张新图相对 48 步参考的中心 1280 × 396 区域通道绝对误差 p99 均为 1/255 |
| 6 个星系的[体积层读数](../handover/iterations/2026-12-15-0853-nebula-color/volumes.txt) | 保留多于无体积层的可见云团和覆盖。166084 为 55 → 85 团，5064336 为 37 → 56 团 | 网格最大通道 ≥ 0.04，四邻域连通且至少 6 个格点。部分淡云压暗后低于阈值，数量低于上一轮高亮版本 |
| 自动检查 | Debug 包构建通过，天空相关 46 项通过，全量 7002 项通过、1 项跳过。资源包和索引校验通过 | `NebulaVolumeTest` 增加暗场、暖核、冷暖色域与亮度上界检查 |

亮度统计按 8 位图像编码值计算 `0.2126R + 0.7152G + 0.0722B`，不代表设备物理亮度。[旧版窗景](../handover/iterations/2026-12-15-0853-nebula-color/west.png)、[新版窗景](../handover/iterations/2026-12-15-0853-nebula-color/westNew.png)、[侧向暗空](../handover/iterations/2026-12-15-0853-nebula-color/turnNew.png)与[全沉浸取证](../handover/iterations/2026-12-15-0853-nebula-color/omni.png)均由项目连拍工具采集。普通窗景中的固定灰环没有随天图转动，隐藏房间与界面后消失，来源未单独定位。全沉浸四帧中两帧完整、两帧被工具排除。未在头显实测。

[模拟器日志](../handover/iterations/2026-12-15-0853-nebula-color/sky-log.txt)中，两张图后台生成分别耗时 19.27 s 和 15.44 s，两次烘焙请求连续排队，期间一次 `skyLayers` 耗时 1837 ms。该次取证包含调试导图与切换，无法单独归因于调色。这轮验证画面，未确认真实跃迁帧率。取证后已撤销测试旋转、退出全沉浸，保留程序化天空预览。
