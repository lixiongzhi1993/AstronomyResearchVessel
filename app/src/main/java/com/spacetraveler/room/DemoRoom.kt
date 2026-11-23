package com.spacetraveler.room

import com.spacetraveler.math.Vec3

/**
 * 演示房间（缺口 #3 的兜底）：一份**程序化生成的规则房间**扫描数据。
 *
 * ## 什么时候用
 *
 * 只由玩家在平板上一键选择（「使用演示房间」），**不自动顶上**真扫描：
 * 失败态是"没有空间数据"（模拟器 / 真机房间没扫 / 权限被拒），
 * 这时候如果没有兜底，舷窗编辑器就完全用不了，连"这个应用长什么样"都看不到。
 *
 * ## 为什么不是"编造真实房间"
 *
 * `room/RoomScanSources.kt` 里明确写着"返回空扫描而不是编造一个房间"，理由是不让人
 * 误判吸附逻辑已经对了。演示房间**不违反**那条：它的来源标识是 [DEMO_ROOM_SOURCE]，
 * 日志与平板界面都明说"演示房间"，而且：
 *
 * - 不读存档（真房间的存档拿到演示几何上会全部变成悬浮玻璃）；
 * - 不写存档（否则玩家在演示房间里的改动会覆盖真实布置）。
 *
 * ## 几何
 *
 * 以 Stage 原点（玩家脚下）为房间中心，**朝 −Z 的一面是前墙**（与 Stage 约定一致）：
 *
 * | 面 | 中心（米） | 法线 | 半宽 × 半高（米） |
 * | --- | --- | --- | --- |
 * | 前墙 | (0, 1.3, −2.6) | +Z | 3.00 × 1.30 |
 * | 后墙 | (0, 1.3, +2.6) | −Z | 3.00 × 1.30 |
 * | 左墙 | (−3.0, 1.3, 0) | +X | 2.60 × 1.30 |
 * | 右墙 | (+3.0, 1.3, 0) | −X | 2.60 × 1.30 |
 * | 地板 | (0, 0, 0) | +Y | 3.00 × 2.60 |
 * | 天花板 | (0, 2.6, 0) | −Y | 3.00 × 2.60 |
 *
 * 房间 6.0 × 5.2 × 2.6 m：够装 1.2 × 0.8 m 的窗（要求墙高 ≥ 1.75 m），
 * 前墙比后墙宽，`noseWall()` 会稳定选到前墙。**不写随机**：同一个版本每次都是这间屋，
 * 验收读数才可对比。
 */
const val DEMO_ROOM_SOURCE: String = "demo://fixed-room"

/**
 * 这面墙的宽（米，x 方向跨度）。取 6.0 是为了让 1.2 m 的窗横向还能挪 ±2.3 m。
 */
private const val DEMO_ROOM_WIDTH_M = 6.0f

/**
 * 进深（米，z 方向跨度）。取 5.2 而不是 6.0：前后墙面积不同，`noseWall()` 的"最大墙"
 * 判据才有唯一解，不会靠列表顺序决胜。
 */
private const val DEMO_ROOM_DEPTH_M = 5.2f

/**
 * 墙高（米）。2.6 m 是普通住宅层高；扣掉窗台 0.95 m 后还剩 0.85 m 装 0.8 m 高的窗，
 * 正好落在"放得下"的边界内侧。
 */
private const val DEMO_ROOM_HEIGHT_M = 2.6f

/** `WallPlane` 不用补丁（`patches` 为空 ⇒ 覆盖率视为 1），这里只用来把四面墙说清楚。 */
private fun verticalWall(centerX: Float, centerZ: Float, normal: Vec3, halfWidth: Float): WallPlane =
    WallPlane(
        center = Vec3(centerX, DEMO_ROOM_HEIGHT_M / 2f, centerZ),
        normal = normal,
        halfWidth = halfWidth,
        halfHeight = DEMO_ROOM_HEIGHT_M / 2f,
        semantics = "WALL(demo)",
    )

/**
 * 造一份演示房间的扫描数据。
 *
 * 四面墙按"前 → 后 → 左 → 右"排列：`buildRoomSurfaces` 的方位分类不看顺序，
 * 但换墙轮换与日志读数的顺序与这里一致，排查时更好对照。
 *
 * @return 一份来源为 [DEMO_ROOM_SOURCE] 的扫描数据（四面墙 + 地板 + 天花板）
 */
fun demoRoomScan(): RoomScan =
    RoomScan(
        source = DEMO_ROOM_SOURCE,
        walls =
            listOf(
                // 前墙：中心在 −Z，法线朝 +Z（指向房间内、指向玩家）
                verticalWall(
                    centerX = 0f,
                    centerZ = -DEMO_ROOM_DEPTH_M / 2f,
                    normal = Vec3(0f, 0f, 1f),
                    halfWidth = DEMO_ROOM_WIDTH_M / 2f,
                ),
                // 后墙
                verticalWall(
                    centerX = 0f,
                    centerZ = DEMO_ROOM_DEPTH_M / 2f,
                    normal = Vec3(0f, 0f, -1f),
                    halfWidth = DEMO_ROOM_WIDTH_M / 2f,
                ),
                // 左墙：在 −X，法线朝 +X
                verticalWall(
                    centerX = -DEMO_ROOM_WIDTH_M / 2f,
                    centerZ = 0f,
                    normal = Vec3(1f, 0f, 0f),
                    halfWidth = DEMO_ROOM_DEPTH_M / 2f,
                ),
                // 右墙
                verticalWall(
                    centerX = DEMO_ROOM_WIDTH_M / 2f,
                    centerZ = 0f,
                    normal = Vec3(-1f, 0f, 0f),
                    halfWidth = DEMO_ROOM_DEPTH_M / 2f,
                ),
            ),
        horizontalSurfaces =
            listOf(
                HorizontalSurface(
                    kind = HorizontalKind.FLOOR,
                    center = Vec3(0f, 0f, 0f),
                    halfWidth = DEMO_ROOM_WIDTH_M / 2f,
                    // 地板的面内 y 轴是 −Z，所以"半高"是进深的一半
                    halfHeight = DEMO_ROOM_DEPTH_M / 2f,
                    semantics = "FLOOR(demo)",
                ),
                HorizontalSurface(
                    kind = HorizontalKind.CEILING,
                    center = Vec3(0f, DEMO_ROOM_HEIGHT_M, 0f),
                    halfWidth = DEMO_ROOM_WIDTH_M / 2f,
                    halfHeight = DEMO_ROOM_DEPTH_M / 2f,
                    semantics = "CEILING(demo)",
                ),
            ),
    )

/** 这份扫描是不是演示房间（日志 / 存档闸门都用同一判据，不许各自比字符串）。 */
val RoomScan.isDemoRoom: Boolean
    get() = source == DEMO_ROOM_SOURCE
