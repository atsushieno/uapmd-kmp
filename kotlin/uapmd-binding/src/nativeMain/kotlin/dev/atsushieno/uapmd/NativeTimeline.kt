@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.atsushieno.uapmd

import kotlinx.cinterop.*
import uapmd.*

class NativeAudioFileReader internal constructor(
    internal val handle: uapmd_audio_file_reader_t
) : AudioFileReader {

    override fun getProperties(): AudioFileProperties? = memScoped {
        val out = alloc<uapmd_audio_file_properties_t>()
        if (!uapmd_audio_file_reader_get_properties(handle, out.ptr)) return null
        AudioFileProperties(
            numFrames = out.num_frames.toLong(),
            numChannels = out.num_channels,
            sampleRate = out.sample_rate
        )
    }

    override fun readFrames(startFrame: Long, framesToRead: Long, dest: Array<FloatArray>) {
        val numChannels = dest.size
        if (numChannels == 0 || framesToRead <= 0) return
        // Build a C array of float* pointers into each pinned channel buffer.
        val pinnedChannels = dest.map { it.pin() }
        try {
            memScoped {
                val ptrArray = allocArray<CPointerVar<FloatVar>>(numChannels)
                pinnedChannels.forEachIndexed { i, pinned ->
                    ptrArray[i] = pinned.addressOf(0)
                }
                uapmd_audio_file_reader_read_frames(
                    handle,
                    startFrame.toULong(),
                    framesToRead.toULong(),
                    ptrArray,
                    numChannels.toUInt()
                )
            }
        } finally {
            pinnedChannels.forEach { it.unpin() }
        }
    }

    override fun close() = uapmd_audio_file_reader_destroy(handle)
}

// ---------------------------------------------------------------------------

class NativeTimelineTrack internal constructor(
    private val handle: uapmd_timeline_track_t
) : TimelineTrack {
    override val channelCount: Int get() = uapmd_tt_channel_count(handle).toInt()

    override val properties: TrackProperties
        get() = TrackProperties(
            color = if (uapmd_tt_properties_has_color(handle)) uapmd_tt_properties_color(handle) else null,
            path = readCString { buf, size -> uapmd_tt_properties_path(handle, buf, size) },
            order = uapmd_tt_properties_order(handle)
        )

    override fun setProperties(value: TrackProperties): Boolean =
        uapmd_tt_set_properties(handle, value.color != null, value.color ?: 0u, value.path, value.order)

    override fun getClips(): List<ClipData> = memScoped {
        val cm = uapmd_tt_clip_manager(handle) ?: return emptyList()
        val count = uapmd_cm_clip_count(cm).toInt()
        if (count == 0) return emptyList()
        val buf = allocArray<uapmd_clip_data_t>(count)
        val actual = uapmd_cm_get_all_clips(cm, buf, count.toUInt()).toInt()
        (0 until actual).map { i ->
            val c = interpretCPointer<uapmd_clip_data_t>(
                buf.rawValue + i.toLong() * sizeOf<uapmd_clip_data_t>()
            )!!.pointed
            ClipData(
                clipId              = c.clip_id,
                positionSamples     = c.position.samples,
                positionLegacyBeats = c.position.legacy_beats,
                durationSamples     = c.duration_samples,
                gain                = c.gain,
                muted               = c.muted,
                name                = c.name?.toKString() ?: "",
                filepath            = c.filepath?.toKString() ?: "",
                clipType            = ClipType.fromNative(c.clip_type.toInt()),
                referenceId         = c.reference_id?.toKString() ?: "",
                anchorReferenceId   = c.anchor_reference_id?.toKString() ?: "",
                anchorOrigin        = AnchorOrigin.fromNative(c.anchor_origin.toInt()),
                anchorOffsetSamples = c.anchor_offset.samples,
                sourceOffsetSamples = c.source_offset_samples
            )
        }
    }
}

// ---------------------------------------------------------------------------

