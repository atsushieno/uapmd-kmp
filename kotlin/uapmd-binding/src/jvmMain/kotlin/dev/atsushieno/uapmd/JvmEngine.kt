package dev.atsushieno.uapmd

import com.sun.jna.Pointer
import dev.atsushieno.uapmd.jna.*

/** Addressed through its engine: `AudioWorkers` has no C handle of its own. */
class JvmAudioWorkers internal constructor(private val engine: Pointer) : AudioWorkers {
    override fun configure(workerCount: UInt): Boolean =
        lib.uapmd_engine_audio_workers_configure(engine, workerCount.toInt())
    override val count: UInt get() = lib.uapmd_engine_audio_workers_count(engine).toUInt()
    override var stopOnDeadline: Boolean
        get() = lib.uapmd_engine_audio_workers_stop_on_deadline(engine)
        set(value) = lib.uapmd_engine_audio_workers_set_stop_on_deadline(engine, value)
    override fun waitForWorkers() = lib.uapmd_engine_audio_workers_wait(engine)
    override val fault: AudioWorkerFault
        get() = AudioWorkerFault.fromNative(lib.uapmd_engine_audio_workers_fault(engine))
    override fun resetFault() = lib.uapmd_engine_audio_workers_reset_fault(engine)
}

// ─── JvmSequencerEngine ──────────────────────────────────────────────────────

