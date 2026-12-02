package dev.atsushieno.uapmd

// ─── JsTimelineTrack ─────────────────────────────────────────────────────────

class JsTimelineTrack internal constructor(
    internal val handle: Int
) : TimelineTrack {
    override val channelCount: Int get() = jsMod._uapmd_tt_channel_count(handle) as Int

    override val properties: TrackProperties
        get() = TrackProperties(
            color = if (jsMod._uapmd_tt_properties_has_color(handle) as Boolean)
                (jsMod._uapmd_tt_properties_color(handle) as Int).toUInt() else null,
            path = readJsString(handle) { h, buf, size -> jsMod._uapmd_tt_properties_path(h, buf, size) as Int },
            order = jsMod._uapmd_tt_properties_order(handle) as Double
        )

    override fun setProperties(value: TrackProperties): Boolean =
        withJsCString(value.path) { p ->
            jsMod._uapmd_tt_set_properties(handle, value.color != null, (value.color ?: 0u).toInt(), p, value.order) as Boolean
        }

    override fun getClips(): List<ClipData> = emptyList()
}

// ─── JsAudioFileReader ────────────────────────────────────────────────────────

class JsAudioFileReader internal constructor(
    internal val handle: Int
) : AudioFileReader {

    override fun getProperties(): AudioFileProperties? =
        withWasmMem(16) { ptr ->
            if (!(jsMod._uapmd_audio_file_reader_get_properties(handle, ptr) as Boolean)) null
            else AudioFileProperties(
                numFrames   = jsGetI64(ptr),
                numChannels = jsGetU32(ptr + 8).toUInt(),
                sampleRate  = jsGetU32(ptr + 12).toUInt()
            )
        }

    override fun readFrames(startFrame: Long, framesToRead: Long, dest: Array<FloatArray>) {
        val channelCount = dest.size
        val ptrsPtr = jsMod._malloc(channelCount * 4) as Int
        val channelPtrs = IntArray(channelCount)
        val frameSizeBytes = framesToRead.toInt() * 4
        try {
            for (i in 0 until channelCount) {
                val chPtr = jsMod._malloc(frameSizeBytes) as Int
                channelPtrs[i] = chPtr
                jsSetI32(ptrsPtr + i * 4, chPtr)
            }
            jsMod._uapmd_audio_file_reader_read_frames(handle, startFrame.toDouble(), framesToRead.toDouble(), ptrsPtr, channelCount)
            for (ch in 0 until channelCount) {
                val chPtr = channelPtrs[ch]
                for (f in 0 until framesToRead.toInt()) {
                    dest[ch][f] = (jsMod.getValue(chPtr + f * 4, "float") as Double).toFloat()
                }
            }
        } finally {
            channelPtrs.forEach { jsMod._free(it) }
            jsMod._free(ptrsPtr)
        }
    }

    override fun close() = jsMod._uapmd_audio_file_reader_destroy(handle)
}

// ─── JsTimelineFacade ─────────────────────────────────────────────────────────

