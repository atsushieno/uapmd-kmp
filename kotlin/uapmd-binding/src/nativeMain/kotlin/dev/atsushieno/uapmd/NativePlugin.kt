package dev.atsushieno.uapmd

import kotlinx.cinterop.*
import uapmd.*

class NativePluginInstance internal constructor(
    internal val handle: uapmd_plugin_instance_t
) : PluginInstance {

    private val activeUiPresentations = linkedSetOf<NativePluginUiPresentation>()

    override val displayName: String
        get() = readCString { buf, size -> uapmd_instance_display_name(handle, buf, size) }

    override val formatName: String
        get() = readCString { buf, size -> uapmd_instance_format_name(handle, buf, size) }

    override val pluginId: String
        get() = readCString { buf, size -> uapmd_instance_plugin_id(handle, buf, size) }

    override val aapUiHostDetails: AapUiHostDetails?
        get() = memScoped {
            val out = alloc<uapmd_aap_ui_host_details_t>()
            if (!uapmd_instance_get_aap_ui_host_details(handle, out.ptr))
                return null
            AapUiHostDetails(
                pluginPackageName = out.plugin_package_name?.toKString() ?: return null,
                pluginLocalName = out.plugin_local_name?.toKString() ?: "",
                instanceId = out.instance_id
            )
        }

    override var bypassed: Boolean
        get() = uapmd_instance_get_bypassed(handle)
        set(value) { uapmd_instance_set_bypassed(handle, value) }

    override fun startProcessing(): Int = uapmd_instance_start_processing(handle)
    override fun stopProcessing(): Int = uapmd_instance_stop_processing(handle)

    override var audioProcessingMode: AudioProcessingMode
        get() = AudioProcessingMode.fromNative(uapmd_instance_get_audio_processing_mode(handle).toInt())
        set(value) { uapmd_instance_set_audio_processing_mode(handle, value.nativeValue.toUInt()) }

    override val latencyInSamples: UInt get() = uapmd_instance_latency_in_samples(handle)
    override val tailLengthInSeconds: Double get() = uapmd_instance_tail_length_in_seconds(handle)
    override val requiresRealTimeProcessing: Boolean get() = uapmd_instance_requires_realtime_processing(handle)
    override val requiresReplacingProcess: Boolean get() = uapmd_instance_requires_replacing_process(handle)

    override val parameterCount: UInt get() = uapmd_instance_parameter_count(handle)

    override fun getParameterMetadata(index: UInt): ParameterMetadata? = memScoped {
        val out = alloc<uapmd_parameter_metadata_t>()
        if (!uapmd_instance_get_parameter_metadata(handle, index, out.ptr)) return null
        ParameterMetadata(
            index = out.index,
            stableId = out.stable_id?.toKString() ?: "",
            name = out.name?.toKString() ?: "",
            path = out.path?.toKString() ?: "",
            defaultPlainValue = out.default_plain_value,
            minPlainValue = out.min_plain_value,
            maxPlainValue = out.max_plain_value,
            automatable = out.automatable,
            hidden = out.hidden,
            discrete = out.discrete,
            namedValues = (0 until out.named_values_count.toInt()).map { i ->
                val nv = out.named_values!![i]
                ParameterNamedValue(nv.value, nv.name?.toKString() ?: "")
            }
        )
    }

    override fun getParameterValue(index: Int): Double =
        uapmd_instance_get_parameter_value(handle, index)

    override fun setParameterValue(index: Int, value: Double) =
        uapmd_instance_set_parameter_value(handle, index, value)

    override fun getParameterValueString(index: Int, value: Double): String =
        readCString { buf, size -> uapmd_instance_get_parameter_value_string(handle, index, value, buf, size) }

    override fun setPerNoteControllerValue(note: UByte, index: UByte, value: Double) =
        uapmd_instance_set_per_note_controller_value(handle, note, index, value)

    override fun getPerNoteControllerValueString(note: UByte, index: UByte, value: Double): String =
        readCString { buf, size ->
            uapmd_instance_get_per_note_controller_value_string(handle, note, index, value, buf, size)
        }

    override val presetCount: UInt get() = uapmd_instance_preset_count(handle)

    override fun getPresetMetadata(index: UInt): PresetMetadata? = memScoped {
        val out = alloc<uapmd_preset_metadata_t>()
        if (!uapmd_instance_get_preset_metadata(handle, index, out.ptr)) return null
        PresetMetadata(
            bank = out.bank,
            index = out.index,
            stableId = out.stable_id?.toKString() ?: "",
            name = out.name?.toKString() ?: "",
            path = out.path?.toKString() ?: ""
        )
    }

    override fun loadPreset(presetIndex: Int) =
        uapmd_instance_load_preset(handle, presetIndex)

    override fun saveStateSync(): ByteArray {
        val needed = uapmd_instance_save_state_sync(handle, null, 0u)
        if (needed == 0uL) return ByteArray(0)
        val buf = ByteArray(needed.toInt())
        buf.usePinned { pinned ->
            uapmd_instance_save_state_sync(handle, pinned.addressOf(0).reinterpret(), needed)
        }
        return buf
    }

    override fun loadStateSync(data: ByteArray) {
        data.usePinned { pinned ->
            uapmd_instance_load_state_sync(handle, pinned.addressOf(0).reinterpret(), data.size.toULong())
        }
    }

    override fun requestState(
        ctx: StateContextType,
        includeUiState: Boolean,
        callback: (ByteArray?, String?) -> Unit
    ) {
        val ref = StableRef.create(callback)
        uapmd_instance_request_state(
            handle, ctx.toNative().toUInt(), includeUiState, ref.asCPointer(),
            staticCFunction { state, stateSize, error, userData ->
                if (userData == null) return@staticCFunction
                val cb = userData.asStableRef<(ByteArray?, String?) -> Unit>()
                val data = if (state != null && stateSize > 0u)
                    state.reinterpret<ByteVar>().readBytes(stateSize.toInt())
                else null
                cb.get()(data, error?.toKString())
                cb.dispose()
            }
        )
    }

    override fun loadState(
        data: ByteArray,
        ctx: StateContextType,
        includeUiState: Boolean,
        callback: (String?) -> Unit
    ) {
        val ref = StableRef.create(callback)
        // Pin data for the duration of the call; assumes the C implementation calls the
        // callback before returning (synchronous path) or copies the buffer internally.
        data.usePinned { pinned ->
            uapmd_instance_load_state(
                handle, pinned.addressOf(0).reinterpret(), data.size.toULong(),
                ctx.toNative().toUInt(), includeUiState, ref.asCPointer(),
                staticCFunction { error, userData ->
                    if (userData == null) return@staticCFunction
                    val cb = userData.asStableRef<(String?) -> Unit>()
                    cb.get()(error?.toKString())
                    cb.dispose()
                }
            )
        }
    }

    override val uiCapabilities: PluginUiCapabilities
        get() = memScoped {
            val caps = alloc<uapmd_ui_capabilities_t>()
            uapmd_instance_get_ui_capabilities(handle, caps.ptr)
            PluginUiCapabilities(
                hasUiSupport = caps.has_ui_support,
                supportsEmbeddedPresentations = caps.supports_embedded_presentations,
                supportsFloatingPresentations = caps.supports_floating_presentations,
                supportsMultiplePresentations = caps.supports_multiple_presentations
            )
        }

    override fun createUiPresentation(request: PluginUiPresentationRequest): PluginUiPresentation? {
        if (!uiCapabilities.hasUiSupport)
            return null
        if (activeUiPresentations.isNotEmpty() && !uiCapabilities.supportsMultiplePresentations)
            return null

        val resizeHandlerRef = request.resizeHandler?.let { StableRef.create(it) }
        val callback: CPointer<CFunction<(UInt, UInt, COpaquePointer?) -> Boolean>>? = request.resizeHandler?.let {
            staticCFunction<UInt, UInt, COpaquePointer?, Boolean> { w, h, userData ->
                userData?.asStableRef<(UInt, UInt) -> Boolean>()?.get()?.invoke(w, h) ?: false
            }
        }
        val presentationHandle = memScoped {
            val nativeRequest = alloc<uapmd_ui_presentation_request_t>()
            when (val host = request.host) {
                PluginUiHost.FloatingWindow -> {
                    nativeRequest.host_kind = 0u
                    nativeRequest.parent_handle = null
                    nativeRequest.web_container_id = null
                }
                is PluginUiHost.NativeEmbedded -> {
                    nativeRequest.host_kind = 1u
                    nativeRequest.parent_handle = host.parentHandle.toCPointer<COpaque>()
                    nativeRequest.web_container_id = null
                }
                is PluginUiHost.WebEmbedded -> {
                    nativeRequest.host_kind = 2u
                    nativeRequest.parent_handle = null
                    nativeRequest.web_container_id = host.containerId.cstr.ptr
                }
            }
            nativeRequest.role = when (request.role) {
                PluginUiPresentationRole.COMPACT -> 0u
                PluginUiPresentationRole.FULL -> 1u
                PluginUiPresentationRole.AUXILIARY -> 2u
            }
            uapmd_instance_create_ui_presentation(handle, nativeRequest.ptr, resizeHandlerRef?.asCPointer(), callback)
        }
        if (presentationHandle == null) {
            resizeHandlerRef?.dispose()
            return null
        }

        return NativePluginUiPresentation(request, presentationHandle, resizeHandlerRef).also { activeUiPresentations += it }
    }

    private fun getUiSizeInternal(presentationHandle: uapmd_ui_presentation_t): UiSize? = memScoped {
        val w = alloc<UIntVar>()
        val h = alloc<UIntVar>()
        if (!uapmd_ui_presentation_get_size(presentationHandle, w.ptr, h.ptr)) return null
        UiSize(w.value, h.value)
    }

    private inner class NativePluginUiPresentation(
        private val request: PluginUiPresentationRequest,
        private val presentationHandle: uapmd_ui_presentation_t,
        private val resizeHandlerRef: StableRef<(UInt, UInt) -> Boolean>?
    ) : PluginUiPresentation {

        override val host: PluginUiHost get() = request.host
        override val role: PluginUiPresentationRole get() = request.role
        override val mode: PluginUiPresentationMode get() = request.mode
        override val isVisible: Boolean get() = uapmd_ui_presentation_is_visible(presentationHandle)
        override val canResize: Boolean get() = uapmd_ui_presentation_can_resize(presentationHandle)

        override fun show(): Boolean = uapmd_ui_presentation_show(presentationHandle)

        override fun hide() {
            uapmd_ui_presentation_hide(presentationHandle)
        }

        override fun close() {
            uapmd_ui_presentation_destroy(presentationHandle)
            resizeHandlerRef?.dispose()
            activeUiPresentations.remove(this)
        }

        override fun setSize(width: UInt, height: UInt): Boolean =
            uapmd_ui_presentation_set_size(presentationHandle, width, height)

        override fun getSize(): UiSize? = getUiSizeInternal(presentationHandle)
    }
}

