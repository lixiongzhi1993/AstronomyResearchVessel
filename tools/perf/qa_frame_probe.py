"""Generate a disposable instrumented source mirror. Never edit the production tree."""

import shutil
import sys
from pathlib import Path

root = Path(__file__).resolve().parents[2]
out = Path(sys.argv[1]).resolve()
out.mkdir(parents=True, exist_ok=True)
mirror = out / "java"
shutil.copytree(root / "app/src/main/java", mirror)
stage = mirror / "com/spacetraveler/content/UniverseStage.kt"
source = stage.read_text(encoding="utf-8")
marker = "FrameBudgetMeter.record(intervalNanos, bodyNanos)"
assert source.count(marker) == 1
stage.write_text(
    source.replace(
        marker,
        marker
        + "\n                QaFrames.add(frameNanos, intervalNanos, bodyStartNanos, bodyNanos)",
    )
    + """
private object QaFrames {
    private val batch = StringBuilder(3200)
    private var seq = 0L
    fun add(frame: Long, interval: Long, start: Long, body: Long) {
        batch.append(++seq).append(',').append(System.currentTimeMillis()).append(',')
            .append(frame).append(',').append(interval).append(',').append(start).append(',').append(body)
        if (body >= 12000000L) {
            FrameSectionRecorder.forEachSection { key, ns ->
                if (ns >= 2500000L) batch.append(',').append(key).append('=').append(ns)
            }
        }
        batch.append(';')
        if (batch.length >= 1300 || seq % 16L == 0L || interval > 100000000L) {
            android.util.Log.i("QAIntervals", batch.toString())
            batch.setLength(0)
        }
    }
}
""",
    encoding="utf-8",
)
(out / "instrument.gradle").write_text(
    """
gradle.beforeProject { p ->
  if (p.path == ':app') {
    p.layout.buildDirectory.set(p.file('OUTPUTDIR'))
    p.pluginManager.withPlugin('com.android.application') {
      p.androidComponents.finalizeDsl { ext ->
        ext.sourceSets.main.java.setSrcDirs(['MIRROR'])
      }
    }
  }
}
""".replace("OUTPUTDIR", (out / "build").as_posix()).replace(
        "MIRROR", mirror.as_posix()
    ),
    encoding="utf-8",
)
