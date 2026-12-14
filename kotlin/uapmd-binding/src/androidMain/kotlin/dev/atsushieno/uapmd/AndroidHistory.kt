package dev.atsushieno.uapmd

// ─── Parallel-array encoding shared with uapmd_jni_history.cpp ───────────────

internal class MarkerArrays(markers: List<ClipMarkerData>) {
    val strings: Array<String?> = arrayOfNulls(markers.size * 4)
    val numbers = DoubleArray(markers.size)
    val refTypes = IntArray(markers.size)

    init {
        markers.forEachIndexed { i, m ->
            strings[i * 4 + 0] = m.markerId
            strings[i * 4 + 1] = m.referenceClipId
            strings[i * 4 + 2] = m.referenceMarkerId
            strings[i * 4 + 3] = m.name
            numbers[i] = m.clipPositionOffset
            refTypes[i] = m.referenceType
        }
    }
}

internal class WarpArrays(warps: List<AudioWarpPointData>) {
    val strings: Array<String?> = arrayOfNulls(warps.size * 2)
    val numbers = DoubleArray(warps.size * 2)
    val refTypes = IntArray(warps.size)

    init {
        warps.forEachIndexed { i, w ->
            strings[i * 2 + 0] = w.referenceClipId
            strings[i * 2 + 1] = w.referenceMarkerId
            numbers[i * 2 + 0] = w.clipPositionOffset
            numbers[i * 2 + 1] = w.speedRatio
            refTypes[i] = w.referenceType
        }
    }
}

/** Object[]{ LongArray(10), String, String, String } as packed by the JNI side. */
internal fun Array<Any>.toUndoState(): UndoState {
    val n = this[0] as LongArray
    return UndoState(
        busy = n[0] != 0L,
        compoundOpen = n[1] != 0L,
        gestureOpen = n[2] != 0L,
        canUndo = n[3] != 0L,
        canRedo = n[4] != 0L,
        dirty = n[5] != 0L,
        compoundDescription = this[1] as String,
        undoDescription = this[2] as String,
        redoDescription = this[3] as String,
        historySizeInBytes = n[6],
        maximumHistorySizeInBytes = n[7],
        currentStateId = n[8],
        savedStateId = n[9]
    )
}

/** Object[]{ LongArray(1) status, String? error }. */
internal fun Array<Any>?.toUndoResult(): UndoResult {
    if (this == null) return UndoResult(UndoStatus.Failed, "native call returned no result")
    val status = (this[0] as LongArray)[0].toInt()
    return UndoResult(status, this.getOrNull(1) as String?)
}

/**
 * The JNI trampolines resolve `invoke` reflectively, so the completion objects
 * only need a matching method signature — no shared interface.
 */
private class UndoCompletionCallback(private val completion: (UndoResult) -> Unit) {
    @Suppress("unused")
    fun invoke(statusOrdinal: Int, error: String?) =
        completion(UndoResult(statusOrdinal, error))
}

private class TrackMutationCallback(private val callback: (Int, String?) -> Unit) {
    @Suppress("unused")
    fun invoke(trackIndex: Int, error: String?) = callback(trackIndex, error)
}

private class TrackFragmentCallback(private val callback: (TrackFragment?, String?) -> Unit) {
    @Suppress("unused")
    fun invoke(fragmentHandle: Long, error: String?) =
        callback(if (fragmentHandle != 0L) AndroidTrackFragment(fragmentHandle) else null, error)
}

private fun undoCb(completion: ((UndoResult) -> Unit)?): Any? =
    completion?.let { UndoCompletionCallback(it) }

// ─── AndroidCommandManager ───────────────────────────────────────────────────

class AndroidCommandManager internal constructor(private val handle: Long) : CommandManager {
    override val state: UndoState
        get() = JniBridge.uapmdCommandManagerGetState(handle)?.toUndoState()
            ?: error("uapmdCommandManagerGetState returned null")

    override fun undo(completion: ((UndoResult) -> Unit)?) = JniBridge.uapmdCommandManagerUndo(handle, undoCb(completion))
    override fun redo(completion: ((UndoResult) -> Unit)?) = JniBridge.uapmdCommandManagerRedo(handle, undoCb(completion))

