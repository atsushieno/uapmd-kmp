package dev.atsushieno.uapmd

import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

// ─── WasmJsPluginInstance ─────────────────────────────────────────────────────

class WasmJsPluginInstance internal constructor(
    internal val handle: Int
) : PluginInstance {

    private val activeUiPresentations = linkedSetOf<WasmJsPluginUiPresentation>()

    override val displayName: String
        get() = readString(handle) { h, buf, size -> uapmdInstanceDisplayName(h, buf, size) }

    override val formatName: String
        get() = readString(handle) { h, buf, size -> uapmdInstanceFormatName(h, buf, size) }

    override val pluginId: String
        get() = readString(handle) { h, buf, size -> uapmdInstancePluginId(h, buf, size) }

    override var bypassed: Boolean
        get() = wasmMod.uapmdInstanceGetBypassed(handle)
        set(v) { wasmMod.uapmdInstanceSetBypassed(handle, v) }

    override fun startProcessing(): Int = wasmMod.uapmdInstanceStartProcessing(handle)
    override fun stopProcessing(): Int  = wasmMod.uapmdInstanceStopProcessing(handle)

    override var audioProcessingMode: AudioProcessingMode
        get() = AudioProcessingMode.fromNative(wasmMod.uapmdInstanceGetAudioProcessingMode(handle))
        set(value) { wasmMod.uapmdInstanceSetAudioProcessingMode(handle, value.nativeValue) }

    override val latencyInSamples: UInt
        get() = wasmMod.uapmdInstanceLatencyInSamples(handle).toUInt()

    override val tailLengthInSeconds: Double
        get() = wasmMod.uapmdInstanceTailLengthInSeconds(handle)

    override val requiresRealTimeProcessing: Boolean
        get() = wasmMod.uapmdInstanceRequiresRealTimeProcessing(handle) != 0

    override val requiresReplacingProcess: Boolean
        get() = wasmMod.uapmdInstanceRequiresReplacingProcess(handle)

    override val parameterCount: UInt
        get() = wasmMod.uapmdInstanceParameterCount(handle).toUInt()

    override fun getParameterMetadata(index: UInt): ParameterMetadata? {
        val mod = wasmMod
        val ptr = mod.malloc(64) // sizeof uapmd_parameter_metadata_t
        return try {
            if (!mod.uapmdInstanceGetParameterMetadata(handle, index.toInt(), ptr)) null
            else parseParameterMetadata(ptr)
        } finally {
            mod.free(ptr)
        }
    }

    override fun getParameterValue(index: Int): Double =
        wasmMod.uapmdInstanceGetParameterValue(handle, index)

    override fun setParameterValue(index: Int, value: Double) =
        wasmMod.uapmdInstanceSetParameterValue(handle, index, value)

    override fun getParameterValueString(index: Int, value: Double): String {
        val mod = wasmMod
        val size = mod.uapmdInstanceGetParameterValueString(handle, index, value, 0, 0)
        if (size <= 0) return ""
        val ptr = mod.malloc(size)
        return try {
            mod.uapmdInstanceGetParameterValueString(handle, index, value, ptr, size)
            mod.utf8ToString(ptr, size - 1)
        } finally { mod.free(ptr) }
    }

    override fun setPerNoteControllerValue(note: UByte, index: UByte, value: Double) =
        wasmMod.uapmdInstanceSetPerNoteControllerValue(handle, note.toInt(), index.toInt(), value)

    override fun getPerNoteControllerValueString(note: UByte, index: UByte, value: Double): String {
        val mod = wasmMod
        val size = mod.uapmdInstanceGetPerNoteControllerValueString(handle, note.toInt(), index.toInt(), value, 0, 0)
        if (size <= 0) return ""
        val ptr = mod.malloc(size)
        return try {
            mod.uapmdInstanceGetPerNoteControllerValueString(handle, note.toInt(), index.toInt(), value, ptr, size)
            mod.utf8ToString(ptr, size - 1)
        } finally { mod.free(ptr) }
    }

    override val presetCount: UInt
        get() = wasmMod.uapmdInstancePresetCount(handle).toUInt()

    override fun getPresetMetadata(index: UInt): PresetMetadata? {
        val mod = wasmMod
        val ptr = mod.malloc(24) // sizeof uapmd_preset_metadata_t
        return try {
            if (!mod.uapmdInstanceGetPresetMetadata(handle, index.toInt(), ptr)) null
            else parsePresetMetadata(ptr)
        } finally { mod.free(ptr) }
    }

    override fun loadPreset(presetIndex: Int) =
        wasmMod.uapmdInstanceLoadPreset(handle, presetIndex)

    override fun saveStateSync(): ByteArray {
        val mod = wasmMod
        val initialBuf = 65536
        val buf = mod.malloc(initialBuf)
        val actualPtr = mod.malloc(4)
        return try {
            mod.uapmdInstanceSaveStateSync(handle, buf, initialBuf, actualPtr)
            val actual = mod.getValue(actualPtr, "i32").toInt()
            ByteArray(actual) { i -> mod.getValue(buf + i, "i8").toInt().toByte() }
        } finally { mod.free(buf); mod.free(actualPtr) }
    }

    override fun loadStateSync(data: ByteArray) {
        val mod = wasmMod
        val ptr = mod.malloc(data.size)
        try {
            data.forEachIndexed { i, b -> mod.setValue(ptr + i, b.toDouble(), "i8") }
            mod.uapmdInstanceLoadStateSync(handle, ptr, data.size)
        } finally { mod.free(ptr) }
    }

    override fun requestState(ctx: StateContextType, includeUiState: Boolean, callback: (ByteArray?, String?) -> Unit) {
        val cbId = nextCallbackId()
        val fnPtr = makeCFunctionPtr(cbId, "viiii", ::uapmdDispatchRequestState)
        pendingRequestStateCallbacks[cbId] = { data, error ->
            deferRemoveCFunctionPtr(fnPtr)
            callback(data, error)
        }
        wasmMod.uapmdInstanceRequestState(handle, ctx.nativeValue, includeUiState, 0, fnPtr)
    }

    override fun loadState(data: ByteArray, ctx: StateContextType, includeUiState: Boolean, callback: (String?) -> Unit) {
        val mod = wasmMod
        val ptr = mod.malloc(data.size)
        try {
            data.forEachIndexed { i, b -> mod.setValue(ptr + i, b.toDouble(), "i8") }
            val cbId = nextCallbackId()
            pendingLoadStateCallbacks[cbId] = callback
            val fnPtr = makeCFunctionPtr(cbId, "vii", ::uapmdDispatchLoadState)
            mod.uapmdInstanceLoadState(handle, ptr, data.size, ctx.nativeValue, includeUiState, 0, fnPtr)
        } finally { mod.free(ptr) }
    }

    // Built once: the host installs callbacks on it, and a fresh wrapper each time would
    // lose track of the ones it has to remove.
    private val framebufferUiOrNull: WasmJsFramebufferUi? by lazy {
        if (wasmMod.uapmdInstanceHasFramebufferUi(handle)) WasmJsFramebufferUi(handle) else null
    }

    override val framebufferUi: FramebufferUi?
        get() = framebufferUiOrNull

    override val uiCapabilities: PluginUiCapabilities
        get() {
            val capsPtr = wasmMod.malloc(4)
            return try {
                wasmMod.uapmdInstanceGetUiCapabilities(handle, capsPtr)
                PluginUiCapabilities(
                    hasUiSupport = wasmMod.getValue(capsPtr, "i8").toInt() != 0,
                    supportsEmbeddedPresentations = wasmMod.getValue(capsPtr + 1, "i8").toInt() != 0,
                    supportsFloatingPresentations = wasmMod.getValue(capsPtr + 2, "i8").toInt() != 0,
                    supportsMultiplePresentations = wasmMod.getValue(capsPtr + 3, "i8").toInt() != 0
                )
            } finally {
                wasmMod.free(capsPtr)
            }
        }

    override fun createUiPresentation(request: PluginUiPresentationRequest): PluginUiPresentation? {
        if (!uiCapabilities.hasUiSupport)
            return null
        if (activeUiPresentations.isNotEmpty() && !uiCapabilities.supportsMultiplePresentations)
            return null

        val presentationHandle = wasmMod.malloc(16).let { reqPtr ->
            try {
                wasmMod.setValue(reqPtr + 4, when (request.role) {
                    PluginUiPresentationRole.COMPACT -> 0.0
                    PluginUiPresentationRole.FULL -> 1.0
                    PluginUiPresentationRole.AUXILIARY -> 2.0
                }, "i32")
                when (val host = request.host) {
                    PluginUiHost.FloatingWindow -> {
                        wasmMod.setValue(reqPtr, 0.0, "i32")
                        wasmMod.setValue(reqPtr + 8, 0.0, "i32")
                        wasmMod.setValue(reqPtr + 12, 0.0, "i32")
                        wasmMod.uapmdInstanceCreateUiPresentation(handle, reqPtr, 0, 0)
                    }
                    is PluginUiHost.NativeEmbedded -> {
                        wasmMod.setValue(reqPtr, 1.0, "i32")
                        wasmMod.setValue(reqPtr + 8, host.parentHandle.toDouble(), "i32")
                        wasmMod.setValue(reqPtr + 12, 0.0, "i32")
                        wasmMod.uapmdInstanceCreateUiPresentation(handle, reqPtr, 0, 0)
                    }
                    is PluginUiHost.WebEmbedded ->
                        withCStringKt(host.containerId) { ptr ->
                            wasmMod.setValue(reqPtr, 2.0, "i32")
                            wasmMod.setValue(reqPtr + 8, 0.0, "i32")
                            wasmMod.setValue(reqPtr + 12, ptr.toDouble(), "i32")
                            wasmMod.uapmdInstanceCreateUiPresentation(handle, reqPtr, 0, 0)
                        }
                }
            } finally {
                wasmMod.free(reqPtr)
            }
        }
        if (presentationHandle == 0)
            return null

        return WasmJsPluginUiPresentation(request, presentationHandle).also { activeUiPresentations += it }
    }

    private fun getUiSizeInternal(presentationHandle: Int): UiSize? {
        val mod = wasmMod
        val wPtr = mod.malloc(4)
        val hPtr = mod.malloc(4)
        return try {
            if (!mod.uapmdUiPresentationGetSize(presentationHandle, wPtr, hPtr)) null
            else UiSize(
                mod.getValue(wPtr, "i32").toInt().toUInt(),
                mod.getValue(hPtr, "i32").toInt().toUInt()
            )
        } finally { mod.free(wPtr); mod.free(hPtr) }
    }

    private inner class WasmJsPluginUiPresentation(
        private val request: PluginUiPresentationRequest,
        private val presentationHandle: Int
    ) : PluginUiPresentation {

        override val host: PluginUiHost get() = request.host
        override val role: PluginUiPresentationRole get() = request.role
        override val mode: PluginUiPresentationMode get() = request.mode
        override val isVisible: Boolean get() = wasmMod.uapmdUiPresentationIsVisible(presentationHandle)
        override val canResize: Boolean get() = wasmMod.uapmdUiPresentationCanResize(presentationHandle)

        override fun show(): Boolean = wasmMod.uapmdUiPresentationShow(presentationHandle)

        override fun hide() {
            wasmMod.uapmdUiPresentationHide(presentationHandle)
        }

        override fun close() {
            wasmMod.uapmdUiPresentationDestroy(presentationHandle)
            activeUiPresentations.remove(this)
        }

        override fun setSize(width: UInt, height: UInt): Boolean =
            wasmMod.uapmdUiPresentationSetSize(presentationHandle, width.toInt(), height.toInt())

        override fun getSize(): UiSize? = getUiSizeInternal(presentationHandle)
    }

    // ── Helpers ────────────────────────────────────────────────────────────

    private fun parseParameterMetadata(ptr: Int): ParameterMetadata {
        val mod = wasmMod
        fun getI32(o: Int) = mod.getValue(ptr + o, "i32").toInt()
        fun getU32(o: Int) = mod.getValue(ptr + o, "i32").toInt()
        fun getF64(o: Int) = mod.getValue(ptr + o, "double")
        fun getPtr(o: Int) = mod.getValue(ptr + o, "i32").toInt()
        fun getBool(o: Int) = mod.getValue(ptr + o, "i8").toInt() != 0
        fun getStr(o: Int): String { val p = getPtr(o); return if (p == 0) "" else mod.utf8ToString(p) }

        val namedCount = getU32(44)
        val namedBase  = getPtr(48)
        val namedValues = List(namedCount) { i ->
            val b = namedBase + i * 16
            ParameterNamedValue(
                value = mod.getValue(b, "double"),
                name  = getStr(b + 8 - ptr) // relative offset hack — read directly
            )
        }.let {
            // Re-read properly
            List(namedCount) { i ->
                val b = namedBase + i * 16
                val strPtr = mod.getValue(b + 8, "i32").toInt()
                ParameterNamedValue(
                    value = mod.getValue(b, "double"),
                    name  = if (strPtr != 0) mod.utf8ToString(strPtr) else ""
                )
            }
        }

        return ParameterMetadata(
            index             = getU32(0).toUInt(),
            stableId          = getStr(4),
            name              = getStr(8),
            path              = getStr(12),
            defaultPlainValue = getF64(16),
            minPlainValue     = getF64(24),
            maxPlainValue     = getF64(32),
            automatable       = getBool(40),
            hidden            = getBool(41),
            discrete          = getBool(42),
            namedValues       = namedValues
        )
    }

    private fun parsePresetMetadata(ptr: Int): PresetMetadata {
        val mod = wasmMod
        fun getU8(o: Int)  = mod.getValue(ptr + o, "i8").toInt() and 0xFF
        fun getU32(o: Int) = mod.getValue(ptr + o, "i32").toInt()
        fun getPtr(o: Int) = mod.getValue(ptr + o, "i32").toInt()
        fun getStr(o: Int): String { val p = getPtr(o); return if (p == 0) "" else mod.utf8ToString(p) }

        return PresetMetadata(
            bank     = getU8(0).toUByte(),
            index    = getU32(4).toUInt(),
            stableId = getStr(8),
            name     = getStr(12),
            path     = getStr(16)
        )
    }
}

