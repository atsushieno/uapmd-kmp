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
    /**
     * `GraphOutputProcessingExtension::outputProcessing()`; null when the graph has no such
     * extension. Control thread only.
     */
    fun outputProcessing(): GraphOutputProcessing?
}

/** `uapmd_graph::GraphOutputProcessing`: the fixed audio chain after the editable graph routes. */
data class GraphOutputProcessing(
    /** In signal order. */
    val audioNodeIds: List<String>,
    val implicitAudioPassthrough: Boolean
)

/** Plug-in instance extension ids from uapmd_plugin_hosting, remidy and uapmd::ara. */
object PluginExtensionIds {
    const val FRAMEBUFFER_UI: String = "dev.atsushieno.uapmd.plugin-instance.framebuffer-ui.v1"
    const val STATE_CHANGE: String = "dev.atsushieno.uapmd.plugin-instance.state-change.v1"
    const val AAP_UI_HOST_DETAILS: String = "dev.atsushieno.uapmd.plugin-instance.aap-ui-host-details.v1"
    const val AAP_PLUGIN_INSTANCE: String = "dev.atsushieno.remidy.aap.instance.v1"
    const val ARA_PLUGIN: String = "dev.atsushieno.uapmd.ara.plugin.v1"
    const val ARA_PLUGIN_INSTANCE_HANDLE: String = "dev.atsushieno.uapmd-ara.plugin-instance.handles.v1"
}

/** `uapmd_graph::webaudio_compat` node types. */
object BuiltInNodeTypes {
    const val GAIN: String = "webaudio:GainNode"
    const val ANALYSER: String = "webaudio:AnalyserNode"
    const val CHANNEL_MERGER: String = "webaudio:ChannelMergerNode"
    const val CHANNEL_SPLITTER: String = "webaudio:ChannelSplitterNode"
}

/** `remidy::Sysex7Assembler` constants. */
object Sysex7Assembler {
    const val MAX_MESSAGE_SIZE: Int = 1024
}

/** `AudioPluginScanning::ScanningStrategy` and `remidy::PluginScanning::ScanningStrategyValue` values. */
object ScanningStrategy {
    const val NEVER: Int = 0
    const val MAYBE: Int = 1
    const val ALWAYS: Int = 2
}

/** `AudioPluginUIThreadRequirement` and `remidy::PluginUIThreadRequirement` bit flags (`uint32_t`). */
object UiThreadRequirement {
    const val NOT_REQUIRED: UInt = 0u
    const val FOR_INSTANCE_CONTROL: UInt = 1u
    const val FOR_PARAMETERS: UInt = 2u
    const val FOR_STATE: UInt = 4u
    const val FOR_ALL_NON_AUDIO_OPERATION: UInt = 0xFFFFFFFFu
}

/** `uapmd_graph::TrackOutputRoutingTargetType` values. */
object TrackOutputRoutingTargetType {
    const val DISABLED: Int = 0
    const val MASTER_INPUT_BUS: Int = 1
    const val MAIN_MIX_BUS: Int = 2
}

/** `remidy::PluginBundlePool::RetentionPolicy` values. */
object RetentionPolicy {
    const val RETAIN: Int = 0
    const val UNLOAD_IMMEDIATELY: Int = 1
}

/** `remidy::StatusCode` values. */
object StatusCode {
    const val OK: Int = 0
    const val NOT_IMPLEMENTED: Int = 1
    const val BUNDLE_NOT_FOUND: Int = 2
    const val FAILED_TO_INSTANTIATE: Int = 3
    const val ALREADY_INSTANTIATED: Int = 4
    const val FAILED_TO_CONFIGURE: Int = 5
    const val FAILED_TO_START_PROCESSING: Int = 6
    const val FAILED_TO_STOP_PROCESSING: Int = 7
    const val FAILED_TO_PROCESS: Int = 8
    const val UNSUPPORTED_CHANNEL_LAYOUT_REQUESTED: Int = 9
    const val ALREADY_INVALID_STATE: Int = 10
    const val INVALID_PARAMETER_OPERATION: Int = 11
    const val INSUFFICIENT_MEMORY: Int = 12
}

/** `remidy::Logger::LogLevel` values. */
object LogLevel {
    const val DIAGNOSTIC: Int = 0
    const val INFO: Int = 1
    const val WARNING: Int = 2
    const val ERROR: Int = 3
}

/** `remidy::AudioContentType` values. */
object AudioContentType {
    const val FLOAT32: Int = 0
    const val FLOAT64: Int = 1
}

/** `remidy::PerNoteControllerContextTypes` bit flags. */
object PerNoteControllerContextType {
    const val NONE: Int = 0
    const val PER_CHANNEL: Int = 1
    const val PER_NOTE: Int = 2
    const val PER_GROUP: Int = 4
    const val PER_EXTRA: Int = 8
}

/** `uapmd::ara::AraStatus` values. */
object AraStatus {
    const val OK: Int = 0
    const val UNSUPPORTED_PLUGIN: Int = 1
    const val INVALID_DOCUMENT: Int = 2
    const val INVALID_OBJECT: Int = 3
    const val BACKEND_ERROR: Int = 4
    const val CANCELLED: Int = 5
}

/** `uapmd::ara::AraContentKind` values. */
object AraContentKind {
    const val UNKNOWN: Int = 0
    const val AUDIO_SOURCE_SAMPLES: Int = 1
    const val AUDIO_SOURCE_PEAKS: Int = 2
    const val TEMPO_MAP: Int = 3
    const val TIME_SIGNATURES: Int = 4
    const val CLIP_MARKERS: Int = 5
    const val AUDIO_WARPS: Int = 6
    const val NOTES: Int = 7
    const val CHORDS: Int = 8
    const val KEYS: Int = 9
    const val LYRICS: Int = 10
}

/** `uapmd::ara::AraContentScope` values. */
object AraContentScope {
    const val AUDIO_SOURCE: Int = 0
    const val AUDIO_MODIFICATION: Int = 1
    const val PLAYBACK_REGION: Int = 2
}

/** `uapmd::ara::AraContentGrade` values. */
object AraContentGrade {
    const val INITIAL: Int = 0
    const val DETECTED: Int = 1
    const val ADJUSTED: Int = 2
    const val APPROVED: Int = 3
}

/** `uapmd::ara::AraPluginInstanceHandleKind` values. */
object AraPluginInstanceHandleKind {
    const val VST3_FACTORY: Int = 0
    const val VST3_COMPONENT: Int = 1
    const val VST3_AUDIO_PROCESSOR: Int = 2
    const val VST3_UNKNOWN: Int = 3
    const val CLAP_PLUGIN: Int = 4
    const val AUDIO_UNIT_V2: Int = 5
    const val AUDIO_UNIT_V3: Int = 6
    const val AUDIO_UNIT_V3_BRIDGED_V2: Int = 7
    const val AAP_REMOTE_PLUGIN_INSTANCE: Int = 8
}
