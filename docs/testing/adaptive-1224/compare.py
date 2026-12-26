"""Offline navigation of measured flight and sky samples. Run after measure.py."""
from pathlib import Path
import csv
import json

HERE = Path(__file__).resolve().parent


def load(name):
    with (HERE / name).open(encoding="utf-8", newline="") as source:
        return list(csv.DictReader(source))


template = """<!doctype html><html lang="zh-CN"><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>航线与天图复访 · Debug 1.0.2</title>
<style>
body{background:#f3f5f7;color:#182b3d;font:16px/1.65 system-ui,sans-serif;margin:auto;max-width:1020px;padding:4vw}
h1,h2{line-height:1.25}small,p{color:#495f72}h2{margin-top:2em}section{background:white;border-radius:16px;padding:18px;margin:15px 0}
select{padding:8px;border:1px solid #abbeca;background:#fff;color:inherit;font:inherit;border-radius:6px;margin:5px}
.row{display:grid;grid-template-columns:125px 1fr 84px;gap:9px;align-items:center;padding:5px 0}
.track{background:#edf1f4;height:18px;border-radius:3px;overflow:hidden}
.bar{background:#677e93;height:100%}.old{background:#ab703d}.new{background:#008473}
b{text-align:right;font-variant-numeric:tabular-nums}summary{cursor:pointer}table{border-collapse:collapse;text-align:right;font-size:14px;white-space:nowrap}
th,td{padding:6px 9px;border-bottom:1px solid #dde4eb}td:first-child,th:first-child{text-align:left}
@media(max-width:520px){body{font-size:14px}.row{grid-template-columns:90px 1fr 60px}section{padding:10px}}
</style>
<small>SPACE TRAVELER　/　PICO 模拟器　/　2026-12-24</small>
<h1>航行低帧与天图复访</h1>
<p>以整趟航行为样本。灰蓝为原版，棕色为撤回的组合，绿色为交付候选。应用回调频率不能代表头显实际呈现频率。</p>
<section>
<label>航线<select id="route"><option>谷神星</option><option>外星系岩质行星 c</option></select></label>
<label>指标<select id="metric"></select></label>
<label><input id="earlier" type="checkbox"> 显示早期对照</label>
<div id="bars"></div><p id="tip"></p>
<details><summary>分段查看超过 100 ms 的回调间隔</summary>
<div style="overflow:auto"><table><thead><tr><th>样本</th><th>前 15 秒</th><th>途中</th><th>末 15 秒</th><th>全程</th><th>帧体超时</th></tr></thead><tbody id="phases"></tbody></table></div></details>
<details><summary>每 5 秒内的最长回调间隔</summary>
<p>每格 5 秒，末格可不足 5 秒。灰绿不超过 100 ms，浅棕不超过 150 ms，深棕超过 150 ms。悬停查看间隔与帧体各自的最大值。</p>
<div id="segments"></div></details>
</section>
<p>A、C 启航时开启系统跟踪。A、B、Y、3 等轮次有内存换出。R、Z 的定姿截图仅有房间层，保留性能数据供排查。O、I 是重启复访。各航次不合并求平均。</p>
<h2>外星系等待绑定的秒数</h2>
<section><div id="sky"></div></section>
<p>从第一条等待目标底图记录到 SDK 绑定成功。B、F、K、N、Y、S、3、4 为冷路径，G 仅复用底图，O、V、I 同时复用星点权重和底图。V 与 T 使用独立固定存档，T 有部分构建重叠，限画面对照。条形长度仅在同一图内可比。</p>
<script>
const flights=__FLIGHTS__, timing=__SKY__, parts=__PARTS__, periods=__DURATIONS__;
const get=id=>document.getElementById(id);
const labels={low1:"1% Low · Hz",low01:"0.1% Low · Hz",avg_Hz:"平均回调 · Hz",p99_ms:"P99 间隔 · ms",max_ms:"最大间隔 · ms",excess_s_per_min:"每分钟超额 · 秒",long100:"超过 100 ms · 次",body_gt100:"帧体超过 100 ms · 次",cpu_one_core_pct:"CPU · 单核 %",pss_mib:"进程 PSS · MiB"};
for(const [key,title] of Object.entries(labels))get("metric").add(new Option(title,key));
const name=c=>c+" "+("ABKLRTJS1".includes(c)?"原版":"CFGH".includes(c)?"一版":"MNOPQ".includes(c)?"二版":"三版")+("GOVI".includes(c)?" 复访":"");
function draw(items,key){
 const max=Math.max(1,...items.map(x=>+x[key]));
 return items.map(x=>{
 const c=x.case, color="CFGHMNOPQ".includes(c)?"old":"XYVWIZ234".includes(c)?"new":"";
 return '<div class="row"><span>'+name(c)+'</span><div class="track"><div class="bar '+color+'" style="width:'+(100*x[key]/max)+'%"></div></div><b>'+x[key]+'</b></div>';
 }).join("");
}
function update(){
 const key=get("metric").value, solar=get("route").selectedIndex===0;
 const set=flights.filter(x=>(x.target==="谷神星")===solar&&(get("earlier").checked||!"ABCF".includes(x.case)));
 get("bars").innerHTML=draw(set,key);
 get("tip").textContent=["low1","low01","avg_Hz"].includes(key)?"同条件下越高越好。0.1% Low 只含极少样本。":"间隔、次数、超额时间越小越好。CPU 和内存应与画面、任务耗时一起判断。";
 get("segments").innerHTML=set.map(x=>{
 const cells=periods.filter(t=>t.case===x.case).map(t=>{
 const bg=t.gap_ms>150?"#94372b":t.gap_ms>100?"#e4a56a":"#b4d6cd";
 return '<span style="flex:1;border:1px solid white;background:'+bg+'" title="'+t.second+' 秒起　最长间隔 '+t.gap_ms+' ms　最长帧体 '+t.body_ms+' ms"></span>';
 }).join("");
 return '<div class="row"><span>'+name(x.case)+'</span><div style="display:flex;height:20px">'+cells+'</div><b>'+x.seconds+' s</b></div>';
 }).join("");
 get("phases").innerHTML=set.map(x=>"<tr>"+[name(x.case),...parts.filter(p=>p.case===x.case).map(p=>p.long100),x.long100,x.body_gt100].map(v=>"<td>"+v+"</td>").join("")+"</tr>").join("");
}
document.addEventListener("change",update);
update();get("sky").innerHTML=draw(timing,"wait_to_bind_s");
</script></html>
"""
for token, file in (("__FLIGHTS__", "flight.csv"), ("__SKY__", "sky.csv"), ("__PARTS__", "phase.csv"), ("__DURATIONS__", "intervals.csv")):
    template = template.replace(token, json.dumps(load(file), ensure_ascii=False).replace("<", "\\u003c"))
(HERE / "compare.html").write_text(template, encoding="utf-8")
