package dev.atsushieno.uapmd

import com.sun.jna.Memory
import com.sun.jna.Pointer
import dev.atsushieno.uapmd.jna.UapmdAudioFileProperties
import dev.atsushieno.uapmd.jna.UapmdClipData
import dev.atsushieno.uapmd.jna.UapmdTimelineState

// ─── JvmAudioFileReader ──────────────────────────────────────────────────────

class JvmAudioFileReader internal constructor(
    internal val handle: Pointer
) : AudioFileReader {

    override fun getProperties(): AudioFileProperties? {
        val out = UapmdAudioFileProperties()
        if (!lib.uapmd_audio_file_reader_get_properties(handle, out)) return null
        return AudioFileProperties(
            numFrames = out.num_frames,   // Long (uint64_t bit-pattern)
            numChannels = out.num_channels.toUInt(),
            sampleRate = out.sample_rate.toUInt()
        )
    }

    /**
     * Reads [framesToRead] frames starting at [startFrame] into the caller-allocated [dest] arrays.
     * The C API takes `float* const* dest` — an array of per-channel float pointers.
     * We pin each FloatArray in [dest] via JNA Memory, call the C function, then copy back.
     */
    override fun readFrames(startFrame: Long, framesToRead: Long, dest: Array<FloatArray>) {
        val nCh = dest.size
        val channelMems = Array(nCh) { ch ->
            Memory(dest[ch].size.toLong() * 4L).also { mem ->
                mem.write(0, dest[ch], 0, dest[ch].size)
            }
        }
        val destPointers = Array<Pointer?>(nCh) { channelMems[it] }
        lib.uapmd_audio_file_reader_read_frames(handle, startFrame, framesToRead, destPointers, nCh)
        for (ch in 0 until nCh) {
            channelMems[ch].read(0, dest[ch], 0, dest[ch].size)
        }
    }

    override fun close() = lib.uapmd_audio_file_reader_destroy(handle)
}

// ─── JvmTimelineFacade ───────────────────────────────────────────────────────

