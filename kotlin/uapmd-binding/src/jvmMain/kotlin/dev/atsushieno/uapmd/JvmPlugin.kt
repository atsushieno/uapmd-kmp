package dev.atsushieno.uapmd

import com.sun.jna.Memory
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference
import dev.atsushieno.uapmd.jna.*

// ─── JvmPluginInstance ───────────────────────────────────────────────────────

class JvmPluginInstance internal constructor(
    internal val handle: Pointer,
    private val ownerHostHandle: Pointer? = null,
    private val ownerInstanceId: Int = -1
) : PluginInstance {

    private val activeUiPresentations = linkedSetOf<JvmPluginUiPresentation>()

    override val displayName: String
        get() = readJvmString { buf, size -> lib.uapmd_instance_display_name(handle, buf, size) }

    override val formatName: String
        get() = readJvmString { buf, size -> lib.uapmd_instance_format_name(handle, buf, size) }

    override val pluginId: String
        get() = readJvmString { buf, size -> lib.uapmd_instance_plugin_id(handle, buf, size) }

    override val aapUiHostDetails: AapUiHostDetails?
        get() {
            val out = UapmdAapUiHostDetails()
            if (!lib.uapmd_instance_get_aap_ui_host_details(handle, out))
                return null
            return AapUiHostDetails(
                pluginPackageName = out.plugin_package_name ?: return null,
                pluginLocalName = out.plugin_local_name ?: "",
                instanceId = out.instance_id
            )
        }

    override var bypassed: Boolean
        get() = lib.uapmd_instance_get_bypassed(handle)
        set(value) { lib.uapmd_instance_set_bypassed(handle, value) }

    override fun startProcessing(): Int = lib.uapmd_instance_start_processing(handle)
    override fun stopProcessing(): Int = lib.uapmd_instance_stop_processing(handle)

    override var audioProcessingMode: AudioProcessingMode
        get() = AudioProcessingMode.fromNative(lib.uapmd_instance_get_audio_processing_mode(handle))
        set(value) { lib.uapmd_instance_set_audio_processing_mode(handle, value.nativeValue) }

    override val latencyInSamples: UInt get() = lib.uapmd_instance_latency_in_samples(handle).toUInt()
    override val tailLengthInSeconds: Double get() = lib.uapmd_instance_tail_length_in_seconds(handle)
    override val requiresRealTimeProcessing: Boolean get() = lib.uapmd_instance_requires_realtime_processing(handle) != 0.toByte()
    override val requiresReplacingProcess: Boolean get() = lib.uapmd_instance_requires_replacing_process(handle)

    override val parameterCount: UInt get() = lib.uapmd_instance_parameter_count(handle).toUInt()

    override fun getParameterMetadata(index: UInt): ParameterMetadata? {
        val out = UapmdParameterMetadata()
        if (!lib.uapmd_instance_get_parameter_metadata(handle, index.toInt(), out)) return null
        val namedValues = (0 until out.named_values_count).map { i ->
            val base = out.named_values ?: return@map ParameterNamedValue(0.0, "")
            // Each element: double (8) + pointer (8) = 16 bytes
            val elemOffset = (i * 16).toLong()
            val value = base.getDouble(elemOffset)
            val namePtr = base.getPointer(elemOffset + 8)
            ParameterNamedValue(value, namePtr?.getString(0) ?: "")
        }
        return ParameterMetadata(
            index = out.index.toUInt(),
            stableId = out.stable_id ?: "",
            name = out.name ?: "",
            path = out.path ?: "",
            defaultPlainValue = out.default_plain_value,
            minPlainValue = out.min_plain_value,
            maxPlainValue = out.max_plain_value,
            automatable = out.automatable != 0.toByte(),
            hidden = out.hidden != 0.toByte(),
            discrete = out.discrete != 0.toByte(),
            namedValues = namedValues
        )
    }

    override fun getParameterValue(index: Int): Double =
        lib.uapmd_instance_get_parameter_value(handle, index)

    override fun setParameterValue(index: Int, value: Double) =
        lib.uapmd_instance_set_parameter_value(handle, index, value)

    override fun getParameterValueString(index: Int, value: Double): String =
        readJvmString { buf, size -> lib.uapmd_instance_get_parameter_value_string(handle, index, value, buf, size) }

    override fun setPerNoteControllerValue(note: UByte, index: UByte, value: Double) =
        lib.uapmd_instance_set_per_note_controller_value(handle, note.toByte(), index.toByte(), value)

    override fun getPerNoteControllerValueString(note: UByte, index: UByte, value: Double): String =
        readJvmString { buf, size ->
            lib.uapmd_instance_get_per_note_controller_value_string(handle, note.toByte(), index.toByte(), value, buf, size)
        }

    override val presetCount: UInt get() = lib.uapmd_instance_preset_count(handle).toUInt()

    override fun getPresetMetadata(index: UInt): PresetMetadata? {
        val out = UapmdPresetMetadata()
        if (!lib.uapmd_instance_get_preset_metadata(handle, index.toInt(), out)) return null
        return PresetMetadata(
            bank = out.bank.toUByte(),
            index = out.index.toUInt(),
            stableId = out.stable_id ?: "",
            name = out.name ?: "",
            path = out.path ?: ""
        )
    }

    override fun loadPreset(presetIndex: Int) =
        lib.uapmd_instance_load_preset(handle, presetIndex)

    override fun saveStateSync(): ByteArray {
        val size = lib.uapmd_instance_save_state_sync(handle, null, 0L)
        if (size == 0L) return ByteArray(0)
        val mem = Memory(size)
        lib.uapmd_instance_save_state_sync(handle, mem, size)
        return mem.getByteArray(0, size.toInt())
    }

    override fun loadStateSync(data: ByteArray) =
        lib.uapmd_instance_load_state_sync(handle, data, data.size.toLong())

    override fun requestState(
        ctx: StateContextType,
        includeUiState: Boolean,
        callback: (ByteArray?, String?) -> Unit
    ) {
        // Capture callback in the JNA Callback closure — no need for user_data indirection.
        val cb = object : RequestStateCb {
            override fun invoke(state: Pointer?, stateSize: Long, error: String?, userData: Pointer?) {
                val data = if (state != null && stateSize > 0L) state.getByteArray(0, stateSize.toInt()) else null
                callback(data, error)
            }
        }
        lib.uapmd_instance_request_state(handle, ctx.toJvmInt(), includeUiState, null, cb)
    }

    override fun loadState(
        data: ByteArray,
        ctx: StateContextType,
        includeUiState: Boolean,
        callback: (String?) -> Unit
    ) {
        val cb = object : LoadStateCb {
            override fun invoke(error: String?, userData: Pointer?) = callback(error)
        }
        lib.uapmd_instance_load_state(handle, data, data.size.toLong(), ctx.toJvmInt(), includeUiState, null, cb)
    }

    // Built once: the host installs callbacks on it, and a fresh wrapper each time would
    // drop them as soon as JNA collected the old one.
    private val framebufferUiOrNull: FramebufferUi? by lazy {
        if (lib.uapmd_instance_has_framebuffer_ui(handle)) JvmFramebufferUi(handle) else null
    }

    override val framebufferUi: FramebufferUi?
        get() = framebufferUiOrNull

    override val uiCapabilities: PluginUiCapabilities
        get() {
            val caps = UapmdUiCapabilities()
            lib.uapmd_instance_get_ui_capabilities(handle, caps)
            return PluginUiCapabilities(
                hasUiSupport = caps.has_ui_support.toInt() != 0,
                supportsEmbeddedPresentations = caps.supports_embedded_presentations.toInt() != 0,
                supportsFloatingPresentations = caps.supports_floating_presentations.toInt() != 0,
                supportsMultiplePresentations = caps.supports_multiple_presentations.toInt() != 0
            )
        }

    override fun createUiPresentation(request: PluginUiPresentationRequest): PluginUiPresentation? {
        if (!uiCapabilities.hasUiSupport)
            return null
        if (activeUiPresentations.isNotEmpty() && !uiCapabilities.supportsMultiplePresentations)
            return null

        val resizeHandlerRef = request.resizeHandler?.let { handler ->
            object : UiResizeHandler {
                override fun invoke(width: Int, height: Int, userData: Pointer?): Boolean =
                    handler(width.toUInt(), height.toUInt())
            }
        }
        val nativeRequest = UapmdUiPresentationRequest().apply {
            when (val host = request.host) {
                PluginUiHost.FloatingWindow -> {
                    host_kind = 0
                    parent_handle = null
                    web_container_id = null
                }
                is PluginUiHost.NativeEmbedded -> {
                    host_kind = 1
                    parent_handle = Pointer(host.parentHandle)
                    web_container_id = null
                }
                is PluginUiHost.WebEmbedded -> {
                    host_kind = 2
                    parent_handle = null
                    web_container_id = host.containerId
                }
            }
            role = when (request.role) {
                PluginUiPresentationRole.COMPACT -> 0
                PluginUiPresentationRole.FULL -> 1
                PluginUiPresentationRole.AUXILIARY -> 2
            }
            write()
        }
        val presentationHandle = runOnJvmNativeUiThread {
            lib.uapmd_instance_create_ui_presentation(handle, nativeRequest, null, resizeHandlerRef)
        }
        if (presentationHandle == null)
            return null
        if (ownerHostHandle != null && ownerInstanceId >= 0)
            lib.uapmd_internal_ui_presentation_bind_instance_owner(
                presentationHandle, ownerHostHandle, ownerInstanceId
            )

        return JvmPluginUiPresentation(request, presentationHandle, resizeHandlerRef).also { activeUiPresentations += it }
    }

    private fun getUiSizeInternal(presentationHandle: Pointer): UiSize? {
        val w = IntByReference()
        val h = IntByReference()
        if (!lib.uapmd_ui_presentation_get_size(presentationHandle, w, h)) return null
        return UiSize(w.value.toUInt(), h.value.toUInt())
    }

    private inner class JvmPluginUiPresentation(
        private val request: PluginUiPresentationRequest,
        private val presentationHandle: Pointer,
        private val resizeHandlerRef: UiResizeHandler?
    ) : PluginUiPresentation {
        private var closed = false

        override val host: PluginUiHost get() = request.host
        override val role: PluginUiPresentationRole get() = request.role
        override val mode: PluginUiPresentationMode get() = request.mode
        override val isVisible: Boolean
            get() = runOnJvmNativeUiThread { lib.uapmd_ui_presentation_is_visible(presentationHandle) }
        override val canResize: Boolean
            get() = runOnJvmNativeUiThread { lib.uapmd_ui_presentation_can_resize(presentationHandle) }

        override fun show(): Boolean {
            return runOnJvmNativeUiThread { lib.uapmd_ui_presentation_show(presentationHandle) }
        }

        override fun hide() {
            runOnJvmNativeUiThread {
                lib.uapmd_ui_presentation_hide(presentationHandle)
            }
        }

        override fun close() {
            synchronized(this) {
                if (closed)
                    return
                closed = true
            }
            runOnJvmNativeUiThread {
                lib.uapmd_ui_presentation_destroy(presentationHandle)
            }
            activeUiPresentations.remove(this)
        }

        override fun setSize(width: UInt, height: UInt): Boolean =
            runOnJvmNativeUiThread {
                lib.uapmd_ui_presentation_set_size(presentationHandle, width.toInt(), height.toInt())
            }

        override fun getSize(): UiSize? =
            runOnJvmNativeUiThread { getUiSizeInternal(presentationHandle) }
    }
}

