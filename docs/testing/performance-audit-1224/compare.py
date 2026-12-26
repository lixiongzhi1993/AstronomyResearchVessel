"""Build a self-contained comparison from the published CSVs, without raw telemetry."""
from pathlib import Path
import csv
from html import escape
import sys

HERE = Path(__file__).resolve().parent
BASE = HERE.parent / "nonblocking-1224"


def by_case(path):
    with path.open(encoding="utf-8-sig", newline="") as f:
        return {r["case"]: r for r in csv.DictReader(f)}


metrics = by_case(BASE / "metrics.csv")
intervals = by_case(HERE / "intervals.csv")
markers = by_case(HERE / "markers.csv")
pairs = [("U", "N", "谷神星 · 常规"), ("T", "M", "行星 c · 常规"),
         ("B", "R", "谷神星 · 末轮"), ("B", "F", "谷神星 · 末轮复测"), ("I", "S", "行星 c · 末轮")]

page = ["""<!doctype html><html lang="zh-CN"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>SpaceTraveler · 长间隔与航线对照</title>
<style>
*{box-sizing:border-box}body{margin:auto;max-width:940px;background:#101b2c;color:#eef6fc;
font:16px/1.6 system-ui,"Microsoft YaHei",sans-serif;font-variant-numeric:tabular-nums;padding:4vw 4vw 6vw}
h1{font-size:clamp(24px,4vw,36px);margin:.2em 0}h2{font-size:20px;margin:1.5em 0 .55em}
p,small{color:#bfd0e2}b,summary{color:#fff}small{font-size:14px}summary{cursor:pointer;padding:14px}
details{background:#192a40;border:1px solid #36516b;border-radius:9px;margin:10px 0}details[open]{padding-bottom:12px}
summary:focus-visible{outline:2px solid #ffcd7d}summary:hover{background:#22364f}
summary span{float:right}section{margin:0 14px}table{width:100%;border-collapse:collapse;margin:10px 0}
td,th{text-align:right;padding:.35em .45em;border-bottom:1px solid #384e64;font-weight:400}
td:first-child,th:first-child{text-align:left}th{color:#bfd0e2}i{display:block;height:13px;border-radius:2px}
.a{background:#8ca9cf}.b{background:#59d9cc}.warn{color:#ffbd82}.good{color:#73e4d6}
.row{display:grid;grid-template-columns:26px 1fr 76px;align-items:center;gap:8px}
.row span{text-align:right}.stack{display:flex;overflow:hidden;border-radius:3px}.stack i{border-radius:0;height:24px}
a{color:#88e4e0}.middle{background:#dbd5ad}.late{background:#f6a766}
@media(max-width:550px){body{font-size:14px}summary span{float:none;display:block;margin-left:1.2em}
td,th{padding:.45em .1em}section{margin:0 10px}}
</style>
<main><small>SPACE TRAVELER　/　DEBUG 1.0.2　/　2026-12-24</small>
<h1>长间隔集中在哪里</h1><p>模拟器归档 · 16 趟完整航线 · 38,207 个回调间隔。这里的 Hz 衡量应用回调，双眼呈现仍需真机测量。</p>
<h2>长间隔中的前帧体耗时</h2>"""]
r = intervals["retained"]
n, short, long = [int(r[k]) for k in ("gt100", "long_body_le50", "long_body_gt100")]
page.append(f'<p>保留版 N、M、R、S、F 的 {n} 个超 100 ms 间隔中，有 <b>{short/n:.1%}</b> 的前帧体不超过 50 ms。</p>')
page.append('<div class="stack" aria-hidden="true">')
groups = [("b", short, "≤50 ms"), ("middle", n - short - long, "50–100 ms（不含 50）"), ("late", long, ">100 ms")]
for style, count, label in groups:
    page.append(f'<i class="{style}" style="width:{100*count/n:.5f}%"></i>')
page.append('</div><p>' + '　·　'.join(f'{escape(label)}　{count} 次' for _, count, label in groups) + '</p>')
page.append("""<h2>每分钟超出 100 ms 的累计秒数</h2>
<p>展开各航线查看基线与保留版。蓝色为基线，青色为保留版。所有横条按每分钟 0–6 秒同尺度绘制，越短越好。每个间隔仅累计超出 100 ms 的部分。</p>""")
for old, new, caption in pairs:
    times = [float(intervals[k]["excess_ms_per_min"]) / 1000 for k in (old, new)]
    delta = times[1] / times[0] - 1
    color = "warn" if delta > 0 else "good"
    opened = " open" if new in ("M", "R") else ""
    page.append(f'<details{opened}><summary>{caption}　{old} → {new}<span class="{color}">{times[0]:.3f} → {times[1]:.3f} s　{delta:+.1%}</span></summary><section>')
    for tag, value, style in zip((old, new), times, ("a", "b")):
        assert 0 <= value <= 6
        page.append(f'<div class="row">{tag}<i class="{style}" style="width:{100*value/6:.4f}%"></i><span>{value:.3f} s</span></div>')
    page.append(f'<table><tr><th>指标</th><th>基线 {old}</th><th>保留 {new}</th></tr>')
    for table, key, label in [(metrics, "avg_Hz", "平均回调 Hz"), (metrics, "low1", "1% Low Hz"),
                              (metrics, "low01", "0.1% Low Hz"), (metrics, "p99_ms", "间隔 P99 ms"),
                              (metrics, "max_ms", "最大间隔 ms"), (metrics, "body_max", "最大帧体 ms"),
                              (intervals, "gt100", "间隔 >100 ms 次数"), (intervals, "long_body_le50", "其中帧体 ≤50 ms"),
                              (metrics, "body_over100", "全程帧体 >100 ms 次数"),
                              (markers, "atlas_to_proxy_s", "图集至目标建网格 s"),
                              (metrics, "duration_s", "全程 s"), (metrics, "cpu", "CPU 单核 %"), (metrics, "pss", "平均 PSS MiB")]:
        page.append(f'<tr><td>{escape(label)}</td><td>{escape(table[old][key])}</td><td>{escape(table[new][key])}</td></tr>')
    page.append("</table></section></details>")
page.append("""<p>末轮 R 与 F 共用同一基线 B，结果方向不同。样本数量不足以证明因果。建网格时间来自日志，不能代表首次显示。</p>
<small>数据来自 metrics.csv、intervals.csv 和 markers.csv。记录、调度证据和测量限制见同目录 README.md。</small></main></html>""")
target = Path(sys.argv[1]) if len(sys.argv) > 1 else HERE / "compare.html"
target.write_text("\n".join(page) + "\n", encoding="utf-8", newline="\n")