    override fun beginStep(description: String, origin: Int, batching: Int): UndoResult =
        JniBridge.uapmdCommandManagerBeginStep(handle, description, origin, batching).toUndoResult()

    override fun endStep(completion: ((UndoResult) -> Unit)?) =
        JniBridge.uapmdCommandManagerEndStep(handle, undoCb(completion))

    override fun cancelStep(completion: ((UndoResult) -> Unit)?) =
        JniBridge.uapmdCommandManagerCancelStep(handle, undoCb(completion))

    override fun beginGesture(description: String, origin: Int, batching: Int): UndoResult =
        JniBridge.uapmdCommandManagerBeginGesture(handle, description, origin, batching).toUndoResult()

    override fun endGesture(completion: ((UndoResult) -> Unit)?) =
        JniBridge.uapmdCommandManagerEndGesture(handle, undoCb(completion))

    override fun cancelGesture(completion: ((UndoResult) -> Unit)?) =
        JniBridge.uapmdCommandManagerCancelGesture(handle, undoCb(completion))

    override fun markSaved() = JniBridge.uapmdCommandManagerMarkSaved(handle)
    override fun markStateSaved(stateId: Long) = JniBridge.uapmdCommandManagerMarkStateSaved(handle, stateId)
    override fun clear(markCurrentStateSaved: Boolean) = JniBridge.uapmdCommandManagerClear(handle, markCurrentStateSaved)
    override fun setMaximumHistorySizeInBytes(bytes: Long) = JniBridge.uapmdCommandManagerSetMaximumHistorySize(handle, bytes)

    override fun shutdown() = JniBridge.uapmdCommandManagerShutdown(handle)
}

// ─── AndroidProjectCommands ──────────────────────────────────────────────────

class AndroidProjectCommands internal constructor(private val handle: Long) : ProjectCommands {
    override val history: CommandManager get() = AndroidCommandManager(JniBridge.uapmdCommandsHistory(handle))

    override fun setClipEnabled(trackIndex: Int, clipId: Int, enabled: Boolean, origin: Int) =
        JniBridge.uapmdCommandsSetClipEnabled(handle, trackIndex, clipId, enabled, origin)

    override fun setClipAnchor(trackIndex: Int, clipId: Int, anchor: TimeReference, origin: Int) =
        JniBridge.uapmdCommandsSetClipAnchor(
            handle, trackIndex, clipId, anchor.type, anchor.referenceId, anchor.offset, origin
        )

    override fun setClipGain(trackIndex: Int, clipId: Int, gain: Double, origin: Int) =
        JniBridge.uapmdCommandsSetClipGain(handle, trackIndex, clipId, gain, origin)

    override fun setClipMuted(trackIndex: Int, clipId: Int, muted: Boolean, origin: Int) =
        JniBridge.uapmdCommandsSetClipMuted(handle, trackIndex, clipId, muted, origin)

    override fun resizeClip(trackIndex: Int, clipId: Int, newDurationSamples: Long, origin: Int) =
        JniBridge.uapmdCommandsResizeClip(handle, trackIndex, clipId, newDurationSamples, origin)

    override fun trimClipStart(trackIndex: Int, clipId: Int, deltaSamples: Long, origin: Int) =
        JniBridge.uapmdCommandsTrimClipStart(handle, trackIndex, clipId, deltaSamples, origin)

    override fun setClipName(trackIndex: Int, clipId: Int, name: String, origin: Int) =
        JniBridge.uapmdCommandsSetClipName(handle, trackIndex, clipId, name, origin)

    override fun setClipFilepath(trackIndex: Int, clipId: Int, filepath: String, origin: Int) =
        JniBridge.uapmdCommandsSetClipFilepath(handle, trackIndex, clipId, filepath, origin)

    override fun setClipNeedsFileSave(trackIndex: Int, clipId: Int, needsSave: Boolean, origin: Int) =
        JniBridge.uapmdCommandsSetClipNeedsFileSave(handle, trackIndex, clipId, needsSave, origin)

    override fun setClipMarkers(trackIndex: Int, clipId: Int, markers: List<ClipMarkerData>, origin: Int): Boolean {
        val a = MarkerArrays(markers)
        return JniBridge.uapmdCommandsSetClipMarkers(handle, trackIndex, clipId, a.strings, a.numbers, a.refTypes, origin)
    }

