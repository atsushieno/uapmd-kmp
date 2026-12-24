package dev.atsushieno.uapmd

/**
 * A project file made loadable. `.uapmdz` archives are unpacked to a temporary
 * directory; a plain `.uapmd` resolves to itself. Close it after loading to
 * remove any temporary files.
 */
interface PreparedProject : AutoCloseable {
    val success: Boolean
    /** The path to hand to [TimelineFacade.loadProject]. */
    val path: String
    val error: String
}

interface AudioFileReader : AutoCloseable {
    fun getProperties(): AudioFileProperties?
    /**
     * Read [framesToRead] interleaved frames starting at [startFrame] into [dest].
     * [dest] has one FloatArray per channel (planar layout matching the C API).
     */
    fun readFrames(startFrame: Long, framesToRead: Long, dest: Array<FloatArray>)
}

/**
 * `uapmd::TrackProperties`: authored presentation metadata, owned and accessed by
 * the model thread. Paths are case-sensitive organizational strings; non-empty
 * paths sort first.
 */
data class TrackProperties(
    /** 0xRRGGBB; null uses the current theme. */
    val color: UInt? = null,
    val path: String = "",
    val order: Double = 0.0
) {
    fun valid(): Boolean = order.isFinite() && (color == null || color <= 0xFFFFFFu)
}

interface TimelineTrack {
    fun getClips(): List<ClipData>
    /** Audio channels the track carries; `uapmd_tt_channel_count`. */
    val channelCount: Int

    /** `TimelineTrack::properties()`. Presentation metadata is never read by the audio thread. */
    val properties: TrackProperties
    /**
     * `TimelineTrack::properties(value)`: replaces them without recording history;
     * false, changing nothing, when they are not [TrackProperties.valid]. User edits
     * go through [ProjectCommands.setTrackProperties].
     */
    fun setProperties(value: TrackProperties): Boolean
}

interface TimelineFacade {
    fun getState(): TimelineState?
    fun setTempo(tempo: Double)
    fun setTimeSignature(numerator: Int, denominator: Int)
    fun setLoop(enabled: Boolean, start: TimelinePosition, end: TimelinePosition)

    val trackCount: UInt
    fun getTrack(index: UInt): TimelineTrack
    val masterTimelineTrack: TimelineTrack

    fun addAudioClip(
        trackIndex: Int,
        position: TimelinePosition,
        reader: AudioFileReader,
        filepath: String
    ): ClipAddResult

    fun addMidiClipFromFile(
        trackIndex: Int,
        position: TimelinePosition,
        filepath: String,
        nrpnToParameterMapping: Boolean = false
    ): ClipAddResult

    fun removeClip(trackIndex: Int, clipId: Int): Boolean
    fun loadProject(filePath: String): ProjectResult

    /**
     * Starts the load and reports the outcome through [callback], without holding the calling
     * thread. A load instantiates plug-ins, and some formats do that through the host's event
     * loop -- WebCLAP in a browser is fetched and compiled by JavaScript -- so a thread that has
     * to keep that loop running (the browser's main thread) must use this: [loadProject] would
     * wait for work that can only run once it returns. The callback may run before this returns,
     * and on another thread. Elsewhere this is [loadProject] followed by the callback.
     */
    fun loadProjectAsync(filePath: String, callback: (ProjectResult) -> Unit) =
        callback(loadProject(filePath))

    /**
     * Discards the current document and starts an empty one: no tracks, a fresh
     * master track, no undo history, nothing dirty. Observers see the same
     * closing/loaded pair a load emits, so state owned outside the timeline is
     * dropped the same way. Whether unsaved changes may be discarded is the
     * caller's decision, not this one.
     */
    fun newProject(): ProjectResult

    /** `TimelineFacade::hasActiveProjectIO()`: a project save or load is in progress. */
    val hasActiveProjectIO: Boolean

    /**
     * `TimelineFacade::saveProject()` with [options]. [callback] reports the outcome, possibly
     * before this returns and possibly on another thread. [ProjectSaveOptions.recoveryAudioPath]
     * runs on the calling thread, during this call.
     */
    fun saveProject(filePath: String, options: ProjectSaveOptions = ProjectSaveOptions(),
                    callback: (ProjectResult) -> Unit)

    /** `ProjectDocumentEventSource::currentRevision()`. */
    val projectDocumentRevision: ULong
    /**
     * `ProjectDocumentEventSource::addProjectDocumentEventListener()`. Events arrive on whichever
     * thread emits them (normally the model thread). Close the result to remove the listener.
     */
    fun addProjectDocumentEventListener(listener: ProjectDocumentEventListener): AutoCloseable

