"""云影投影几何示意（2026-11-28）：现实现 vs 太阳方向偏移。

只画几何，不画产品渲染：影子中心相对云中心的水平位移 = 云底高度 / tan(太阳仰角)。
读数为 docs/plans/2026-11-28-cloud-shadow-option-analysis.md §1.1 的表。
"""
import math
import matplotlib

matplotlib.use("Agg")
import matplotlib.pyplot as plt

plt.rcParams["font.family"] = "Microsoft YaHei"
plt.rcParams["axes.unicode_minus"] = False

H = 1.075  # 低云中高（km）
ELEV = 20.0  # 太阳仰角（度）
OFFSET = H / math.tan(math.radians(ELEV))

fig, (ax_side, ax_top) = plt.subplots(1, 2, figsize=(11, 4.4))

# ── 左：侧视 ─────────────────────────────────────────────
ax_side.axhline(0.0, color="#5b6b73", lw=2)
ax_side.text(-7.2, -0.28, "地面", fontsize=10, color="#5b6b73")
cx = 0.0
ax_side.add_patch(plt.Circle((cx, H), 0.55, color="#cfd8dc", zorder=3))
ax_side.text(cx, H + 0.75, "云", ha="center", fontsize=11)
# 太阳方向（仰角 20°，光从右上往左下）
for dx in (-3.0, -1.0, 1.0, 3.0):
    ax_side.annotate(
        "", xy=(cx + dx - 2.0, 0.0), xytext=(cx + dx + 2.6, 4.0),
        arrowprops=dict(arrowstyle="->", color="#f6b93b", lw=1.4, alpha=0.85),
    )
ax_side.text(3.6, 3.3, "太阳光\n仰角 20°", color="#c98a12", fontsize=9, ha="center")
ax_side.plot([cx, cx], [0.0, H], ls=":", color="#78909c")
ax_side.annotate("", xy=(cx, 0.0), xytext=(cx - OFFSET, 0.0),
                 arrowprops=dict(arrowstyle="<->", color="#c0392b", lw=1.6))
ax_side.text(cx - OFFSET / 2, 0.18, f"偏移 {OFFSET:.2f} km", color="#c0392b",
             fontsize=10, ha="center")
ax_side.plot([cx], [0.0], "o", color="#8e9aa3", ms=7)
ax_side.plot([cx - OFFSET], [0.0], "o", color="#27ae60", ms=8)
ax_side.text(cx + 0.2, -0.5, "现实现", color="#8e9aa3", fontsize=9)
ax_side.text(cx - OFFSET + 0.35, -0.5, "应为", color="#27ae60", fontsize=9)
ax_side.set_xlim(-8, 5)
ax_side.set_ylim(-0.8, 5)
ax_side.set_aspect("equal")
ax_side.axis("off")
ax_side.set_title("侧视：影子中心相对云中心的位移", fontsize=11)

# ── 右：俯视 ─────────────────────────────────────────────
ax_top.set_xlim(-3.6, 3.0)
ax_top.set_ylim(-2.4, 2.4)
ax_top.set_aspect("equal")
ax_top.axis("off")
ax_top.set_title("俯视：影子应落在云的西侧（低日角）", fontsize=11)
# 云块（不规则轮廓）
cloud_x = [-0.9, -0.1, 0.7, 0.9, 0.2, -0.6, -1.0, -0.9]
cloud_y = [0.1, 0.8, 0.6, -0.2, -0.7, -0.5, -0.2, 0.1]
ax_top.fill(cloud_x, cloud_y, color="#cfd8dc", ec="#90a4ae", lw=1.2, alpha=0.95)
ax_top.text(0.0, 0.15, "云", ha="center", fontsize=11, color="#37474f")
shift = 1.25
# 正确位置：影子整体平移到云的西侧
ax_top.fill([x - shift for x in cloud_x], cloud_y, color="#27ae60", ec="#1e8449",
            lw=1.0, alpha=0.30)
ax_top.text(-shift, -1.15, "太阳方向：整体平移", ha="center", fontsize=9, color="#1e8449")
# 现实现：影子压在云正下方（俯视时与云轮廓重合）
ax_top.plot(cloud_x, cloud_y, ls="--", color="#c0392b", lw=1.6)
ax_top.annotate("", xy=(-shift + 0.35, 1.35), xytext=(0.1, 1.35),
                arrowprops=dict(arrowstyle="->", color="#c0392b", lw=1.4))
ax_top.text(-shift / 2, 1.5, "应为 h / tan(仰角)", color="#c0392b", fontsize=9, ha="center")
ax_top.text(0.95, -1.15, "现实现：\n影心 = 云心", color="#c0392b", fontsize=9)

fig.tight_layout()
fig.savefig(".tmp-shots/cloud-shadow-geometry.png", dpi=150)
print("saved .tmp-shots/cloud-shadow-geometry.png  offset=%.2f km" % OFFSET)