class NativeTimelineFacade internal constructor(
    internal val handle: uapmd_timeline_facade_t
) : TimelineFacade {

    private val history = NativeTimelineHistory(handle)

    override fun getState(): TimelineState? = memScoped {
        val out = alloc<uapmd_timeline_state_t>()
        if (!uapmd_tl_get_state(handle, out.ptr)) return null
        out.toKotlin()
    }

    override fun setTempo(tempo: Double) = uapmd_tl_set_tempo(handle, tempo)

    override fun setTimeSignature(numerator: Int, denominator: Int) =
        uapmd_tl_set_time_signature(handle, numerator, denominator)

    override fun setLoop(enabled: Boolean, start: TimelinePosition, end: TimelinePosition) =
        uapmd_tl_set_loop(handle, enabled, start.toNativeCValue(), end.toNativeCValue())

    override val trackCount: UInt get() = uapmd_tl_track_count(handle)

    override fun getTrack(index: UInt): TimelineTrack =
        NativeTimelineTrack(uapmd_tl_get_track(handle, index)!!)

    override val masterTimelineTrack: TimelineTrack
        get() = NativeTimelineTrack(uapmd_tl_master_timeline_track(handle)!!)

    override fun addAudioClip(
        trackIndex: Int, position: TimelinePosition, reader: AudioFileReader, filepath: String
    ): ClipAddResult {
        val nativeReader = (reader as NativeAudioFileReader).handle
        return uapmd_tl_add_audio_clip(handle, trackIndex, position.toNativeCValue(), nativeReader, filepath)
            .useContents { ClipAddResult(clip_id, source_node_id, success, error?.toKString()) }
    }

    override fun addMidiClipFromFile(
        trackIndex: Int, position: TimelinePosition, filepath: String, nrpnToParameterMapping: Boolean
    ): ClipAddResult =
        uapmd_tl_add_midi_clip_from_file(handle, trackIndex, position.toNativeCValue(), filepath, nrpnToParameterMapping)
            .useContents { ClipAddResult(clip_id, source_node_id, success, error?.toKString()) }

    override fun removeClip(trackIndex: Int, clipId: Int): Boolean =
        uapmd_tl_remove_clip(handle, trackIndex, clipId)

    override fun loadProject(filePath: String): ProjectResult =
        uapmd_tl_load_project(handle, filePath)
            .useContents { ProjectResult(success, error?.toKString()) }

    override fun newProject(): ProjectResult =
        uapmd_tl_new_project(handle)
            .useContents { ProjectResult(success, error?.toKString()) }

    override val hasActiveProjectIO: Boolean get() = uapmd_tl_has_active_project_io(handle)

    override fun saveProject(filePath: String, options: ProjectSaveOptions, callback: (ProjectResult) -> Unit) {
        val ref = StableRef.create(NativeSaveCallbacks(options.recoveryAudioPath, callback))
        val excluded = options.excludedTrackIndexes.toIntArray()
        excluded.usePinned { pinned ->
            uapmd_tl_save_project(handle, filePath,
                if (excluded.isEmpty()) null else pinned.addressOf(0), excluded.size.toUInt(),
                options.emitDocumentEvent, options.markHistorySaved, options.copyMediaFiles, options.preserveEmptyTracks,
                if (options.recoveryAudioPath != null) nativeRecoveryAudioPathTrampoline else null,
                ref.asCPointer(), nativeSaveDoneTrampoline)
        }
    }

    override val projectDocumentRevision: ULong get() = uapmd_tl_project_document_revision(handle)

    override fun addProjectDocumentEventListener(listener: ProjectDocumentEventListener): AutoCloseable {
        val ref = StableRef.create(listener)
        val native = uapmd_tl_add_project_document_event_listener(handle, ref.asCPointer(), nativeDocumentEventTrampoline)
        return NativeListenerHandle(ref) { uapmd_tl_remove_project_document_event_listener(handle, native) }
    }

    override val masterTempoMap: TempoMap
        get() = NativeTempoMap(uapmd_tl_master_tempo_map(handle)!!)

    override fun calculateContentBounds(): ContentBounds =
        uapmd_tl_calculate_content_bounds(handle).useContents {
            ContentBounds(has_content, first_sample, last_sample, first_seconds, last_seconds)
        }

    override fun getMidiClipNotes(trackIndex: Int, clipId: Int): List<MidiNoteData>? = memScoped {
        val count = uapmd_tl_get_clip_midi_notes(handle, trackIndex, clipId, null, 0, null, null)
        if (count < 0) return null
        if (count == 0) return emptyList()
        val buf = allocArray<uapmd_midi_note_t>(count)
        // See JvmTimeline: count and fill are separate calls, so bound the read by
        // the refreshed count rather than inventing notes for entries the C side
        // never wrote.
        val filled = uapmd_tl_get_clip_midi_notes(handle, trackIndex, clipId, buf, count, null, null)
        if (filled < 0) return@memScoped null
        (0 until minOf(count, filled)).map { i ->
            val n = interpretCPointer<uapmd_midi_note_t>(buf.rawValue + i.toLong() * sizeOf<uapmd_midi_note_t>())!!.pointed
            MidiNoteData(n.start_seconds, n.duration_seconds, n.note.toInt() and 0xFF, n.velocity)
        }
    }

    override fun setTimelineChangedCallback(callback: (() -> Unit)?) {
        // Native cinterop cannot store Kotlin lambdas in C callbacks directly; leave as no-op stub.
        // Timeline refresh is triggered manually after project load on the native target.
    }

    // ─── Project history ────────────────────────────────────────────────────

    override val commands get() = history.commands
    override val addresses get() = history.addresses
    override val selections: ProjectSelectionService
        get() = NativeProjectSelectionService(handle, uapmd_tl_selections(handle) ?: error("no selection service"))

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

/**
 * Borrows the timeline's own map: the handle is only valid until the project
 * changes, so this is fetched fresh from [TimelineFacade.masterTempoMap] rather
 * than cached.
 */
class NativeTempoMap internal constructor(private val handle: uapmd_tempo_map_t) : TempoMap {
    override val hasTempoData: Boolean get() = uapmd_tempo_map_has_tempo_data(handle)
    override val isEmpty: Boolean get() = uapmd_tempo_map_is_empty(handle)

    override fun secondsToBeats(seconds: Double): Double = uapmd_tempo_map_seconds_to_beats(handle, seconds)
    override fun beatsToSeconds(beats: Double): Double = uapmd_tempo_map_beats_to_seconds(handle, beats)

    override val effectiveSignatures: List<EffectiveSignature>
        get() = memScoped {
            val out = alloc<uapmd_effective_signature_t>()
            (0u until uapmd_tempo_map_effective_signature_count(handle)).mapNotNull { i ->
                if (!uapmd_tempo_map_get_effective_signature(handle, i, out.ptr)) null
                else EffectiveSignature(out.start_beat, out.end_beat, out.numerator, out.denominator)
            }
        }
}
