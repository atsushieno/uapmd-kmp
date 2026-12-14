package dev.atsushieno.uapmd

interface SequencerEngine {
    fun enqueueUmp(instanceId: Int, ump: UIntArray, timestamp: Long)
    val pluginHost: PluginHost
    fun getPluginInstance(instanceId: Int): PluginInstance?
    /**
     * `SequencerEngine::notifyPluginEditorVisibilityChanged()`. A host that shows or hides a
     * plug-in editor itself (not through [AppModel]'s plug-in UI requests, which notify on its
     * behalf) must call this: `true` before the editor is shown, so an ARA editor view receives
     * the current selection during setup, and `false` when it is hidden or fails to show.
     */
    fun notifyPluginEditorVisibilityChanged(instanceId: Int, visible: Boolean)
    val functionBlockManager: FunctionBlockManager

    val trackCount: UInt
    fun getTrack(index: UInt): SequencerTrack
    val masterTrack: SequencerTrack

    /** Current platform MIDI routes. Read and change these on the control thread. */
    fun platformMidiConnections(direction: MidiPortDirection): List<MidiPortTrackConnection>

    /** Set a route for a port from [AppModel] using the timeline track's reference ID. */
    fun setPlatformMidiConnection(direction: MidiPortDirection, connection: MidiPortTrackConnection, connected: Boolean): Boolean

    fun captureMixerPeaks(enabled: Boolean)
    /** Undoable edit for the stereo control on a zero-based output bus. */
    fun setTrackStereoBalance(trackIndex: Int, bus: UInt, balance: Double): Boolean
    /** Sets or removes an authored output panner through project history. */
    fun setTrackOutputPanner(trackIndex: Int, bus: UInt, panner: TrackOutputPanner?): Boolean
    fun trackOutputBusRoute(trackIndex: Int, bus: UInt): String

    /** `FrozenTrackManager::freezePolicyForTrack` — what the user asked for. */
    fun trackFreezePolicy(trackIndex: Int): FreezePolicy
    /** `FrozenTrackManager::runtimeStateForTrack` — what the engine is doing. */
    fun trackFreezeState(trackIndex: Int): FreezeRuntimeState
    /**
     * Progress of the track's freeze render, or null when it is not rendering.
     * `FrozenTrackManager::renderProgressForTrack` returns an optional for the
     * same reason: only one track renders at a time, and only while Rendering.
     */
    fun trackFreezeRenderProgress(trackIndex: Int): OfflineRenderProgress?
    /** True while a freeze render is in flight; the legend disables the track's controls. */
    fun isTrackBusy(trackIndex: Int): Boolean
    /**
     * `FrozenTrackManager::errorMessageForTrack` — why the track's last freeze failed (state
     * [FreezeRuntimeState.Error]), or an empty string. uapmd-app shows it as the freeze
     * button's tooltip.
     */
    fun trackFreezeErrorMessage(trackIndex: Int): String
    /**
     * `FrozenTrackManager::frozenAudioSummaryForTrack` — measures the track's published frozen
     * audio, or null when it has none.
     */
    fun trackFrozenAudioSummary(trackIndex: Int): FrozenAudioSummary?

    // ─── Plug-in reload (low level; applications use AppModel.reloadAllPlugins) ───

    val isReloadingPlugins: Boolean
    /** `SequencerEngine::pluginReloadBlocker()`: why a reload cannot start now, or empty. */
    val pluginReloadBlocker: String
    /**
     * `SequencerEngine::unloadedPluginState()`: during a reload, the captured state of an
     * instance that is not recreated yet, or null.
     */
    fun unloadedPluginState(instanceId: Int): ByteArray?
    /**
     * `SequencerEngine::reloadAllPlugins()`: run on the control thread with the device and
     * plug-in processing stopped. [beforeRelease] runs for each instance just before it is
     * released; [completed] runs once at the end with null on success or the error.
     */
    fun reloadAllPlugins(beforeRelease: (instanceId: Int) -> Unit, completed: (error: String?) -> Unit)
    fun addEmptyTrack(): Int
    fun addPluginToTrack(
        trackIndex: Int,
        format: String,
        pluginId: String,
        callback: (instanceId: Int, trackIndex: Int, error: String?) -> Unit
    )
    fun removePluginInstance(instanceId: Int): Boolean
    fun removeTrack(trackIndex: Int): Boolean
    fun cleanupEmptyTracks()
    fun findTrackForInstance(instanceId: Int): Int
    fun getInstanceGroup(instanceId: Int): UByte
    fun setInstanceGroup(instanceId: Int, group: UByte): Boolean

