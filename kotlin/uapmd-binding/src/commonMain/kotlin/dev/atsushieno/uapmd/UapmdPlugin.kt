package dev.atsushieno.uapmd

interface PluginInstance {
    val displayName: String
    val formatName: String
    val pluginId: String
    val aapUiHostDetails: AapUiHostDetails? get() = null
    var bypassed: Boolean

    fun startProcessing(): Int
    fun stopProcessing(): Int
    /** Select while processing is stopped, before [startProcessing]. */
    var audioProcessingMode: AudioProcessingMode

    val latencyInSamples: UInt
    val tailLengthInSeconds: Double
    /** Whether this plugin needs realtime processing. Engines without this query report false. */
    val requiresRealTimeProcessing: Boolean
    val requiresReplacingProcess: Boolean

    val parameterCount: UInt
    fun getParameterMetadata(index: UInt): ParameterMetadata?
    fun getParameterValue(index: Int): Double
    fun setParameterValue(index: Int, value: Double)
    fun getParameterValueString(index: Int, value: Double): String
    fun setPerNoteControllerValue(note: UByte, index: UByte, value: Double)
    fun getPerNoteControllerValueString(note: UByte, index: UByte, value: Double): String

    val presetCount: UInt
    fun getPresetMetadata(index: UInt): PresetMetadata?
    fun loadPreset(presetIndex: Int)

    fun saveStateSync(): ByteArray
    fun loadStateSync(data: ByteArray)
    fun requestState(ctx: StateContextType, includeUiState: Boolean, callback: (ByteArray?, String?) -> Unit)
    fun loadState(data: ByteArray, ctx: StateContextType, includeUiState: Boolean, callback: (String?) -> Unit)

    val uiCapabilities: PluginUiCapabilities
    val hasUiSupport: Boolean get() = uiCapabilities.hasUiSupport
    fun createUiPresentation(request: PluginUiPresentationRequest = PluginUiPresentationRequest()): PluginUiPresentation?

    /**
     * The editor of a plugin that draws rather than embedding a view, or null when its
     * editor is a native window (or it has none). A host that gets one here draws it
     * itself and must not ask for a presentation: there is no view to put in one, which
     * is what an empty floating window for a JSFX effect used to be.
     */
    val framebufferUi: FramebufferUi? get() = null
}

data class AapUiHostDetails(
    val pluginPackageName: String,
    val pluginLocalName: String,
    val instanceId: Int
)

data class PluginUiCapabilities(
    val hasUiSupport: Boolean,
    val supportsEmbeddedPresentations: Boolean = hasUiSupport,
    val supportsFloatingPresentations: Boolean = hasUiSupport,
    val supportsMultiplePresentations: Boolean = false
)

sealed interface PluginUiHost {
    data object FloatingWindow : PluginUiHost
    data class NativeEmbedded(val parentHandle: Long) : PluginUiHost
    data class WebEmbedded(val containerId: String) : PluginUiHost
}

enum class PluginUiPresentationRole {
    COMPACT,
    FULL,
    AUXILIARY
}

enum class PluginUiPresentationMode {
    EMBEDDED,
    FLOATING
}

data class PluginUiPresentationRequest(
    val host: PluginUiHost = PluginUiHost.FloatingWindow,
    val role: PluginUiPresentationRole = PluginUiPresentationRole.FULL,
    val resizeHandler: ((UInt, UInt) -> Boolean)? = null
) {
    val mode: PluginUiPresentationMode
        get() = when (host) {
            PluginUiHost.FloatingWindow -> PluginUiPresentationMode.FLOATING
            is PluginUiHost.NativeEmbedded, is PluginUiHost.WebEmbedded -> PluginUiPresentationMode.EMBEDDED
        }
}

interface PluginUiPresentation {
    val host: PluginUiHost
    val role: PluginUiPresentationRole
    val mode: PluginUiPresentationMode
    val isVisible: Boolean
    val canResize: Boolean

    fun show(): Boolean
    fun hide()
    fun close()
    fun setSize(width: UInt, height: UInt): Boolean
    fun getSize(): UiSize?
}

