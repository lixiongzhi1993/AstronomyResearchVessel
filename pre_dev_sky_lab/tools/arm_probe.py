"""复核 Kotlin 里的旋臂公式（与 GalaxyModel.armProfile 保持一致）。

用途：在改渲染器之前先确认"旋臂模型本身是否真的产生了臂"，
避免把"公式没错但曝光/遮挡掩盖了结构"误判成"公式写错了"。
"""

import math

ARM_START = 4.2
PITCH_DEG = 14.0
WIDTH = 0.85
GROWTH = 0.10
FEATHER = 0.30
TAPER_START = 16.0 * 0.84
DISK_RADIUS = 16.0


def smoothstep(edge0, edge1, value):
    if edge1 <= edge0:
        return 0.0 if value < edge0 else 1.0
    t = min(1.0, max(0.0, (value - edge0) / (edge1 - edge0)))
    return t * t * (3.0 - 2.0 * t)


def wrap_to_pi(angle):
    wrapped = math.fmod(angle, 2.0 * math.pi)
    if wrapped > math.pi:
        wrapped -= 2.0 * math.pi
    if wrapped <= -math.pi:
        wrapped += 2.0 * math.pi
    return wrapped


def arm_weight(radius, azimuth, arm_count, phase_offset, width, feather_phase):
    safe = max(radius, 0.30)
    log_r = math.log(safe / ARM_START)
    feather = feather_phase * math.sin(2.6 * log_r + 1.1)
    phase = arm_count * (azimuth - phase_offset) + log_r / math.tan(math.radians(PITCH_DEG)) + feather
    residual = wrap_to_pi(phase)
    cross = safe * abs(residual / arm_count) * math.cos(math.radians(PITCH_DEG))
    sigma = max(0.08, width) / 2.355
    return math.exp(-0.5 * (cross / sigma) ** 2)


def arm_profile(radius, azimuth):
    if radius < ARM_START * 0.40 or radius > DISK_RADIUS * 1.02:
        return 0.0
    start_fade = smoothstep(ARM_START * 0.40, ARM_START * 0.95, radius)
    end_fade = 1.0 - smoothstep(TAPER_START, DISK_RADIUS * 1.02, radius)
    if start_fade <= 0 or end_fade <= 0:
        return 0.0
    width = WIDTH + GROWTH * max(0.0, radius - ARM_START)
    primary = arm_weight(radius, azimuth, 2, 0.0, width, FEATHER)
    secondary = arm_weight(radius, azimuth, 4, math.pi / 4.0, width * 0.72, FEATHER * 0.6)
    return max(primary, secondary * 0.30) * start_fade * end_fade


if __name__ == "__main__":
    for radius in (5.0, 8.0, 11.0):
        values = [arm_profile(radius, 2.0 * math.pi * i / 180.0) for i in range(180)]
        print(f"R={radius:4.1f} kpc  max={max(values):.3f} mean={sum(values)/len(values):.3f}")
        ridge = [i for i, v in enumerate(values) if v > 0.5]
        print("    臂脊角度(度):", ridge)