    /**
     * The project's seconds-to-beats curve, owned by the master track. This is
     * the one the engine schedules playback against, so a display converting
     * through it can never disagree with what is heard.
     *
     * Model thread only. It borrows the timeline's map: do not hold it across a
     * project load, a [newProject], or a tempo edit.
     */
    val masterTempoMap: TempoMap

    fun calculateContentBounds(): ContentBounds

    /** Returns MIDI notes for the given clip, or null if the track/clip is not found
     *  or is not a MIDI clip. Empty list means a valid MIDI clip with no notes. */
    fun getMidiClipNotes(trackIndex: Int, clipId: Int): List<MidiNoteData>?

    /** Registers a callback invoked after every clip add/remove and after loadProject().
     *  Pass null to unregister. */
    fun setTimelineChangedCallback(callback: (() -> Unit)?)

    // ─── Project history ────────────────────────────────────────────────────

    /**
     * The undoable edits this project supports, and (through
     * [ProjectCommands.history]) the history they record into. Everything that
     * changes the document goes through here.
     */
    val commands: ProjectCommands
    /** Translation between persistent document identities and runtime indexes. */
    val addresses: ProjectAddressBook
    /** The project selection service (`TimelineFacade::document().selections()`). */
    val selections: ProjectSelectionService

    /**
     * Groups the document events produced by everything inside [block] into a
     * single batch. Use whenever one user-visible action performs several
     * mutations, or observers can see it half-applied. Calls nest.
     */
    fun <T> documentTransaction(block: () -> T): T

    fun removeClip(trackIndex: Int, clipId: Int, origin: Int): Boolean
    /** Removes every clip on the track. True when at least one was removed. */
    fun clearClipsFromTrack(trackIndex: Int, origin: Int = MutationOrigin.User): Boolean
    fun isClipEnabled(trackIndex: Int, clipId: Int): Boolean

    /** Replaces a MIDI clip's authored content, resizing the clip to match. */
    fun replaceMidiClipContent(
        trackIndex: Int,
        clipId: Int,
        umpEvents: UIntArray,
        tickTimestamps: LongArray,
        origin: Int = MutationOrigin.User
    ): Boolean

    /**
     * Rebuilds an audio clip's source from its file with the given markers and
     * warp points. A non-empty [filepath] switches the clip to that file and
     * adopts its length; otherwise the clip keeps its length.
     */
    fun replaceAudioClipContent(
        trackIndex: Int,
        clipId: Int,
        filepath: String,
        markers: List<ClipMarkerData>,
        warps: List<AudioWarpPointData>,
        masterMarkers: List<ClipMarkerData>,
        origin: Int = MutationOrigin.User
    ): Boolean

    /**
     * Capture is non-destructive; deleting is a separate [removeClip]. Must NOT
     * be called inside a [documentTransaction]. The returned fragment is owned
     * by the caller.
     */
    fun captureClipFragment(trackIndex: Int, clipId: Int): ClipFragment?
    fun attachClipFragment(trackIndex: Int, fragment: ClipFragment, idPolicy: Int): ClipAddResult

    /**
     * Paste: attaches with fresh identifiers AND records the result as one
     * undoable edit, which [attachClipFragment] does not do. Must NOT be called
     * inside a [documentTransaction].
     */
    fun pasteClipFragment(trackIndex: Int, fragment: ClipFragment): ClipAddResult

    /**
     * Both halves are asynchronous because a track owns live plug-in instances.
     * The callback runs exactly once, on the thread completing the last plug-in
     * operation. Capture must NOT be called inside a [documentTransaction].
     */
    fun captureTrackFragment(trackIndex: Int, callback: (TrackFragment?, String?) -> Unit)
    fun attachTrackFragment(
        fragment: TrackFragment,
        options: TrackAttachOptions,
        callback: (trackIndex: Int, error: String?) -> Unit
    )

    fun addEmptyTrack(origin: Int = MutationOrigin.User, callback: (trackIndex: Int, error: String?) -> Unit)
    fun removeTrack(trackIndex: Int, origin: Int = MutationOrigin.User, callback: (trackIndex: Int, error: String?) -> Unit)
    /** Records an already-published, fully constructed track as one addition. */
    fun recordTrackAddition(trackIndex: Int, origin: Int = MutationOrigin.User, callback: (trackIndex: Int, error: String?) -> Unit)