    override fun setClipAudioWarps(trackIndex: Int, clipId: Int, warps: List<AudioWarpPointData>, origin: Int): Boolean {
        val a = WarpArrays(warps)
        return JniBridge.uapmdCommandsSetClipAudioWarps(handle, trackIndex, clipId, a.strings, a.numbers, a.refTypes, origin)
    }

    override fun setTrackGain(trackIndex: Int, gain: Double, origin: Int) =
        JniBridge.uapmdCommandsSetTrackGain(handle, trackIndex, gain, origin)

    override fun setTrackMuted(trackIndex: Int, muted: Boolean, origin: Int) =
        JniBridge.uapmdCommandsSetTrackMuted(handle, trackIndex, muted, origin)

    override fun setTrackSolo(trackIndex: Int, solo: Boolean, origin: Int) =
        JniBridge.uapmdCommandsSetTrackSolo(handle, trackIndex, solo, origin)

    override fun setTrackProperties(trackIndex: Int, properties: TrackProperties, origin: Int) =
        JniBridge.uapmdCommandsSetTrackProperties(handle, trackIndex, properties.color != null,
            (properties.color ?: 0u).toInt(), properties.path, properties.order, origin)

    override fun setTrackBypassed(trackIndex: Int, bypassed: Boolean, origin: Int) =
        JniBridge.uapmdCommandsSetTrackBypassed(handle, trackIndex, bypassed, origin)

    override fun setTrackFreezePolicyEnabled(trackIndex: Int, enabled: Boolean, origin: Int) =
        JniBridge.uapmdCommandsSetTrackFreezePolicyEnabled(handle, trackIndex, enabled, origin)

    override fun setPluginBypassed(instanceId: Int, bypassed: Boolean, origin: Int) =
        JniBridge.uapmdCommandsSetPluginBypassed(handle, instanceId, bypassed, origin)

    override fun setPluginParameterValue(instanceId: Int, parameterIndex: Int, value: Double, origin: Int) =
        JniBridge.uapmdCommandsSetPluginParameterValue(handle, instanceId, parameterIndex, value, origin)

    override fun setPluginPerNoteControllerValue(
        instanceId: Int, contextType: Int, note: Int, channel: Int, group: Int, extra: Int,
        parameterIndex: Int, value: Double, origin: Int
    ) = JniBridge.uapmdCommandsSetPluginPerNoteControllerValue(
        handle, instanceId, contextType, note, channel, group, extra, parameterIndex, value, origin
    )

    override fun setPluginGroup(instanceId: Int, group: UByte, origin: Int) =
        JniBridge.uapmdCommandsSetPluginGroup(handle, instanceId, group.toByte(), origin)

    override fun setMasterTrackMarkers(markers: List<ClipMarkerData>, origin: Int): Boolean {
        val a = MarkerArrays(markers)
        return JniBridge.uapmdCommandsSetMasterTrackMarkers(handle, a.strings, a.numbers, a.refTypes, origin)
    }

    override fun addDeviceInputToTrack(trackIndex: Int, sourceNodeId: Int, channelIndices: List<UInt>, origin: Int) =
        JniBridge.uapmdCommandsAddDeviceInputToTrack(handle, trackIndex, sourceNodeId, channelIndices.toIntArray(), origin)

    override fun setDeviceInputChannels(trackIndex: Int, sourceNodeId: Int, channelIndices: List<UInt>, origin: Int) =
        JniBridge.uapmdCommandsSetDeviceInputChannels(handle, trackIndex, sourceNodeId, channelIndices.toIntArray(), origin)

    override fun removeDeviceInputFromTrack(trackIndex: Int, sourceNodeId: Int, origin: Int) =
        JniBridge.uapmdCommandsRemoveDeviceInputFromTrack(handle, trackIndex, sourceNodeId, origin)

    override fun connectTrackGraph(trackIndex: Int, connection: GraphConnection, origin: Int) =
        JniBridge.uapmdCommandsConnectTrackGraph(
            handle, trackIndex, connection.id,
            intArrayOf(
                connection.busType,
                connection.source.type, connection.source.instanceId, connection.source.busIndex.toInt(),
                connection.target.type, connection.target.instanceId, connection.target.busIndex.toInt()
            ),
            arrayOf(connection.source.nodeId.ifEmpty { null }, connection.target.nodeId.ifEmpty { null }),
            origin
        )