class JvmTimelineFacade internal constructor(
    internal val handle: Pointer
) : TimelineFacade {

    private var tlChangedCbRef: dev.atsushieno.uapmd.jna.TimelineChangedCb? = null
    private val history = JvmTimelineHistory(handle)

    override fun getState(): TimelineState? {
        val out = UapmdTimelineState()
        if (!lib.uapmd_tl_get_state(handle, out)) return null
        return out.toKotlin()
    }

    override fun setTempo(tempo: Double) = lib.uapmd_tl_set_tempo(handle, tempo)

    override fun setTimeSignature(numerator: Int, denominator: Int) =
        lib.uapmd_tl_set_time_signature(handle, numerator, denominator)

    override fun setLoop(enabled: Boolean, start: TimelinePosition, end: TimelinePosition) =
        lib.uapmd_tl_set_loop(handle, enabled, start.toJvmByVal(), end.toJvmByVal())

    override val trackCount: UInt get() = lib.uapmd_tl_track_count(handle).toUInt()

    override fun getTrack(index: UInt): TimelineTrack =
        JvmTimelineTrack(lib.uapmd_tl_get_track(handle, index.toInt()) ?: error("timeline track $index not found"))

    override val masterTimelineTrack: TimelineTrack
        get() = JvmTimelineTrack(lib.uapmd_tl_master_timeline_track(handle) ?: error("master timeline track not found"))

    override fun addAudioClip(
        trackIndex: Int,
        position: TimelinePosition,
        reader: AudioFileReader,
        filepath: String
    ): ClipAddResult {
        val r = lib.uapmd_tl_add_audio_clip(
            handle, trackIndex, position.toJvmByVal(),
            (reader as JvmAudioFileReader).handle, filepath
        )
        return ClipAddResult(r.clip_id, r.source_node_id, r.success != 0.toByte(), r.error)
    }

    override fun addMidiClipFromFile(
        trackIndex: Int,
        position: TimelinePosition,
        filepath: String,
        nrpnToParameterMapping: Boolean
    ): ClipAddResult {
        val r = lib.uapmd_tl_add_midi_clip_from_file(
            handle, trackIndex, position.toJvmByVal(), filepath, nrpnToParameterMapping
        )
        return ClipAddResult(r.clip_id, r.source_node_id, r.success != 0.toByte(), r.error)
    }

    override fun removeClip(trackIndex: Int, clipId: Int): Boolean =
        lib.uapmd_tl_remove_clip(handle, trackIndex, clipId)

    override fun loadProject(filePath: String): ProjectResult {
        val r = lib.uapmd_tl_load_project(handle, filePath)
        return ProjectResult(r.success != 0.toByte(), r.error)
    }

    override fun newProject(): ProjectResult {
        val r = lib.uapmd_tl_new_project(handle)
        return ProjectResult(r.success != 0.toByte(), r.error)
    }

    override val hasActiveProjectIO: Boolean get() = lib.uapmd_tl_has_active_project_io(handle)

    override fun saveProject(filePath: String, options: ProjectSaveOptions, callback: (ProjectResult) -> Unit) {
        val mapPath = options.recoveryAudioPath
        val pathCb = mapPath?.let {
            object : dev.atsushieno.uapmd.jna.RecoveryAudioPathCb {
                override fun invoke(source: String?, result: Pointer?, userData: Pointer?) {
                    val (path, error) = mapRecoveryAudioPath(it, source ?: "")
                    lib.uapmd_recovery_audio_path_set_result(result, path, error)
                }
            }
        }
        lateinit var done: dev.atsushieno.uapmd.jna.ProjectLoadCb
        done = object : dev.atsushieno.uapmd.jna.ProjectLoadCb {
            override fun invoke(success: Boolean, error: String?, userData: Pointer?) {
                liveAppCallbacks.remove(done)
                pathCb?.let { liveAppCallbacks.remove(it) }
                callback(ProjectResult(success, error))
            }
        }
        liveAppCallbacks.add(done)
        pathCb?.let { liveAppCallbacks.add(it) }
        val excluded = options.excludedTrackIndexes.toIntArray()
        lib.uapmd_tl_save_project(handle, filePath, excluded.takeIf { it.isNotEmpty() }, excluded.size,
            options.emitDocumentEvent, options.markHistorySaved, options.copyMediaFiles, options.preserveEmptyTracks,
            pathCb, null, done)
    }

    override val projectDocumentRevision: ULong get() = lib.uapmd_tl_project_document_revision(handle).toULong()

    override fun addProjectDocumentEventListener(listener: ProjectDocumentEventListener): AutoCloseable {
        val cb = object : dev.atsushieno.uapmd.jna.ProjectDocumentEventCb {
            override fun invoke(event: dev.atsushieno.uapmd.jna.UapmdProjectDocumentEvent?, userData: Pointer?) {
                val e = event ?: return
                dispatchProjectDocumentEvent(listener, e.kind) { e.toKotlin() }
            }
        }
        val native = lib.uapmd_tl_add_project_document_event_listener(handle, null, cb)
        return JvmNativeListener(cb) { lib.uapmd_tl_remove_project_document_event_listener(handle, native) }
    }

    override val masterTempoMap: TempoMap
        get() = JvmTempoMap(lib.uapmd_tl_master_tempo_map(handle) ?: error("no master tempo map"))

    override fun calculateContentBounds(): ContentBounds {
        val r = lib.uapmd_tl_calculate_content_bounds(handle)
        return ContentBounds(
            hasContent = r.has_content != 0.toByte(),
            firstSample = r.first_sample,
            lastSample = r.last_sample,
            firstSeconds = r.first_seconds,
            lastSeconds = r.last_seconds
        )
    }

    override fun getMidiClipNotes(trackIndex: Int, clipId: Int): List<MidiNoteData>? {
        val count = lib.uapmd_tl_get_clip_midi_notes(handle, trackIndex, clipId, null, 0, null, null)
        if (count < 0) return null
        if (count == 0) return emptyList()
        @Suppress("UNCHECKED_CAST")
        val arr = dev.atsushieno.uapmd.jna.UapmdMidiNote().toArray(count) as Array<dev.atsushieno.uapmd.jna.UapmdMidiNote>
        // Count and fill are two calls, and the clip can change in between — the
        // UI asks for these right after a move, while the poll and audio thread
        // are live. The C side clamps its writes to our capacity, so a clip that
        // shrank leaves the tail of the array untouched; mapping the full count
        // would invent notes at 0.0s. Trust the refreshed count from the second
        // call, bounded by what we actually allocated.
        val filled = lib.uapmd_tl_get_clip_midi_notes(handle, trackIndex, clipId, arr[0], count, null, null)
        if (filled < 0) return null
        return arr.take(minOf(count, filled))
            .map { n -> MidiNoteData(n.start_seconds, n.duration_seconds, n.note.toInt() and 0xFF, n.velocity) }
    }

    override fun setTimelineChangedCallback(callback: (() -> Unit)?) {
        if (callback == null) {
            lib.uapmd_tl_set_timeline_changed_callback(handle, null, null)
            tlChangedCbRef = null
        } else {
            val cb = object : dev.atsushieno.uapmd.jna.TimelineChangedCb {
                override fun invoke(userData: com.sun.jna.Pointer?) { callback() }
            }
            tlChangedCbRef = cb
            lib.uapmd_tl_set_timeline_changed_callback(handle, cb, null)
        }
    }

    // ─── Project history ────────────────────────────────────────────────────

    override val commands get() = history.commands
    override val addresses get() = history.addresses
    override val selections: ProjectSelectionService
        get() = JvmProjectSelectionService(handle, lib.uapmd_tl_selections(handle) ?: error("no selection service"))

    override fun <T> documentTransaction(block: () -> T): T = history.documentTransaction(block)

    override fun removeClip(trackIndex: Int, clipId: Int, origin: MutationOrigin) =
        history.removeClip(trackIndex, clipId, origin)

    override fun clearClipsFromTrack(trackIndex: Int, origin: MutationOrigin) =
        history.clearClipsFromTrack(trackIndex, origin)

    override fun isClipEnabled(trackIndex: Int, clipId: Int) = history.isClipEnabled(trackIndex, clipId)

    override fun replaceMidiClipContent(
        trackIndex: Int, clipId: Int, umpEvents: UIntArray, tickTimestamps: LongArray, origin: MutationOrigin
    ) = history.replaceMidiClipContent(trackIndex, clipId, umpEvents, tickTimestamps, origin)

    override fun replaceAudioClipContent(
        trackIndex: Int, clipId: Int, filepath: String,
        markers: List<ClipMarkerData>, warps: List<AudioWarpPointData>,
        masterMarkers: List<ClipMarkerData>, origin: MutationOrigin
    ) = history.replaceAudioClipContent(trackIndex, clipId, filepath, markers, warps, masterMarkers, origin)

    override fun captureClipFragment(trackIndex: Int, clipId: Int) = history.captureClipFragment(trackIndex, clipId)

    override fun attachClipFragment(trackIndex: Int, fragment: ClipFragment, idPolicy: ObjectIdPolicy) =
        history.attachClipFragment(trackIndex, fragment, idPolicy)

    override fun pasteClipFragment(trackIndex: Int, fragment: ClipFragment) =
        history.pasteClipFragment(trackIndex, fragment)

    override fun captureTrackFragment(trackIndex: Int, callback: (TrackFragment?, String?) -> Unit) =
        history.captureTrackFragment(trackIndex, callback)

    override fun attachTrackFragment(
        fragment: TrackFragment, options: TrackAttachOptions, callback: (Int, String?) -> Unit
    ) = history.attachTrackFragment(fragment, options, callback)

    override fun addEmptyTrack(origin: MutationOrigin, callback: (Int, String?) -> Unit) =
        history.addEmptyTrack(origin, callback)

    override fun removeTrack(trackIndex: Int, origin: MutationOrigin, callback: (Int, String?) -> Unit) =
        history.removeTrack(trackIndex, origin, callback)

    override fun recordTrackAddition(trackIndex: Int, origin: MutationOrigin, callback: (Int, String?) -> Unit) =
        history.recordTrackAddition(trackIndex, origin, callback)

    override fun setPluginState(instanceId: Int, state: ByteArray, origin: MutationOrigin, completion: ((UndoResult) -> Unit)?) =
        history.setPluginState(instanceId, state, origin, completion)

    override fun loadPluginPreset(instanceId: Int, presetIndex: Int, origin: MutationOrigin, completion: ((UndoResult) -> Unit)?) =
        history.loadPluginPreset(instanceId, presetIndex, origin, completion)

    override fun recordPluginInstanceAddition(instanceId: Int, origin: MutationOrigin, completion: ((UndoResult) -> Unit)?) =
        history.recordPluginInstanceAddition(instanceId, origin, completion)

    override fun removePluginInstance(instanceId: Int, origin: MutationOrigin, completion: ((UndoResult) -> Unit)?) =
        history.removePluginInstance(instanceId, origin, completion)

    override val hasPendingPluginMutations get() = history.hasPendingPluginMutations
}

