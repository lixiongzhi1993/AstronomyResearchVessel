package com.spacetraveler.porthole

import com.spacetraveler.math.DoubleVec3
import java.util.concurrent.FutureTask
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/**
 * 只把未贴图岩质天体的逐顶点采样交给后台。请求和回收都由场景线程驱动，
 * 工作者只持有该次采样的只读输入。取结果时必须再次命中完整的外观与光照键。
 */
internal class PlanetProxyPreparation<T : Any> : AutoCloseable {
    private val worker = ThreadPoolExecutor(1, 1, 10, TimeUnit.SECONDS, LinkedBlockingQueue()) {
        // 使用普通优先级，避免被调到后台调度组后，近轨球面长时间只能显示替身。
        Thread(it, "ST-Proxy").apply { priority = Thread.NORM_PRIORITY }
    }.apply { allowCoreThreadTimeOut(true) }
    private val jobs = mutableMapOf<String, FutureTask<T>>()
    private val visible = mutableSetOf<String>()

    /** 仅占用空闲队列的一个位置。窗口未就绪时保留结果，不在后台创建实体或绑定材质。 */
    fun anticipate(key: String, sun: DoubleVec3, forward: DoubleVec3, build: () -> T) {
        if (retained(key) || jobs.isNotEmpty()) return
        poll(key, build)
        if (key in jobs) anticipated = Sample(key, sun, forward)
    }

    // 预取可能比首次显示早几秒。即使仍在同一量化桶，也必须与可见帧的实际输入相同。
    private data class Sample(val key: String, val sun: DoubleVec3, val forward: DoubleVec3)
    private var anticipated: Sample? = null

    fun validateFirstUse(key: String, sun: DoubleVec3, forward: DoubleVec3) {
        val sample = anticipated ?: return
        if (sample.key != key) return
        anticipated = null
        if (sample.sun == sun && sample.forward == forward) return
        val job = jobs.remove(key) ?: return
        job.cancel(false)
        worker.remove(job)
    }

    fun retained(key: String): Boolean {
        if (key !in jobs) return false
        visible.add(key)
        return true
    }

    // 只记已显示的键。网格本身仍由场景缓存持有和释放。
    private val displayed = LinkedHashMap<String, String>()

    /** 光照或朝向跳桶时，沿用同一颗天体同一细分的已显示球面，直到新颜色完成。 */
    fun remember(identity: String, key: String) {
        displayed[identity] = key
        if (displayed.size > MAX_JOBS) displayed.remove(displayed.keys.first())
    }

    fun previous(identity: String): String? = displayed[identity]

    /** 命中在途请求时不再构造高度场。图集就绪会令版本号和键一起改变。 */
    fun isComputing(key: String): Boolean {
        val job = jobs[key] ?: return false
        visible.add(key)
        return !job.isDone
    }

    /** null 表示本帧继续用现有天体层。只在已完成时读取 Future，避免等待后台线程。 */
    fun poll(key: String, build: () -> T): T? {
        visible.add(key)
        val job = jobs[key]
        if (job == null) {
            if (jobs.size < MAX_JOBS && !worker.isShutdown) {
                val task = FutureTask { build() }
                jobs[key] = task
                worker.execute(task)
            }
            return null
        }
        if (!job.isDone) return null
        jobs.remove(key)
        return job.get()
    }

    /** 不可见、贴图已就绪或光照变档的旧任务均不得回写。移除排队项以免快速切换积压。 */
    fun finishFrame() {
        if (jobs.isNotEmpty()) {
            val iterator = jobs.iterator()
            while (iterator.hasNext()) {
                val (key, job) = iterator.next()
                if (key in visible) continue
                iterator.remove()
                if (anticipated?.key == key) anticipated = null
                job.cancel(false)
                worker.remove(job)
            }
        }
        visible.clear()
    }

    fun clear() {
        displayed.clear()
        visible.clear()
        finishFrame()
    }

    override fun close() {
        clear()
        worker.shutdownNow()
    }

    private companion object {
        const val MAX_JOBS = 4
    }
}