class JvmSequencerEngine internal constructor(
    internal val handle: Pointer
) : SequencerEngine {

    override fun enqueueUmp(instanceId: Int, ump: UIntArray, timestamp: Long) {
        val arr = IntArray(ump.size) { ump[it].toInt() }
        lib.uapmd_engine_enqueue_ump(handle, instanceId, arr, (ump.size * 4L), timestamp)
    }

    override val pluginHost: PluginHost
        get() = JvmPluginHost(lib.uapmd_engine_plugin_host(handle) ?: error("uapmd_engine_plugin_host returned null"))

    override fun notifyPluginEditorVisibilityChanged(instanceId: Int, visible: Boolean) =
        lib.uapmd_engine_notify_plugin_editor_visibility_changed(handle, instanceId, visible)

    override fun getPluginInstance(instanceId: Int): PluginInstance? =
        lib.uapmd_engine_get_plugin_instance(handle, instanceId)?.let {
            val host = lib.uapmd_engine_plugin_host(handle)
                ?: error("uapmd_engine_plugin_host returned null")
            JvmPluginInstance(it, host, instanceId)
        }

    override val functionBlockManager: FunctionBlockManager
        get() = JvmFunctionBlockManager(lib.uapmd_engine_function_block_manager(handle) ?: error("uapmd_engine_function_block_manager returned null"))

    override val trackCount: UInt get() = lib.uapmd_engine_track_count(handle).toUInt()

    override fun getTrack(index: UInt): SequencerTrack =
        JvmSequencerTrack(lib.uapmd_engine_get_track(handle, index.toInt()) ?: error("track $index not found"))

    override fun platformMidiConnections(direction: MidiPortDirection): List<MidiPortTrackConnection> {
        val count = lib.uapmd_engine_platform_midi_connections(handle, direction.isInput, null, 0)
        if (count == 0) return emptyList()
        @Suppress("UNCHECKED_CAST")
        val rows = UapmdMidiPortTrackConnection().toArray(count) as Array<UapmdMidiPortTrackConnection>
        val filled = lib.uapmd_engine_platform_midi_connections(handle, direction.isInput, rows[0], count)
        return List(filled) { index ->
            val row = rows[index]
            row.read()
            MidiPortTrackConnection(row.port_id.orEmpty(), row.track_id.orEmpty())
        }
    }

    override fun setPlatformMidiConnection(direction: MidiPortDirection, connection: MidiPortTrackConnection, connected: Boolean): Boolean =
        lib.uapmd_engine_set_platform_midi_connection(handle, direction.isInput, connection.portId, connection.trackId, connected)

    override fun captureMixerPeaks(enabled: Boolean) = lib.uapmd_engine_capture_mixer_peaks(handle, enabled)
    override fun setTrackStereoBalance(trackIndex: Int, bus: UInt, balance: Double) = lib.uapmd_engine_set_track_stereo_balance(handle, trackIndex, bus.toInt(), balance)
    override fun setTrackOutputPanner(trackIndex: Int, bus: UInt, panner: TrackOutputPanner?): Boolean =
        lib.uapmd_engine_set_track_output_panner(handle, trackIndex, bus.toInt(), panner?.nodeType, panner?.parametersJson)
    override fun trackOutputBusRoute(trackIndex: Int, bus: UInt): String =
        readJvmString { buf, size -> lib.uapmd_engine_track_output_bus_route(handle, trackIndex, bus.toInt(), buf, size) }

    override fun trackFreezePolicy(trackIndex: Int) =
        FreezePolicy.fromNative(lib.uapmd_engine_track_freeze_policy(handle, trackIndex))
    override fun trackFreezeState(trackIndex: Int) =
        FreezeRuntimeState.fromNative(lib.uapmd_engine_track_freeze_state(handle, trackIndex))

    override fun trackFreezeRenderProgress(trackIndex: Int): OfflineRenderProgress? {
        val out = dev.atsushieno.uapmd.jna.UapmdOfflineRenderProgress()
        if (!lib.uapmd_engine_track_freeze_render_progress(handle, trackIndex, out)) return null
        out.read()
        return OfflineRenderProgress(out.progress, out.rendered_seconds, out.total_seconds,
            out.rendered_frames, out.total_frames)
    }
    override fun isTrackBusy(trackIndex: Int) = lib.uapmd_engine_is_track_busy(handle, trackIndex)
    override fun trackFreezeErrorMessage(trackIndex: Int): String =
        readJvmString { buf, size -> lib.uapmd_engine_track_freeze_error_message(handle, trackIndex, buf, size) }
    override val isReloadingPlugins: Boolean get() = lib.uapmd_engine_is_reloading_plugins(handle)
    override val pluginReloadBlocker: String
        get() = readJvmString { buf, size -> lib.uapmd_engine_plugin_reload_blocker(handle, buf, size) }
    override fun unloadedPluginState(instanceId: Int): ByteArray? {
        if (!lib.uapmd_engine_has_unloaded_plugin_state(handle, instanceId)) return null
        val size = lib.uapmd_engine_unloaded_plugin_state(handle, instanceId, null, 0).toInt()
        val buf = ByteArray(size)
        if (size > 0) lib.uapmd_engine_unloaded_plugin_state(handle, instanceId, buf, size.toLong())
        return buf
    }
    override fun reloadAllPlugins(beforeRelease: (instanceId: Int) -> Unit, completed: (error: String?) -> Unit) {
        val release = object : dev.atsushieno.uapmd.jna.InstanceIdCb {
            override fun invoke(instanceId: Int, userData: Pointer?) = beforeRelease(instanceId)
        }
        liveAppCallbacks.add(release)
        lib.uapmd_engine_reload_all_plugins(handle, null, release, errorOnceCb { error ->
            liveAppCallbacks.remove(release)
            completed(error)
        })
    }
    override fun trackFrozenAudioSummary(trackIndex: Int): FrozenAudioSummary? {
        val out = dev.atsushieno.uapmd.jna.UapmdFrozenAudioSummary()
        if (!lib.uapmd_engine_track_frozen_audio_summary(handle, trackIndex, out)) return null
        out.read()
        return FrozenAudioSummary(out.start_sample, out.frames.toULong(), out.channels.toUInt(), out.peak, out.rms)
    }

    override val masterTrack: SequencerTrack
        get() = JvmSequencerTrack(lib.uapmd_engine_master_track(handle) ?: error("master track not found"))

    override fun addEmptyTrack(): Int = lib.uapmd_engine_add_empty_track(handle)

    override fun addPluginToTrack(
        trackIndex: Int, format: String, pluginId: String,
        callback: (Int, Int, String?) -> Unit
    ) {
        debugJvmThread("JvmSequencerEngine.addPluginToTrack.request format=$format pluginId=$pluginId")
        val cb = object : AddPluginCb {
            override fun invoke(instanceId: Int, trackIdx: Int, error: String?, userData: Pointer?) =
                callback(instanceId, trackIdx, error).also {
                    debugJvmThread("JvmSequencerEngine.addPluginToTrack.callback format=$format pluginId=$pluginId instanceId=$instanceId error=${error ?: ""}")
                }
        }
        lib.uapmd_engine_add_plugin_to_track(handle, trackIndex, format, pluginId, null, cb)
    }

    override fun removePluginInstance(instanceId: Int): Boolean =
        lib.uapmd_engine_remove_plugin_instance(handle, instanceId)

    override fun removeTrack(trackIndex: Int): Boolean =
        lib.uapmd_engine_remove_track(handle, trackIndex)

    override fun cleanupEmptyTracks() = lib.uapmd_engine_cleanup_empty_tracks(handle)

    override fun findTrackForInstance(instanceId: Int): Int =
        lib.uapmd_engine_find_track_for_instance(handle, instanceId)

    override fun getInstanceGroup(instanceId: Int): UByte =
        lib.uapmd_engine_get_instance_group(handle, instanceId).toUByte()

    override fun setInstanceGroup(instanceId: Int, group: UByte): Boolean =
        lib.uapmd_engine_set_instance_group(handle, instanceId, group.toByte())

    override fun getTrackLatency(trackIndex: Int): UInt =
        lib.uapmd_engine_track_latency(handle, trackIndex).toUInt()

    override val masterTrackLatency: UInt get() = lib.uapmd_engine_master_track_latency(handle).toUInt()

    override fun getTrackRenderLead(trackIndex: Int): UInt =
        lib.uapmd_engine_track_render_lead(handle, trackIndex).toUInt()

    override val masterTrackRenderLead: UInt get() = lib.uapmd_engine_master_track_render_lead(handle).toUInt()

    override fun setDefaultChannels(inputChannels: UInt, outputChannels: UInt) =
        lib.uapmd_engine_set_default_channels(handle, inputChannels.toInt(), outputChannels.toInt())

    override var sampleRate: Int
        get() = TODO("no getter in C API; track via setters")
        set(value) { lib.uapmd_engine_set_sample_rate(handle, value) }

    override var offlineRendering: Boolean
        get() = lib.uapmd_engine_get_offline_rendering(handle)
        set(value) { lib.uapmd_engine_set_offline_rendering(handle, value) }

    override fun setAudioProcessingMode(instanceId: Int, mode: AudioProcessingMode, restartProcessing: Boolean): Int =
        lib.uapmd_engine_set_audio_processing_mode(handle, instanceId, mode.nativeValue, restartProcessing)

    override fun setActive(active: Boolean) = lib.uapmd_engine_set_active(handle, active)
    override fun setExternalPump(enabled: Boolean) = lib.uapmd_engine_set_external_pump(handle, enabled)

    override val isPlaybackActive: Boolean get() = lib.uapmd_engine_is_playback_active(handle)

    override var playbackPosition: Long
        get() = lib.uapmd_engine_get_playback_position(handle)
        set(value) { lib.uapmd_engine_set_playback_position(handle, value) }

    override val renderPlaybackPosition: Long get() = lib.uapmd_engine_render_playback_position(handle)

    override fun startPlayback() = lib.uapmd_engine_start_playback(handle)
    override fun stopPlayback() = lib.uapmd_engine_stop_playback(handle)
    override fun pausePlayback() = lib.uapmd_engine_pause_playback(handle)
    override fun resumePlayback() = lib.uapmd_engine_resume_playback(handle)

    override fun sendNoteOn(instanceId: Int, note: Int) = lib.uapmd_engine_send_note_on(handle, instanceId, note)
    override fun sendNoteOff(instanceId: Int, note: Int) = lib.uapmd_engine_send_note_off(handle, instanceId, note)
    override fun sendPitchBend(instanceId: Int, value: Float) = lib.uapmd_engine_send_pitch_bend(handle, instanceId, value)
    override fun sendChannelPressure(instanceId: Int, pressure: Float) = lib.uapmd_engine_send_channel_pressure(handle, instanceId, pressure)
    override fun sendPerNotePitchBend(instanceId: Int, note: Int, value: Float) = lib.uapmd_engine_send_per_note_pitch_bend(handle, instanceId, note, value)
    override fun sendPolyPressure(instanceId: Int, note: Int, pressure: Float) = lib.uapmd_engine_send_poly_pressure(handle, instanceId, note, pressure)
    override fun setParameterValue(instanceId: Int, index: Int, value: Double) =
        lib.uapmd_engine_set_parameter_value(handle, instanceId, index, value)

    override fun getInputSpectrum(numBars: Int): FloatArray =
        FloatArray(numBars).also { lib.uapmd_engine_get_input_spectrum(handle, it, numBars) }

    override fun getOutputSpectrum(numBars: Int): FloatArray =
        FloatArray(numBars).also { lib.uapmd_engine_get_output_spectrum(handle, it, numBars) }

    override val midiRecorder: MidiRecorder?
        get() = lib.uapmd_engine_midi_recorder(handle)?.let { JvmMidiRecorder(it) }

    override val timeline: TimelineFacade
        get() = JvmTimelineFacade(lib.uapmd_engine_timeline(handle) ?: error("uapmd_engine_timeline returned null"))

    override val audioWorkers: AudioWorkers get() = JvmAudioWorkers(handle)
    override val droppedPluginParameterNotificationCount: UInt
        get() = lib.uapmd_engine_dropped_plugin_parameter_notification_count(handle).toUInt()
    override val droppedPluginPresetRequestCount: UInt
        get() = lib.uapmd_engine_dropped_plugin_preset_request_count(handle).toUInt()

    // ─── Project / track dirty state ────────────────────────────────────────

    override val isProjectDirty: Boolean get() = lib.uapmd_engine_is_project_dirty(handle)
    override fun isTrackDirty(trackIndex: Int) = lib.uapmd_engine_is_track_dirty(handle, trackIndex)
    override fun markTrackDirty(trackIndex: Int, dirty: Boolean) = lib.uapmd_engine_mark_track_dirty(handle, trackIndex, dirty)
    override fun clearTrackDirtyState() = lib.uapmd_engine_clear_track_dirty_state(handle)

    override var masterTrackMarkers: List<ClipMarkerData>
        get() {
            val count = lib.uapmd_engine_master_marker_count(handle)
            if (count == 0) return emptyList()
            return (0 until count).mapNotNull { i ->
                val out = dev.atsushieno.uapmd.jna.UapmdClipMarker()
                if (!lib.uapmd_engine_get_master_marker(handle, i, out)) return@mapNotNull null
                out.read()
                out.toKotlin()
            }
        }
        set(value) = lib.uapmd_engine_set_master_markers(handle, value.toJvmArray(), value.size)

    override fun registerAddinExtensionPoints(manager: AddinManager) =
        lib.uapmd_engine_register_addin_extension_points(handle, (manager as JvmAddinManager).handle)

    override fun renderOffline(
        settings: OfflineRenderSettings,
        progressCallback: ((OfflineRenderProgress) -> Unit)?,
        shouldCancel: (() -> Boolean)?
    ): OfflineRenderResult {
        val cs = UapmdOfflineRenderSettings()
        cs.output_path = settings.outputPath
        cs.start_seconds = settings.startSeconds
        cs.end_seconds = settings.endSeconds ?: 0.0
        cs.has_end_seconds = if (settings.endSeconds != null) 1 else 0
        cs.use_content_fallback = if (settings.useContentFallback) 1 else 0
        cs.content_bounds_valid = if (settings.contentBoundsValid) 1 else 0
        cs.content_start_seconds = settings.contentStartSeconds
        cs.content_end_seconds = settings.contentEndSeconds
        cs.tail_seconds = settings.tailSeconds
        cs.enable_silence_stop = if (settings.enableSilenceStop) 1 else 0
        cs.silence_duration_seconds = settings.silenceDurationSeconds
        cs.silence_threshold_db = settings.silenceThresholdDb
        cs.sample_rate = settings.sampleRate
        cs.buffer_size = settings.bufferSize.toInt()
        cs.output_channels = settings.outputChannels.toInt()
        cs.ump_buffer_size = settings.umpBufferSize.toInt()

        val progressCb: RenderProgressCb? = progressCallback?.let { cb ->
            object : RenderProgressCb {
                override fun invoke(progress: UapmdOfflineRenderProgress?, userData: Pointer?) {
                    if (progress == null) return
                    cb(OfflineRenderProgress(
                        progress.progress,
                        progress.rendered_seconds,
                        progress.total_seconds,
                        progress.rendered_frames,
                        progress.total_frames
                    ))
                }
            }
        }
        val cancelCb: RenderShouldCancelCb? = shouldCancel?.let { fn ->
            object : RenderShouldCancelCb {
                override fun invoke(userData: Pointer?): Boolean = fn()
            }
        }

        val result = lib.uapmd_render_offline(handle, cs, null, progressCb, cancelCb)
        return OfflineRenderResult(
            success = result.success != 0.toByte(),
            canceled = result.canceled != 0.toByte(),
            renderedSeconds = result.rendered_seconds,
            errorMessage = result.error_message,
            pluginProcessingRestored = result.plugin_processing_restored != 0.toByte()
        )
    }
}

