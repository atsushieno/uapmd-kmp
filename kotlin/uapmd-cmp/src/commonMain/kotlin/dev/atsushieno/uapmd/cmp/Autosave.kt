package dev.atsushieno.uapmd.cmp

import dev.atsushieno.uapmd.AppModel

/**
 * uapmd-app's autosave (`AndroidSessionPersistence`): every [intervalSeconds] it writes a
 * recovery snapshot of the project, when anything changed, to the application data
 * directory, and "Load from autosave" brings the latest one back. Nothing is loaded
 * automatically at startup any more: restoring a large session is slow.
 *
 * Android only, as in uapmd-app; [createAutosave] returns null elsewhere. Everything here
 * runs on the model thread, except the copying and pruning a save hands to a worker.
 */
interface Autosave : AutoCloseable {
    /** 30 by default; 0 disables autosave. Persisted with the snapshots. */
    val intervalSeconds: Int
    fun setIntervalSeconds(seconds: Int)
    /** Whether "Load from autosave" can run now. */
    val canLoad: Boolean
    /** While paused (a confirmation or a load is in progress) no snapshot starts. */
    fun setPaused(value: Boolean)
    /** The user discarded the current changes: they need no snapshot. */
    fun discardPendingChanges()
    /**
     * Starts "Load from autosave": the project file to load with
     * `bundleMediaOnSave`, or null when there is none. The snapshot it names is kept
     * until the app exits, since the loaded document refers to its files.
     */
    fun beginLoad(): String?
    /** Ends it. A failed load may leave a partial document: keep the snapshot until the next edit. */
    fun endLoad(success: Boolean)
    /** Once per UI frame/poll: finishes a completed save and starts one when due. */
    fun tick()
    /** Saves what is pending now, waiting up to 3 seconds: on the way to the background, and at exit. */
    fun flush()
}

internal expect fun createAutosave(model: AppModel): Autosave?
