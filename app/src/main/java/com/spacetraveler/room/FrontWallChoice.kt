package com.spacetraveler.room

import com.spacetraveler.math.Vec3

/**
 * 舷窗 / 望远镜 / 风挡共用的「前墙」选择 —— **几何唯一出口**。
 *
 * ## 为什么抽成一个函数
 *
 * 2026-12-05 用户报"望远镜没贴墙、大舷窗看不到星空"，根因之一是前墙选择曾经分叉：
 * 注册表为空时用 [RoomScan.noseWall]（面积最大的船头墙），非空时改用
 * [RoomScan.bestWall]（离玩家最近的一段墙）。同一次运行里"恢复出舷窗之后的重扫"
 * 会把 `SurfaceKind.FRONT` 换成 0.66 m 外的床头板类碎片，望远镜与离墙窗的默认落面跟着换墙。
 *
 * 现在**一律**先取船头墙，取不到才退回"最近的可承载墙"。前墙同时是
 * 望远镜安装面、离墙窗默认落面、风挡的唯一来源，所以只留这一个入口：
 * 改口径 = 改这一个函数，三个消费方一起变。
 *
 * ## 兜底的已知代价
 *
 * [RoomScan.bestWall] 可能挑到一面刚够承载窗、但比望远镜球冠窄得多的小墙；
 * 那种墙上的锚点会被夹到墙心（见 `TelescopeInstallPlacement.clampWallAnchorX`），
 * 望远镜因此不在玩家正前方。这是"房间只有矮墙"时的退化，不是正常形态：
 * 判据看 `TELESCOPE-INSTALL: 墙=… 锚点x=…` 与 `EDITOR-HOST: …` 的选墙日志，
 * 不要把它当成"贴墙失败"再修一遍。
 *
 * @param windowWidth 窗宽（米）；[RoomScan.bestWall] 用它判断放不放得下
 * @param windowHeight 窗高（米）
 * @param sillHeight 窗台高（米，离地）
 * @param viewerPosition 玩家位置（米，Stage 坐标，原点 = 玩家脚下）
 * @param viewForward 玩家朝向（单位向量，Stage 坐标）。默认 −Z，与 Stage 约定一致
 * @return 前墙；房间没有可承载的墙时为 null（调用方必须走"无墙态"，不能编造一面）
 */
fun RoomScan.chooseFrontWall(
    windowWidth: Float,
    windowHeight: Float,
    sillHeight: Float,
    viewerPosition: Vec3 = Vec3.ZERO,
    viewForward: Vec3 = Vec3(0f, 0f, -1f),
): WallPlane? =
    noseWall(viewerPosition = viewerPosition, viewForward = viewForward)
        ?: bestWall(
            windowWidth = windowWidth,
            windowHeight = windowHeight,
            sillHeight = sillHeight,
            viewerPosition = viewerPosition,
            viewForward = viewForward,
        )
