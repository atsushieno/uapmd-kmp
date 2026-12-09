package dev.atsushieno.uapmd

// ─── JsSequencerEngine ────────────────────────────────────────────────────────

/** Addressed through its engine: `AudioWorkers` has no C handle of its own. */
class JsAudioWorkers internal constructor(private val engine: Int) : AudioWorkers {
    override fun configure(workerCount: UInt): Boolean =
        (jsMod._uapmd_engine_audio_workers_configure(engine, workerCount.toInt()) as Int) != 0
    override val count: UInt get() = (jsMod._uapmd_engine_audio_workers_count(engine) as Int).toUInt()
    override var stopOnDeadline: Boolean
        get() = (jsMod._uapmd_engine_audio_workers_stop_on_deadline(engine) as Int) != 0
        set(value) { jsMod._uapmd_engine_audio_workers_set_stop_on_deadline(engine, value) }
    override fun waitForWorkers() { jsMod._uapmd_engine_audio_workers_wait(engine) }
    override val fault: AudioWorkerFault
        get() = AudioWorkerFault.fromNative(jsMod._uapmd_engine_audio_workers_fault(engine) as Int)
    override fun resetFault() { jsMod._uapmd_engine_audio_workers_reset_fault(engine) }
}

class JsSequencerEngine internal constructor(
    internal val handle: Int
) : SequencerEngine {

    private val engineHistory = JsEngineHistory(handle)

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
        get() = JsPluginHost(jsMod._uapmd_engine_plugin_host(handle) as Int)

    override fun notifyPluginEditorVisibilityChanged(instanceId: Int, visible: Boolean) {
        jsMod._uapmd_engine_notify_plugin_editor_visibility_changed(handle, instanceId, visible)
    }

    override fun getPluginInstance(instanceId: Int): PluginInstance? {
        val inst = jsMod._uapmd_engine_get_plugin_instance(handle, instanceId) as Int
        return if (inst == 0) null else JsPluginInstance(inst)
    }

    override val functionBlockManager: FunctionBlockManager
        get() = JsFunctionBlockManager(jsMod._uapmd_engine_function_block_manager(handle) as Int)

    override val trackCount: UInt
        get() = (jsMod._uapmd_engine_track_count(handle) as Int).toUInt()

    override fun platformMidiConnections(direction: MidiPortDirection): List<MidiPortTrackConnection> {
        val count = jsMod._uapmd_engine_platform_midi_connections(handle, direction.isInput, 0, 0) as Int
        if (count == 0) return emptyList()
        // Two 32-bit string pointers per row.
        return withWasmMem(count * 8) { out ->
            val filled = jsMod._uapmd_engine_platform_midi_connections(handle, direction.isInput, out, count) as Int
            List(filled) { index ->
                val row = out + index * 8
                val portId = jsMod.getValue(row, "i32") as Int
                val trackId = jsMod.getValue(row + 4, "i32") as Int
                MidiPortTrackConnection(jsMod.UTF8ToString(portId) as String, jsMod.UTF8ToString(trackId) as String)
            }
        }
    }

    override fun setPlatformMidiConnection(direction: MidiPortDirection, connection: MidiPortTrackConnection, connected: Boolean): Boolean =
        withJsTwoCStrings(connection.portId, connection.trackId) { portId, trackId ->
            (jsMod._uapmd_engine_set_platform_midi_connection(handle, direction.isInput, portId, trackId, connected) as Int) != 0
        }

    override fun getTrack(index: UInt): SequencerTrack =
        JsSequencerTrack(jsMod._uapmd_engine_get_track(handle, index.toInt()) as Int)

    override fun captureMixerPeaks(enabled: Boolean) { jsMod._uapmd_engine_capture_mixer_peaks(handle, enabled) }
    override fun setTrackStereoBalance(trackIndex: Int, bus: UInt, balance: Double) = (jsMod._uapmd_engine_set_track_stereo_balance(handle, trackIndex, bus.toInt(), balance) as Int) != 0
    override fun setTrackOutputPanner(trackIndex: Int, bus: UInt, panner: TrackOutputPanner?): Boolean =
        withJsCString(panner?.nodeType) { type ->
            withJsCString(panner?.parametersJson) { parameters ->
                (jsMod._uapmd_engine_set_track_output_panner(handle, trackIndex, bus.toInt(), type, parameters) as Int) != 0
            }
        }
    override fun trackOutputBusRoute(trackIndex: Int, bus: UInt): String =
        readJsString(handle) { h, buf, size ->
            jsMod._uapmd_engine_track_output_bus_route(h, trackIndex, bus.toInt(), buf, size) as Int
        }

    override fun trackFreezePolicy(trackIndex: Int) =
        FreezePolicy.fromNative(jsMod._uapmd_engine_track_freeze_policy(handle, trackIndex) as Int)
    override fun trackFreezeState(trackIndex: Int) =
        FreezeRuntimeState.fromNative(jsMod._uapmd_engine_track_freeze_state(handle, trackIndex) as Int)

    // Same 40-byte layout as the wasm path; getValue reads through the module heap.
    override fun trackFreezeRenderProgress(trackIndex: Int): OfflineRenderProgress? {
        val out = jsMod._malloc(40) as Int
        return try {
            if (jsMod._uapmd_engine_track_freeze_render_progress(handle, trackIndex, out) != true) null
            else {
                fun f64(o: Int) = jsMod.getValue(out + o, "double") as Double
                fun i64(o: Int): Long {
                    val lo = (jsMod.getValue(out + o, "i32") as Int).toLong() and 0xFFFFFFFFL
                    val hi = (jsMod.getValue(out + o + 4, "i32") as Int).toLong()
                    return hi * 4294967296L + lo
                }
                OfflineRenderProgress(f64(0), f64(8), f64(16), i64(24), i64(32))
            }
        } finally { jsMod._free(out) }
    }
    override fun isTrackBusy(trackIndex: Int) =
        jsMod._uapmd_engine_is_track_busy(handle, trackIndex) as Boolean
    override fun trackFreezeErrorMessage(trackIndex: Int): String =
        readJsStringIndexed(handle, trackIndex) { h, i, buf, size ->
            jsMod._uapmd_engine_track_freeze_error_message(h, i, buf, size) as Int
        }

    // uapmd_frozen_audio_summary_t: i64 @0, u64 @8, u32 @16, f32 @20, f64 @24 (sizeof 32).
    override val isReloadingPlugins: Boolean get() = jsMod._uapmd_engine_is_reloading_plugins(handle) as Boolean
    override val pluginReloadBlocker: String
        get() = readJsString(handle) { h, buf, size -> jsMod._uapmd_engine_plugin_reload_blocker(h, buf, size) as Int }
    override fun unloadedPluginState(instanceId: Int): ByteArray? = jsUnloadedPluginState(handle, instanceId)
    override fun reloadAllPlugins(beforeRelease: (instanceId: Int) -> Unit, completed: (error: String?) -> Unit) =
        jsReloadEnginePlugins(handle, beforeRelease, completed)

    override fun trackFrozenAudioSummary(trackIndex: Int): FrozenAudioSummary? {
        val out = jsMod._malloc(32) as Int
        return try {
            if (jsMod._uapmd_engine_track_frozen_audio_summary(handle, trackIndex, out) != true) null
            else {
                fun u32(o: Int) = (jsMod.getValue(out + o, "i32") as Int).toLong() and 0xFFFFFFFFL
                fun i64(o: Int) = (jsMod.getValue(out + o + 4, "i32") as Int).toLong() * 4294967296L + u32(o)
                FrozenAudioSummary(
                    i64(0),
                    (u32(12) shl 32 or u32(8)).toULong(),
                    u32(16).toUInt(),
                    (jsMod.getValue(out + 20, "float") as Double).toFloat(),
                    jsMod.getValue(out + 24, "double") as Double
                )
            }
        } finally { jsMod._free(out) }
    }

    override val masterTrack: SequencerTrack
        get() = JsSequencerTrack(jsMod._uapmd_engine_master_track(handle) as Int)

    override fun addEmptyTrack(): Int = jsMod._uapmd_engine_add_empty_track(handle) as Int

    override fun addPluginToTrack(
        trackIndex: Int, format: String, pluginId: String,
        callback: (instanceId: Int, trackIndex: Int, error: String?) -> Unit
    ) {
        val fnPtr = makeJsAddPluginCallback(callback)
        withJsTwoCStrings(format, pluginId) { fPtr, idPtr ->
            jsMod._uapmd_engine_add_plugin_to_track(handle, trackIndex, fPtr, idPtr, fnPtr, 0)
        }
    }

    override fun removePluginInstance(instanceId: Int): Boolean =
        jsMod._uapmd_engine_remove_plugin_instance(handle, instanceId) as Boolean

    override fun removeTrack(trackIndex: Int): Boolean =
        jsMod._uapmd_engine_remove_track(handle, trackIndex) as Boolean

    override fun cleanupEmptyTracks()       = jsMod._uapmd_engine_cleanup_empty_tracks(handle)
    override fun findTrackForInstance(instanceId: Int): Int = jsMod._uapmd_engine_find_track_for_instance(handle, instanceId) as Int
    override fun getInstanceGroup(instanceId: Int): UByte  = (jsMod._uapmd_engine_get_instance_group(handle, instanceId) as Int).toUByte()
    override fun setInstanceGroup(instanceId: Int, group: UByte): Boolean =
        jsMod._uapmd_engine_set_instance_group(handle, instanceId, group.toInt()) as Boolean

    override fun getTrackLatency(trackIndex: Int): UInt = (jsMod._uapmd_engine_track_latency(handle, trackIndex) as Int).toUInt()
    override val masterTrackLatency: UInt   get() = (jsMod._uapmd_engine_master_track_latency(handle) as Int).toUInt()
    override fun getTrackRenderLead(trackIndex: Int): UInt = (jsMod._uapmd_engine_track_render_lead(handle, trackIndex) as Int).toUInt()
    override val masterTrackRenderLead: UInt get() = (jsMod._uapmd_engine_master_track_render_lead(handle) as Int).toUInt()

    override fun setDefaultChannels(inputChannels: UInt, outputChannels: UInt) =
        jsMod._uapmd_engine_set_default_channels(handle, inputChannels.toInt(), outputChannels.toInt())

    override var sampleRate: Int
        get() = throw UnsupportedOperationException("sampleRate is write-only via the C API")
        set(value) { jsMod._uapmd_engine_set_sample_rate(handle, value) }

    override var offlineRendering: Boolean
        get() = jsMod._uapmd_engine_get_offline_rendering(handle) as Boolean
        set(value) { jsMod._uapmd_engine_set_offline_rendering(handle, value) }

    override fun setAudioProcessingMode(instanceId: Int, mode: AudioProcessingMode, restartProcessing: Boolean): Int =
        jsMod._uapmd_engine_set_audio_processing_mode(handle, instanceId, mode.nativeValue, restartProcessing) as Int

    override fun setActive(active: Boolean)        = jsMod._uapmd_engine_set_active(handle, active)
    override fun setExternalPump(enabled: Boolean) = jsMod._uapmd_engine_set_external_pump(handle, enabled)

    override val isPlaybackActive: Boolean get() = jsMod._uapmd_engine_is_playback_active(handle) as Boolean

    override var playbackPosition: Long
        get() = (jsMod._uapmd_engine_get_playback_position(handle) as Double).toLong()
        set(value) { jsMod._uapmd_engine_set_playback_position(handle, value.toDouble()) }

    override val renderPlaybackPosition: Long
        get() = (jsMod._uapmd_engine_render_playback_position(handle) as Double).toLong()

    override fun startPlayback()  = jsMod._uapmd_engine_start_playback(handle)
    override fun stopPlayback()   = jsMod._uapmd_engine_stop_playback(handle)
    override fun pausePlayback()  = jsMod._uapmd_engine_pause_playback(handle)
    override fun resumePlayback() = jsMod._uapmd_engine_resume_playback(handle)

    override fun enqueueUmp(instanceId: Int, ump: UIntArray, timestamp: Long) {
        val ptr = jsMod._malloc(ump.size * 4) as Int
        try {
            ump.forEachIndexed { i, v -> jsSetI32(ptr + i * 4, v.toInt()) }
            jsMod._uapmd_engine_enqueue_ump(handle, instanceId, ptr, ump.size, timestamp.toDouble())
        } finally { jsMod._free(ptr) }
    }

    override fun sendNoteOn(instanceId: Int, note: Int)                = jsMod._uapmd_engine_send_note_on(handle, instanceId, note)
    override fun sendNoteOff(instanceId: Int, note: Int)               = jsMod._uapmd_engine_send_note_off(handle, instanceId, note)
    override fun sendPitchBend(instanceId: Int, value: Float)          = jsMod._uapmd_engine_send_pitch_bend(handle, instanceId, value.toDouble())
    override fun sendChannelPressure(instanceId: Int, pressure: Float) = jsMod._uapmd_engine_send_channel_pressure(handle, instanceId, pressure.toDouble())
    override fun sendPerNotePitchBend(instanceId: Int, note: Int, value: Float) = jsMod._uapmd_engine_send_per_note_pitch_bend(handle, instanceId, note, value.toDouble())
    override fun sendPolyPressure(instanceId: Int, note: Int, pressure: Float) = jsMod._uapmd_engine_send_poly_pressure(handle, instanceId, note, pressure.toDouble())
    override fun setParameterValue(instanceId: Int, index: Int, value: Double) =
        jsMod._uapmd_engine_set_parameter_value(handle, instanceId, index, value)

    override fun getInputSpectrum(numBars: Int): FloatArray  = FloatArray(numBars)
    override fun getOutputSpectrum(numBars: Int): FloatArray = FloatArray(numBars)

    override val midiRecorder: MidiRecorder?
        get() = (jsMod._uapmd_engine_midi_recorder(handle) as Int).takeIf { it != 0 }?.let { JsMidiRecorder(it) }

    override val timeline: TimelineFacade
        get() = JsTimelineFacade(jsMod._uapmd_engine_timeline(handle) as Int)

    override val audioWorkers: AudioWorkers get() = JsAudioWorkers(handle)
    override val droppedPluginParameterNotificationCount: UInt
        get() = (jsMod._uapmd_engine_dropped_plugin_parameter_notification_count(handle) as Int).toUInt()
    override val droppedPluginPresetRequestCount: UInt
        get() = (jsMod._uapmd_engine_dropped_plugin_preset_request_count(handle) as Int).toUInt()

    override fun renderOffline(
        settings: OfflineRenderSettings,
        progressCallback: ((OfflineRenderProgress) -> Unit)?,
        shouldCancel: (() -> Boolean)?
    ): OfflineRenderResult =
        throw UnsupportedOperationException("renderOffline not yet implemented for JS")
}

