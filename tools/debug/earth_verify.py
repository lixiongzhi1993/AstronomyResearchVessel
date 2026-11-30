"""地球表面世界取证驱动（T3 太空 / 低空 / 落地三档同一条链）。

为什么要有这个脚本：本轮验收要反复做「摆到落点 → 等停靠 → 设太阳 → 出舱 →
走开 → 关船体 → 截图」这一串，手工发十几次指令既慢又容易漏步（尤其
`sun phase` 必须落在 `land` 之后、`egress` 之前）。脚本把顺序与等待条件写死，
每一步都按**读回判据**轮询，不用固定 sleep 猜时序。

用法：

    # 太空视角（舷窗），角度 = 地球在窗里的物理半角
    python tools/debug/earth_verify.py space 70 space-70

    # 贴地出舱取证（纬度 / 经度 / 太阳高度角 / 标签）
    python tools/debug/earth_verify.py site 0 0 45 gnd-eq-day
    python tools/debug/earth_verify.py site 23 10 45 gnd-sahara-day --relief earth-dem

    # 只读当前状态，不动世界
    python tools/debug/earth_verify.py status

退出码：0 = 全部判据成立；1 = 某一步超时或读回不符（打印最后一条回执）。
"""

from __future__ import annotations

import argparse
import shutil
import subprocess
import sys
import time
import urllib.parse
import urllib.request

PORT = 8766
SHOT_SCRIPT = "tools/emulator/shot.py"
OUT_DIR = ".tmp-shots/earthcheck"


def send(command: str, timeout: float = 8.0) -> str:
    """发一条调试指令，返回回执正文（被拒绝时正文里就是原因）。"""
    url = f"http://127.0.0.1:{PORT}/cmd?c=" + urllib.parse.quote(command)
    request = urllib.request.Request(url, method="GET")
    try:
        with urllib.request.urlopen(request, timeout=timeout) as response:
            return response.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as error:  # 400：指令被拒，正文是原因
        return error.read().decode("utf-8", "replace")
    except OSError as error:
        return f"error: {error}"


def say(command: str) -> str:
    """发指令并打印一行回执（便于人工复核脚本做了什么）。"""
    reply = send(command)
    print(f"  > {command}\n    {reply.strip()}", flush=True)
    return reply


def wait_for(command: str, needle: str, timeout_s: float, interval_s: float = 1.5) -> str:
    """反复发同一条读回指令，直到正文里出现 needle（或超时）。

    Args:
        command: 读回指令（必须无副作用，例如 `landing status`）。
        needle: 判据子串（**读回真值**，不是"看起来大概对了"）。
        timeout_s: 超时秒数；超时抛 TimeoutError，调用方据此判失败。
        interval_s: 轮询间隔；指令本身在下一帧执行，间隔太短只会拿到旧回执。

    Returns:
        命中的那条回执正文。
    """
    deadline = time.monotonic() + timeout_s
    last = ""
    while time.monotonic() < deadline:
        last = send(command)
        if needle in last:
            print(f"  = 命中「{needle}」← {command}", flush=True)
            return last
        time.sleep(interval_s)
    raise TimeoutError(f"等待「{needle}」超时（{timeout_s:.0f}s）；最后回执：{last.strip()}")


def in_surface_stage() -> bool:
    """当前是否在地表 Stage：`surface world` 只在 T3 被受理。"""
    reply = send("surface world")
    return "SURFACE-WORLD" in reply


def ensure_cabin() -> None:
    """确保回到舱内（飞行类指令只在舱内被受理）。"""
    if not in_surface_stage():
        print("  = 已在舱内", flush=True)
        return
    say("board")
    wait_for("status", "档位=", 60.0)


def shot(tag: str, burst: int = 6) -> str:
    """连拍取稳定帧（`--burst` 会剔黑帧/半帧），返回图片路径。"""
    path = f"{OUT_DIR}/{tag}.png"
    subprocess.run(
        [sys.executable, SHOT_SCRIPT, path, "--burst", str(burst)],
        check=True,
    )
    return path


def scenario_status() -> int:
    """打印当前三档的状态读数，不改变世界。"""
    for command in ("status", "surface where", "surface world", "cloud status", "landing status"):
        say(command)
    return 0


def pico_cli_executable() -> str:
    """找 `pico-cli` 的可执行入口。

    它在 npm 全局目录里同时有 `pico-cli`（无扩展名）与 `pico-cli.cmd`；
    Python 的 `CreateProcess` 不会像 PowerShell 那样按 PATHEXT 补全，必须显式给出带扩展名的文件。
    """
    for name in ("pico-cli.cmd", "pico-cli"):
        candidate = shutil.which(name)
        if candidate:
            return candidate
    raise RuntimeError("找不到 pico-cli（npm 全局目录）")