    fun getTrackLatency(trackIndex: Int): UInt
    val masterTrackLatency: UInt
    fun getTrackRenderLead(trackIndex: Int): UInt
    val masterTrackRenderLead: UInt

    fun setDefaultChannels(inputChannels: UInt, outputChannels: UInt)
    var sampleRate: Int
    var offlineRendering: Boolean
    /**
     * `SequencerEngine::setAudioProcessingMode`, returning its status. A control-thread operation:
     * excludes audio callbacks while stopping, selecting the mode and restarting this instance. Pass
     * false for [restartProcessing] only when the caller already owns a stopped plug-in lifecycle
     * (engine disabled).
     */
    fun setAudioProcessingMode(instanceId: Int, mode: AudioProcessingMode, restartProcessing: Boolean = true): Int
    fun setActive(active: Boolean)
    fun setExternalPump(enabled: Boolean)

    val isPlaybackActive: Boolean
    var playbackPosition: Long
    val renderPlaybackPosition: Long
    fun startPlayback()
    fun stopPlayback()
    fun pausePlayback()
    fun resumePlayback()

    fun sendNoteOn(instanceId: Int, note: Int)
    fun sendNoteOff(instanceId: Int, note: Int)
    fun sendPitchBend(instanceId: Int, value: Float)
    fun sendChannelPressure(instanceId: Int, pressure: Float)
    fun sendPerNotePitchBend(instanceId: Int, note: Int, value: Float)
    fun sendPolyPressure(instanceId: Int, note: Int, pressure: Float)
    fun setParameterValue(instanceId: Int, index: Int, value: Double)

    fun getInputSpectrum(numBars: Int): FloatArray
    fun getOutputSpectrum(numBars: Int): FloatArray

    val timeline: TimelineFacade

    /** `SequencerEngine::audioWorkers()`: parallel processing of independent tracks. */
    val audioWorkers: AudioWorkers
    /**
     * Lifetime count of plugin parameter notifications dropped at the bounded
     * audio-to-UI handoff; wraps modulo 2^32.
     */
    val droppedPluginParameterNotificationCount: UInt
    /**
     * Lifetime count of MIDI preset requests discarded (offline/freeze
     * rendering, or control-queue overflow); wraps modulo 2^32.
     */
    val droppedPluginPresetRequestCount: UInt

    /**
     * Live MIDI capture into one clip, or null when the extension is absent.
     * Backed by `uapmd::MidiRecorder`.
     */
    val midiRecorder: MidiRecorder?

    // ─── Project / track dirty state ────────────────────────────────────────

    /**
     * True when the project document differs from its saved history node, or an
     * asynchronous project mutation is still being committed.
     */
    val isProjectDirty: Boolean
    /**
     * Track render/cache dirtiness: runtime state owned by the engine, separate
     * from project-document history dirtiness.
     */
    fun isTrackDirty(trackIndex: Int): Boolean
    fun markTrackDirty(trackIndex: Int, dirty: Boolean = true)
    fun clearTrackDirtyState()

    /**
     * Project-wide markers, owned by the engine alongside the master track.
     * The setter applies markers directly; use
     * [ProjectCommands.setMasterTrackMarkers] instead when the change should be
     * undoable.
     */
    var masterTrackMarkers: List<ClipMarkerData>

    /**
     * Publishes every extension point this engine offers into [manager]. Call
     * before [AddinManager.initialize].
     */
    fun registerAddinExtensionPoints(manager: AddinManager)

    fun renderOffline(
        settings: OfflineRenderSettings,
        progressCallback: ((OfflineRenderProgress) -> Unit)? = null,
        shouldCancel: (() -> Boolean)? = null
    ): OfflineRenderResult