    fun setPluginState(instanceId: Int, state: ByteArray, origin: Int = MutationOrigin.User, completion: ((UndoResult) -> Unit)? = null)
    fun loadPluginPreset(instanceId: Int, presetIndex: Int, origin: Int = MutationOrigin.User, completion: ((UndoResult) -> Unit)? = null)
    /** Records a plug-in that has already been instantiated. */
    fun recordPluginInstanceAddition(instanceId: Int, origin: Int = MutationOrigin.User, completion: ((UndoResult) -> Unit)? = null)
    /** Captures state, removes the instance, and records the removal as one step. */
    fun removePluginInstance(instanceId: Int, origin: Int = MutationOrigin.User, completion: ((UndoResult) -> Unit)? = null)
    val hasPendingPluginMutations: Boolean
}

/**
 * A project's tempo curve: conversion between real-world seconds and
 * quarter-note beats, plus the time signature in force over each beat range.
 * "Beat" always means a quarter note, matching BPM and MIDI tick-resolution
 * conventions.
 *
 * A curve with no tempo data still converts, at the default BPM it was built
 * with ([hasTempoData] is false in that case).
 */
interface TempoMap {
    val hasTempoData: Boolean
    val isEmpty: Boolean

    fun secondsToBeats(seconds: Double): Double
    fun beatsToSeconds(beats: Double): Double

    /** Meter regions, in beat order. */
    val effectiveSignatures: List<EffectiveSignature>

    companion object {
        /** How many quarter notes one bar of this meter spans (3.5 for 7/8). */
        fun barLengthBeats(numerator: Int, denominator: Int): Double {
            val n = if (numerator > 0) numerator else 4
            val d = if (denominator > 0) denominator else 4
            return n * 4.0 / d
        }
    }
}

/** One meter region of a [TempoMap]. [endBeat] is infinite for the last one. */
data class EffectiveSignature(
    val startBeat: Double,
    val endBeat: Double,
    val numerator: Int,
    val denominator: Int
)

/**
 * `TimelineFacade::ProjectSaveOptions`.
 *
 * [recoveryAudioPath] (`recovery_audio_path`) maps each audio source path to the file the saved
 * project refers to instead, such as a recovery snapshot's own copy. Throwing fails the save
 * with the exception's message.
 */
data class ProjectSaveOptions(
    val excludedTrackIndexes: List<Int> = emptyList(),
    /** Internal snapshots must not look like a user save to document observers. */
    val emitDocumentEvent: Boolean = true,
    val markHistorySaved: Boolean = true,
    /** Recovery snapshots must survive removal of temporary/imported media. */
    val copyMediaFiles: Boolean = false,
    val preserveEmptyTracks: Boolean = false,
    val recoveryAudioPath: ((source: String) -> String)? = null
)

/** `uapmd::ProjectDocumentEventKind`. */
object ProjectDocumentEventKind {
    const val ProjectLoaded: Int = 0
    const val ProjectClosing: Int = 1
    const val ProjectSaved: Int = 2
    const val MasterTrackChanged: Int = 3
    const val TrackAdded: Int = 4
    const val TrackRemoved: Int = 5
    const val TrackChanged: Int = 6
    const val ClipAdded: Int = 7
    const val ClipRemoved: Int = 8
    const val ClipChanged: Int = 9
    const val AudioSourceAdded: Int = 10
    const val AudioSourceRemoved: Int = 11
    const val AudioSourceChanged: Int = 12
    const val PluginGraphChanged: Int = 13
    internal const val TRANSACTION_BEGAN = 100
    internal const val TRANSACTION_ENDED = 101
}

/** `uapmd_project_document_event_value_type_t`, how the C API tags a detail's value. */
internal object ProjectDocumentEventValueType {
    const val Bool: Int = 0
    const val Int64: Int = 1
    const val Double: Int = 2
    const val String: Int = 3
    const val StringList: Int = 4
}

/**
 * `uapmd::ProjectDocumentEvent`. A value in [details] is a `ProjectDocumentEventValue`:
 * a [Boolean], [Long], [Double], [String] or `List<String>`.
 */
data class ProjectDocumentEvent(
    val kind: Int,
    val type: String,
    val revision: ULong,
    val previousRevision: ULong,
    val fullResyncRecommended: Boolean,
    val projectId: String?,
    val trackId: String?,
    val clipId: String?,
    val audioSourceId: String?,
    val trackIndex: Int?,
    val clipNumericId: Int?,
    val details: Map<String, Any> = emptyMap()
)

/** `uapmd::ProjectDocumentEventListener`. Every method defaults to doing nothing. */
interface ProjectDocumentEventListener {
    /** Brackets each delivered batch; an event outside a transaction is a batch of one. */
    fun transactionBegan() {}
    fun transactionEnded() {}

