package dev.atsushieno.uapmd

// ─── WasmJsSequencerEngine ────────────────────────────────────────────────────

/** Addressed through its engine: `AudioWorkers` has no C handle of its own. */
class WasmJsAudioWorkers internal constructor(private val engine: Int) : AudioWorkers {
    override fun configure(workerCount: UInt): Boolean =
        wasmMod.uapmdEngineAudioWorkersConfigure(engine, workerCount.toInt())
    override val count: UInt get() = wasmMod.uapmdEngineAudioWorkersCount(engine).toUInt()
    override var stopOnDeadline: Boolean
        get() = wasmMod.uapmdEngineAudioWorkersStopOnDeadline(engine)
        set(value) = wasmMod.uapmdEngineAudioWorkersSetStopOnDeadline(engine, value)
    override fun waitForWorkers() = wasmMod.uapmdEngineAudioWorkersWait(engine)
    override val fault: AudioWorkerFault
        get() = AudioWorkerFault.fromNative(wasmMod.uapmdEngineAudioWorkersFault(engine))
    override fun resetFault() = wasmMod.uapmdEngineAudioWorkersResetFault(engine)
}

class WasmJsSequencerEngine internal constructor(
    internal val handle: Int
) : SequencerEngine {

    private val engineHistory = WasmJsEngineHistory(handle)

    // ─── Project / track dirty state ────────────────────────────────────────

    override val isProjectDirty get() = engineHistory.isProjectDirty
    override fun isTrackDirty(trackIndex: Int) = engineHistory.isTrackDirty(trackIndex)
    override fun markTrackDirty(trackIndex: Int, dirty: Boolean) = engineHistory.markTrackDirty(trackIndex, dirty)
    override fun clearTrackDirtyState() = engineHistory.clearTrackDirtyState()

    override var masterTrackMarkers: List<ClipMarkerData>
        get() = engineHistory.masterTrackMarkers
        set(value) { engineHistory.masterTrackMarkers = value }

    override fun registerAddinExtensionPoints(manager: AddinManager) =
        engineHistory.registerAddinExtensionPoints(manager)

    override val pluginHost: PluginHost
        get() = WasmJsPluginHost(wasmMod.uapmdEnginePluginHost(handle))

    override fun notifyPluginEditorVisibilityChanged(instanceId: Int, visible: Boolean) =
        wasmMod.uapmdEngineNotifyPluginEditorVisibilityChanged(handle, instanceId, visible)

    override fun getPluginInstance(instanceId: Int): PluginInstance? {
        val inst = wasmMod.uapmdEngineGetPluginInstance(handle, instanceId)
        return if (inst == 0) null else WasmJsPluginInstance(inst)
    }

    override val functionBlockManager: FunctionBlockManager
        get() = WasmJsFunctionBlockManager(wasmMod.uapmdEngineFunctionBlockManager(handle))

    override val trackCount: UInt
        get() = wasmMod.uapmdEngineTrackCount(handle).toUInt()

    override fun platformMidiConnections(direction: MidiPortDirection): List<MidiPortTrackConnection> {
        val mod = wasmMod
        val count = mod.uapmdEnginePlatformMidiConnections(handle, direction.isInput, 0, 0)
        if (count == 0) return emptyList()
        // Two 32-bit string pointers per row.
        val out = mod.malloc(count * 8)
        return try {
            val filled = mod.uapmdEnginePlatformMidiConnections(handle, direction.isInput, out, count)
            List(filled) { index ->
                val row = out + index * 8
                val portId = mod.getValue(row, "i32").toInt()
                val trackId = mod.getValue(row + 4, "i32").toInt()
                MidiPortTrackConnection(mod.utf8ToString(portId), mod.utf8ToString(trackId))
            }
        } finally { mod.free(out) }
    }

    override fun setPlatformMidiConnection(direction: MidiPortDirection, connection: MidiPortTrackConnection, connected: Boolean): Boolean =
        withTwoCStringsKt(connection.portId, connection.trackId) { portId, trackId ->
            wasmMod.uapmdEngineSetPlatformMidiConnection(handle, direction.isInput, portId, trackId, connected) != 0
        }

    override fun getTrack(index: UInt): SequencerTrack =
        WasmJsSequencerTrack(wasmMod.uapmdEngineGetTrack(handle, index.toInt()))

    override fun captureMixerPeaks(enabled: Boolean) = wasmMod.uapmdEngineCaptureMixerPeaks(handle, enabled)
    override fun setTrackStereoBalance(trackIndex: Int, bus: UInt, balance: Double) = wasmMod.uapmdEngineSetTrackStereoBalance(handle, trackIndex, bus.toInt(), balance)
    override fun setTrackOutputPanner(trackIndex: Int, bus: UInt, panner: TrackOutputPanner?): Boolean =
        withCStringKt(panner?.nodeType) { type ->
            withCStringKt(panner?.parametersJson) { parameters ->
                wasmMod.uapmdEngineSetTrackOutputPanner(handle, trackIndex, bus.toInt(), type, parameters)
            }
        }
    override fun trackOutputBusRoute(trackIndex: Int, bus: UInt): String =
        readString(handle) { h, buf, size -> uapmdEngineTrackOutputBusRoute(h, trackIndex, bus.toInt(), buf, size) }

    override fun trackFreezePolicy(trackIndex: Int) =
        FreezePolicy.fromNative(wasmMod.uapmdEngineTrackFreezePolicy(handle, trackIndex))
    override fun trackFreezeState(trackIndex: Int) =
        FreezeRuntimeState.fromNative(wasmMod.uapmdEngineTrackFreezeState(handle, trackIndex))

    // uapmd_offline_render_progress_t: f64 @0/@8/@16, i64 @24/@32 (sizeof 40).
    override fun trackFreezeRenderProgress(trackIndex: Int): OfflineRenderProgress? {
        val mod = wasmMod
        val out = mod.malloc(40)
        return try {
            if (!mod.uapmdEngineTrackFreezeRenderProgress(handle, trackIndex, out)) null
            else {
                fun i64(o: Int): Long {
                    val lo = mod.getValue(out + o, "i32").toInt().toLong() and 0xFFFFFFFFL
                    val hi = mod.getValue(out + o + 4, "i32").toInt().toLong()
                    return hi * 4294967296L + lo
                }
                OfflineRenderProgress(
                    mod.getValue(out, "double"),
                    mod.getValue(out + 8, "double"),
                    mod.getValue(out + 16, "double"),
                    i64(24), i64(32)
                )
            }
        } finally { mod.free(out) }
    }
    override fun isTrackBusy(trackIndex: Int) = wasmMod.uapmdEngineIsTrackBusy(handle, trackIndex)
    override fun trackFreezeErrorMessage(trackIndex: Int): String =
        readStringIndexed(handle, trackIndex) { h, i, buf, size -> uapmdEngineTrackFreezeErrorMessage(h, i, buf, size) }

    // uapmd_frozen_audio_summary_t: i64 @0, u64 @8, u32 @16, f32 @20, f64 @24 (sizeof 32).
    override val isReloadingPlugins: Boolean get() = wasmMod.uapmdEngineIsReloadingPlugins(handle)
    override val pluginReloadBlocker: String
        get() = readString(handle) { h, buf, size -> uapmdEnginePluginReloadBlocker(h, buf, size) }
    override fun unloadedPluginState(instanceId: Int): ByteArray? = wasmUnloadedPluginState(handle, instanceId)
    override fun reloadAllPlugins(beforeRelease: (instanceId: Int) -> Unit, completed: (error: String?) -> Unit) =
        wasmReloadEnginePlugins(handle, beforeRelease, completed)

    override fun trackFrozenAudioSummary(trackIndex: Int): FrozenAudioSummary? {
        val mod = wasmMod
        val out = mod.malloc(32)
        return try {
            if (!mod.uapmdEngineTrackFrozenAudioSummary(handle, trackIndex, out)) null
            else {
                fun u32(o: Int) = mod.getValue(out + o, "i32").toInt().toLong() and 0xFFFFFFFFL
                fun i64(o: Int) = mod.getValue(out + o + 4, "i32").toInt().toLong() * 4294967296L + u32(o)
                FrozenAudioSummary(
                    i64(0),
                    (u32(12) shl 32 or u32(8)).toULong(),
                    u32(16).toUInt(),
                    mod.getValue(out + 20, "float").toFloat(),
                    mod.getValue(out + 24, "double")
                )
            }
        } finally { mod.free(out) }
    }

    override val masterTrack: SequencerTrack
        get() = WasmJsSequencerTrack(wasmMod.uapmdEngineMasterTrack(handle))

    override fun addEmptyTrack(): Int = wasmMod.uapmdEngineAddEmptyTrack(handle)

    override fun addPluginToTrack(
        trackIndex: Int,
        format: String,
        pluginId: String,
        callback: (instanceId: Int, trackIndex: Int, error: String?) -> Unit
    ) {
        val cbId = nextCallbackId()
        pendingAddPluginCallbacks[cbId] = callback
        val fnPtr = makeCFunctionPtr(cbId, "viiii", ::uapmdDispatchAddPlugin)
        withTwoCStringsKt(format, pluginId) { fmtPtr, idPtr ->
            wasmMod.uapmdEngineAddPluginToTrack(handle, trackIndex, fmtPtr, idPtr, 0, fnPtr)
        }
    }

    override fun removePluginInstance(instanceId: Int): Boolean =
        wasmMod.uapmdEngineRemovePluginInstance(handle, instanceId)

    override fun removeTrack(trackIndex: Int): Boolean =
        wasmMod.uapmdEngineRemoveTrack(handle, trackIndex)

    override fun cleanupEmptyTracks() = wasmMod.uapmdEngineCleanupEmptyTracks(handle)

    override fun findTrackForInstance(instanceId: Int): Int =
        wasmMod.uapmdEngineFindTrackForInstance(handle, instanceId)

    override fun getInstanceGroup(instanceId: Int): UByte =
        wasmMod.uapmdEngineGetInstanceGroup(handle, instanceId).toUByte()

    override fun setInstanceGroup(instanceId: Int, group: UByte): Boolean =
        wasmMod.uapmdEngineSetInstanceGroup(handle, instanceId, group.toInt())

    override fun getTrackLatency(trackIndex: Int): UInt =
        wasmMod.uapmdEngineTrackLatency(handle, trackIndex).toUInt()

    override val masterTrackLatency: UInt
        get() = wasmMod.uapmdEngineMasterTrackLatency(handle).toUInt()

    override fun getTrackRenderLead(trackIndex: Int): UInt =
        wasmMod.uapmdEngineTrackRenderLead(handle, trackIndex).toUInt()

    override val masterTrackRenderLead: UInt
        get() = wasmMod.uapmdEngineMasterTrackRenderLead(handle).toUInt()

    override fun setDefaultChannels(inputChannels: UInt, outputChannels: UInt) =
        wasmMod.uapmdEngineSetDefaultChannels(handle, inputChannels.toInt(), outputChannels.toInt())

    override var sampleRate: Int
        get() = throw UnsupportedOperationException("sampleRate is write-only via the C API")
        set(value) { wasmMod.uapmdEngineSetSampleRate(handle, value) }

    override var offlineRendering: Boolean
        get() = wasmMod.uapmdEngineGetOfflineRendering(handle)
        set(value) { wasmMod.uapmdEngineSetOfflineRendering(handle, value) }

    override fun setAudioProcessingMode(instanceId: Int, mode: AudioProcessingMode, restartProcessing: Boolean): Int =
        wasmMod.uapmdEngineSetAudioProcessingMode(handle, instanceId, mode.nativeValue, restartProcessing)

    override fun setActive(active: Boolean) = wasmMod.uapmdEngineSetActive(handle, active)
    override fun setExternalPump(enabled: Boolean) = wasmMod.uapmdEngineSetExternalPump(handle, enabled)

    override val isPlaybackActive: Boolean
        get() = wasmMod.uapmdEngineIsPlaybackActive(handle)

    override var playbackPosition: Long
        get() = wasmMod.uapmdEngineGetPlaybackPosition(handle)
        set(value) { wasmMod.uapmdEngineSetPlaybackPosition(handle, value) }

    override val renderPlaybackPosition: Long
        get() = wasmMod.uapmdEngineRenderPlaybackPosition(handle)

    override fun startPlayback()  = wasmMod.uapmdEngineStartPlayback(handle)
    override fun stopPlayback()   = wasmMod.uapmdEngineStopPlayback(handle)
    override fun pausePlayback()  = wasmMod.uapmdEnginePausePlayback(handle)
    override fun resumePlayback() = wasmMod.uapmdEngineResumePlayback(handle)

    override fun enqueueUmp(instanceId: Int, ump: UIntArray, timestamp: Long) {
        val mod = wasmMod
        val ptr = mod.malloc(ump.size * 4)
        try {
            ump.forEachIndexed { i, v -> mod.setValue(ptr + i * 4, v.toDouble(), "i32") }
            mod.uapmdEngineEnqueueUmp(handle, instanceId, ptr, ump.size, timestamp)
        } finally { mod.free(ptr) }
    }

    override fun sendNoteOn(instanceId: Int, note: Int)                  = wasmMod.uapmdEngineSendNoteOn(handle, instanceId, note)
    override fun sendNoteOff(instanceId: Int, note: Int)                 = wasmMod.uapmdEngineSendNoteOff(handle, instanceId, note)
    override fun sendPitchBend(instanceId: Int, value: Float)            = wasmMod.uapmdEngineSendPitchBend(handle, instanceId, value.toDouble())
    override fun sendChannelPressure(instanceId: Int, pressure: Float)   = wasmMod.uapmdEngineSendChannelPressure(handle, instanceId, pressure.toDouble())
    override fun sendPerNotePitchBend(instanceId: Int, note: Int, value: Float) = wasmMod.uapmdEngineSendPerNotePitchBend(handle, instanceId, note, value.toDouble())
    override fun sendPolyPressure(instanceId: Int, note: Int, pressure: Float) = wasmMod.uapmdEngineSendPolyPressure(handle, instanceId, note, pressure.toDouble())
    override fun setParameterValue(instanceId: Int, index: Int, value: Double) =
        wasmMod.uapmdEngineSetParameterValue(handle, instanceId, index, value)

    override fun getInputSpectrum(numBars: Int): FloatArray  = FloatArray(numBars) // C API exists; stub for now
    override fun getOutputSpectrum(numBars: Int): FloatArray = FloatArray(numBars)

    override val midiRecorder: MidiRecorder?
        get() = wasmMod.uapmdEngineMidiRecorder(handle).takeIf { it != 0 }?.let { WasmJsMidiRecorder(it) }

    override val timeline: TimelineFacade
        get() = WasmJsTimelineFacade(wasmMod.uapmdEngineTimeline(handle))

    override val audioWorkers: AudioWorkers get() = WasmJsAudioWorkers(handle)
    override val droppedPluginParameterNotificationCount: UInt
        get() = wasmMod.uapmdEngineDroppedPluginParameterNotificationCount(handle).toUInt()
    override val droppedPluginPresetRequestCount: UInt
        get() = wasmMod.uapmdEngineDroppedPluginPresetRequestCount(handle).toUInt()

    override fun renderOffline(
        settings: OfflineRenderSettings,
        progressCallback: ((OfflineRenderProgress) -> Unit)?,
        shouldCancel: (() -> Boolean)?
    ): OfflineRenderResult {
        // Offline rendering requires passing a settings struct and callbacks.
        // For now, return a not-implemented result.
        // TODO: implement uapmd_render_offline via struct allocation
        throw UnsupportedOperationException("renderOffline not yet implemented for WasmJs")
    }
}

