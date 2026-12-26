-- Run with trace_processor_shell -q scene.sql <file.pftrace>
CREATE PERFETTO TABLE work AS
SELECT s.ts,s.ts+s.dur AS stop,s.dur,s.name,t.utid,t.tid,t.name AS thr,p.name AS proc,p.pid
FROM slice s JOIN thread_track tt ON s.track_id=tt.id JOIN thread t USING(utid)
JOIN process p USING(upid)
WHERE s.dur > 0 AND p.name IN ('com.spacetraveler','com.pico.spatial.runtime','com.pico.xr.openxr_runtime');
SELECT 'integrity' AS section, COALESCE(SUM(value),0) AS data_loss FROM stats WHERE severity='data_loss';
SELECT 'slice' AS section,proc,thr,
CASE WHEN name GLOB 'XrWaitFrame*' THEN 'XrWaitFrame' WHEN name GLOB 'WaitImage*' THEN 'WaitImage'
WHEN name GLOB 'waiting for GPU completion*' THEN 'GPU completion'
WHEN name GLOB 'Choreographer#doFrame*' THEN 'doFrame' ELSE name END AS label,
COUNT(*) AS n,round(SUM(dur)/1e6,3) AS sum_ms,round(max(dur)/1e6,3) AS worst_ms,
sum(dur>16000000) AS over16,sum(dur>100000000) AS over100
FROM work WHERE name GLOB 'ST/prepare/*' OR name GLOB 'ST/publish/*' OR name GLOB 'ST/submit/*'
OR name GLOB 'ST/create/*' OR name GLOB 'XrWaitFrame*' OR name GLOB 'WaitImage*'
OR name GLOB 'waiting for GPU completion*' OR name GLOB 'Choreographer#doFrame*'
OR name IN ('endFrame','ST/skyImpostorSwap','ST/cruiseOrbitSwap','ST/updateNavSphere',
'ST/updateHud','ST/skyProxy','ST/proxyUpload','ST/orbitCommit','ST/cruiseOrbitPaths','ST/systemCruise','dequeueBuffer','eglSwapBuffers','vkQueueSubmit','vkQueuePresentKHR')
GROUP BY 2,3,4 ORDER BY 7 DESC;

CREATE PERFETTO TABLE slowframe AS SELECT * FROM work
WHERE proc='com.spacetraveler' AND pid=tid AND name='endFrame' AND dur>20000000 ORDER BY dur DESC LIMIT 10;
SELECT 'main_schedule' AS section,round(f.ts/1e6,3) AS at_ms,round(f.dur/1e6,3) AS duration_ms,
z.state,round(sum(min(f.stop,z.ts+z.dur)-max(f.ts,z.ts))/1e6,3) AS overlap_ms
FROM slowframe f JOIN thread_state z ON z.utid=f.utid AND z.ts<f.stop AND z.ts+z.dur>f.ts AND z.dur>0
GROUP BY f.ts,z.state ORDER BY f.dur DESC,5 DESC;

SELECT 'concurrent' AS section,round(f.ts/1e6,3) AS at_ms,w.proc,w.thr,substr(w.name,1,43) AS event,
round(max(min(f.stop,w.stop)-max(f.ts,w.ts))/1e6,3) AS max_overlap_ms
FROM slowframe f JOIN work w ON w.ts<f.stop AND w.stop>f.ts AND w.utid!=f.utid
WHERE w.dur>1000000 AND (w.name GLOB 'ST/*' OR w.name GLOB '*Wait*' OR
w.name GLOB '*GPU*' OR w.name IN ('dequeueBuffer','eglSwapBuffers','vkQueueSubmit','vkQueuePresentKHR'))
GROUP BY f.ts,w.proc,w.thr,5 ORDER BY 6 DESC LIMIT 48;

SELECT 'gpu_track' AS section,count(*) AS n FROM gpu_slice;
SELECT 'threads' AS section,p.name AS proc,t.name AS thr,sum(s.dur)/1000000 AS cpu_ms
FROM sched s JOIN thread t ON t.utid=s.utid JOIN process p ON p.upid=t.upid
WHERE p.name IN ('com.spacetraveler','com.pico.spatial.runtime','com.pico.xr.openxr_runtime')
GROUP BY p.name,t.name ORDER BY 4 DESC LIMIT 24;

-- Per-thread scheduler states for the ten longest endFrame slices. Distinct threads can overlap.
SELECT 'thread_states' AS section,round(f.ts/1e6,3) AS at_ms,p.name AS proc,t.name AS thr,z.state,
round(sum(min(f.stop,z.ts+z.dur)-max(f.ts,z.ts))/1e6,3) AS overlap_ms
FROM slowframe f JOIN thread_state z ON z.ts<f.stop AND z.ts+z.dur>f.ts AND z.dur>0
JOIN thread t ON z.utid=t.utid JOIN process p ON t.upid=p.upid
WHERE (p.name='com.pico.spatial.runtime' AND t.name IN ('Spatial_Main','Thread-5'))
OR (p.name='com.pico.xr.openxr_runtime' AND t.name IN ('compositor','GPU completion'))
GROUP BY f.ts,z.utid,z.state ORDER BY f.dur DESC,thr,6 DESC;

SELECT 'trace_bounds' AS section,round((end_ts-start_ts)/1e9,3) AS duration_s FROM trace_bounds;

-- Flight only. Match a publication to the last completed preparation of that layer.
-- No job ID, so this estimates frame-side wait and does not measure presentation.
WITH ready AS (
  SELECT a.ts, substr(a.name,12) AS layer, (a.ts-max(b.stop))/1e6 AS lag
  FROM work a JOIN work b ON b.name='ST/prepare/'||substr(a.name,12) AND b.stop<=a.ts
  WHERE a.name GLOB 'ST/publish/*' AND a.pid=b.pid
  GROUP BY a.ts,a.name
), ranked AS (
  SELECT *,row_number() OVER (PARTITION BY layer ORDER BY lag) AS rn,count(*) OVER (PARTITION BY layer) AS n
  FROM ready
)
SELECT 'receipt' AS section,layer,n,round(min(lag) FILTER (WHERE rn*2>=n),3) AS median_ms,
round(min(lag) FILTER (WHERE rn*100>=n*95),3) AS p95_ms,round(max(lag),3) AS max_ms
FROM ranked GROUP BY layer ORDER BY layer;