// ---------------------------------------------------------------------------

class NativePluginHost internal constructor(
    private val handle: uapmd_plugin_host_t
) : PluginHost {

    override val catalogEntryCount: UInt get() = uapmd_plugin_host_catalog_entry_count(handle)

    override fun getCatalogEntry(index: UInt): CatalogEntry? = memScoped {
        val fmtBuf = allocArray<ByteVar>(256)
        val idBuf = allocArray<ByteVar>(512)
        val nameBuf = allocArray<ByteVar>(512)
        val vendorBuf = allocArray<ByteVar>(256)
        val urlBuf = allocArray<ByteVar>(512)
        val bundleBuf = allocArray<ByteVar>(1024)
        if (!uapmd_plugin_host_get_catalog_entry(handle, index, fmtBuf, 256u, idBuf, 512u, nameBuf, 512u,
                vendorBuf, 256u, urlBuf, 512u, bundleBuf, 1024u))
            return null
        CatalogEntry(fmtBuf.toKString(), idBuf.toKString(), nameBuf.toKString(), vendorBuf.toKString(),
            urlBuf.toKString(), bundleBuf.toKString())
    }

    override val formatCount: UInt get() = uapmd_plugin_host_format_count(handle)

    override fun getFormatName(index: UInt): String =
        readCString { buf, size -> uapmd_plugin_host_get_format_name(handle, index, buf, size) }

    override fun saveCatalog(path: String) = uapmd_plugin_host_save_catalog(handle, path)
    override fun performScanning(rescan: Boolean) = uapmd_plugin_host_perform_scanning(handle, rescan)
    override fun reloadCatalogFromCache() = uapmd_plugin_host_reload_catalog_from_cache(handle)

    override fun createInstance(
        sampleRate: UInt, bufferSize: UInt,
        mainInputChannels: Int, mainOutputChannels: Int,
        offlineMode: Boolean, format: String, pluginId: String,
        callback: (Int, String?) -> Unit
    ) {
        val ref = StableRef.create(callback)
        uapmd_plugin_host_create_instance(
            handle, sampleRate, bufferSize, mainInputChannels, mainOutputChannels,
            offlineMode, format, pluginId, ref.asCPointer(),
            staticCFunction { instanceId, error, userData ->
                if (userData == null) return@staticCFunction
                val cb = userData.asStableRef<(Int, String?) -> Unit>()
                cb.get()(instanceId, error?.toKString())
                cb.dispose()
            }
        )
    }

    override fun deleteInstance(instanceId: Int) =
        uapmd_plugin_host_delete_instance(handle, instanceId)

    override fun recreateInstance(
        instanceId: Int, sampleRate: UInt, bufferSize: UInt,
        mainInputChannels: Int, mainOutputChannels: Int, offlineMode: Boolean,
        format: String, pluginId: String, completed: (error: String?) -> Unit
    ) = uapmd_plugin_host_recreate_instance(handle, instanceId, sampleRate, bufferSize,
        mainInputChannels, mainOutputChannels, offlineMode, format, pluginId,
        StableRef.create(completed).asCPointer(), nativeErrorOnceTrampoline)

    override fun getInstance(instanceId: Int): PluginInstance? =
        uapmd_plugin_host_get_instance(handle, instanceId)?.let { NativePluginInstance(it) }

    override fun getInstanceIds(): List<Int> = memScoped {
        val count = uapmd_plugin_host_instance_id_count(handle)
        if (count == 0u) return emptyList()
        val arr = allocArray<IntVar>(count.toInt())
        uapmd_plugin_host_get_instance_ids(handle, arr, count)
        (0 until count.toInt()).map { arr[it] }
    }

    override fun close() = uapmd_plugin_host_destroy(handle)
}