class JsTimelineFacade internal constructor(
    internal val handle: Int
) : TimelineFacade {

    private val history = JsTimelineHistory(handle)

    override fun getState(): TimelineState? =
        withWasmMem(80) { ptr ->
            if (!(jsMod._uapmd_tl_get_state(handle, ptr) as Boolean)) null
            else jsDecodeTimelineState(ptr)
        }

    override fun setTempo(tempo: Double)                        = jsMod._uapmd_tl_set_tempo(handle, tempo)
    override fun setTimeSignature(numerator: Int, denominator: Int) = jsMod._uapmd_tl_set_time_signature(handle, numerator, denominator)

    override fun setLoop(enabled: Boolean, start: TimelinePosition, end: TimelinePosition) {
        withWasmMem(JsTimelinePositionSize * 2) { p ->
            jsWritePosition(p, start)
            jsWritePosition(p + JsTimelinePositionSize, end)
            jsMod._uapmd_tl_set_loop(handle, enabled, p, p + JsTimelinePositionSize)
        }
    }

    override val trackCount: UInt   get() = (jsMod._uapmd_tl_track_count(handle) as Int).toUInt()
    override fun getTrack(index: UInt): TimelineTrack = JsTimelineTrack(jsMod._uapmd_tl_get_track(handle, index.toInt()) as Int)
    override val masterTimelineTrack: TimelineTrack   get() = JsTimelineTrack(jsMod._uapmd_tl_master_timeline_track(handle) as Int)

    override fun addAudioClip(
        trackIndex: Int, position: TimelinePosition,
        reader: AudioFileReader, filepath: String
    ): ClipAddResult =
        withWasmMem(16) { outPtr ->
            withWasmMem(JsTimelinePositionSize) { posPtr ->
                jsWritePosition(posPtr, position)
                withJsCString(filepath) { fpPtr ->
                    jsMod._uapmd_tl_add_audio_clip(
                        outPtr, handle, trackIndex, posPtr,
                        (reader as JsAudioFileReader).handle, fpPtr
                    )
                }
            }
            jsDecodeClipAddResult(outPtr)
        }

    override fun addMidiClipFromFile(
        trackIndex: Int, position: TimelinePosition,
        filepath: String, nrpnToParameterMapping: Boolean
    ): ClipAddResult =
        withWasmMem(16) { outPtr ->
            withWasmMem(JsTimelinePositionSize) { posPtr ->
                jsWritePosition(posPtr, position)
                withJsCString(filepath) { fpPtr ->
                    jsMod._uapmd_tl_add_midi_clip_from_file(
                        outPtr, handle, trackIndex, posPtr, fpPtr, nrpnToParameterMapping
                    )
                }
            }
            jsDecodeClipAddResult(outPtr)
        }

    override fun removeClip(trackIndex: Int, clipId: Int): Boolean =
        jsMod._uapmd_tl_remove_clip(handle, trackIndex, clipId) as Boolean

    // uapmd_project_result_t: { bool success (+0), const char* error (+4) } = 8 bytes,
    // returned through a hidden first argument (Emscripten sret).
    override fun loadProject(filePath: String): ProjectResult =
        withWasmMem(8) { out ->
            withJsCString(filePath) { fpPtr -> jsMod._uapmd_tl_load_project(out, handle, fpPtr) }
            ProjectResult(jsGetBool(out), jsGetPtr(out + 4).let { if (it != 0) jsMod.UTF8ToString(it) as String else null })
        }

    // The callback is a table entry that stays until it has fired.
    override fun loadProjectAsync(filePath: String, callback: (ProjectResult) -> Unit) {
        var fnPtr = 0
        val fn: (dynamic, dynamic, dynamic) -> Unit = { success, errorPtr, _ ->
            val error = if ((errorPtr as Int) != 0) jsMod.UTF8ToString(errorPtr) as String else null
            // The table entry is removed once this call has returned, not from inside it.
            val ptr = fnPtr
            js("setTimeout")({ removeJsCallback(ptr) }, 0)
            callback(ProjectResult(success as Boolean, error))
        }
        fnPtr = addJsCallback(fn.asDynamic(), "viii")
        withJsCString(filePath) { fpPtr -> jsMod._uapmd_tl_load_project_async(handle, fpPtr, 0, fnPtr) }
    }

    override fun newProject(): ProjectResult =
        withWasmMem(8) { out ->
            jsMod._uapmd_tl_new_project(out, handle)
            ProjectResult(jsGetBool(out), jsGetPtr(out + 4).let { if (it != 0) jsMod.UTF8ToString(it) as String else null })
        }

    override val hasActiveProjectIO: Boolean get() = jsMod._uapmd_tl_has_active_project_io(handle) as Boolean

    override fun saveProject(filePath: String, options: ProjectSaveOptions, callback: (ProjectResult) -> Unit) =
        jsSaveProject(handle, filePath, options, callback)

    override val projectDocumentRevision: ULong get() = jsULong(jsMod._uapmd_tl_project_document_revision(handle))

    override fun addProjectDocumentEventListener(listener: ProjectDocumentEventListener): AutoCloseable =
        jsAddProjectDocumentEventListener(handle, listener)

    override val masterTempoMap: TempoMap
        get() = JsTempoMap(jsMod._uapmd_tl_master_tempo_map(handle) as Int)

    override fun calculateContentBounds(): ContentBounds =
        withWasmMem(48) { ptr ->
            jsMod._uapmd_tl_calculate_content_bounds(handle, ptr)
            ContentBounds(
                hasContent   = jsGetBool(ptr),
                firstSample  = jsGetI64(ptr + 8),
                lastSample   = jsGetI64(ptr + 16),
                firstSeconds = jsGetF64(ptr + 24),
                lastSeconds  = jsGetF64(ptr + 32)
            )
        }

    override fun getMidiClipNotes(trackIndex: Int, clipId: Int): List<MidiNoteData>? = null
    override fun setTimelineChangedCallback(callback: (() -> Unit)?) {}

    // ─── Project history ────────────────────────────────────────────────────

    override val commands get() = history.commands
    override val addresses get() = history.addresses
    override val selections: ProjectSelectionService
        get() = JsProjectSelectionService(handle, jsMod._uapmd_tl_selections(handle) as Int)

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
class JsTempoMap internal constructor(private val handle: Int) : TempoMap {
    override val hasTempoData: Boolean get() = jsMod._uapmd_tempo_map_has_tempo_data(handle) as Boolean
    override val isEmpty: Boolean get() = jsMod._uapmd_tempo_map_is_empty(handle) as Boolean

    override fun secondsToBeats(seconds: Double): Double =
        jsMod._uapmd_tempo_map_seconds_to_beats(handle, seconds) as Double

    override fun beatsToSeconds(beats: Double): Double =
        jsMod._uapmd_tempo_map_beats_to_seconds(handle, beats) as Double

    override val effectiveSignatures: List<EffectiveSignature>
        get() = withWasmMem(Off.SIGNATURE_SIZE) { out ->
            (0 until (jsMod._uapmd_tempo_map_effective_signature_count(handle) as Int)).mapNotNull { i ->
                if (!(jsMod._uapmd_tempo_map_get_effective_signature(handle, i, out) as Boolean)) null
                else EffectiveSignature(
                    jsGetF64(out + Off.SIGNATURE_START_BEAT),
                    jsGetF64(out + Off.SIGNATURE_END_BEAT),
                    jsGetI32(out + Off.SIGNATURE_NUMERATOR),
                    jsGetI32(out + Off.SIGNATURE_DENOMINATOR)
                )
            }
        }
}
