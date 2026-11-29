package com.kdbroskii.fmodelmobile.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.yield
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Single-worker, memory-conscious scheduler for the future Unreal asset parser.
 *
 * - Processes one container at a time (never parallel-decompiles large archives).
 * - Starts with the largest known containers first.
 * - Yields after a small batch so the UI can remain responsive.
 * - A user-selected game is promoted ahead of the remaining background queue.
 *
 * The processor must parse incrementally and release per-container resources before
 * returning. This class deliberately does not download or modify FTP files.
 */
class StaggeredAssetLoadScheduler(
    private val scope: CoroutineScope,
    private val batchSize: Int = 2,
    private val pauseBetweenBatchesMs: Long = 24L,
    private val processor: suspend (ScanItem) -> Unit
) {
    init {
        require(batchSize >= 1)
        require(pauseBetweenBatchesMs >= 0)
    }

    private val lock = Mutex()
    private val _state = MutableStateFlow(AssetLoadState())
    val state: StateFlow<AssetLoadState> = _state.asStateFlow()

    private var pending = mutableListOf<ScanItem>()
    private var preferredGame: String? = null
    private var worker: Job? = null
    private var cancelled = false

    suspend fun start(items: List<ScanItem>) {
        lock.withLock {
            worker?.cancel()
            cancelled = false
            preferredGame = null
            pending = items.distinctBy { it.path }
                .sortedWith(compareByDescending<ScanItem> { it.sizeBytes ?: -1L }
                    .thenBy { it.path.lowercase() })
                .toMutableList()
            _state.value = AssetLoadState(
                total = pending.size,
                queued = pending.size,
                phase = if (pending.isEmpty()) AssetLoadPhase.COMPLETE else AssetLoadPhase.QUEUED
            )
            if (pending.isNotEmpty()) worker = scope.launch { runQueue() }
        }
    }

    /** Move every not-yet-processed container belonging to this game to the front. */
    suspend fun prioritize(gameFolder: String) {
        lock.withLock {
            if (pending.none { it.appFolder == gameFolder }) return
            preferredGame = gameFolder
            _state.value = _state.value.copy(
                preferredGame = gameFolder,
                phase = if (_state.value.phase == AssetLoadPhase.RUNNING)
                    AssetLoadPhase.PRIORITY_QUEUED else AssetLoadPhase.PRIORITY_QUEUED
            )
        }
    }

    suspend fun cancel() {
        lock.withLock {
            cancelled = true
            worker?.cancel()
            worker = null
            pending.clear()
            _state.value = _state.value.copy(
                queued = 0,
                phase = AssetLoadPhase.CANCELLED,
                currentPath = null
            )
        }
    }

    private suspend fun runQueue() {
        var completedInBatch = 0
        try {
            while (true) {
                val next = lock.withLock {
                    if (cancelled || pending.isEmpty()) null
                    else {
                        val preferred = preferredGame
                        val index = if (preferred == null) 0 else
                            pending.indexOfFirst { it.appFolder == preferred }.let { if (it >= 0) it else 0 }
                        val item = pending.removeAt(index)
                        if (preferred != null && pending.none { it.appFolder == preferred }) {
                            preferredGame = null
                        }
                        _state.value = _state.value.copy(
                            phase = AssetLoadPhase.RUNNING,
                            currentPath = item.path,
                            queued = pending.size,
                            preferredGame = preferredGame
                        )
                        item
                    }
                } ?: break

                processor(next)

                lock.withLock {
                    _state.value = _state.value.copy(
                        completed = _state.value.completed + 1,
                        queued = pending.size,
                        currentPath = null
                    )
                }
                completedInBatch++
                if (completedInBatch >= batchSize) {
                    completedInBatch = 0
                    yield()
                    if (pauseBetweenBatchesMs > 0) delay(pauseBetweenBatchesMs)
                } else {
                    yield()
                }
            }

            lock.withLock {
                if (!cancelled) {
                    _state.value = _state.value.copy(
                        phase = AssetLoadPhase.COMPLETE,
                        currentPath = null,
                        queued = 0,
                        preferredGame = null
                    )
                }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            lock.withLock {
                _state.value = _state.value.copy(
                    phase = AssetLoadPhase.ERROR,
                    currentPath = null,
                    error = error.message ?: "Asset processing failed."
                )
            }
        }
    }
}

enum class AssetLoadPhase {
    IDLE, QUEUED, PRIORITY_QUEUED, RUNNING, COMPLETE, CANCELLED, ERROR
}

data class AssetLoadState(
    val phase: AssetLoadPhase = AssetLoadPhase.IDLE,
    val total: Int = 0,
    val completed: Int = 0,
    val queued: Int = 0,
    val currentPath: String? = null,
    val preferredGame: String? = null,
    val error: String? = null
) {
    val progress: Float
        get() = if (total == 0) 0f else completed.toFloat() / total.toFloat()
}