// ─── JsSequencerTrack ─────────────────────────────────────────────────────────

class JsSequencerTrack internal constructor(
    private val handle: Int
) : SequencerTrack {

    override val graph: PluginGraph get() = JsPluginGraph(jsMod._uapmd_track_graph(handle) as Int)

    override val unresolvedGraphType: String
        get() = readJsString(handle) { h, buf, size ->
            jsMod._uapmd_track_unresolved_graph_type(h, buf, size) as Int
        }

    override val unresolvedGraphPayload: ByteArray
        get() {
            val size = jsMod._uapmd_track_unresolved_graph_payload(handle, 0, 0) as Int
            if (size <= 0) return ByteArray(0)
            return withWasmMem(size) { p ->
                val written = jsMod._uapmd_track_unresolved_graph_payload(handle, p, size) as Int
                ByteArray(written) { jsGetI8(p + it).toByte() }
            }
        }
    override val latencyInSamples: UInt   get() = (jsMod._uapmd_track_latency_in_samples(handle) as Int).toUInt()
    override val renderLeadInSamples: UInt get() = (jsMod._uapmd_track_render_lead_in_samples(handle) as Int).toUInt()
    override val tailLengthInSeconds: Double get() = jsMod._uapmd_track_tail_length_in_seconds(handle) as Double

    override val outputBusCount: Int get() = (jsMod._uapmd_track_output_bus_count(handle) as Int)
    override fun outputChannelCount(bus: UInt) = (jsMod._uapmd_track_output_channel_count(handle, bus.toInt()) as Int)
    override fun consumeOutputPeak(bus: UInt, channel: UInt) = (jsMod._uapmd_track_consume_output_peak(handle, bus.toInt(), channel.toInt()) as Double)
    override fun stereoBalance(bus: UInt): Double? = (jsMod._uapmd_track_stereo_balance(handle, bus.toInt()) as Double).takeIf { it.isFinite() }
    override fun outputPanner(bus: UInt): TrackOutputPanner? {
        fun field(parameters: Boolean) =
            readJsString(handle) { h, buf, size ->
            jsMod._uapmd_track_output_panner_field(h, bus.toInt(), parameters, buf, size) as Int
        }
        val type = field(false)
        return if (type.isEmpty()) null else TrackOutputPanner(type, field(true))
    }

    override val gain: Double get() = jsMod._uapmd_track_get_gain(handle) as Double
    override val muted: Boolean get() = jsMod._uapmd_track_get_muted(handle) as Boolean
    override val solo: Boolean get() = jsMod._uapmd_track_get_solo(handle) as Boolean

    override var bypassed: Boolean
        get() = jsMod._uapmd_track_get_bypassed(handle) as Boolean
        set(v) { jsMod._uapmd_track_set_bypassed(handle, v) }

    override var frozen: Boolean
        get() = jsMod._uapmd_track_get_frozen(handle) as Boolean
        set(v) { jsMod._uapmd_track_set_frozen(handle, v) }

    override fun getOrderedInstanceIds(): List<Int> {
        val count = jsMod._uapmd_track_ordered_instance_id_count(handle) as Int
        if (count <= 0) return emptyList()
        return withWasmMem(count * 4) { buf ->
            jsMod._uapmd_track_get_ordered_instance_ids(handle, buf, count)
            List(count) { i -> jsGetI32(buf + i * 4) }
        }
    }

    override fun setInstanceGroup(instanceId: Int, group: UByte) = jsMod._uapmd_track_set_instance_group(handle, instanceId, group.toInt())
    override fun getInstanceGroup(instanceId: Int): UByte = (jsMod._uapmd_track_get_instance_group(handle, instanceId) as Int).toUByte()
    override fun findAvailableGroup(): UByte = (jsMod._uapmd_track_find_available_group(handle) as Int).toUByte()
    override fun removeInstance(instanceId: Int) = jsMod._uapmd_track_remove_instance(handle, instanceId)
}

