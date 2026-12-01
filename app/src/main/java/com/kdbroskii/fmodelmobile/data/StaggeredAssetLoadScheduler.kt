package com.kdbroskii.fmodelmobile.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import java.util.PriorityQueue

/**
 * Background queue that indexes containers a few at a time so the phone stays responsive.
 *
 * - Default is one container at a time (configurable, 1 to 4), with a short pause between batches.
 * - Background order is largest file first. A container of unknown size is queued last.
 * - Opening a game or container moves its pending work to a priority queue that always runs first.
 * - A container already running is never started twice.
 * - Progress is a plain count of finished containers, never an invented percentage or time estimate.
 */
class StaggeredAssetLoadScheduler(
    private val scope: CoroutineScope,
    initialBatchSize: Int = 1,
    private val pauseBetweenBatchesMs: Long = 25L,
    private val processor: suspend (DetectedContainer, (ContainerLoadState, String?) -> Unit) -> ContainerInfo
) {

    data class Progress(
        val completed: Int,
        val total: Int,
        val runningFiles: List<String>,
        val failed: Int,
        val errors: List<String>
    )

    private val lock = Any()
    private val infoMap = LinkedHashMap<String, ContainerInfo>()
    private val known = HashMap<String, DetectedContainer>()
    private val background = PriorityQueue<DetectedContainer>(
        16,
        compareByDescending<DetectedContainer> { it.sizeBytes ?: -1L }
    )
    private val priority = ArrayDeque<DetectedContainer>()
    private val running = HashMap<String, Job>()
    private var workerRunning = false

    @Volatile private var batchSize: Int = initialBatchSize.coerceIn(1, 4)

    private val _containerInfo = MutableStateFlow<Map<String, ContainerInfo>>(emptyMap())
    val containerInfo: StateFlow<Map<String, ContainerInfo>> = _containerInfo

    private val _progress = MutableStateFlow(Progress(0, 0, emptyList(), 0, emptyList()))
    val progress: StateFlow<Progress> = _progress

    fun setBatchSize(size: Int) {
        batchSize = size.coerceIn(1, 4)
    }

    /** Adds containers. Ones already marked COMPLETE (unchanged since the last index) are not re-run. */
    fun enqueue(containers: List<DetectedContainer>) {
        synchronized(lock) {
            for (c in containers) {
                val existing = infoMap[c.path]?.state
                if (existing != null && (existing.isPending || existing.isRunning)) continue
                known[c.path] = c
                background.removeIf { it.path == c.path }
                priority.removeAll { it.path == c.path }
                if (c.state == ContainerLoadState.COMPLETE) {
                    infoMap[c.path] = ContainerInfo(
                        ContainerLoadState.COMPLETE,
                        "${c.assetCount} files (saved from an earlier index)",
                        c.assetCount
                    )
                } else {
                    infoMap[c.path] = ContainerInfo(ContainerLoadState.QUEUED)
                    background.add(c)
                }
            }
            publishLocked()
        }
        ensureWorker()
    }

    /** The user opened this container: run it before ordinary background work. */
    fun prioritize(path: String) {
        synchronized(lock) {
            val state = infoMap[path]?.state
            val c = known[path]
            if (state == ContainerLoadState.QUEUED && c != null && background.remove(c)) {
                priority.addFirst(c)
                infoMap[path] = ContainerInfo(ContainerLoadState.PRIORITY_QUEUED)
                publishLocked()
            }
        }
        ensureWorker()
    }

    /** The user opened this game: move all of its pending containers (largest first) to the priority queue. */
    fun prioritizeGame(gameFolder: String) {
        synchronized(lock) {
            val items = background.filter { it.gameFolder == gameFolder }
                .sortedByDescending { it.sizeBytes ?: -1L }
            for (c in items.asReversed()) {
                background.remove(c)
                priority.addFirst(c)
                infoMap[c.path] = ContainerInfo(ContainerLoadState.PRIORITY_QUEUED)
            }
            if (items.isNotEmpty()) publishLocked()
        }
        ensureWorker()
    }

    /** Runs a failed, encrypted or cancelled container again (for example after adding an AES key). */
    fun retry(path: String) {
        synchronized(lock) {
            val c = known[path] ?: return
            val state = infoMap[path]?.state
            if (state != null && (state.isPending || state.isRunning)) return
            background.removeIf { it.path == path }
            priority.removeAll { it.path == path }
            priority.addFirst(c)
            infoMap[path] = ContainerInfo(ContainerLoadState.PRIORITY_QUEUED)
            publishLocked()
        }
        ensureWorker()
    }

    fun cancel(path: String) {
        synchronized(lock) {
            background.removeIf { it.path == path }
            priority.removeAll { it.path == path }
            val state = infoMap[path]?.state
            if (state != null && !state.isTerminal) {
                infoMap[path] = ContainerInfo(ContainerLoadState.CANCELLED, "Cancelled")
            }
            running[path]?.cancel()
            publishLocked()
        }
    }

    fun cancelAll() {
        val paths = synchronized(lock) { infoMap.keys.toList() }
        for (p in paths) cancel(p)
    }

    /** Forgets everything (used when the saved index is cleared). */
    fun reset() {
        synchronized(lock) {
            for (job in running.values) job.cancel()
            running.clear()
            background.clear()
            priority.clear()
            infoMap.clear()
            known.clear()
            publishLocked()
        }
    }

    private fun ensureWorker() {
        scope.launch(Dispatchers.Default) { runLoop() }
    }

    private suspend fun runLoop() {
        val mayStart = synchronized(lock) {
            if (workerRunning) false else {
                workerRunning = true
                true
            }
        }
        if (!mayStart) return

        while (true) {
            val batch: List<DetectedContainer> = synchronized(lock) {
                val taken = takeBatchLocked()
                if (taken.isEmpty()) workerRunning = false
                taken
            }
            if (batch.isEmpty()) return

            val jobs = batch.map { c -> scope.launch(Dispatchers.Default) { processOne(c) } }
            synchronized(lock) {
                for (i in batch.indices) running[batch[i].path] = jobs[i]
            }
            jobs.joinAll()
            synchronized(lock) {
                for (c in batch) running.remove(c.path)
            }
            delay(pauseBetweenBatchesMs)
            yield()
        }
    }

    private fun takeBatchLocked(): List<DetectedContainer> {
        val out = ArrayList<DetectedContainer>()
        while (out.size < batchSize) {
            val next: DetectedContainer = if (priority.isNotEmpty()) {
                priority.removeFirst()
            } else {
                background.poll() ?: break
            }
            val state = infoMap[next.path]?.state
            if (state == null || !state.isPending) continue
            infoMap[next.path] = ContainerInfo(ContainerLoadState.LOADING, "Starting")
            out.add(next)
        }
        if (out.isNotEmpty()) publishLocked()
        return out
    }

    private suspend fun processOne(c: DetectedContainer) {
        val onStage: (ContainerLoadState, String?) -> Unit = { state, message ->
            synchronized(lock) {
                val current = infoMap[c.path]?.state
                if (current != null && current.isRunning) {
                    infoMap[c.path] = ContainerInfo(state, message)
                    publishLocked()
                }
            }
        }
        val result: ContainerInfo = try {
            processor(c, onStage)
        } catch (e: CancellationException) {
            synchronized(lock) {
                infoMap[c.path] = ContainerInfo(ContainerLoadState.CANCELLED, "Cancelled")
                publishLocked()
            }
            throw e
        } catch (e: Exception) {
            ContainerInfo(ContainerLoadState.FAILED, e.message ?: e.javaClass.simpleName)
        }
        synchronized(lock) {
            // A cancel that arrived just as the work finished wins.
            if (infoMap[c.path]?.state != ContainerLoadState.CANCELLED) {
                infoMap[c.path] = result
            }
            publishLocked()
        }
    }

    private fun publishLocked() {
        _containerInfo.value = LinkedHashMap(infoMap)
        var completed = 0
        var failed = 0
        val current = ArrayList<String>()
        val errors = ArrayList<String>()
        for ((path, info) in infoMap) {
            val name = path.substringAfterLast('/')
            when {
                info.state == ContainerLoadState.FAILED -> {
                    completed++
                    failed++
                    errors.add("$name: ${info.message ?: "failed"}")
                }
                info.state.isTerminal -> completed++
                info.state.isRunning -> current.add(name)
            }
        }
        _progress.value = Progress(completed, infoMap.size, current, failed, errors.takeLast(20))
    }
}
