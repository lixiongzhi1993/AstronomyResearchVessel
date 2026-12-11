import math

EARTH_R = 6_371_000.0
CEIL = 100_000.0
K = 1.2


def horizon(R, h):
    h = max(h, 0.5)
    return math.sqrt(2 * R * h + h * h)


def dip_deg(R, h, d):
    if d <= 0:
        return 90.0
    phi = d / R
    drop = h + R * (1 - math.cos(phi))
    return math.degrees(math.atan2(drop, R * math.sin(phi)))


def gap_deg(R, h, ceil=CEIL, k=K):
    d_h = horizon(R, h)
    covered = min(k * d_h, ceil, d_h)
    return dip_deg(R, h, covered) - dip_deg(R, h, d_h)


def solve(R, target, ceil=CEIL, k=K, lo=1.0, hi=1e6):
    for _ in range(200):
        mid = (lo + hi) / 2
        if gap_deg(R, mid, ceil, k) < target:
            lo = mid
        else:
            hi = mid
    return (lo + hi) / 2


for R, name in ((EARTH_R, "地球"), (1_737_000.0, "月球"), (69_911_000.0, "木星"), (1_000.0, "1km 小行星")):
    print(f"--- {name} R={R:,.0f} m")
    for h in (5, 87, 300, 545, 700, 800, 1000, 1200, 1380, 1500, 2000, 5000):
        d = horizon(R, h)
        cov = min(K * d, CEIL, d)
        print(f"  h={h:6.0f}  D={d/1000:9.2f}km  cov={cov/1000:8.2f}km  gap={gap_deg(R,h):7.4f}deg  dip_cov={dip_deg(R,h,cov):7.4f} dip_h={dip_deg(R,h,d):7.4f}")
    print(f"  gap=0.05deg at h={solve(R,0.05):.1f} m")
    print(f"  gap=0.065deg at h={solve(R,0.065):.1f} m")
    print(f"  old gate (kD<=100km) at h={solve(R,0.0):.1f} m")