// ─── JsDeviceIODispatcher ─────────────────────────────────────────────────────

class JsDeviceIODispatcher internal constructor(
    internal val handle: Int
) : DeviceIODispatcher {
    override fun start(): Int         = jsMod._uapmd_dispatcher_start(handle) as Int
    override fun stop(): Int          = jsMod._uapmd_dispatcher_stop(handle) as Int
    override val isPlaying: Boolean   get() = jsMod._uapmd_dispatcher_is_playing(handle) as Boolean
    override fun clearOutputBuffers() = jsMod._uapmd_dispatcher_clear_output_buffers(handle)
}

// ─── JsRealtimeSequencer ──────────────────────────────────────────────────────

class JsRealtimeSequencer internal constructor(
    private val handle: Int
) : RealtimeSequencer {

    override val engine: SequencerEngine get() = JsSequencerEngine(jsMod._uapmd_rt_sequencer_engine(handle) as Int)
    override fun startAudio(): Int      = jsMod._uapmd_rt_sequencer_start_audio(handle) as Int
    override fun stopAudio(): Int       = jsMod._uapmd_rt_sequencer_stop_audio(handle) as Int
    override fun isAudioPlaying(): Int  = jsMod._uapmd_rt_sequencer_is_audio_playing(handle) as Int
    override fun clearOutputBuffers()   = jsMod._uapmd_rt_sequencer_clear_output_buffers(handle)

    override var sampleRate: Int
        get() = jsMod._uapmd_rt_sequencer_sample_rate(handle) as Int
        set(v) { jsMod._uapmd_rt_sequencer_set_sample_rate(handle, v) }

    override fun reconfigureAudioDevice(
        inputDeviceIndex: Int, outputDeviceIndex: Int,
        sampleRate: UInt, bufferSize: UInt
    ): Boolean = jsMod._uapmd_rt_sequencer_reconfigure_audio_device(
        handle, inputDeviceIndex, outputDeviceIndex, sampleRate.toInt(), bufferSize.toInt()
    ) as Boolean

    override fun close() = jsMod._uapmd_rt_sequencer_destroy(handle)
}