// ─── WasmJsSequencerTrack ─────────────────────────────────────────────────────

class WasmJsSequencerTrack internal constructor(
    private val handle: Int
) : SequencerTrack {

    override val graph: PluginGraph
        get() = WasmJsPluginGraph(wasmMod.uapmdTrackGraph(handle))

    override val unresolvedGraphType: String
        get() = readString(handle) { h, buf, size -> uapmdTrackUnresolvedGraphType(h, buf, size) }

    override val unresolvedGraphPayload: ByteArray
        get() {
            val size = wasmMod.uapmdTrackUnresolvedGraphPayload(handle, 0, 0)
            if (size <= 0) return ByteArray(0)
            return withWasmStruct(size) { p ->
                val written = wasmMod.uapmdTrackUnresolvedGraphPayload(handle, p, size)
                ByteArray(written) { wasmMod.getValue(p + it, "i8").toInt().toByte() }
            }
        }

    override val latencyInSamples: UInt
        get() = wasmMod.uapmdTrackLatencyInSamples(handle).toUInt()

    override val renderLeadInSamples: UInt
        get() = wasmMod.uapmdTrackRenderLeadInSamples(handle).toUInt()

    override val tailLengthInSeconds: Double
        get() = wasmMod.uapmdTrackTailLengthInSeconds(handle)

    override val outputBusCount: Int get() = wasmMod.uapmdTrackOutputBusCount(handle)
    override fun outputChannelCount(bus: UInt) = wasmMod.uapmdTrackOutputChannelCount(handle, bus.toInt())
    override fun consumeOutputPeak(bus: UInt, channel: UInt) = wasmMod.uapmdTrackConsumeOutputPeak(handle, bus.toInt(), channel.toInt())
    override fun stereoBalance(bus: UInt): Double? = wasmMod.uapmdTrackStereoBalance(handle, bus.toInt()).takeIf { it.isFinite() }
    override fun outputPanner(bus: UInt): TrackOutputPanner? {
        fun field(parameters: Boolean) =
            readString(handle) { h, buf, size -> uapmdTrackOutputPannerField(h, bus.toInt(), parameters, buf, size) }
        val type = field(false)
        return if (type.isEmpty()) null else TrackOutputPanner(type, field(true))
    }

    override val gain: Double get() = wasmMod.uapmdTrackGetGain(handle)
    override val muted: Boolean get() = wasmMod.uapmdTrackGetMuted(handle)
    override val solo: Boolean get() = wasmMod.uapmdTrackGetSolo(handle)

    override var bypassed: Boolean
        get() = wasmMod.uapmdTrackGetBypassed(handle)
        set(v) { wasmMod.uapmdTrackSetBypassed(handle, v) }

    override var frozen: Boolean
        get() = wasmMod.uapmdTrackGetFrozen(handle)
        set(v) { wasmMod.uapmdTrackSetFrozen(handle, v) }

    override fun getOrderedInstanceIds(): List<Int> {
        val mod = wasmMod
        val count = mod.uapmdTrackOrderedInstanceIdCount(handle)
        if (count <= 0) return emptyList()
        val buf = mod.malloc(count * 4)
        return try {
            mod.uapmdTrackGetOrderedInstanceIds(handle, buf, count)
            List(count) { i -> mod.getValue(buf + i * 4, "i32").toInt() }
        } finally { mod.free(buf) }
    }

    override fun setInstanceGroup(instanceId: Int, group: UByte) =
        wasmMod.uapmdTrackSetInstanceGroup(handle, instanceId, group.toInt())

    override fun getInstanceGroup(instanceId: Int): UByte =
        wasmMod.uapmdTrackGetInstanceGroup(handle, instanceId).toUByte()

    override fun findAvailableGroup(): UByte =
        wasmMod.uapmdTrackFindAvailableGroup(handle).toUByte()

    override fun removeInstance(instanceId: Int) =
        wasmMod.uapmdTrackRemoveInstance(handle, instanceId)
}