    companion object {
        /**
         * `uapmd::kAudioBlockCapacityInFrames`: the largest block the graph and plug-ins are
         * prepared for. The audio device can use any smaller buffer, and offline rendering uses
         * this size. uapmd's own realtime sequencer creates its engine with
         * `max(device buffer, AUDIO_BLOCK_CAPACITY_IN_FRAMES)` frames.
         */
        const val AUDIO_BLOCK_CAPACITY_IN_FRAMES: Int = 8192

        /**
         * `SequencerEngine::kProcessAudioRetry`: the status `processAudio()` returns when an
         * offline caller should retry the same block after a control-thread mutation.
         */
        const val PROCESS_AUDIO_RETRY: Int = Int.MIN_VALUE
    }
}

enum class AudioWorkerFault(val nativeValue: Int) {
    None(0), DeadlineExceeded(1), PluginFailure(2);

    companion object {
        fun fromNative(v: Int): AudioWorkerFault = entries.firstOrNull { it.nativeValue == v } ?: None
    }
}

/**
 * `uapmd::AudioWorkers`. A [count] of 0 processes tracks serially. [configure]
 * and [waitForWorkers] are control-thread operations and may wait for
 * outstanding workers.
 */
interface AudioWorkers {
    fun configure(workerCount: UInt): Boolean
    val count: UInt
    /** Off by default: late blocks are silenced and processing resumes by itself. */
    var stopOnDeadline: Boolean
    /** `AudioWorkers::wait()`, renamed because `wait()` is final on `java.lang.Object`. */
    fun waitForWorkers()
    /** Anything but [AudioWorkerFault.None] stops the engine until the fault is reset. */
    val fault: AudioWorkerFault
    fun resetFault()
}

/** `uapmd::MidiRecorder` — captures live MIDI input into a selected clip. */
interface MidiRecorder {
    val isRecording: Boolean
    /** [trackReferenceId] is the document identity, not a runtime index. */
    fun start(trackReferenceId: String, clipId: Int, startSample: Long = 0L): Boolean
    fun stop()
    fun cancel()
}

/** Node-specific parameters form a JSON object and are carried by project saves. */
data class TrackOutputPanner(val nodeType: String, val parametersJson: String = "{}") {
    companion object {
        /** `uapmd::kStereoBalancePannerType`. */
        const val STEREO_BALANCE_PANNER_TYPE: String = "uapmd:StereoBalance"
        /** `uapmd::kChannelMatrixPannerType`. */
        const val CHANNEL_MATRIX_PANNER_TYPE: String = "uapmd:ChannelMatrixPanner"
    }
}

interface SequencerTrack {
    val graph: PluginGraph

    /**
     * A graph this build could not construct, because no provider claimed its
     * type when the project loaded -- typically an addin that is absent or
     * disabled. The track runs a substitute graph, and these carry the original
     * definition verbatim so that saving writes it back rather than replacing
     * it with the substitute.
     *
     * Both are empty for every track whose graph did load, which is how a UI
     * tells "this track is running what the project asked for" from "this track
     * is standing in for something this build cannot make".
     */
    val unresolvedGraphType: String
    val unresolvedGraphPayload: ByteArray

    val latencyInSamples: UInt
    val renderLeadInSamples: UInt
    val tailLengthInSeconds: Double
    var bypassed: Boolean
    var frozen: Boolean

    /**
     * Mixer state. Read-only here on purpose: the undoable setters live on
     * [ProjectCommands], so a UI reads from the track and writes through commands.
     */
    val gain: Double
    val muted: Boolean
    val solo: Boolean
    val outputBusCount: Int
    fun outputChannelCount(bus: UInt): Int
    /** Maximum linear amplitude since the last read. */
    fun consumeOutputPeak(bus: UInt, channel: UInt): Double
    fun stereoBalance(bus: UInt): Double?
    fun outputPanner(bus: UInt): TrackOutputPanner?