// ─── JvmSequencerTrack ───────────────────────────────────────────────────────

class JvmSequencerTrack internal constructor(
    private val handle: Pointer
) : SequencerTrack {

    override val graph: PluginGraph get() = JvmPluginGraph(lib.uapmd_track_graph(handle) ?: error("uapmd_track_graph returned null"))

    override val unresolvedGraphType: String
        get() = readJvmString { buf, size -> lib.uapmd_track_unresolved_graph_type(handle, buf, size) }

    override val unresolvedGraphPayload: ByteArray
        get() {
            val size = lib.uapmd_track_unresolved_graph_payload(handle, null, 0L).toInt()
            if (size <= 0) return ByteArray(0)
            val buf = ByteArray(size)
            val written = lib.uapmd_track_unresolved_graph_payload(handle, buf, size.toLong()).toInt()
            return if (written == size) buf else buf.copyOf(written)
        }
    override val latencyInSamples: UInt get() = lib.uapmd_track_latency_in_samples(handle).toUInt()
    override val renderLeadInSamples: UInt get() = lib.uapmd_track_render_lead_in_samples(handle).toUInt()
    override val tailLengthInSeconds: Double get() = lib.uapmd_track_tail_length_in_seconds(handle)

    override val outputBusCount: Int get() = lib.uapmd_track_output_bus_count(handle)
    override fun outputChannelCount(bus: UInt) = lib.uapmd_track_output_channel_count(handle, bus.toInt())
    override fun consumeOutputPeak(bus: UInt, channel: UInt) = lib.uapmd_track_consume_output_peak(handle, bus.toInt(), channel.toInt())
    override fun stereoBalance(bus: UInt): Double? = lib.uapmd_track_stereo_balance(handle, bus.toInt()).takeIf { it.isFinite() }
    override fun outputPanner(bus: UInt): TrackOutputPanner? {
        fun field(parameters: Boolean) =
            readJvmString { buf, size -> lib.uapmd_track_output_panner_field(handle, bus.toInt(), parameters, buf, size) }
        val type = field(false)
        return if (type.isEmpty()) null else TrackOutputPanner(type, field(true))
    }

    override val gain: Double get() = lib.uapmd_track_get_gain(handle)
    override val muted: Boolean get() = lib.uapmd_track_get_muted(handle)
    override val solo: Boolean get() = lib.uapmd_track_get_solo(handle)

    override var bypassed: Boolean
        get() = lib.uapmd_track_get_bypassed(handle)
        set(value) { lib.uapmd_track_set_bypassed(handle, value) }

    override var frozen: Boolean
        get() = lib.uapmd_track_get_frozen(handle)
        set(value) { lib.uapmd_track_set_frozen(handle, value) }

    override fun getOrderedInstanceIds(): List<Int> {
        val count = lib.uapmd_track_ordered_instance_id_count(handle)
        if (count == 0) return emptyList()
        val arr = IntArray(count)
        lib.uapmd_track_get_ordered_instance_ids(handle, arr, count)
        return arr.toList()
    }

    override fun setInstanceGroup(instanceId: Int, group: UByte) =
        lib.uapmd_track_set_instance_group(handle, instanceId, group.toByte())

    override fun getInstanceGroup(instanceId: Int): UByte =
        lib.uapmd_track_get_instance_group(handle, instanceId).toUByte()

    override fun findAvailableGroup(): UByte = lib.uapmd_track_find_available_group(handle).toUByte()
    override fun removeInstance(instanceId: Int) = lib.uapmd_track_remove_instance(handle, instanceId)
}