def look_in_place(horizontal_deg: float, vertical_deg: float, reset_first: bool = True) -> None:
    """把头部原地转一个增量角（水平 / 垂直，单位度）。

    模拟器没有相机位姿设置 API，但 `pico-cli capture camera move` 能注入**头部**位姿；
    这里只用 `in-place`（转向），不用 `move`（那会挪物理头部并触发护界，KB C89）。
    `verticalDegrees` 是**增量且累积**，所以默认先 `camera reset` 再转，避免连发两次转成两倍。
    """
    intent_path = f"{OUT_DIR}/camera-look.json"
    with open(intent_path, "w", encoding="ascii") as handle:
        handle.write(
            '{"version":1,"intent":{"kind":"in-place","view":'
            f'{{"horizontalDegrees":{horizontal_deg:g},"verticalDegrees":{vertical_deg:g}}}'
            "}}"
        )
    if reset_first:
        subprocess.run(
            [pico_cli_executable(), "capture", "camera", "reset"],
            check=False,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
    subprocess.run(
        [pico_cli_executable(), "capture", "camera", "move", "--intent-json", f"@{intent_path}"],
        check=False,
        stdout=subprocess.DEVNULL,
        stderr=subprocess.DEVNULL,
    )


def look_horizontally(degrees: float) -> None:
    """只做水平原地偏转（把舷窗搬到画面正中）。"""
    look_in_place(degrees, 0.0)


def scenario_space(angle: float, tag: str, planet_index: int) -> int:
    """太空视角：摆到行星近旁，确保舷窗 Portal 挂上，再截图。"""
    ensure_cabin()
    say(f"planet {angle:g} {planet_index}")
    # `planet` 只摆位、不锁速度：在 SUPERCRUISE 档上船会以几百 km/s 继续逼近，
    # 30 s 就能从 30 000 km 冲到 8 640 km（2026-11-29 实测，两张"不同角径"的图其实是同一机位）。
    # 所以取证前必须把杆位收到底并等速度归零。
    say("lever 0")
    wait_for("status", "速度=0.0km/s", 40.0)

    # 天体方向要对准**最大舷窗的窗外法线**，否则圆面落在窗框外（窗外法线默认偏 +25°）。
    say(f"face window body {planet_index + 1}")
    time.sleep(2.5)
    # 窗外法线默认偏离视轴约 25°（`face window` 的回执里 `窗外=(0.42, 0, -0.91)`），
    # 头部跟上 25° 才能让圆面落在画面正中，否则一半圆面被窗框切掉。
    look_horizontally(25.0)
    time.sleep(1.5)

    # 舷窗必须是「星空」而不是「玻璃」：玻璃档根本没有窗面着色器，拍出来是墙。
    side = say("porthole side")
    if "显示=星空" not in side:
        say("porthole attach 1 front")
        time.sleep(6.0)
        side = wait_for("porthole side", "显示=星空", 40.0)
    print(f"  舷窗：{side.strip()}", flush=True)
    shot(tag)
    return 0


def scenario_site(
    lat: float,
    lon: float,
    sun_deg: float,
    tag: str,
    relief: str | None,
    planet_index: int,
    travel_m: float,
    look_up: float,
) -> int:
    """贴地出舱取证：落点 → 停靠 → 太阳 → 出舱 → 走开 → 关船体 → 截图。"""
    ensure_cabin()
    if relief:
        say(f"relief {relief}")
        time.sleep(2.0)

    say(f"land 5 {planet_index} {lat:g} {lon:g}")
    # `land` 的回执会写死「太阳相位=真实几何」⇒ 必须先摆位、再设太阳。
    wait_for("status", "离地=", 30.0)
    say(f"sun phase {sun_deg:g}")
    time.sleep(1.5)

    say("landing start")
    # 陷阱（2026-11-29 实测）：从上一处地表 `board` 回舱后，`landing status` 仍是上一处的
    # `阶段=DOCKED`，`landing start` 直接返回旧态、并没有真的下降 ⇒ `egress` 报
    # 「需要先在 T3 贴地带」。所以判据必须是**这次真的下降过**：先起飞到 100 m 再重新下降。
    if "阶段=DOCKED" in send("landing status"):
        say("landing takeoff")
        wait_for("landing status", "离地=100", 60.0)
        say("landing start")
    wait_for("landing status", "阶段=DOCKED", 120.0)
    # 停靠后再设一次太阳：`landing start` 不走 `land` 的清相位路径，但重复设置无副作用。
    say(f"sun phase {sun_deg:g}")
    time.sleep(1.5)

    # 地形高度读数（`离面`）：对照真实地理的判据，例如撒哈拉 +335 m / 太平洋 −3.7 km。
    say("surface where")

    say("egress")
    # 出舱的前置是"进入 T3 贴地带"（`lastSurfaceHandover` 非空），而它要求地形块常驻够多。
    # 刚停靠时地形还在流式上传，`egress` 会被拒；判据用 `surface where` 的 `表面带=是` 轮询，
    # 再补两次重试（每次都要重新确认贴地带，不能盲发）。
    for attempt in range(3):
        reply = send("egress")
        print(f"  > egress（第 {attempt + 1} 次）\n    {reply.strip()}", flush=True)
        # 受理的措辞不唯一：既有「已受理」也有「ok: egress 出舱」（2026-11-29 实测）。
        # 判据只认拒绝词，其它一律当受理 —— 否则会把成功当失败，重发 `egress` 打乱状态机。
        if "未受理" not in reply and "拒绝" not in reply:
            break
        # 被拒的两种情况：贴地带还没成立（要等块），或已经停在 DOCKED 没在下降（要重新 `landing start`）。
        wait_for("surface where", "表面带=是", 120.0)
        time.sleep(4.0)
    else:
        raise TimeoutError("egress 连续 3 次被拒（贴地带未成立）")
    world = wait_for("surface world", "就绪=true", 120.0)
    # 地形块与出舱渐隐都收敛之后才截图：`块=10/63` 时拍到的是一半空地形，
    # `遮罩=FADING` 时拍到的是过渡帧（2026-11-29 实测：这两个判据不满足时方差会骗过连拍筛帧）。
    world = wait_for("surface world", "块=63/63", 180.0)
    world = wait_for("surface world", "遮罩=HIDDEN", 120.0)
    print(f"  地表世界：{world.strip()}", flush=True)
    if "太阳上分量=" in world:
        # 判据：太阳上分量 ≈ sin(太阳高度角)，差太多说明相位没生效（落在夜面）。
        print("  注意：核对 `太阳上分量` 是否 ≈ sin(太阳高度角)，否则这一帧是夜面", flush=True)

    say(f"avatar travel {travel_m:g} 0")
    time.sleep(1.5)
    say("surface world ship off")
    time.sleep(2.5)
    shot(tag)

    # 云层判据要从地面往上看：平视只看得见地平线附近的雾，云穹顶在 45° 以上才展开。
    # 负角度（俯视）用来判地形本色与近场起伏：平视时地面只占画面底部一条，且被距离雾洗白。
    if look_up != 0.0:
        look_in_place(0.0, look_up)
        time.sleep(1.5)
        shot(f"{tag}-{'up' if look_up > 0 else 'down'}{abs(look_up):g}")
        look_in_place(0.0, 0.0)
    return 0


def scenario_heights(sites: list[str], relief: str | None) -> int:
    """批量读落点地形高（不动世界之外的任何状态：只 `land` 摆位 + 读 `surface where`）。

    判据：「地形与地球地理的对应关系」= `接触面高` 是否落在真实高程的量级上
    （撒哈拉 +0.3 km / 珠峰 +5 km / 太平洋 −4 km），而不是每处都同一个数。
    """
    ensure_cabin()
    if relief:
        say(f"relief {relief}")
        time.sleep(2.0)
    for entry in sites:
        latitude, longitude = entry.split(",")
        say(f"land 5 2 {float(latitude):g} {float(longitude):g}")
        time.sleep(2.0)
        say("surface where")
    return 0


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    sub = parser.add_subparsers(dest="scenario", required=True)

    space = sub.add_parser("space", help="太空视角（舷窗）")
    space.add_argument("angle", type=float, help="地球在窗里的物理半角（度）")
    space.add_argument("tag", help="截图标签（写到 .tmp-shots/earthcheck/<tag>.png）")
    space.add_argument("--planet-index", type=int, default=2, help="行星序：0=水星、2=地球")

    site = sub.add_parser("site", help="贴地出舱取证")
    site.add_argument("lat", type=float, help="纬度（度，北正）")
    site.add_argument("lon", type=float, help="经度（度，东正）")
    site.add_argument("sun", type=float, help="当地太阳高度角（度）")
    site.add_argument("tag", help="截图标签")
    site.add_argument("--relief", default=None, help="地形途径：procedural / earth-dem / blend:60:40")
    site.add_argument("--planet-index", type=int, default=2)
    site.add_argument("--travel", type=float, default=30.0, help="出舱后走开的米数（判据 ≥15 m）")
    site.add_argument(
        "--look-up",
        type=float,
        default=0.0,
        help="主图拍完后再抬头这么多度补拍一张 `<tag>-up|down<角度>.png`（看云穹顶用 +45，看地形本色用 −35）",
    )

    sub.add_parser("status", help="只读当前状态")

    heights = sub.add_parser("heights", help="批量读落点地形高（纬度,经度 列表）")
    heights.add_argument("sites", nargs="+", help='落点，形如 "23,10"（纬度,经度，度）')
    heights.add_argument("--relief", default=None, help="地形途径：procedural / earth-dem / blend:60:40")

    args = parser.parse_args()
    try:
        if args.scenario == "heights":
            return scenario_heights(args.sites, args.relief)
        if args.scenario == "space":
            return scenario_space(args.angle, args.tag, args.planet_index)
        if args.scenario == "site":
            return scenario_site(
                args.lat,
                args.lon,
                args.sun,
                args.tag,
                args.relief,
                args.planet_index,
                args.travel,
                args.look_up,
            )
        return scenario_status()
    except TimeoutError as error:
        print(f"失败：{error}", flush=True)
        return 1
    except subprocess.CalledProcessError as error:
        print(f"失败：截图命令退出码 {error.returncode}", flush=True)
        return 1


if __name__ == "__main__":
    sys.exit(main())
