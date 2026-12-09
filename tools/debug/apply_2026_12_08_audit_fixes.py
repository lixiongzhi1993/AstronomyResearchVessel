# 一次性脚本：把 2026-12-08 审计确认的三处事实错误回写进缺陷记录。
# 只做精确字符串替换；替换不到会打印 MISS（便于人工补）。可重复执行（幂等）。
import sys


def edit(path, pairs):
    text = open(path, encoding="utf-8").read()
    for old, new in pairs:
        if old not in text:
            print("MISS", path, old[:48])
        text = text.replace(old, new)
    open(path, "w", encoding="utf-8", newline="").write(text)
    print("ok", path)


edit(
    r"docs/bugs/BUG-0320-grab-envelope-shrunk-to-six-point-five-cm.md",
    [
        (
            "日志里一次 `抓住平板` 都没有",
            '22:04 实测段内 0 条 `抓住平板`（**审计更正**：全文件有 3 条，均在 21:56:5x、由合成手造成；原文写"一次都没有"过满）',
        )
    ],
)

edit(
    r"docs/bugs/BUG-0322-telescope-grip-skipped-when-eye-far.md",
    [
        ("22:14 现场读数", "22:16:13 现场读数（审计更正：原文写 22:14）"),
        ("真机（22:14 读数", "真机（22:16:13 读数"),
        ("22:14 现场读到", "22:16:13 现场读到"),
        ("| 22:14 `telescope status`", "| 22:16:13 `telescope status`"),
        (
            "**反证 + 正证**：1.35 m（`COVERED`）时仲裁没跑；出现命中的那一刻必然眼距 ≤1.2 m（`ACTIVE`）。所以缺陷不是\"壳错了\"，而是\"档位把交互一起冻掉了\"",
            "**反证成立，正证不成立（审计更正）**：1.35 m（`COVERED`）之后 35 s 内无任何镜筒/支架屏抓握行；"
            "但 22:04:00 那条 `手贴到支架` 由 `tablet/CabinTelescopeGrab.kt:123` 产生，"
            "**只受 `hudDeployedItems` 门控、不经 `TelescopeVisibilityGate`**，因此不能证明镜筒仲裁被进入过。"
            "\"1.35 m 时镜筒被握过\"仍是**未验证**",
        ),
    ],
)

edit(
    r"docs/bugs/BUG-0323-cabin-debug-hand-sticky-override.md",
    [
        (
            "共 **156 条**注入（约 1 条/秒）",
            "共 **78 条**注入（`收到`/`执行` 各 78 行；审计更正：原文 156 是把两种行都数了）",
        ),
        (
            "| 22:14（收尾查询） |",
            "| 22:16:13（收尾查询；审计更正：原文写 22:14） |",
        ),
        ("（156 条注入 + 22:14 关闭回执）", "（78 条注入 + 22:16 关闭回执）"),
        ("2026-12-08 21:56–22:14", "2026-12-08 21:56–22:16"),
    ],
)

sys.exit(0)