// ─── WasmJsPluginHost ────────────────────────────────────────────────────────

class WasmJsPluginHost internal constructor(
    internal val handle: Int
) : PluginHost {

    override val catalogEntryCount: UInt
        get() = wasmMod.uapmdPluginHostCatalogEntryCount(handle).toUInt()

    override fun getCatalogEntry(index: UInt): CatalogEntry? {
        val mod = wasmMod
        val fmtBufSize = 256; val idBufSize = 256; val nameBufSize = 256
        val fmtBuf  = mod.malloc(fmtBufSize)
        val idBuf   = mod.malloc(idBufSize)
        val nameBuf = mod.malloc(nameBufSize)
        val vendorBufSize = 256; val vendorBuf = mod.malloc(vendorBufSize)
        val urlBufSize = 512; val urlBuf = mod.malloc(urlBufSize)
        val bundleBufSize = 1024; val bundleBuf = mod.malloc(bundleBufSize)
        return try {
            if (!mod.uapmdPluginHostGetCatalogEntry(handle, index.toInt(), fmtBuf, fmtBufSize,
                    idBuf, idBufSize, nameBuf, nameBufSize, vendorBuf, vendorBufSize,
                    urlBuf, urlBufSize, bundleBuf, bundleBufSize)) null
            else CatalogEntry(
                format      = mod.utf8ToString(fmtBuf),
                pluginId    = mod.utf8ToString(idBuf),
                displayName = mod.utf8ToString(nameBuf),
                vendor      = mod.utf8ToString(vendorBuf),
                productUrl  = mod.utf8ToString(urlBuf),
                bundlePath  = mod.utf8ToString(bundleBuf)
            )
        } finally {
            mod.free(fmtBuf); mod.free(idBuf); mod.free(nameBuf); mod.free(vendorBuf)
            mod.free(urlBuf); mod.free(bundleBuf)
        }
    }

    override val formatCount: UInt get() = wasmMod.uapmdPluginHostFormatCount(handle).toUInt()

    override fun getFormatName(index: UInt): String =
        readStringIndexed(handle, index.toInt()) { h, i, buf, size ->
            uapmdPluginHostGetFormatName(h, i, buf, size)
        }

    override fun saveCatalog(path: String) =
        withCStringKt(path) { pathPtr -> wasmMod.uapmdPluginHostSaveCatalog(handle, pathPtr) }

    override fun performScanning(rescan: Boolean) =
        wasmMod.uapmdPluginHostPerformScanning(handle, rescan)

    override fun reloadCatalogFromCache() =
        wasmMod.uapmdPluginHostReloadCatalogFromCache(handle)

    override fun createInstance(
        sampleRate: UInt,
        bufferSize: UInt,
        mainInputChannels: Int,
        mainOutputChannels: Int,
        offlineMode: Boolean,
        format: String,
        pluginId: String,
        callback: (instanceId: Int, error: String?) -> Unit
    ) {
        val cbId = nextCallbackId()
        pendingCreateInstanceCallbacks[cbId] = callback
        val fnPtr = makeCFunctionPtr(cbId, "viii", ::uapmdDispatchCreateInstance)
        withTwoCStringsKt(format, pluginId) { fmtPtr, idPtr ->
            wasmMod.uapmdPluginHostCreateInstance(
                handle, sampleRate.toInt(), bufferSize.toInt(),
                mainInputChannels, mainOutputChannels, offlineMode,
                fmtPtr, idPtr, 0, fnPtr
            )
        }
    }

    override fun deleteInstance(instanceId: Int) =
        wasmMod.uapmdPluginHostDeleteInstance(handle, instanceId)

    override fun recreateInstance(
        instanceId: Int, sampleRate: UInt, bufferSize: UInt,
        mainInputChannels: Int, mainOutputChannels: Int, offlineMode: Boolean,
        format: String, pluginId: String, completed: (error: String?) -> Unit
    ) {
        withCStringKt(format) { f -> withCStringKt(pluginId) { p ->
            wasmMod.uapmdPluginHostRecreateInstance(handle, instanceId, sampleRate.toInt(), bufferSize.toInt(),
                mainInputChannels, mainOutputChannels, offlineMode, f, p, 0, wasmErrorOncePtr(completed))
        } }
    }

    override fun getInstance(instanceId: Int): PluginInstance? {
        val inst = wasmMod.uapmdPluginHostGetInstance(handle, instanceId)
        return if (inst == 0) null else WasmJsPluginInstance(inst)
    }

    override fun getInstanceIds(): List<Int> {
        val mod = wasmMod
        val count = mod.uapmdPluginHostInstanceIdCount(handle)
        if (count <= 0) return emptyList()
        val buf = mod.malloc(count * 4)
        return try {
            mod.uapmdPluginHostGetInstanceIds(handle, buf, count)
            List(count) { i -> mod.getValue(buf + i * 4, "i32").toInt() }
        } finally { mod.free(buf) }
    }

    override fun close() = wasmMod.uapmdPluginHostDestroy(handle)
}