    override fun disconnectTrackGraphConnection(trackIndex: Int, connectionId: Long, origin: Int) =
        JniBridge.uapmdCommandsDisconnectTrackGraphConnection(handle, trackIndex, connectionId, origin)

    override val lastGraphError: String get() = JniBridge.uapmdCommandsLastGraphError()

    override fun replaceTrackGraphType(trackIndex: Int, graphTypeId: String, eventBufferSizeInBytes: Long, origin: Int) =
        JniBridge.uapmdCommandsReplaceTrackGraphType(handle, trackIndex, graphTypeId, eventBufferSizeInBytes, origin)

    override fun setLatencyCompensationSettings(settings: LatencyCompensationSettings, origin: Int): Boolean {
        // {implementationId, key, value, key, value, ...}
        val strings = ArrayList<String?>(1 + settings.implementationProperties.size * 2)
        strings.add(settings.implementationId)
        settings.implementationProperties.forEach { (key, value) ->
            strings.add(key)
            strings.add(value)
        }
        return JniBridge.uapmdCommandsSetLatencyCompensationSettings(
            handle,
            intArrayOf(settings.playbackCompensationMode, settings.inputMonitoringPolicy),
            settings.monitoredTrackIndexes.toIntArray(),
            settings.recordArmedTrackIndexes.toIntArray(),
            strings.toTypedArray(),
            origin
        )
    }
}

/** JNI has no unsigned int array; the same 32 bits mean the same thing. */
private fun List<UInt>.toIntArray(): IntArray = IntArray(size) { this[it].toInt() }

// ─── AndroidProjectAddressBook ───────────────────────────────────────────────

class AndroidProjectAddressBook internal constructor(private val handle: Long) : ProjectAddressBook {
    override fun timelineTrack(trackReferenceId: String): TimelineTrack? =
        JniBridge.uapmdAddressesTimelineTrack(handle, trackReferenceId).takeIf { it != 0L }?.let { AndroidTimelineTrack(it) }

    override fun trackIndex(trackReferenceId: String) = JniBridge.uapmdAddressesTrackIndex(handle, trackReferenceId)

    override fun clipId(address: ClipAddress) =
        JniBridge.uapmdAddressesClipId(handle, address.trackReferenceId, address.clipReferenceId)

    override fun trackReferenceId(trackIndex: Int) = JniBridge.uapmdAddressesTrackReferenceId(handle, trackIndex)

    override fun clipAddress(trackIndex: Int, clipId: Int): ClipAddress? =
        JniBridge.uapmdAddressesClipAddress(handle, trackIndex, clipId)?.let { ClipAddress(it[0], it[1]) }
}

// ─── Fragments ───────────────────────────────────────────────────────────────

class AndroidClipFragment internal constructor(
    internal val handle: Long,
    /** Fragments borrowed from a track fragment are released with their owner. */
    private val owned: Boolean
) : ClipFragment {

    override val isMidi: Boolean get() = JniBridge.uapmdClipFragmentIsMidi(handle)

    override val clip: ClipData
        get() {
            val strings = arrayOfNulls<String>(2)
            val n = JniBridge.uapmdClipFragmentGetClip(handle, strings)
                ?: error("uapmdClipFragmentGetClip returned null")
            return ClipData(
                clipId = n[0].toInt(),
                positionSamples = n[1].toLong(),
                positionLegacyBeats = n[2],
                durationSamples = n[3].toLong(),
                gain = n[4],
                muted = n[5] != 0.0,
                name = strings[0] ?: "",
                filepath = strings[1] ?: "",
                clipType = n[6].toInt(),
                sourceOffsetSamples = n[7].toLong()
            )
        }

    override val umpEvents: UIntArray
        get() = JniBridge.uapmdClipFragmentGetUmpEvents(handle).let { raw -> UIntArray(raw.size) { raw[it].toUInt() } }

    override val umpTickTimestamps: LongArray get() = JniBridge.uapmdClipFragmentGetUmpTickTimestamps(handle)

    override val extensionState: Map<String, ByteArray>
        get() = (0 until JniBridge.uapmdClipFragmentExtensionStateCount(handle)).associate { i ->
            JniBridge.uapmdClipFragmentExtensionStateKey(handle, i) to
                JniBridge.uapmdClipFragmentExtensionStateData(handle, i)
        }

    override fun close() {
        if (owned) JniBridge.uapmdClipFragmentDestroy(handle)
    }
}