// ---------------------------------------------------------------------------

class NativePluginNode internal constructor(
    private val handle: uapmd_plugin_node_t,
    override val instance: PluginInstance
) : PluginNode {

    override val instanceId: Int get() = uapmd_node_instance_id(handle)

    override fun scheduleEvents(timestamp: Long, events: ByteArray): Boolean {
        events.usePinned { pinned ->
            return uapmd_node_schedule_events(handle, timestamp, pinned.addressOf(0), events.size.toULong())
        }
    }

    override fun sendAllNotesOff() = uapmd_node_send_all_notes_off(handle)

    override fun addParameterUpdateListener(listener: ParameterUpdateListener): Long {
        val ref = StableRef.create(listener)
        val id = uapmd_node_add_parameter_update_listener(
            handle, ref.asCPointer(),
            staticCFunction { index, value, userData ->
                userData?.asStableRef<ParameterUpdateListener>()?.get()?.onParameterUpdate(index, value)
            }
        )
        if (id == 0L) ref.dispose()
        else nodeListenerRefs[NodeListenerKey(handle.rawValue.toLong(), id, false)] = ref
        return id
    }

    override fun removeParameterUpdateListener(listenerId: Long) {
        uapmd_node_remove_parameter_update_listener(handle, listenerId)
        nodeListenerRefs.remove(NodeListenerKey(handle.rawValue.toLong(), listenerId, false))?.dispose()
    }

    override fun addParameterMetadataRefreshListener(listener: () -> Unit): Long {
        val ref = StableRef.create(listener)
        val id = uapmd_node_add_parameter_metadata_refresh_listener(
            handle, ref.asCPointer(),
            staticCFunction { userData ->
                userData?.asStableRef<() -> Unit>()?.get()?.invoke()
            }
        )
        if (id == 0L) ref.dispose()
        else nodeListenerRefs[NodeListenerKey(handle.rawValue.toLong(), id, true)] = ref
        return id
    }

    override fun removeParameterMetadataRefreshListener(listenerId: Long) {
        uapmd_node_remove_parameter_metadata_refresh_listener(handle, listenerId)
        nodeListenerRefs.remove(NodeListenerKey(handle.rawValue.toLong(), listenerId, true))?.dispose()
    }

    override fun setEventOutputObserver(observer: ((UIntArray) -> Unit)?) {
        val key = handle.rawValue.toLong()
        nodeEventOutputRefs.remove(key)?.dispose()
        if (observer == null) {
            uapmd_node_set_event_output_observer(handle, null, null)
            return
        }
        val ref = StableRef.create(observer)
        nodeEventOutputRefs[key] = ref
        uapmd_node_set_event_output_observer(
            handle, ref.asCPointer(),
            staticCFunction { _, data, dataSizeBytes, userData ->
                if (userData == null || data == null) return@staticCFunction
                val cb = userData.asStableRef<(UIntArray) -> Unit>().get()
                val count = (dataSizeBytes / 4u).toInt()
                cb(UIntArray(count) { i -> data[i] })
            }
        )
    }
}

