// 顶点阶段探针（ADR-0022 §2「序 3」欠的那一笔）。
//
// ## 它回答的唯一问题
//
// `Custom Function` 节点能不能在**顶点着色器**阶段求值，以及它的结果能不能
// 通过 `Geometry Modifier` 的 `color` 端口写进顶点色、再由片元的 `Geom Color` 读回。
//
// ## 判据（为什么用 hash 而不是纯色）
//
// 输入是 object 空间位置。`floor(position * 4.0)` 在**顶点**上只取到 8 个唯一值
// （立方体 8 个角），插值后每面是两个大三角形的渐变 —— 一眼能看出 Gouraud 特征。
// 如果这段代码实际被当成**片元**执行，`floor(position * 4.0)` 在面内会切出细密格子。
// 两者形态完全不同，一次截图就能归因。
//
// ## 参数顺序
//
// 必须与 `VertexStageScene.usda` 里 `CustomFunction` 的端口顺序严格一致
// （KB 06 §4.0.4 第 2 条：顺序错了不报错，只是读错量）。

/**
 * 顶点阶段探针函数。
 *
 * @param position object 空间顶点位置（米）。由 `ND_position_vector3` + `space="object"` 给出
 * @param normal   object 空间顶点法线（单位向量）。用来验证法线通道在顶点阶段可用
 * @param color    写回顶点色的值（r = 逐顶点 hash，g = 法线 y 编码，b = 常量哨兵）
 */
void vertexProbe(vec3 position, vec3 normal, out vec4 color)
{
    // 0.25 m 一格（position 单位是米，立方体半尺寸 0.25 m ⇒ 每面角点落在不同格）。
    vec3 cell = floor(position * 4.0);
    // 经典 sin-dot hash：够离散，不需要高质量随机数（只用于区分顶点）。
    float h = fract(sin(dot(cell, vec3(12.9898, 78.233, 37.719))) * 43758.5453);
    color = vec4(h, normal.y * 0.5 + 0.5, 0.25, 1.0);
}
