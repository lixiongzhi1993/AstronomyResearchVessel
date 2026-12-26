-- Pass one Android system trace to trace_processor_shell with -q.
CREATE PERFETTO TABLE x AS
SELECT s.ts, s.ts+s.dur AS end_ts,s.dur,s.name,s.depth,t.utid,t.tid,t.name AS thr,p.name AS proc,p.pid
FROM slice s JOIN thread_track tt ON s.track_id=tt.id JOIN thread t USING(utid)
JOIN process p USING(upid)
WHERE s.dur > 0 AND p.name IN ('com.spacetraveler','com.pico.spatial.runtime')
AND (p.pid=t.tid OR s.dur > 100000 OR s.name GLOB 'ST/*');
CREATE PERFETTO TABLE events AS
SELECT ts,end_ts,dur,name,utid FROM x
WHERE tid=pid AND proc='com.spacetraveler' AND
(name IN ('endFrame','animation','ST/windowUpload','ST/skyProxy','ST/proxyUpload','ST/albedoBind','ST/albedoAcquire') OR name GLOB 'ST/window*')
AND dur>=20000000;
CREATE PERFETTO TABLE running AS
SELECT z.ts,z.ts+z.dur AS end_ts,z.state,z.utid,tw.name AS waker
FROM thread_state z JOIN thread t ON t.utid=z.utid JOIN process p ON p.upid=t.upid
LEFT JOIN thread tw ON tw.utid=z.waker_utid WHERE z.dur>0 AND t.tid=p.pid AND p.name='com.spacetraveler';
CREATE PERFETTO TABLE costs AS
SELECT e.ts,e.name,e.dur,
SUM(CASE WHEN r.state='Running' THEN min(e.end_ts,r.end_ts)-max(e.ts,r.ts) ELSE 0 END) AS cpu,
SUM(CASE WHEN r.state GLOB 'R*' AND r.state!='Running' THEN min(e.end_ts,r.end_ts)-max(e.ts,r.ts) ELSE 0 END) AS ready,
SUM(CASE WHEN r.state='S' THEN min(e.end_ts,r.end_ts)-max(e.ts,r.ts) ELSE 0 END) AS sleep
FROM events e JOIN running r ON r.utid=e.utid AND r.ts<e.end_ts AND r.end_ts>e.ts GROUP BY e.ts,e.name;
CREATE PERFETTO TABLE waits AS
SELECT ts,end_ts,thr,name,dur FROM x WHERE proc='com.pico.spatial.runtime' AND dur>1000000
AND (name GLOB 'XrWaitFrame*' OR name GLOB 'WaitImage*' OR name GLOB 'vkWaitForFences*' OR name GLOB 'vkQueueSubmit*' OR name GLOB 'xrBeginFrame*' OR name GLOB 'vkAcquireNextImage*');
CREATE PERFETTO TABLE details AS
SELECT e.ts,e.name,
max(CASE WHEN w.name GLOB 'XrWaitFrame*' THEN min(w.end_ts,e.end_ts)-max(e.ts,w.ts) ELSE 0 END) AS xr,
max(CASE WHEN w.name GLOB 'WaitImage*' THEN min(w.end_ts,e.end_ts)-max(e.ts,w.ts) ELSE 0 END) AS img,
max(CASE WHEN w.name GLOB 'vkWaitForFences*' THEN min(w.end_ts,e.end_ts)-max(e.ts,w.ts) ELSE 0 END) AS fence,
max(CASE WHEN w.name GLOB 'vkQueueSubmit*' THEN min(w.end_ts,e.end_ts)-max(e.ts,w.ts) ELSE 0 END) AS submit
FROM events e LEFT JOIN waits w ON w.ts<e.end_ts AND w.end_ts>e.ts GROUP BY e.ts,e.name;
SELECT 'sections' AS section,name,count(*) AS n,round(avg(dur)/1e6,3) AS avg_ms,round(max(dur)/1e6,3) AS max_ms,
sum(dur>50000000) AS over50,sum(dur>100000000) AS over100
FROM x WHERE proc='com.spacetraveler' AND (name IN ('endFrame','animation','ST/systemCruise','ST/updateHud','ST/skyProxy','ST/proxySample','ST/proxyModel','ST/proxyUpload','ST/albedoAcquire','ST/albedoBind') OR name GLOB 'ST/window*') GROUP BY name;
SELECT 'stalls' AS section,c.name,round(c.ts/1e6,3) AS start_ms,round(c.dur/1e6,3) AS duration_ms,
round(cpu/1e6,3) AS running_ms,round(ready/1e6,3) AS runnable_ms,round(sleep/1e6,3) AS sleeping_ms,
round(xr/1e6,3) AS xr_ms,round(img/1e6,3) AS image_ms,round(fence/1e6,3) AS fence_ms,round(submit/1e6,3) AS submit_ms
FROM costs c JOIN details d USING(ts,name) WHERE dur>=50000000 ORDER BY c.ts;
SELECT 'runtime' AS section,thr,CASE WHEN name GLOB 'XrWaitFrame*' THEN 'XrWaitFrame' WHEN name GLOB 'WaitImage*' THEN 'WaitImage' WHEN name GLOB 'xrBeginFrame*' THEN 'xrBeginFrame' ELSE name END AS call_name,count(*) AS n,round(max(dur)/1e6,3) AS max_ms FROM waits GROUP BY 2,3;
CREATE PERFETTO TABLE other_waits AS
SELECT s.ts,s.ts+s.dur AS end_ts,s.dur,s.name,t.name AS thread,p.name AS process
FROM slice s JOIN thread_track tt ON s.track_id=tt.id JOIN thread t USING(utid) JOIN process p USING(upid)
WHERE s.dur>10000000 AND (s.name GLOB 'waiting for GPU completion*' OR s.name='dequeueBuffer'
OR s.name='eglSwapBuffers' OR s.name GLOB 'WaitImage*' OR s.name GLOB 'XrWaitFrame*');
SELECT 'overlap' AS section,round(e.ts/1e6,3) AS start_ms,round(e.dur/1e6,3) AS endFrame_ms,
o.process,o.thread,o.name,round(o.ts/1e6,3) AS wait_start_ms,round(o.dur/1e6,3) AS wait_ms,
round((min(e.end_ts,o.end_ts)-max(e.ts,o.ts))/1e6,3) AS overlap_ms
FROM events e JOIN other_waits o ON e.ts<o.end_ts AND e.end_ts>o.ts
WHERE e.name='endFrame' AND e.dur>=100000000 AND min(e.end_ts,o.end_ts)-max(e.ts,o.ts)>30000000 ORDER BY e.ts,o.ts;
SELECT 'timelines' AS section,p.name,count(*) AS n,round(max(dur)/1e6,3) AS max_ms FROM actual_frame_timeline_slice JOIN process p USING(upid) GROUP BY p.name;
SELECT 'data_loss' AS section,sum(value) AS errors FROM stats WHERE severity='data_loss';
