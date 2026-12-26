-- Time charged to the actual thread. Nested sections overlap.
CREATE PERFETTO TABLE app AS
 SELECT s.id AS span,s.ts,s.dur,s.name,t.utid, dense_rank() OVER(ORDER BY t.utid,s.name) AS part,CASE WHEN t.tid=p.pid THEN 'main' ELSE t.name END AS who
 FROM slice s JOIN thread_track tr ON tr.id=s.track_id JOIN thread t USING(utid) JOIN process p USING(upid)
 WHERE p.name='com.spacetraveler' AND s.dur>0 AND
 (s.name GLOB 'ST/curtain*' OR s.name GLOB 'ST/redshiftCurtain*' OR s.name IN ('endFrame','ST/galaxyDeparture','ST/warpSkyHandoff','ST/prepare/Departure','ST/publish/Departure','ST/warpShear','ST/prepare/Curtain','ST/publish/Curtain'))
 ORDER BY part,s.ts;
CREATE PERFETTO TABLE work AS SELECT * FROM app WHERE dur >= 8000000;
CREATE PERFETTO TABLE run AS
SELECT z.ts,z.dur,p.part,z.state FROM thread_state z JOIN (SELECT DISTINCT part,utid FROM work) p USING(utid)
WHERE z.dur>0 ORDER BY p.part,z.ts;
CREATE VIRTUAL TABLE clipped USING SPAN_JOIN(work PARTITIONED part,run PARTITIONED part);
CREATE PERFETTO TABLE clips AS SELECT * FROM clipped;
SELECT a.name,a.who,a.ts,a.dur,
 sum(CASE WHEN c.state='Running' THEN c.dur ELSE 0 END) AS cpu,
 sum(CASE WHEN c.state IN ('R','R+') THEN c.dur ELSE 0 END) AS runnable,
 sum(CASE WHEN c.state='S' THEN c.dur ELSE 0 END) AS sleeping,
 coalesce(sum(c.dur),0) AS covered
FROM app a LEFT JOIN clips c USING(span) GROUP BY a.span ORDER BY a.ts;
