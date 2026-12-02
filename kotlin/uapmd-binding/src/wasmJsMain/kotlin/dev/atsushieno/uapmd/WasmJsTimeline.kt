package dev.atsushieno.uapmd

// ─── WasmJsTimelineTrack ─────────────────────────────────────────────────────

class WasmJsTimelineTrack internal constructor(
    internal val handle: Int
) : TimelineTrack {
    override val channelCount: Int get() = wasmMod.uapmdTtChannelCount(handle)

    override val properties: TrackProperties
        get() = TrackProperties(
            color = if (wasmMod.uapmdTtPropertiesHasColor(handle)) wasmMod.uapmdTtPropertiesColor(handle).toUInt() else null,
            path = readString(handle) { h, buf, size -> uapmdTtPropertiesPath(h, buf, size) },
            order = wasmMod.uapmdTtPropertiesOrder(handle)
        )

    override fun setProperties(value: TrackProperties): Boolean =
        withCStringKt(value.path) { p ->
            wasmMod.uapmdTtSetProperties(handle, value.color != null, (value.color ?: 0u).toInt(), p, value.order)
        }

    override fun getClips(): List<ClipData> {
        val mod = wasmMod
        val cm = mod.uapmdTtClipManager(handle)
        if (cm == 0) return emptyList()
        val count = mod.uapmdCmClipCount(cm)
        if (count <= 0) return emptyList()

        // uapmd_clip_data_t layout (WASM32):
        //  +0   int32_t  clip_id
        //  +4   char*    reference_id
        //  +8   i64      position.samples
        //  +16  f64      position.legacy_beats
        //  +24  i64      duration_samples
        //  +32  int32_t  source_node_instance_id
        //  +36  [4 pad]
        //  +40  f64      gain
        //  +48  bool     muted
        //  +49  [3 pad]
        //  +52  char*    name
        //  +56  char*    filepath
        //  +60  bool     needs_file_save
        //  +61  [3 pad]
        //  +64  int32_t  clip_type
        //  ... (68..127 partly read below)
        //  +128 i64      source_offset_samples
        //  Total: 136 bytes
        val STRUCT_SIZE = 136
        val buf = mod.malloc(count * STRUCT_SIZE)
        return try {
            val actual = mod.uapmdCmGetAllClips(cm, buf, count)
            (0 until actual).map { i ->
                val p = buf + i * STRUCT_SIZE
                fun getI32(o: Int) = mod.getValue(p + o, "i32").toInt()
                fun getI64(o: Int): Long {
                    val lo = mod.getValue(p + o, "i32").toInt().toLong() and 0xFFFFFFFFL
                    val hi = mod.getValue(p + o + 4, "i32").toInt().toLong()
                    return hi * 4294967296L + lo
                }
                fun getF64(o: Int) = mod.getValue(p + o, "double")
                fun getBool(o: Int) = mod.getValue(p + o, "i8").toInt() != 0
                fun getStr(o: Int): String {
                    val strPtr = mod.getValue(p + o, "i32").toInt()
                    return if (strPtr != 0) mod.utf8ToString(strPtr) else ""
                }
                ClipData(
                    clipId              = getI32(0),
                    positionSamples     = getI64(8),
                    positionLegacyBeats = getF64(16),
                    durationSamples     = getI64(24),
                    gain                = getF64(40),
                    muted               = getBool(48),
                    name                = getStr(52),
                    filepath            = getStr(56),
                    clipType            = ClipType.fromNative(getI32(64)),
                    referenceId         = getStr(4),
                    anchorReferenceId   = getStr(84),
                    anchorOrigin        = AnchorOrigin.fromNative(getI32(88)),
                    anchorOffsetSamples = getI64(96),
                    sourceOffsetSamples = getI64(128)
                )
            }
        } finally { mod.free(buf) }
    }
}

// ─── WasmJsAudioFileReader ────────────────────────────────────────────────────