// ─── WasmJsDeviceIODispatcher ─────────────────────────────────────────────────

class WasmJsDeviceIODispatcher internal constructor(
    internal val handle: Int
) : DeviceIODispatcher {
    override fun start(): Int        = wasmMod.uapmdDispatcherStart(handle)
    override fun stop(): Int         = wasmMod.uapmdDispatcherStop(handle)
    override val isPlaying: Boolean  get() = wasmMod.uapmdDispatcherIsPlaying(handle)
    override fun clearOutputBuffers() = wasmMod.uapmdDispatcherClearOutputBuffers(handle)
}

// ─── WasmJsRealtimeSequencer ──────────────────────────────────────────────────

class WasmJsRealtimeSequencer internal constructor(
    private val handle: Int
) : RealtimeSequencer {

    override val engine: SequencerEngine
        get() = WasmJsSequencerEngine(wasmMod.uapmdRtSequencerEngine(handle))

    override fun startAudio(): Int  = wasmMod.uapmdRtSequencerStartAudio(handle)
    override fun stopAudio(): Int   = wasmMod.uapmdRtSequencerStopAudio(handle)
    override fun isAudioPlaying(): Int = wasmMod.uapmdRtSequencerIsAudioPlaying(handle)
    override fun clearOutputBuffers() = wasmMod.uapmdRtSequencerClearOutputBuffers(handle)

    override var sampleRate: Int
        get() = wasmMod.uapmdRtSequencerSampleRate(handle)
        set(v) { wasmMod.uapmdRtSequencerSetSampleRate(handle, v) }

    override fun reconfigureAudioDevice(
        inputDeviceIndex: Int, outputDeviceIndex: Int,
        sampleRate: UInt, bufferSize: UInt
    ): Boolean = wasmMod.uapmdRtSequencerReconfigureAudioDevice(
        handle, inputDeviceIndex, outputDeviceIndex, sampleRate.toInt(), bufferSize.toInt()
    )

    override fun close() = wasmMod.uapmdRtSequencerDestroy(handle)
}