// ─── JvmAudioDeviceManager ───────────────────────────────────────────────────

class JvmAudioDeviceManager internal constructor(
    private val handle: Pointer
) : AudioDeviceManager {

    override val deviceCount: UInt get() = lib.uapmd_audio_device_mgr_device_count(handle).toUInt()

    override fun getDeviceInfo(index: UInt): AudioDeviceInfo? {
        val out = UapmdAudioDeviceInfo()
        if (!lib.uapmd_audio_device_mgr_get_device_info(handle, index.toInt(), out)) return null
        return AudioDeviceInfo(
            directions = AudioIoDirection.fromNative(out.directions),
            id = out.id,
            name = out.name ?: "",
            sampleRate = out.sample_rate.toUInt(),
            channels = out.channels.toUInt()
        )
    }

    override fun open(
        inputDeviceIndex: Int, outputDeviceIndex: Int,
        sampleRate: UInt, bufferSize: UInt
    ): AudioIODevice = JvmAudioIODevice(
        lib.uapmd_audio_device_mgr_open(handle, inputDeviceIndex, outputDeviceIndex, sampleRate.toInt(), bufferSize.toInt())
            ?: error("uapmd_audio_device_mgr_open failed")
    )
}

// ─── JvmAudioIODevice ────────────────────────────────────────────────────────