// ─── JvmTimelineTrack ────────────────────────────────────────────────────────

class JvmTimelineTrack internal constructor(
    private val handle: Pointer
) : TimelineTrack {
    override val channelCount: Int get() = lib.uapmd_tt_channel_count(handle).toInt()

    override val properties: TrackProperties
        get() = TrackProperties(
            color = if (lib.uapmd_tt_properties_has_color(handle)) lib.uapmd_tt_properties_color(handle).toUInt() else null,
            path = readJvmString { buf, size -> lib.uapmd_tt_properties_path(handle, buf, size) },
            order = lib.uapmd_tt_properties_order(handle)
        )

    override fun setProperties(value: TrackProperties): Boolean =
        lib.uapmd_tt_set_properties(handle, value.color != null, (value.color ?: 0u).toInt(), value.path, value.order)

    override fun getClips(): List<ClipData> {
        val cm = lib.uapmd_tt_clip_manager(handle) ?: return emptyList()
        val count = lib.uapmd_cm_clip_count(cm).toInt()
        if (count == 0) return emptyList()
        @Suppress("UNCHECKED_CAST")
        val arr = UapmdClipData().toArray(count) as Array<UapmdClipData>
        lib.uapmd_cm_get_all_clips(cm, arr[0], count)
        return arr.map { c ->
            c.read()
            ClipData(
                clipId              = c.clip_id,
                positionSamples     = c.position.samples,
                positionLegacyBeats = c.position.legacy_beats,
                durationSamples     = c.duration_samples,
                gain                = c.gain,
                muted               = c.muted != 0.toByte(),
                name                = c.name ?: "",
                filepath            = c.filepath ?: "",
                clipType            = ClipType.fromNative(c.clip_type),
                referenceId         = c.reference_id ?: "",
                anchorReferenceId   = c.anchor_reference_id ?: "",
                anchorOrigin        = AnchorOrigin.fromNative(c.anchor_origin),
                anchorOffsetSamples = c.anchor_offset.samples,
                sourceOffsetSamples = c.source_offset_samples
            )
        }
    }
}