    fun projectLoaded(event: ProjectDocumentEvent) {}
    fun projectClosing(event: ProjectDocumentEvent) {}
    fun projectSaved(event: ProjectDocumentEvent) {}

    fun masterTrackChanged(event: ProjectDocumentEvent) {}

    fun trackAdded(event: ProjectDocumentEvent) {}
    fun trackRemoved(event: ProjectDocumentEvent) {}
    fun trackChanged(event: ProjectDocumentEvent) {}

    fun clipAdded(event: ProjectDocumentEvent) {}
    fun clipRemoved(event: ProjectDocumentEvent) {}
    fun clipChanged(event: ProjectDocumentEvent) {}

    fun audioSourceAdded(event: ProjectDocumentEvent) {}
    fun audioSourceRemoved(event: ProjectDocumentEvent) {}
    fun audioSourceChanged(event: ProjectDocumentEvent) {}

    fun pluginGraphChanged(event: ProjectDocumentEvent) {}
}

/**
 * Routes one event from the C callback to [listener], as `ProjectDocumentEventDispatcher` does.
 * [event] is null for the transaction markers, which carry only [kind].
 */
internal fun dispatchProjectDocumentEvent(
    listener: ProjectDocumentEventListener, kind: Int, event: () -> ProjectDocumentEvent
) {
    when (kind) {
        ProjectDocumentEventKind.TRANSACTION_BEGAN -> listener.transactionBegan()
        ProjectDocumentEventKind.TRANSACTION_ENDED -> listener.transactionEnded()
        else -> {
            val e = event()
            when (e.kind) {
                ProjectDocumentEventKind.ProjectLoaded -> listener.projectLoaded(e)
                ProjectDocumentEventKind.ProjectClosing -> listener.projectClosing(e)
                ProjectDocumentEventKind.ProjectSaved -> listener.projectSaved(e)
                ProjectDocumentEventKind.MasterTrackChanged -> listener.masterTrackChanged(e)
                ProjectDocumentEventKind.TrackAdded -> listener.trackAdded(e)
                ProjectDocumentEventKind.TrackRemoved -> listener.trackRemoved(e)
                ProjectDocumentEventKind.TrackChanged -> listener.trackChanged(e)
                ProjectDocumentEventKind.ClipAdded -> listener.clipAdded(e)
                ProjectDocumentEventKind.ClipRemoved -> listener.clipRemoved(e)
                ProjectDocumentEventKind.ClipChanged -> listener.clipChanged(e)
                ProjectDocumentEventKind.AudioSourceAdded -> listener.audioSourceAdded(e)
                ProjectDocumentEventKind.AudioSourceRemoved -> listener.audioSourceRemoved(e)
                ProjectDocumentEventKind.AudioSourceChanged -> listener.audioSourceChanged(e)
                ProjectDocumentEventKind.PluginGraphChanged -> listener.pluginGraphChanged(e)
            }
        }
    }
}

/** Runs [recoveryAudioPath] for the C callback: the mapped path, or the error that fails the save. */
internal fun mapRecoveryAudioPath(
    recoveryAudioPath: (String) -> String, source: String
): Pair<String?, String?> =
    try {
        recoveryAudioPath(source) to null
    } catch (e: Throwable) {
        null to (e.message ?: e.toString())
    }

/** `uapmd::ProjectObjectKind` values. */
object ProjectObjectKind {
    const val TRACK: Int = 0
    const val CLIP: Int = 1
    const val NOTE: Int = 2
    const val AUTOMATION_POINT: Int = 3
}

/** `uapmd::UapmdClipMoveResult` values. */
object ClipMoveResult {
    const val SUCCESS: Int = 0
    const val REJECTED: Int = 1
    const val FAILED: Int = 2
}

/** `uapmd::MidiAutomationEvent::Type` values (`uint8_t`). */
object MidiAutomationEventType {
    const val PITCH_BEND: UByte = 0u
    const val PER_NOTE_PITCH_BEND: UByte = 1u
    const val CHANNEL_PRESSURE: UByte = 2u
    const val POLY_PRESSURE: UByte = 3u
    const val CONTROL_CHANGE: UByte = 4u
    const val RPN: UByte = 5u
    const val NRPN: UByte = 6u
    const val PER_NOTE_PARAMETER: UByte = 7u
}

/** `uapmd::SourceNodeType` values. */
object SourceNodeType {
    const val AUDIO_FILE_SOURCE: Int = 0
    const val DEVICE_INPUT: Int = 1
    const val MIDI_CLIP_SOURCE: Int = 2
    const val GENERATOR: Int = 3
}