class JvmAudioIODevice internal constructor(
    private val handle: Pointer
) : AudioIODevice {
    override val sampleRate: Double get() = lib.uapmd_audio_device_sample_rate(handle)
    override val channels: UInt get() = lib.uapmd_audio_device_channels(handle).toUInt()
    override val inputChannels: UInt get() = lib.uapmd_audio_device_input_channels(handle).toUInt()
    override val outputChannels: UInt get() = lib.uapmd_audio_device_output_channels(handle).toUInt()
    override fun start(): Int = lib.uapmd_audio_device_start(handle)
    override fun stop(): Int = lib.uapmd_audio_device_stop(handle)
    override val isPlaying: Boolean get() = lib.uapmd_audio_device_is_playing(handle)
}

// ─── JvmMidiIODevice ─────────────────────────────────────────────────────────

class JvmMidiIODevice internal constructor(
    @Suppress("unused") private val handle: Pointer
) : MidiIODevice

// ─── JvmDeviceIODispatcher ───────────────────────────────────────────────────

class JvmDeviceIODispatcher internal constructor(
    internal val handle: Pointer
) : DeviceIODispatcher {
    override fun start(): Int = lib.uapmd_dispatcher_start(handle)
    override fun stop(): Int = lib.uapmd_dispatcher_stop(handle)
    override val isPlaying: Boolean get() = lib.uapmd_dispatcher_is_playing(handle)
    override fun clearOutputBuffers() = lib.uapmd_dispatcher_clear_output_buffers(handle)
}