class AndroidTrackFragment internal constructor(internal val handle: Long) : TrackFragment {
    override val referenceId: String get() = JniBridge.uapmdTrackFragmentReferenceId(handle)
    override val properties: TrackProperties
        get() = TrackProperties(
            color = if (JniBridge.uapmdTrackFragmentPropertiesHasColor(handle)) JniBridge.uapmdTrackFragmentPropertiesColor(handle).toUInt() else null,
            path = JniBridge.uapmdTrackFragmentPropertiesPath(handle),
            order = JniBridge.uapmdTrackFragmentPropertiesOrder(handle)
        )
    override val volume: Double get() = JniBridge.uapmdTrackFragmentVolume(handle)
    override val muted: Boolean get() = JniBridge.uapmdTrackFragmentMuted(handle)
    override val solo: Boolean get() = JniBridge.uapmdTrackFragmentSolo(handle)
    override val graphType: String get() = JniBridge.uapmdTrackFragmentGraphType(handle)
    override val graphBytes: ByteArray get() = JniBridge.uapmdTrackFragmentGraphBytes(handle)

    override val clips: List<ClipFragment>
        get() = (0 until JniBridge.uapmdTrackFragmentClipCount(handle)).mapNotNull { i ->
            JniBridge.uapmdTrackFragmentGetClip(handle, i).takeIf { it != 0L }?.let { AndroidClipFragment(it, owned = false) }
        }

    override val plugins: List<TrackPluginFragment>
        get() = (0 until JniBridge.uapmdTrackFragmentPluginCount(handle)).mapNotNull { i ->
            val strings = arrayOfNulls<String>(4)
            val state = JniBridge.uapmdTrackFragmentGetPlugin(handle, i, strings) ?: return@mapNotNull null
            TrackPluginFragment(
                nodeId = strings[0] ?: "",
                pluginId = strings[1] ?: "",
                format = strings[2] ?: "",
                displayName = strings[3] ?: "",
                groupIndex = JniBridge.uapmdTrackFragmentPluginGroupIndex(handle, i),
                state = state
            )
        }

    override fun close() = JniBridge.uapmdTrackFragmentDestroy(handle)
}

// ─── Timeline history implementation ─────────────────────────────────────────

internal class AndroidTimelineHistory(private val handle: Long) {
    val commands: ProjectCommands get() = AndroidProjectCommands(JniBridge.uapmdTlCommands(handle))
    val addresses: ProjectAddressBook get() = AndroidProjectAddressBook(JniBridge.uapmdTlAddresses(handle))

    fun <T> documentTransaction(block: () -> T): T {
        JniBridge.uapmdTlBeginDocumentTransaction(handle)
        try {
            return block()
        } finally {
            JniBridge.uapmdTlEndDocumentTransaction(handle)
        }
    }

    fun removeClip(trackIndex: Int, clipId: Int, origin: Int) =
        JniBridge.uapmdTlRemoveClipWithOrigin(handle, trackIndex, clipId, origin)

    fun clearClipsFromTrack(trackIndex: Int, origin: Int) =
        JniBridge.uapmdTlClearClipsFromTrack(handle, trackIndex, origin)

    fun isClipEnabled(trackIndex: Int, clipId: Int) = JniBridge.uapmdTlClipEnabled(handle, trackIndex, clipId)

    fun replaceMidiClipContent(
        trackIndex: Int, clipId: Int, umpEvents: UIntArray, tickTimestamps: LongArray, origin: Int
    ) = JniBridge.uapmdTlReplaceMidiClipContent(
        handle, trackIndex, clipId,
        IntArray(umpEvents.size) { umpEvents[it].toInt() }.takeIf { it.isNotEmpty() },
        tickTimestamps.takeIf { it.isNotEmpty() },
        origin
    )