// ─── WasmJsPluginNode ────────────────────────────────────────────────────────

class WasmJsPluginNode internal constructor(
    internal val handle: Int,
    override val instance: PluginInstance
) : PluginNode {

    override val instanceId: Int get() = wasmMod.uapmdNodeInstanceId(handle)

    override fun scheduleEvents(timestamp: Long, events: ByteArray): Boolean {
        val mod = wasmMod
        val ptr = mod.malloc(events.size)
        return try {
            events.forEachIndexed { i, b -> mod.setValue(ptr + i, b.toDouble(), "i8") }
            mod.uapmdNodeScheduleEvents(handle, timestamp, ptr, events.size)
        } finally { mod.free(ptr) }
    }

    override fun sendAllNotesOff() = wasmMod.uapmdNodeSendAllNotesOff(handle)

    override fun addParameterUpdateListener(listener: ParameterUpdateListener): Long {
        val cbId = nextCallbackId()
        parameterUpdateListeners[cbId] = listener
        val fnPtr = makeCFunctionPtr(cbId, "vidi", ::uapmdDispatchParameterUpdate)
        val id = wasmNodeAddParameterUpdateListener(wasmMod, handle, fnPtr).toLong()
        if (id == 0L) {
            parameterUpdateListeners.remove(cbId)
            removeCFunctionPtr(fnPtr)
        } else wasmNodeListenerRegs["$handle:u:$id"] = cbId to fnPtr
        return id
    }

    override fun removeParameterUpdateListener(listenerId: Long) {
        wasmNodeRemoveParameterUpdateListener(wasmMod, handle, listenerId.toString())
        wasmNodeListenerRegs.remove("$handle:u:$listenerId")?.let { (cbId, fnPtr) ->
            parameterUpdateListeners.remove(cbId)
            removeCFunctionPtr(fnPtr)
        }
    }

    override fun addParameterMetadataRefreshListener(listener: () -> Unit): Long {
        val cbId = nextCallbackId()
        parameterMetadataRefreshListeners[cbId] = listener
        val fnPtr = makeCFunctionPtr(cbId, "vi", ::uapmdDispatchParameterMetadataRefresh)
        val id = wasmNodeAddParameterMetadataRefreshListener(wasmMod, handle, fnPtr).toLong()
        if (id == 0L) {
            parameterMetadataRefreshListeners.remove(cbId)
            removeCFunctionPtr(fnPtr)
        } else wasmNodeListenerRegs["$handle:m:$id"] = cbId to fnPtr
        return id
    }

    override fun removeParameterMetadataRefreshListener(listenerId: Long) {
        wasmNodeRemoveParameterMetadataRefreshListener(wasmMod, handle, listenerId.toString())
        wasmNodeListenerRegs.remove("$handle:m:$listenerId")?.let { (cbId, fnPtr) ->
            parameterMetadataRefreshListeners.remove(cbId)
            removeCFunctionPtr(fnPtr)
        }
    }

    override fun setEventOutputObserver(observer: ((UIntArray) -> Unit)?) {
        wasmNodeEventOutputRegs.remove(handle)?.let { (cbId, fnPtr) ->
            eventOutputCallbacks.remove(cbId)
            removeCFunctionPtr(fnPtr)
        }
        if (observer == null) {
            wasmMod.uapmdNodeSetEventOutputObserver(handle, 0, 0)
            return
        }
        val cbId = nextCallbackId()
        eventOutputCallbacks[cbId] = { _, data, _ -> observer(data.toUIntArray()) }
        val fnPtr = makeCFunctionPtr(cbId, "viiii", ::uapmdDispatchEventOutput)
        wasmNodeEventOutputRegs[handle] = cbId to fnPtr
        wasmMod.uapmdNodeSetEventOutputObserver(handle, 0, fnPtr)
    }
}