// ─── WasmJsAudioDeviceManager ─────────────────────────────────────────────────

class WasmJsAudioDeviceManager internal constructor(
    private val handle: Int
) : AudioDeviceManager {

    override val deviceCount: UInt
        get() = wasmMod.uapmdAudioDeviceMgrDeviceCount(handle).toUInt()

    override fun getDeviceInfo(index: UInt): AudioDeviceInfo? {
        val mod = wasmMod
        val ptr = mod.malloc(24) // sizeof uapmd_audio_device_info_t
        return try {
            if (!mod.uapmdAudioDeviceMgrGetDeviceInfo(handle, index.toInt(), ptr)) null
            else {
                val namePtr = mod.getValue(ptr + 8, "i32").toInt()
                AudioDeviceInfo(
                    directions = AudioIoDirection.fromNative(mod.getValue(ptr, "i32").toInt()),
                    id         = mod.getValue(ptr + 4, "i32").toInt(),
                    name       = if (namePtr != 0) mod.utf8ToString(namePtr) else "",
                    sampleRate = mod.getValue(ptr + 12, "i32").toInt().toUInt(),
                    channels   = mod.getValue(ptr + 16, "i32").toInt().toUInt()
                )
            }
        } finally { mod.free(ptr) }
    }

    override fun open(
        inputDeviceIndex: Int,
        outputDeviceIndex: Int,
        sampleRate: UInt,
        bufferSize: UInt
    ): AudioIODevice {
        val dev = wasmMod.uapmdAudioDeviceMgrOpen(handle, inputDeviceIndex, outputDeviceIndex, sampleRate.toInt(), bufferSize.toInt())
        return WasmJsAudioIODevice(dev)
    }
}