// ─── JvmPluginHost ───────────────────────────────────────────────────────────

class JvmPluginHost internal constructor(
    private val handle: Pointer
) : PluginHost {

    override val catalogEntryCount: UInt get() = lib.uapmd_plugin_host_catalog_entry_count(handle).toUInt()

    override fun getCatalogEntry(index: UInt): CatalogEntry? {
        val fmtBuf = ByteArray(256)
        val idBuf = ByteArray(512)
        val nameBuf = ByteArray(512)
        val vendorBuf = ByteArray(256)
        val urlBuf = ByteArray(512)
        val bundleBuf = ByteArray(1024)
        if (!lib.uapmd_plugin_host_get_catalog_entry(
                handle, index.toInt(),
                fmtBuf, 256L,
                idBuf, 512L,
                nameBuf, 512L,
                vendorBuf, 256L,
                urlBuf, 512L,
                bundleBuf, 1024L
            )
        ) return null
        return CatalogEntry(
            fmtBuf.decodeToNullTerminated(),
            idBuf.decodeToNullTerminated(),
            nameBuf.decodeToNullTerminated(),
            vendorBuf.decodeToNullTerminated(),
            urlBuf.decodeToNullTerminated(),
            bundleBuf.decodeToNullTerminated()
        )
    }

    override val formatCount: UInt get() = lib.uapmd_plugin_host_format_count(handle).toUInt()

    override fun getFormatName(index: UInt): String =
        readJvmString { buf, size -> lib.uapmd_plugin_host_get_format_name(handle, index.toInt(), buf, size) }

    override fun saveCatalog(path: String) = lib.uapmd_plugin_host_save_catalog(handle, path)
    override fun performScanning(rescan: Boolean) = lib.uapmd_plugin_host_perform_scanning(handle, rescan)
    override fun reloadCatalogFromCache() = lib.uapmd_plugin_host_reload_catalog_from_cache(handle)

    override fun createInstance(
        sampleRate: UInt, bufferSize: UInt,
        mainInputChannels: Int, mainOutputChannels: Int,
        offlineMode: Boolean, format: String, pluginId: String,
        callback: (Int, String?) -> Unit
    ) {
        val cb = object : CreateInstanceCallback {
            override fun invoke(instanceId: Int, error: String?, userData: Pointer?) =
                callback(instanceId, error)
        }
        lib.uapmd_plugin_host_create_instance(
            handle,
            sampleRate.toInt(), bufferSize.toInt(),
            mainInputChannels, mainOutputChannels,
            offlineMode, format, pluginId,
            null, cb
        )
    }

    override fun deleteInstance(instanceId: Int) =
        lib.uapmd_plugin_host_delete_instance(handle, instanceId)

    override fun recreateInstance(
        instanceId: Int, sampleRate: UInt, bufferSize: UInt,
        mainInputChannels: Int, mainOutputChannels: Int, offlineMode: Boolean,
        format: String, pluginId: String, completed: (error: String?) -> Unit
    ) = lib.uapmd_plugin_host_recreate_instance(handle, instanceId, sampleRate.toInt(), bufferSize.toInt(),
        mainInputChannels, mainOutputChannels, offlineMode, format, pluginId, null, errorOnceCb(completed))

    override fun getInstance(instanceId: Int): PluginInstance? =
        lib.uapmd_plugin_host_get_instance(handle, instanceId)?.let {
            JvmPluginInstance(it, handle, instanceId)
        }

    override fun getInstanceIds(): List<Int> {
        val count = lib.uapmd_plugin_host_instance_id_count(handle)
        if (count == 0) return emptyList()
        val arr = IntArray(count)
        lib.uapmd_plugin_host_get_instance_ids(handle, arr, count)
        return arr.toList()
    }

    override fun close() = lib.uapmd_plugin_host_destroy(handle)
}

