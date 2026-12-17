# BUG-0408 星图掐捏放大后天体外观与类型不符

2026-12-18 · 首次报告 · 模拟器已验证，真机待验。

## 现象与复现

展开太阳系后，掐捏火星看到蓝海绿地，掐捏金星看到巨行星条带。修复前的 JVM 回归测试命中火星 ID，随后在火星表面暖色像素占比断言失败。

## 根因

按[星图设计 §7.2](../design/immersive-star-map.md#72-星光与选中影像)，光圈内的天体应沿用原始天体外观。`ChartFlightMap.bodyItems` 用列表下标循环分配小球颜色，`ImmersivePreviewFactory` 用星图 ID 种子中的一位决定条带，`ImmersiveSurface` 用蓝色分量大于红色分量判断海洋。即使选中和贴图绑定的 ID 都正确，生成的图也可能不匹配。

[BUG-0132](BUG-0132-mars-rendered-with-earth-template.md) 已统一飞行和着陆时的气候判据。星图另有一套缩略贴图生成逻辑，原有测试只覆盖确定性和接缝。[BUG-0397](BUG-0397-chart-body-material.md) 记录的是换选时的材质生命周期。

## 修复

在所属行星系内按飞行目标 ID 匹配天体。轨道小球与放大预览共用同一份 `ImmersiveBody`。颜色来自 `SystemSkyLayout`，行星类型和气候来自 `PlanetLanding`。星图 ID 种子只控制图案细节。

地球、火星、木星、土星在已有的后台贴图任务内解码内置全球图，缩到 384 × 192 并按航点的经度约定采样。其余天体或读图失败时按类型生成。保留原来的换选过期检查与两个常驻球体。

## 回归与验证

1. [ImmersiveSystemTest](../../app/src/test/java/com/spacetraveler/starmap/immersive/ImmersiveSystemTest.kt) 覆盖同一会话内掐捏火星、金星，反转目标顺序并改变显示名，核对太阳系各类天体、全球图来源、经度和接缝。
2. 在模拟器中放出星图，执行 `chart route local`、`chart expand`、`chart list`。用 `cabin hand` 依次注入张掌、捏合和松手。每次核对“掐捏锁定”和“星图天体 已绑定”的完整 ID，再连拍检查外观。
3. 快速切换地球、火星、土星、木星、月球等目标，最后选金星。`chart status` 显示金星、选中球可见、天体贴图就绪，最后一次绑定为 `local/Sol/body/金星`。

| 模拟器掐捏目标 | 选中及贴图绑定 ID | 连拍观察 |
| --- | --- | --- |
| 火星 | `local/Sol/body/火星` | 红褐色岩面与暗色地貌 |
| 金星 | `local/Sol/body/金星` | 浅黄色浓云，无巨行星条带 |
| 地球 | `local/Sol/body/地球` | 可辨非洲、大西洋和欧洲 |
| 木星 | `local/Sol/body/木星` | 明暗交替的暖色纬向条带 |