// ─── WasmJsAudioIODevice ─────────────────────────────────────────────────────

class WasmJsAudioIODevice internal constructor(
    private val handle: Int
) : AudioIODevice {
    override val sampleRate: Double    get() = wasmMod.uapmdAudioDeviceSampleRate(handle)
    override val channels: UInt        get() = wasmMod.uapmdAudioDeviceChannels(handle).toUInt()
    override val inputChannels: UInt   get() = wasmMod.uapmdAudioDeviceInputChannels(handle).toUInt()
    override val outputChannels: UInt  get() = wasmMod.uapmdAudioDeviceOutputChannels(handle).toUInt()
    override fun start(): Int          = wasmMod.uapmdAudioDeviceStart(handle)
    override fun stop(): Int           = wasmMod.uapmdAudioDeviceStop(handle)
    override val isPlaying: Boolean    get() = wasmMod.uapmdAudioDeviceIsPlaying(handle)
}

// ─── WasmJsMidiIODevice ───────────────────────────────────────────────────────

class WasmJsMidiIODevice internal constructor(
    internal val handle: Int
) : MidiIODevice

class WasmJsMidiRecorder internal constructor(private val handle: Int) : MidiRecorder {
    override val isRecording: Boolean get() = wasmMod.uapmdMidiRecorderIsRecording(handle)
    override fun start(trackReferenceId: String, clipId: Int, startSample: Long): Boolean =
        withCStringKt(trackReferenceId) { t ->
            wasmMidiRecorderStart(wasmMod, handle, t, clipId, startSample.toString())
        }
    override fun stop() = wasmMod.uapmdMidiRecorderStop(handle)
    override fun cancel() = wasmMod.uapmdMidiRecorderCancel(handle)
}

actual fun midiApiSupportsDynamicUmpEndpoints(apiName: String): Boolean =
    withCStringKt(apiName) { p -> wasmMod.uapmdMidiApiSupportsDynamicUmpEndpoints(p) }