// ─── JvmRealtimeSequencer ────────────────────────────────────────────────────

class JvmRealtimeSequencer internal constructor(
    private val handle: Pointer
) : RealtimeSequencer {

    override val engine: SequencerEngine
        get() = JvmSequencerEngine(lib.uapmd_rt_sequencer_engine(handle) ?: error("uapmd_rt_sequencer_engine returned null"))

    override fun startAudio(): Int = lib.uapmd_rt_sequencer_start_audio(handle)
    override fun stopAudio(): Int = lib.uapmd_rt_sequencer_stop_audio(handle)
    override fun isAudioPlaying(): Int = lib.uapmd_rt_sequencer_is_audio_playing(handle)
    override fun clearOutputBuffers() = lib.uapmd_rt_sequencer_clear_output_buffers(handle)

    override var sampleRate: Int
        get() = lib.uapmd_rt_sequencer_sample_rate(handle)
        set(value) { lib.uapmd_rt_sequencer_set_sample_rate(handle, value) }

    override fun reconfigureAudioDevice(
        inputDeviceIndex: Int, outputDeviceIndex: Int, sampleRate: UInt, bufferSize: UInt
    ): Boolean = lib.uapmd_rt_sequencer_reconfigure_audio_device(
        handle, inputDeviceIndex, outputDeviceIndex, sampleRate.toInt(), bufferSize.toInt()
    )

    override fun close() = lib.uapmd_rt_sequencer_destroy(handle)
}

class JvmMidiRecorder internal constructor(private val handle: Pointer) : MidiRecorder {
    override val isRecording: Boolean get() = lib.uapmd_midi_recorder_is_recording(handle)
    override fun start(trackReferenceId: String, clipId: Int, startSample: Long) =
        lib.uapmd_midi_recorder_start(handle, trackReferenceId, clipId, startSample)
    override fun stop() = lib.uapmd_midi_recorder_stop(handle)
    override fun cancel() = lib.uapmd_midi_recorder_cancel(handle)
}

actual fun midiApiSupportsDynamicUmpEndpoints(apiName: String): Boolean =
    lib.uapmd_midi_api_supports_dynamic_ump_endpoints(apiName)