// ─── JvmPluginNode ───────────────────────────────────────────────────────────

class JvmPluginNode internal constructor(
    private val handle: Pointer,
    override val instance: PluginInstance
) : PluginNode {

    override val instanceId: Int get() = lib.uapmd_node_instance_id(handle)

    override fun scheduleEvents(timestamp: Long, events: ByteArray): Boolean =
        lib.uapmd_node_schedule_events(handle, timestamp, events, events.size.toLong())

    override fun sendAllNotesOff() = lib.uapmd_node_send_all_notes_off(handle)

    override fun addParameterUpdateListener(listener: ParameterUpdateListener): Long {
        val cb = object : ParameterUpdateCb {
            override fun invoke(parameterIndex: Int, value: Double, userData: Pointer?) =
                listener.onParameterUpdate(parameterIndex, value)
        }
        val id = lib.uapmd_node_add_parameter_update_listener(handle, null, cb)
        if (id != 0L) nodeListenerRefs[NodeListenerKey(Pointer.nativeValue(handle), id, false)] = cb
        return id
    }

    override fun removeParameterUpdateListener(listenerId: Long) {
        lib.uapmd_node_remove_parameter_update_listener(handle, listenerId)
        nodeListenerRefs.remove(NodeListenerKey(Pointer.nativeValue(handle), listenerId, false))
    }

    override fun addParameterMetadataRefreshListener(listener: () -> Unit): Long {
        val cb = object : ParameterMetadataRefreshCb {
            override fun invoke(userData: Pointer?) = listener()
        }
        val id = lib.uapmd_node_add_parameter_metadata_refresh_listener(handle, null, cb)
        if (id != 0L) nodeListenerRefs[NodeListenerKey(Pointer.nativeValue(handle), id, true)] = cb
        return id
    }

    override fun removeParameterMetadataRefreshListener(listenerId: Long) {
        lib.uapmd_node_remove_parameter_metadata_refresh_listener(handle, listenerId)
        nodeListenerRefs.remove(NodeListenerKey(Pointer.nativeValue(handle), listenerId, true))
    }

    override fun setEventOutputObserver(observer: ((UIntArray) -> Unit)?) {
        val key = Pointer.nativeValue(handle)
        if (observer == null) {
            lib.uapmd_node_set_event_output_observer(handle, null, null)
            nodeEventOutputRefs.remove(key)
            return
        }
        val cb = object : EventOutputCb {
            override fun invoke(instanceId: Int, data: Pointer?, dataSizeInBytes: Long, userData: Pointer?) {
                if (data == null) return
                val count = (dataSizeInBytes / 4).toInt()
                observer(UIntArray(count) { i -> data.getInt((i * 4).toLong()).toUInt() })
            }
        }
        nodeEventOutputRefs[key] = cb
        lib.uapmd_node_set_event_output_observer(handle, null, cb)
    }
}