// One event-output observer per native node, kept for the same reason.
private val wasmNodeEventOutputRegs = mutableMapOf<Int, Pair<Int, Int>>()

// getPluginNode() hands out a fresh wrapper per call, so registrations are tracked
// here, keyed by node handle + listener id, until the listener is removed.
private val wasmNodeListenerRegs = mutableMapOf<String, Pair<Int, Int>>()

// ─── WasmJsPluginGraph ───────────────────────────────────────────────────────

class WasmJsPluginGraph internal constructor(
    internal val handle: Int
) : PluginGraph {

    override fun appendNode(instanceId: Int, instance: PluginInstance, onDelete: (() -> Unit)?): Int {
        val instHandle = (instance as WasmJsPluginInstance).handle
        // TODO: wire the graph node's onDelete callback on Wasm.
        return wasmMod.uapmdGraphAppendNode(handle, instanceId, instHandle, 0, 0)
    }

    override fun removeNode(instanceId: Int): Boolean =
        wasmMod.uapmdGraphRemoveNode(handle, instanceId)

    override val pluginCount: UInt
        get() = wasmMod.uapmdGraphPluginCount(handle).toUInt()

    override fun getPluginNode(instanceId: Int): PluginNode? {
        val nodeHandle = wasmMod.uapmdGraphGetPluginNode(handle, instanceId)
        if (nodeHandle == 0) return null
        val instHandle = wasmMod.uapmdNodeInstance(nodeHandle)
        return WasmJsPluginNode(nodeHandle, WasmJsPluginInstance(instHandle))
    }

    override fun notifyLatencyChanged() = wasmMod.uapmdGraphNotifyLatencyChanged(handle)
    override fun notifyTailLengthChanged() = wasmMod.uapmdGraphNotifyTailLengthChanged(handle)

    override val outputBusCount: UInt
        get() = wasmMod.uapmdGraphOutputBusCount(handle).toUInt()

    override fun getOutputLatencyInSamples(busIndex: UInt): UInt =
        wasmMod.uapmdGraphOutputLatencyInSamples(handle, busIndex.toInt()).toUInt()

    override fun getOutputTailLengthInSeconds(busIndex: UInt): Double =
        wasmMod.uapmdGraphOutputTailLengthInSeconds(handle, busIndex.toInt())

    override val renderLeadInSamples: UInt
        get() = wasmMod.uapmdGraphRenderLeadInSamples(handle).toUInt()

    override val mainOutputLatencyInSamples: UInt
        get() = wasmMod.uapmdGraphMainOutputLatencyInSamples(handle).toUInt()

    override val mainOutputTailLengthInSeconds: Double
        get() = wasmMod.uapmdGraphMainOutputTailLengthInSeconds(handle)

    // uapmd_graph_output_processing_t on wasm32: count @0, ids @4, passthrough @8, sizeof 12.
    override fun outputProcessing(): GraphOutputProcessing? = withWasmStruct(12) { out ->
        val mod = wasmMod
        if (mod.uapmdGraphOutputProcessing(handle, out) == 0) return@withWasmStruct null
        val count = mod.getValue(out, "i32").toInt()
        val ids = mod.getValue(out + 4, "i32").toInt()
        GraphOutputProcessing(
            List(count) { i ->
                val p = mod.getValue(ids + i * 4, "i32").toInt()
                if (p != 0) mod.utf8ToString(p) else ""
            },
            mod.getValue(out + 8, "i8").toInt() != 0
        )
    }

    override fun close() {
        wasmMod.uapmdGraphDestroy(handle)
    }
}

// ── Shared callback ID counter ────────────────────────────────────────────────

private var _nextCallbackId = 1
internal fun nextCallbackId(): Int = _nextCallbackId++