class WasmJsAudioFileReader internal constructor(
    internal val handle: Int
) : AudioFileReader {

    override fun getProperties(): AudioFileProperties? {
        val mod = wasmMod
        val ptr = mod.malloc(16) // sizeof uapmd_audio_file_properties_t
        return try {
            if (!mod.uapmdAudioFileReaderGetProperties(handle, ptr)) null
            else {
                // Layout: uint64_t num_frames (+0), uint32_t num_channels (+8), uint32_t sample_rate (+12)
                val numFramesLo = mod.getValue(ptr,     "i32").toInt().toLong() and 0xFFFFFFFFL
                val numFramesHi = mod.getValue(ptr + 4, "i32").toInt().toLong()
                val numFrames   = numFramesHi * 4294967296L + numFramesLo
                AudioFileProperties(
                    numFrames   = numFrames,
                    numChannels = mod.getValue(ptr + 8,  "i32").toInt().toUInt(),
                    sampleRate  = mod.getValue(ptr + 12, "i32").toInt().toUInt()
                )
            }
        } finally { mod.free(ptr) }
    }

    override fun readFrames(startFrame: Long, framesToRead: Long, dest: Array<FloatArray>) {
        val mod = wasmMod
        val channelCount = dest.size
        // Allocate an array of pointers (one per channel) + the channel buffers
        val ptrsPtr = mod.malloc(channelCount * 4)
        val channelPtrs = IntArray(channelCount)
        val frameSizeBytes = framesToRead.toInt() * 4 // float = 4 bytes
        try {
            for (i in 0 until channelCount) {
                val chPtr = mod.malloc(frameSizeBytes)
                channelPtrs[i] = chPtr
                mod.setValue(ptrsPtr + i * 4, chPtr.toDouble(), "i32")
            }
            mod.uapmdAudioFileReaderReadFrames(handle, startFrame, framesToRead, ptrsPtr, channelCount)
            // Copy back from Wasm memory to Kotlin arrays
            for (ch in 0 until channelCount) {
                val chPtr = channelPtrs[ch]
                for (f in 0 until framesToRead.toInt()) {
                    dest[ch][f] = mod.getValue(chPtr + f * 4, "float").toFloat()
                }
            }
        } finally {
            channelPtrs.forEach { mod.free(it) }
            mod.free(ptrsPtr)
        }
    }

    override fun close() = wasmMod.uapmdAudioFileReaderDestroy(handle)
}

// ─── WasmJsTimelineFacade ─────────────────────────────────────────────────────