internal fun UapmdTimelineState.toKotlin(): TimelineState = TimelineState(
    playheadPosition = playhead_position.toKotlin(),
    isPlaying = is_playing != 0.toByte(),
    loopEnabled = loop_enabled != 0.toByte(),
    loopStart = loop_start.toKotlin(),
    loopEnd = loop_end.toKotlin(),
    tempo = tempo,
    timeSignatureNumerator = time_signature_numerator,
    timeSignatureDenominator = time_signature_denominator,
    sampleRate = sample_rate
)

/**
 * Borrows the timeline's own map: the handle is only valid until the project
 * changes, so this is fetched fresh from [TimelineFacade.masterTempoMap] rather
 * than cached.
 */
class JvmTempoMap internal constructor(private val handle: com.sun.jna.Pointer) : TempoMap {
    override val hasTempoData: Boolean get() = lib.uapmd_tempo_map_has_tempo_data(handle)
    override val isEmpty: Boolean get() = lib.uapmd_tempo_map_is_empty(handle)

    override fun secondsToBeats(seconds: Double): Double = lib.uapmd_tempo_map_seconds_to_beats(handle, seconds)
    override fun beatsToSeconds(beats: Double): Double = lib.uapmd_tempo_map_beats_to_seconds(handle, beats)

    override val effectiveSignatures: List<EffectiveSignature>
        get() {
            val count = lib.uapmd_tempo_map_effective_signature_count(handle)
            val out = dev.atsushieno.uapmd.jna.UapmdEffectiveSignature()
            return (0 until count).mapNotNull { i ->
                if (!lib.uapmd_tempo_map_get_effective_signature(handle, i, out)) null
                else EffectiveSignature(out.start_beat, out.end_beat, out.numerator, out.denominator)
            }
        }
}