// getPluginNode() hands out a fresh wrapper per call, so listener StableRefs are kept
// here, keyed by native node + listener id, until the listener is removed.
private data class NodeListenerKey(val node: Long, val listenerId: Long, val metadata: Boolean)
private val nodeListenerRefs = mutableMapOf<NodeListenerKey, StableRef<*>>()
// One event-output observer per native node, for the same reason.
private val nodeEventOutputRefs = mutableMapOf<Long, StableRef<*>>()

// ---------------------------------------------------------------------------

class NativePluginGraph internal constructor(
    private val handle: uapmd_plugin_graph_t
) : PluginGraph {

    // Holds StableRefs for delete callbacks so they're not GC'd.
    private val deleteRefs = mutableListOf<StableRef<() -> Unit>>()

    override fun appendNode(instanceId: Int, instance: PluginInstance, onDelete: (() -> Unit)?): Int {
        val nativeInstance = (instance as NativePluginInstance).handle
        val deleteRef = onDelete?.let {
            val ref = StableRef.create(it)
            deleteRefs += ref
            ref
        }
        return uapmd_graph_append_node(
            handle, instanceId, nativeInstance,
            deleteRef?.asCPointer(),
            if (onDelete != null) staticCFunction { userData ->
                userData?.asStableRef<() -> Unit>()?.let { ref ->
                    ref.get().invoke()
                    ref.dispose()
                }
            } else null
        )
    }

    override fun removeNode(instanceId: Int): Boolean = uapmd_graph_remove_node(handle, instanceId)
    override val pluginCount: UInt get() = uapmd_graph_plugin_count(handle)

    override fun getPluginNode(instanceId: Int): PluginNode? {
        val nodeHandle = uapmd_graph_get_plugin_node(handle, instanceId) ?: return null
        val instHandle = uapmd_node_instance(nodeHandle) ?: return null
        return NativePluginNode(nodeHandle, NativePluginInstance(instHandle))
    }

    override fun notifyLatencyChanged() = uapmd_graph_notify_latency_changed(handle)
    override fun notifyTailLengthChanged() = uapmd_graph_notify_tail_length_changed(handle)

    override val outputBusCount: UInt get() = uapmd_graph_output_bus_count(handle)
    override fun getOutputLatencyInSamples(busIndex: UInt): UInt = uapmd_graph_output_latency_in_samples(handle, busIndex)
    override fun getOutputTailLengthInSeconds(busIndex: UInt): Double = uapmd_graph_output_tail_length_in_seconds(handle, busIndex)
    override val renderLeadInSamples: UInt get() = uapmd_graph_render_lead_in_samples(handle)
    override val mainOutputLatencyInSamples: UInt get() = uapmd_graph_main_output_latency_in_samples(handle)
    override val mainOutputTailLengthInSeconds: Double get() = uapmd_graph_main_output_tail_length_in_seconds(handle)

    override fun outputProcessing(): GraphOutputProcessing? = memScoped {
        val out = alloc<uapmd_graph_output_processing_t>()
        if (!uapmd_graph_output_processing(handle, out.ptr))
            return@memScoped null
        val ids = out.audio_node_ids
        GraphOutputProcessing(
            List(out.audio_node_id_count.toInt()) { i -> ids?.get(i)?.toKString().orEmpty() },
            out.implicit_audio_passthrough
        )
    }

    override fun close() {
        uapmd_graph_destroy(handle)
    }
}