class WasmJsTimelineFacade internal constructor(
    internal val handle: Int
) : TimelineFacade {

    private val history = WasmJsTimelineHistory(handle)

    override fun getState(): TimelineState? {
        val mod = wasmMod
        val ptr = mod.malloc(80) // sizeof uapmd_timeline_state_t
        return try {
            if (!mod.uapmdTlGetState(handle, ptr)) null
            else decodeTimelineState(mod, ptr)
        } finally { mod.free(ptr) }
    }

    private fun decodeTimelineState(mod: UapmdCApiModule, ptr: Int): TimelineState =
        decodeTimelineStateAt(mod, ptr)

    override fun setTempo(tempo: Double) = wasmMod.uapmdTlSetTempo(handle, tempo)

    override fun setTimeSignature(numerator: Int, denominator: Int) =
        wasmMod.uapmdTlSetTimeSignature(handle, numerator, denominator)

    override fun setLoop(enabled: Boolean, start: TimelinePosition, end: TimelinePosition) {
        val mod = wasmMod
        val startPtr = mod.malloc(16); val endPtr = mod.malloc(16)
        try {
            writePosition(mod, startPtr, start)
            writePosition(mod, endPtr, end)
            mod.uapmdTlSetLoop(handle, enabled, startPtr, endPtr)
        } finally { mod.free(startPtr); mod.free(endPtr) }
    }

    override val trackCount: UInt
        get() = wasmMod.uapmdTlTrackCount(handle).toUInt()

    override fun getTrack(index: UInt): TimelineTrack =
        WasmJsTimelineTrack(wasmMod.uapmdTlGetTrack(handle, index.toInt()))

    override val masterTimelineTrack: TimelineTrack
        get() = WasmJsTimelineTrack(wasmMod.uapmdTlMasterTimelineTrack(handle))

    override fun addAudioClip(
        trackIndex: Int,
        position: TimelinePosition,
        reader: AudioFileReader,
        filepath: String
    ): ClipAddResult {
        val mod = wasmMod
        val outPtr = mod.malloc(16); val posPtr = mod.malloc(16)
        return try {
            writePosition(mod, posPtr, position)
            withCStringKt(filepath) { fpPtr ->
                val readerHandle = (reader as WasmJsAudioFileReader).handle
                mod.uapmdTlAddAudioClip(outPtr, handle, trackIndex, posPtr, readerHandle, fpPtr)
            }
            decodeClipAddResult(mod, outPtr)
        } finally { mod.free(posPtr); mod.free(outPtr) }
    }

    override fun addMidiClipFromFile(
        trackIndex: Int,
        position: TimelinePosition,
        filepath: String,
        nrpnToParameterMapping: Boolean
    ): ClipAddResult {
        val mod = wasmMod
        val outPtr = mod.malloc(16); val posPtr = mod.malloc(16)
        return try {
            writePosition(mod, posPtr, position)
            withCStringKt(filepath) { fpPtr ->
                mod.uapmdTlAddMidiClipFromFile(outPtr, handle, trackIndex, posPtr, fpPtr, nrpnToParameterMapping)
            }
            decodeClipAddResult(mod, outPtr)
        } finally { mod.free(posPtr); mod.free(outPtr) }
    }

    override fun removeClip(trackIndex: Int, clipId: Int): Boolean =
        wasmMod.uapmdTlRemoveClip(handle, trackIndex, clipId)

    override fun loadProject(filePath: String): ProjectResult {
        val mod = wasmMod
        // uapmd_project_result_t: { bool success (+0), const char* error (+4) } = 8 bytes
        val outPtr = mod.malloc(8)
        return try {
            withCStringKt(filePath) { fpPtr ->
                mod.uapmdTlLoadProject(outPtr, handle, fpPtr)
            }
            val success = mod.getValue(outPtr + 0, "i8").toInt() != 0
            val errPtr  = mod.getValue(outPtr + 4, "i32").toInt()
            val error   = if (errPtr != 0) mod.utf8ToString(errPtr) else null
            ProjectResult(success, error)
        } finally { mod.free(outPtr) }
    }

    override fun loadProjectAsync(filePath: String, callback: (ProjectResult) -> Unit) {
        val cbId = nextCallbackId()
        val fnPtr = makeCFunctionPtr(cbId, "viii", ::uapmdDispatchProjectLoad)
        pendingProjectLoads[cbId] = PendingProjectLoad(fnPtr, callback)
        withCStringKt(filePath) { fpPtr -> wasmMod.uapmdTlLoadProjectAsync(handle, fpPtr, 0, fnPtr) }
    }

    override fun newProject(): ProjectResult {
        val mod = wasmMod
        // uapmd_project_result_t: { bool success (+0), const char* error (+4) } = 8 bytes
        val outPtr = mod.malloc(8)
        return try {
            mod.uapmdTlNewProject(outPtr, handle)
            val success = mod.getValue(outPtr + 0, "i8").toInt() != 0
            val errPtr  = mod.getValue(outPtr + 4, "i32").toInt()
            ProjectResult(success, if (errPtr != 0) mod.utf8ToString(errPtr) else null)
        } finally { mod.free(outPtr) }
    }

    override val hasActiveProjectIO: Boolean get() = wasmMod.uapmdTlHasActiveProjectIo(handle)

    override fun saveProject(filePath: String, options: ProjectSaveOptions, callback: (ProjectResult) -> Unit) =
        wasmSaveProject(handle, filePath, options, callback)

    override val projectDocumentRevision: ULong get() = wasmMod.uapmdTlProjectDocumentRevision(handle).toULong()

    override fun addProjectDocumentEventListener(listener: ProjectDocumentEventListener): AutoCloseable =
        wasmAddProjectDocumentEventListener(handle, listener)

    override val masterTempoMap: TempoMap
        get() = WasmJsTempoMap(wasmMod.uapmdTlMasterTempoMap(handle))

    override fun calculateContentBounds(): ContentBounds {
        val mod = wasmMod
        // uapmd_content_bounds_t layout (approximate; check actual C struct)
        val ptr = mod.malloc(48)
        return try {
            mod.uapmdTlCalculateContentBounds(ptr, handle)
            // bool has_content (+0), i64 first_sample (+8), i64 last_sample (+16), f64 first_sec (+24), f64 last_sec (+32)
            fun getBool(o: Int) = mod.getValue(ptr + o, "i8").toInt() != 0
            fun getI64(o: Int): Long {
                val lo = mod.getValue(ptr + o, "i32").toInt().toLong() and 0xFFFFFFFFL
                val hi = mod.getValue(ptr + o + 4, "i32").toInt().toLong()
                return hi * 4294967296L + lo
            }
            fun getF64(o: Int) = mod.getValue(ptr + o, "double")
            ContentBounds(
                hasContent   = getBool(0),
                firstSample  = getI64(8),
                lastSample   = getI64(16),
                firstSeconds = getF64(24),
                lastSeconds  = getF64(32)
            )
        } finally { mod.free(ptr) }
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    // Write a uapmd_timeline_position_t {int64_t samples, double legacy_beats} into ptr.
    private fun writePosition(mod: UapmdCApiModule, ptr: Int, pos: TimelinePosition) {
        val lo = (pos.samples and 0xFFFFFFFFL).toInt()
        val hi = (pos.samples ushr 32).toInt()
        mod.setValue(ptr + 0, lo.toDouble(), "i32")
        mod.setValue(ptr + 4, hi.toDouble(), "i32")
        mod.setValue(ptr + 8, pos.legacyBeats, "double")
    }

    private fun decodeClipAddResult(mod: UapmdCApiModule, ptr: Int): ClipAddResult {
        // uapmd_clip_add_result_t: { int clip_id; int source_node_id; bool success; const char* error }
        val clipId       = mod.getValue(ptr,     "i32").toInt()
        val sourceNodeId = mod.getValue(ptr + 4, "i32").toInt()
        val success      = mod.getValue(ptr + 8, "i8").toInt() != 0
        val errPtr       = mod.getValue(ptr + 12, "i32").toInt()
        val error        = if (errPtr != 0) mod.utf8ToString(errPtr) else null
        return ClipAddResult(clipId, sourceNodeId, success, error)
    }

    override fun getMidiClipNotes(trackIndex: Int, clipId: Int): List<MidiNoteData>? {
        val mod = wasmMod
        // uapmd_midi_note_t (WASM32, sizeof=24 align=8, from emscripten clang):
        //  +0  f64 start_seconds
        //  +8  f64 duration_seconds
        //  +16 f32 velocity
        //  +20 u8  note
        //  +21 [3 pad]
        val STRUCT_SIZE = 24
        val count = mod.uapmdTlGetClipMidiNotes(handle, trackIndex, clipId, 0, 0, 0, 0)
        if (count < 0) return null
        if (count == 0) return emptyList()
        val buf = mod.malloc(count * STRUCT_SIZE)
        return try {
            // The clip can change between the count and the fill, and the C side
            // clamps its writes to the capacity we pass, so trust the refreshed
            // count rather than mapping entries it never wrote.
            val filled = mod.uapmdTlGetClipMidiNotes(handle, trackIndex, clipId, buf, count, 0, 0)
            if (filled < 0) null
            else (0 until minOf(count, filled)).map { i ->
                val p = buf + i * STRUCT_SIZE
                MidiNoteData(
                    mod.getValue(p, "double"),
                    mod.getValue(p + 8, "double"),
                    mod.getValue(p + 20, "i8").toInt() and 0xFF,
                    mod.getValue(p + 16, "float").toFloat()
                )
            }
        } finally { mod.free(buf) }
    }
    override fun setTimelineChangedCallback(callback: (() -> Unit)?) {}

    // ─── Project history ────────────────────────────────────────────────────

    override val commands get() = history.commands
    override val addresses get() = history.addresses
    override val selections: ProjectSelectionService
        get() = WasmJsProjectSelectionService(handle, wasmMod.uapmdTlSelections(handle))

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


/** Decodes uapmd_timeline_state_t (sizeof 80) at [ptr]. */
internal fun decodeTimelineStateAt(mod: UapmdCApiModule, ptr: Int): TimelineState {
    fun getI32(o: Int) = mod.getValue(ptr + o, "i32").toInt()
    fun getF64(o: Int) = mod.getValue(ptr + o, "double")
    fun getBool(o: Int) = mod.getValue(ptr + o, "i8").toInt() != 0
    fun getI64(o: Int): Long {
        val lo = mod.getValue(ptr + o, "i32").toInt().toLong() and 0xFFFFFFFFL
        val hi = mod.getValue(ptr + o + 4, "i32").toInt().toLong()
        return hi * 4294967296L + lo
    }
    fun readPos(o: Int) = TimelinePosition(samples = getI64(o), legacyBeats = getF64(o + 8))

    return TimelineState(
        playheadPosition         = readPos(0),
        isPlaying                = getBool(16),
        loopEnabled              = getBool(17),
        loopStart                = readPos(24),
        loopEnd                  = readPos(40),
        tempo                    = getF64(56),
        timeSignatureNumerator   = getI32(64),
        timeSignatureDenominator = getI32(68),
        sampleRate               = getI32(72)
    )
}

/**
 * Borrows the timeline's own map: the handle is only valid until the project
 * changes, so this is fetched fresh from [TimelineFacade.masterTempoMap] rather
 * than cached.
 */
class WasmJsTempoMap internal constructor(private val handle: Int) : TempoMap {
    override val hasTempoData: Boolean get() = wasmMod.uapmdTempoMapHasTempoData(handle)
    override val isEmpty: Boolean get() = wasmMod.uapmdTempoMapIsEmpty(handle)

    override fun secondsToBeats(seconds: Double): Double = wasmMod.uapmdTempoMapSecondsToBeats(handle, seconds)
    override fun beatsToSeconds(beats: Double): Double = wasmMod.uapmdTempoMapBeatsToSeconds(handle, beats)

    override val effectiveSignatures: List<EffectiveSignature>
        get() = withWasmStruct(WasmOff.SIGNATURE_SIZE) { out ->
            (0 until wasmMod.uapmdTempoMapEffectiveSignatureCount(handle)).mapNotNull { i ->
                if (!wasmMod.uapmdTempoMapGetEffectiveSignature(handle, i, out)) null
                else EffectiveSignature(
                    wasmGetF64(out + WasmOff.SIGNATURE_START_BEAT),
                    wasmGetF64(out + WasmOff.SIGNATURE_END_BEAT),
                    wasmGetI32(out + WasmOff.SIGNATURE_NUMERATOR),
                    wasmGetI32(out + WasmOff.SIGNATURE_DENOMINATOR)
                )
            }
        }
}