// ─── JsAudioDeviceManager ─────────────────────────────────────────────────────

class JsAudioDeviceManager internal constructor(
    private val handle: Int
) : AudioDeviceManager {
    override val deviceCount: UInt get() = (jsMod._uapmd_audio_device_mgr_device_count(handle) as Int).toUInt()

    override fun getDeviceInfo(index: UInt): AudioDeviceInfo? =
        withWasmMem(24) { ptr ->
            if (!(jsMod._uapmd_audio_device_mgr_get_device_info(handle, index.toInt(), ptr) as Boolean)) null
            else jsDecodeAudioDeviceInfo(ptr)
        }

    override fun open(inputDeviceIndex: Int, outputDeviceIndex: Int, sampleRate: UInt, bufferSize: UInt): AudioIODevice {
        val dev = jsMod._uapmd_audio_device_mgr_open(handle, inputDeviceIndex, outputDeviceIndex, sampleRate.toInt(), bufferSize.toInt()) as Int
        return JsAudioIODevice(dev)
    }
}

// ─── JsAudioIODevice ──────────────────────────────────────────────────────────

class JsAudioIODevice internal constructor(private val handle: Int) : AudioIODevice {
    override val sampleRate: Double   get() = jsMod._uapmd_audio_device_sample_rate(handle) as Double
    override val channels: UInt       get() = (jsMod._uapmd_audio_device_channels(handle) as Int).toUInt()
    override val inputChannels: UInt  get() = (jsMod._uapmd_audio_device_input_channels(handle) as Int).toUInt()
    override val outputChannels: UInt get() = (jsMod._uapmd_audio_device_output_channels(handle) as Int).toUInt()
    override fun start(): Int         = jsMod._uapmd_audio_device_start(handle) as Int
    override fun stop(): Int          = jsMod._uapmd_audio_device_stop(handle) as Int
    override val isPlaying: Boolean   get() = jsMod._uapmd_audio_device_is_playing(handle) as Boolean
}

// ─── JsMidiIODevice ───────────────────────────────────────────────────────────

class JsMidiIODevice internal constructor(internal val handle: Int) : MidiIODevice

class JsMidiRecorder internal constructor(private val handle: Int) : MidiRecorder {
    override val isRecording: Boolean get() = jsMod._uapmd_midi_recorder_is_recording(handle) as Boolean
    override fun start(trackReferenceId: String, clipId: Int, startSample: Long): Boolean =
        withJsCString(trackReferenceId) { t ->
            jsMod._uapmd_midi_recorder_start(handle, t, clipId, js("BigInt")(startSample.toString())) as Boolean
        }
    override fun stop() { jsMod._uapmd_midi_recorder_stop(handle) }
    override fun cancel() { jsMod._uapmd_midi_recorder_cancel(handle) }
}

actual fun midiApiSupportsDynamicUmpEndpoints(apiName: String): Boolean =
    withJsCString(apiName) { p -> (jsMod._uapmd_midi_api_supports_dynamic_ump_endpoints(p) as Int) != 0 }