    fun getOrderedInstanceIds(): List<Int>
    fun setInstanceGroup(instanceId: Int, group: UByte)
    fun getInstanceGroup(instanceId: Int): UByte
    fun findAvailableGroup(): UByte
    fun removeInstance(instanceId: Int)
}

interface AudioDeviceManager {
    val deviceCount: UInt
    fun getDeviceInfo(index: UInt): AudioDeviceInfo?
    fun open(inputDeviceIndex: Int, outputDeviceIndex: Int, sampleRate: UInt, bufferSize: UInt): AudioIODevice

    companion object {
        /**
         * `AudioIODeviceManager::kNoDeviceIndex`: leaves that direction closed
         * entirely instead of falling back to the system default (-1).
         */
        const val NO_DEVICE_INDEX: Int = -2
    }
}

interface AudioIODevice {
    val sampleRate: Double
    val channels: UInt
    val inputChannels: UInt
    val outputChannels: UInt
    fun start(): Int
    fun stop(): Int
    val isPlaying: Boolean
}

enum class MidiPortDirection {
    Input, Output;

    internal val isInput get() = this == Input
}

data class MidiPortTrackConnection(val portId: String, val trackId: String)

/** Marker for a platform MIDI I/O device handle. */
interface MidiIODevice

interface DeviceIODispatcher {
    fun start(): Int
    fun stop(): Int
    val isPlaying: Boolean
    fun clearOutputBuffers()
}

interface RealtimeSequencer : AutoCloseable {
    val engine: SequencerEngine
    fun startAudio(): Int
    fun stopAudio(): Int
    fun isAudioPlaying(): Int
    fun clearOutputBuffers()
    var sampleRate: Int
    fun reconfigureAudioDevice(
        inputDeviceIndex: Int,
        outputDeviceIndex: Int,
        sampleRate: UInt,
        bufferSize: UInt
    ): Boolean
}

enum class FreezePolicy(val nativeValue: Int) {
    Off(0), On(1);

    companion object {
        fun fromNative(v: Int): FreezePolicy = entries.firstOrNull { it.nativeValue == v } ?: Off
    }
}

enum class FreezeRuntimeState(val nativeValue: Int) {
    Live(0), Rendering(1), Frozen(2), Error(3);

    companion object {
        fun fromNative(v: Int): FreezeRuntimeState =
            entries.firstOrNull { it.nativeValue == v } ?: Live
    }
}

/** `uapmd::SequencerTransportTransition` values. */
object SequencerTransportTransition {
    const val POSITION_CHANGED: Int = 0
    const val STARTED: Int = 1
    const val STOPPED: Int = 2
    const val PAUSED: Int = 3
    const val RESUMED: Int = 4
}

/** `uapmd::AudioProcessingStage` values. */
object AudioProcessingStage {
    const val PREPARATION: Int = 0
    const val TRACK: Int = 1
    const val TRACKS: Int = 2
    const val MIX_AND_MASTER: Int = 3
    const val POST_PROCESSING: Int = 4
    const val CALLBACK: Int = 5
}

/** `uapmd::OfflineInfiniteTailPolicy` values. */
object OfflineInfiniteTailPolicy {
    const val USE_GUARD_AND_SILENCE_STOP: Int = 0
    const val LATENCY_FALLBACK: Int = 1
}

/** `uapmd::OfflineTrackRenderStepState` values. */
object OfflineTrackRenderStepState {
    const val IN_PROGRESS: Int = 0
    const val COMPLETE: Int = 1
    const val ERROR: Int = 2
}

/** `uapmd::OutputAlignmentMonitoringPolicy` values. */
object OutputAlignmentMonitoringPolicy {
    const val LOW_LATENCY_LIVE_INPUT: Int = 0
    const val FULLY_COMPENSATED: Int = 1
}

/** `uapmd::RealtimeInfiniteTailPolicy` values. */
object RealtimeInfiniteTailPolicy {
    const val LATENCY_FALLBACK: Int = 0
    const val IMMEDIATE_STOP: Int = 1
}

/** `uapmd::AudioIODeviceChange` values. */
object AudioDeviceChange {
    const val ADDED: Int = 1
    const val REMOVED: Int = 2
}
