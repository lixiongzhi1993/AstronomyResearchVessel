"""Generate a standalone comparison with the exact values in the evidence tables."""
import csv
import json
from pathlib import Path

here = Path(__file__).resolve().parent


def read(name):
    with (here / (name + ".csv")).open(encoding="utf-8", newline="") as f:
        return list(csv.DictReader(f))


data = {name: read(name) for name in ("flight", "warp", "handoffs", "sky", "runtime", "trace-summary")}
template = """<!doctype html>
<html lang="zh-CN">
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>疾驰与航线性能复测</title>
<style>
*{box-sizing:border-box}body{margin:0 auto;padding:5vw;max-width:1050px;background:#f3f5f9;color:#122739;font:16px/1.6 system-ui,sans-serif}
section{background:white;padding:1.2rem;border-radius:15px;margin:18px 0;border:1px solid #d8dfe6}
h1{line-height:1.25;margin:.5rem 0}h2{font-size:18px;margin:0 0 .5rem}
small,p{color:#475e70}select{font:inherit;max-width:100%;background:white;color:inherit;border:1px solid #9cabbc;padding:6px;border-radius:6px}
.row{display:grid;grid-template-columns:160px 1fr 82px;align-items:center;gap:12px;padding:6px 0}
.track{height:16px;background:#eff2f7;border-radius:3px;overflow:hidden}.bar{height:100%;background:#627992}
.lean{background:#bf7841}.resume{background:#367ba1}.depart{background:#008173}b{text-align:right;font-variant-numeric:tabular-nums}
table{border-collapse:collapse;white-space:nowrap;text-align:right;width:100%}td,th{border-bottom:1px solid #dde4e9;padding:8px}
td:first-child,th:first-child{text-align:left}a{color:#006859}.pan{overflow:auto}
@media(max-width:560px){body{font-size:14px}.row{grid-template-columns:122px 1fr 64px;gap:5px}section{padding:12px}}
</style>
<header>SpaceTraveler　/　Debug 1.0.2　/　2026-12-25</header>
<h1>疾驰与航线性能复测</h1>
<p>同一台 PICO 模拟器。橙色为上一轮 lean，灰蓝色为中间实验，蓝色为 resume，绿色为最终 depart。字母对应原始记录。眼手和手柄表示模拟器输入模式。不同模式分开解读。</p>
<section>
<h2>疾驰时的应用回调</h2>
<select id="wm" aria-label="疾驰指标">
<option value="low1">1% Low · Hz ↑</option><option value="avg_hz">平均回调 · Hz ↑</option><option value="long100">间隔超过 100 ms · 次 ↓</option>
<option value="p99">回调间隔 P99 · ms ↓</option><option value="body_p99">帧体 P99 · ms ↓</option>
<option value="shear">疾驰逻辑 P99 · ms ↓</option><option value="dep">星系离场主线程峰值 · ms ↓</option><option value="end">帧末等待 P99 · ms ↓</option>
<option value="cpu">进程 CPU · 单核 %</option><option value="pss">平均 PSS · MiB</option>
</select><div id="warp"></div>
<small>3、4 未采集系统跟踪，不显示切片指标。回调窗口从首片装好到退出后 0.5 秒。逻辑和帧末切片覆盖整个跟踪窗口，包括进出疾驰。CPU 和 PSS 取进出前后各扩 5 秒内的采样。</small>
</section>
<section><h2>飞行对照</h2>
<select id="route" aria-label="航线"><option value="BFLWE12">外星系行星 c 首飞</option><option value="DKTYZJ">外星系行星 c 复访</option><option value="CHMXO5">地球至谷神星</option></select>
<select id="fm" aria-label="航线指标">
<option value="low1">1% Low · Hz ↑</option><option value="avg_Hz">平均回调 · Hz ↑</option><option value="low01">0.1% Low · Hz ↑</option>
<option value="long100">间隔超过 100 ms · 次 ↓</option><option value="max_ms">最长间隔 · ms ↓</option>
<option value="near_proxy_body_max">代理交接附近帧体峰值 · ms ↓</option>
<option value="cpu_one_core_pct">进程 CPU · 单核 %</option><option value="peak_pss_mib">PSS 峰值 · MiB</option>
<option value="seconds">航程 · 秒</option></select><div id="flight"></div>
<small>只统计自动航线开始到完成。均未跳过航点。计时段未开启系统跟踪。</small></section>
<section><h2>水幕写入与交接</h2>
<div class="pan"><table><thead><tr><th>场次</th><th>准备次数</th><th>交接次数</th><th>延迟中位</th><th>延迟 P95</th><th>延迟最大</th></tr></thead><tbody id="pairs"></tbody></table></div>
<p>单位为毫秒。按成功交接匹配最近一次备用网格写入开始时间，未包括排队与合成。N、T 连续迟到会在本次疾驰中持续使用原路径，U、Y、J、V 已改为补色一次后恢复。</p>
</section>
<section><h2>程序天图从等待到底图绑定</h2><div id="sky"></div>
<small>单位为秒。所有航次绑定相同位置键。bake 表示生成，disk 表示从磁盘恢复。</small></section>
<p>模拟器回调频率无法代表头显实际呈现帧率。单次样本受运行时和系统调度影响。详见<a href="report.md">验证报告</a>和<a href="runtime.csv">帧末窗口</a>。</p>
<script>
const data=__DATA__, el=id=>document.getElementById(id)
function build(c){return "ABCDZ245".includes(c)?"lean":"FGHK".includes(c)?"pairB":"LNMT".includes(c)?"reserve":"WUXY".includes(c)?"resume":"depart"}
function title(c){return c+" "+build(c)+" · "+("ABCDFEVO12345".includes(c)?"眼手":"手柄")+("34".includes(c)?" 免跟踪":"")}
function bars(id,items,key){
 const top=Math.max(0.001,...items.map(x=>Number(x[key])))
 el(id).innerHTML=items.map(row=>{
 const c=row.case, n=Number(row[key])
 return '<div class="row"><span>'+title(c)+(id==='sky'?' '+row.detail:'')+'</span><div class="track"><div class="bar '+build(c)+'" style="width:'+100*n/top+'%"></div></div><b>'+n+'</b></div>'
 }).join('')
}
for (const x of data.warp) {
 if(x.traced==="False")continue
 function p99(name){return data['trace-summary'].find(r=>r.case===x.case && r.name===name && r.thread==='main').p99}
 x.dep=data['trace-summary'].find(r=>r.case===x.case && r.name==='ST/galaxyDeparture' && r.thread==='main').peak
 x.shear=p99('ST/warpShear'); x.end=p99('endFrame')
}
el('pairs').innerHTML=data.handoffs.map(x=>'<tr>'+[title(x.case),x.preparations,x.published,x.lag_p50,x.lag_p95,x.lag_max].map(y=>'<td>'+y+'</td>').join('')+'</tr>').join('')
function refresh(){
 bars('warp',data.warp.filter(x=>x[el('wm').value]!==undefined),el('wm').value)
 bars('flight',data.flight.filter(r=>el('route').value.includes(r.case)),el('fm').value)
}
for(const id of ['fm','wm','route'])el(id).onchange=refresh
bars('sky',data.sky,'wait_to_bind_s');refresh()
</script></html>"""
(here / "compare.html").write_text(template.replace("__DATA__", json.dumps(data, ensure_ascii=False)),
                                  encoding="utf-8", newline="\n")
