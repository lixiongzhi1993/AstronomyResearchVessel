-- Compare the wall time of each individual main-thread span with its scheduler states.
-- Parent and child labels can overlap. Never add time across labels.
CREATE PERFETTO TABLE app AS
SELECT t.utid FROM thread t JOIN process p USING(upid)
WHERE p.name='com.spacetraveler' AND t.tid=p.pid;
CREATE PERFETTO TABLE task AS
SELECT s.ts,s.dur,s.id AS job,s.name AS label,dense_rank() OVER (ORDER BY s.name) AS part
FROM slice s JOIN thread_track tr ON s.track_id=tr.id JOIN app USING(utid)
WHERE s.dur>0 AND (s.name IN ('ST/proxySample','ST/proxyModel','ST/proxyUpload',
 'ST/systemCruise','ST/skyProxy','CreateTextureFromBitmap','ST/skyImpostorSwap','ST/updateHud','ST/orbitCommit',
 'ST/updateNavSphere','ST/cruiseOrbitSwap') OR s.name GLOB 'ST/publish/*')
ORDER BY part,s.ts;
CREATE PERFETTO TABLE states AS
SELECT z.ts,z.dur,z.state FROM thread_state z JOIN app USING(utid)
WHERE z.dur>0 ORDER BY z.ts;
CREATE VIRTUAL TABLE attributed USING SPAN_JOIN(task PARTITIONED part,states);
CREATE PERFETTO TABLE spans AS SELECT * FROM attributed;
SELECT t.label,t.ts,t.dur,coalesce(sum(a.dur),0) AS covered,
sum(CASE WHEN a.state='Running' THEN a.dur ELSE 0 END) AS cpu,
sum(CASE WHEN a.state IN ('R','R+') THEN a.dur ELSE 0 END) AS runnable,
sum(CASE WHEN a.state='S' THEN a.dur ELSE 0 END) AS sleeping,
(SELECT count(*) FROM app) AS threads,
coalesce((SELECT parent.name FROM slice s JOIN slice parent ON s.parent_id=parent.id WHERE s.id=t.job),'') AS enclosing
FROM task t LEFT JOIN spans a USING(job)
GROUP BY t.job ORDER BY t.label,t.ts;