interface PluginHost : AutoCloseable {
    val catalogEntryCount: UInt
    fun getCatalogEntry(index: UInt): CatalogEntry?
    /** Built-in formats and any the application registered. */
    val formatCount: UInt
    fun getFormatName(index: UInt): String
    fun saveCatalog(path: String)
    fun performScanning(rescan: Boolean)
    fun reloadCatalogFromCache()
    fun createInstance(
        sampleRate: UInt,
        bufferSize: UInt,
        mainInputChannels: Int,
        mainOutputChannels: Int,
        offlineMode: Boolean,
        format: String,
        pluginId: String,
        callback: (instanceId: Int, error: String?) -> Unit
    )
    fun deleteInstance(instanceId: Int)
    /**
     * `AudioPluginHostingAPI::recreatePluginInstance`: binds a fresh plug-in to a vacant ID
     * this host issued before (after [deleteInstance]); an occupied ID is rejected. Call it on
     * the control thread. On success [getInstance] returns the new plug-in; a failure leaves
     * the ID vacant. The caller restores state, routing and processing mode. [completed]
     * receives null on success or the error. Pass -1 channels for none, as [createInstance].
     */
    fun recreateInstance(
        instanceId: Int,
        sampleRate: UInt,
        bufferSize: UInt,
        mainInputChannels: Int,
        mainOutputChannels: Int,
        offlineMode: Boolean,
        format: String,
        pluginId: String,
        completed: (error: String?) -> Unit
    )
    fun getInstance(instanceId: Int): PluginInstance?
    fun getInstanceIds(): List<Int>
}

interface PluginNode {
    val instanceId: Int
    val instance: PluginInstance
    fun scheduleEvents(timestamp: Long, events: ByteArray): Boolean
    fun sendAllNotesOff()

    /**
     * `AudioGraphNode::parameterUpdateEvent()`. Returns the listener id (0 if not added).
     * The listener may run on a non-main (even realtime) thread.
     */
    fun addParameterUpdateListener(listener: ParameterUpdateListener): Long
    fun removeParameterUpdateListener(listenerId: Long)

    /** `AudioGraphNode::parameterMetadataRefreshEvent()`. Returns the listener id (0 if not added). */
    fun addParameterMetadataRefreshListener(listener: () -> Unit): Long
    fun removeParameterMetadataRefreshListener(listenerId: Long)

    /**
     * `AudioPluginNode::setEventOutputObserver()`: the UMP words the plug-in emitted in each
     * render, delivered on the audio thread (copy; do not block). `null` clears it.
     *
     * The sequencer engine installs its own observer on every node it hosts, so setting one on
     * an engine-managed node replaces the engine's capture of that plug-in's output. Use it on
     * nodes of a graph you built yourself.
     */
    fun setEventOutputObserver(observer: ((data: UIntArray) -> Unit)?)
}

/**
 * Listener of `AudioGraphNode::ParameterUpdateEvent` (`EventBase<int32_t, double>`).
 * A primitive interface rather than a function type, so that a notification on a
 * realtime thread does not box its arguments.
 */
fun interface ParameterUpdateListener {
    fun onParameterUpdate(parameterIndex: Int, value: Double)
}

interface PluginGraph : AutoCloseable {
    fun appendNode(instanceId: Int, instance: PluginInstance, onDelete: (() -> Unit)? = null): Int
    fun removeNode(instanceId: Int): Boolean
    val pluginCount: UInt
    fun getPluginNode(instanceId: Int): PluginNode?
    /**
     * `AudioGraph::notifyLatencyChanged()` / `notifyTailLengthChanged()`. Call after a plug-in
     * reports a changed latency or tail so the graph refreshes the values it reports.
     */
    fun notifyLatencyChanged()
    fun notifyTailLengthChanged()
    val outputBusCount: UInt
    fun getOutputLatencyInSamples(busIndex: UInt): UInt
    fun getOutputTailLengthInSeconds(busIndex: UInt): Double
    val renderLeadInSamples: UInt
    val mainOutputLatencyInSamples: UInt
    val mainOutputTailLengthInSeconds: Double
}