    fun replaceAudioClipContent(
        trackIndex: Int, clipId: Int, filepath: String,
        markers: List<ClipMarkerData>, warps: List<AudioWarpPointData>,
        masterMarkers: List<ClipMarkerData>, origin: Int
    ): Boolean {
        val m = MarkerArrays(markers)
        val w = WarpArrays(warps)
        val mm = MarkerArrays(masterMarkers)
        return JniBridge.uapmdTlReplaceAudioClipContent(
            handle, trackIndex, clipId, filepath,
            m.strings, m.numbers, m.refTypes,
            w.strings, w.numbers, w.refTypes,
            mm.strings, mm.numbers, mm.refTypes,
            origin
        )
    }

    fun captureClipFragment(trackIndex: Int, clipId: Int): ClipFragment? =
        JniBridge.uapmdTlCaptureClipFragment(handle, trackIndex, clipId)
            .takeIf { it != 0L }?.let { AndroidClipFragment(it, owned = true) }

    fun attachClipFragment(trackIndex: Int, fragment: ClipFragment, idPolicy: Int): ClipAddResult {
        val strings = arrayOfNulls<String>(1)
        val r = JniBridge.uapmdTlAttachClipFragment(
            handle, trackIndex, (fragment as AndroidClipFragment).handle, idPolicy, strings
        )
        return ClipAddResult(r[0], r[1], r[2] != 0, strings[0])
    }

    fun pasteClipFragment(trackIndex: Int, fragment: ClipFragment): ClipAddResult {
        val strings = arrayOfNulls<String>(1)
        val r = JniBridge.uapmdTlPasteClipFragment(
            handle, trackIndex, (fragment as AndroidClipFragment).handle, strings
        )
        return ClipAddResult(r[0], r[1], r[2] != 0, strings[0])
    }

    fun captureTrackFragment(trackIndex: Int, callback: (TrackFragment?, String?) -> Unit) =
        JniBridge.uapmdTlCaptureTrackFragment(handle, trackIndex, TrackFragmentCallback(callback))

    fun attachTrackFragment(fragment: TrackFragment, options: TrackAttachOptions, callback: (Int, String?) -> Unit) =
        JniBridge.uapmdTlAttachTrackFragment(
            handle, (fragment as AndroidTrackFragment).handle,
            options.idPolicy, options.insertionIndex,
            options.includePlugins, options.includePluginState, options.includeClips,
            TrackMutationCallback(callback)
        )

    fun addEmptyTrack(origin: Int, callback: (Int, String?) -> Unit) =
        JniBridge.uapmdTlAddEmptyTrackUndoable(handle, origin, TrackMutationCallback(callback))

    fun removeTrack(trackIndex: Int, origin: Int, callback: (Int, String?) -> Unit) =
        JniBridge.uapmdTlRemoveTrackUndoable(handle, trackIndex, origin, TrackMutationCallback(callback))

    fun recordTrackAddition(trackIndex: Int, origin: Int, callback: (Int, String?) -> Unit) =
        JniBridge.uapmdTlRecordTrackAddition(handle, trackIndex, origin, TrackMutationCallback(callback))

    fun setPluginState(instanceId: Int, state: ByteArray, origin: Int, completion: ((UndoResult) -> Unit)?) =
        JniBridge.uapmdTlSetPluginState(handle, instanceId, state.takeIf { it.isNotEmpty() }, origin, undoCb(completion))

    fun loadPluginPreset(instanceId: Int, presetIndex: Int, origin: Int, completion: ((UndoResult) -> Unit)?) =
        JniBridge.uapmdTlLoadPluginPreset(handle, instanceId, presetIndex, origin, undoCb(completion))

    fun recordPluginInstanceAddition(instanceId: Int, origin: Int, completion: ((UndoResult) -> Unit)?) =
        JniBridge.uapmdTlRecordPluginInstanceAddition(handle, instanceId, origin, undoCb(completion))

    fun removePluginInstance(instanceId: Int, origin: Int, completion: ((UndoResult) -> Unit)?) =
        JniBridge.uapmdTlRemovePluginInstanceUndoable(handle, instanceId, origin, undoCb(completion))

    val hasPendingPluginMutations: Boolean get() = JniBridge.uapmdTlHasPendingPluginMutations(handle)
}