// getPluginNode() hands out a fresh wrapper per call, so the JNA callbacks are kept
// alive here, keyed by native node + listener id, until the listener is removed.
private data class NodeListenerKey(val node: Long, val listenerId: Long, val metadata: Boolean)
private val nodeListenerRefs = java.util.concurrent.ConcurrentHashMap<NodeListenerKey, Any>()
// Same for the event-output observer, one per native node.
private val nodeEventOutputRefs = java.util.concurrent.ConcurrentHashMap<Long, EventOutputCb>()

// ─── JvmPluginGraph ──────────────────────────────────────────────────────────

class JvmPluginGraph internal constructor(
    private val handle: Pointer
) : PluginGraph {

    // Keep strong references to prevent JNA Callback objects from being GC'd.
    private val deleteCallbacks = mutableListOf<GraphDeleteCb>()

    override fun appendNode(instanceId: Int, instance: PluginInstance, onDelete: (() -> Unit)?): Int {
        val cb: GraphDeleteCb? = onDelete?.let { fn ->
            object : GraphDeleteCb {
                override fun invoke(userData: Pointer?) = fn()
            }.also { deleteCallbacks += it }
        }
        return lib.uapmd_graph_append_node(
            handle, instanceId, (instance as JvmPluginInstance).handle, null, cb
        )
    }

    override fun removeNode(instanceId: Int): Boolean = lib.uapmd_graph_remove_node(handle, instanceId)
    override val pluginCount: UInt get() = lib.uapmd_graph_plugin_count(handle).toUInt()

    override fun getPluginNode(instanceId: Int): PluginNode? {
        val nodeHandle = lib.uapmd_graph_get_plugin_node(handle, instanceId) ?: return null
        val instHandle = lib.uapmd_node_instance(nodeHandle) ?: return null
        return JvmPluginNode(nodeHandle, JvmPluginInstance(instHandle))
    }

    override fun notifyLatencyChanged() = lib.uapmd_graph_notify_latency_changed(handle)
    override fun notifyTailLengthChanged() = lib.uapmd_graph_notify_tail_length_changed(handle)

    override val outputBusCount: UInt get() = lib.uapmd_graph_output_bus_count(handle).toUInt()
    override fun getOutputLatencyInSamples(busIndex: UInt): UInt =
        lib.uapmd_graph_output_latency_in_samples(handle, busIndex.toInt()).toUInt()
    override fun getOutputTailLengthInSeconds(busIndex: UInt): Double =
        lib.uapmd_graph_output_tail_length_in_seconds(handle, busIndex.toInt())
    override val renderLeadInSamples: UInt get() = lib.uapmd_graph_render_lead_in_samples(handle).toUInt()
    override val mainOutputLatencyInSamples: UInt get() = lib.uapmd_graph_main_output_latency_in_samples(handle).toUInt()
    override val mainOutputTailLengthInSeconds: Double get() = lib.uapmd_graph_main_output_tail_length_in_seconds(handle)

    override fun outputProcessing(): GraphOutputProcessing? {
        val out = UapmdGraphOutputProcessing()
        if (!lib.uapmd_graph_output_processing(handle, out))
            return null
        val ids = out.audio_node_ids?.takeIf { out.audio_node_id_count > 0 }
            ?.getStringArray(0, out.audio_node_id_count)?.toList() ?: emptyList()
        return GraphOutputProcessing(ids, out.implicit_audio_passthrough != 0.toByte())
    }

    override fun close() {
        lib.uapmd_graph_destroy(handle)
    }
}

// ─── Helpers ─────────────────────────────────────────────────────────────────

private fun ByteArray.decodeToNullTerminated(): String {
    val end = indexOf(0.toByte()).let { if (it < 0) size else it }
    return String(this, 0, end, Charsets.UTF_8)
}
