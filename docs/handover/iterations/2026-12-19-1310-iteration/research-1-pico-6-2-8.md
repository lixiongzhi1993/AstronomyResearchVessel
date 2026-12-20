# R1 房间基准选型

## 1. 问题定义

既有回正会收起设备、重吸墙、重扫并写档。需区分物理房间相对布局和头显相对飞控。

## 2. 检索记录

检索词为 PICO Spatial SDK WorldTrackingManager、MeshTrackingManager 和 Recenter。2026-12-19 核对资料，均只读接口与说明，不引入外部代码。

| 来源 | 版本 | 许可 | 借鉴 |
| --- | --- | --- | --- |
| [官方锚点](https://developer.picoxr.com/zh/document/spatial-sdk/spatial-anchor/) 与本机 .pico/6.2/agent-vault/spatial | BOM 6.2.8 公共签名 | 厂商文档 | 创建和按 UUID 重新加载、UPDATED 通知 |
| [官方网格示例](https://github.com/Pico-Developer/PICO-Spatial-SDK-Sample-SpatialMesh) | main 资料页 | 未核实，不复制 | 网格与碰撞同源，不能证明坐标跨重置不变 |
| [实体变换说明](https://developer.picoxr.com/document/spatial-sdk/spatial-anchor/) 与本地 core.ecs API | 6.2 | 厂商文档 | 按 Stage 和实体局部空间换算 |

## 3. 候选方案

A 只换追踪输入会漏掉合成器管理的相机，无法保证渲染。B 用房间根和实体局部输入，改动覆盖所有舱内挂载点，可由射线和窗面交点闭环验证。推荐 B。

## 4. 第一性原理裁决

保持模拟和舷窗逻辑坐标，统一改父变换；飞控按头显档案例外处理。房间锚点不使用飞船标定模型。

## 5. 结论与验收判据

采用 B。多次复核不漂移，移动转身仍保留真实运动。失败时不覆盖可信基准，过期结果作废。

## 6. 未采纳与风险

无独立佩戴位和 Home 回调的公开证据。MeshAnchor 提供局部顶点、变换和 UUID，未保证重定位后 UUID 连续或读取必定刷新。禁止用单个分块或头姿差强制移动。
