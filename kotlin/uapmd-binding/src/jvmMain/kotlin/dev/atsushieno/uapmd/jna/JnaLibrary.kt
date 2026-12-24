package dev.atsushieno.uapmd.jna

import com.fizzed.jne.JNE
import com.sun.jna.*
import com.sun.jna.Structure.FieldOrder
import com.sun.jna.ptr.*

// ─── Callback interfaces (C function pointer types) ──────────────────────────

interface UmpReceiverCallback : Callback {
    fun invoke(context: Pointer?, ump: Pointer?, sizeInBytes: Long, timestamp: Long)
}

interface CreateInstanceCallback : Callback {
    fun invoke(instanceId: Int, error: String?, userData: Pointer?)
}

interface RequestStateCb : Callback {
    fun invoke(state: Pointer?, stateSize: Long, error: String?, userData: Pointer?)
}

interface JsModuleResolver : Callback {
    /** Returns the module source, or null for "not found". */
    fun invoke(modulePath: String?, userData: Pointer?): String?
}

interface LoadStateCb : Callback {
    fun invoke(error: String?, userData: Pointer?)
}

interface UiResizeHandler : Callback {
    companion object {
        /** Passes its Boolean as a C bool; see [UapmdTypeMapper]. */
        @JvmField val TYPE_MAPPER: TypeMapper = UapmdTypeMapper
    }
    fun invoke(width: Int, height: Int, userData: Pointer?): Boolean
}

interface GraphDeleteCb : Callback {
    fun invoke(userData: Pointer?)
}

interface EventOutputCb : Callback {
    fun invoke(instanceId: Int, data: Pointer?, dataSizeInBytes: Long, userData: Pointer?)
}

interface SelectionChangedCb : Callback {
    fun invoke(context: Long, previous: Pointer?, current: Pointer?, userData: Pointer?)
}

interface SelectionActiveContextChangedCb : Callback {
    fun invoke(previousContext: Long, currentContext: Long, userData: Pointer?)
}

interface SelectionContextRemovedCb : Callback {
    fun invoke(context: Long, userData: Pointer?)
}

interface ParameterUpdateCb : Callback {
    fun invoke(parameterIndex: Int, value: Double, userData: Pointer?)
}

interface ParameterMetadataRefreshCb : Callback {
    fun invoke(userData: Pointer?)
}

interface AddPluginCb : Callback {
    fun invoke(instanceId: Int, trackIndex: Int, error: String?, userData: Pointer?)
}

interface RenderProgressCb : Callback {
    fun invoke(progress: UapmdOfflineRenderProgress?, userData: Pointer?)
}

interface TimelineChangedCb : Callback {
    fun invoke(userData: Pointer?)
}

interface RenderShouldCancelCb : Callback {
    companion object {
        /** Passes its Boolean as a C bool; see [UapmdTypeMapper]. */
        @JvmField val TYPE_MAPPER: TypeMapper = UapmdTypeMapper
    }
    fun invoke(userData: Pointer?): Boolean
}

interface ScanStartedCb : Callback {
    fun invoke(totalBundles: Int, userData: Pointer?)
}

interface BundleScanCb : Callback {
    fun invoke(bundlePath: String?, userData: Pointer?)
}

interface ScanCompletedCb : Callback {
    fun invoke(userData: Pointer?)
}

interface ScanErrorCb : Callback {
    fun invoke(message: String?, userData: Pointer?)
}

interface ScanShouldCancelCb : Callback {
    companion object {
        /** Passes its Boolean as a C bool; see [UapmdTypeMapper]. */
        @JvmField val TYPE_MAPPER: TypeMapper = UapmdTypeMapper
    }
    fun invoke(userData: Pointer?): Boolean
}

interface InstancingCb : Callback {
    fun invoke(error: String?, userData: Pointer?)
}

interface DocumentPickCb : Callback {
    fun invoke(result: UapmdDocumentPickResult.ByValue, userData: Pointer?)
}

interface DocumentPathCb : Callback {
    fun invoke(result: UapmdDocumentIoResult.ByValue, path: String?, userData: Pointer?)
}

interface DocumentWriteCb : Callback {
    fun invoke(result: UapmdDocumentIoResult.ByValue, userData: Pointer?)
}

// ─── Event loop callbacks ─────────────────────────────────────────────────────

interface EventLoopInitializeCb : Callback {
    fun invoke(userData: Pointer?)
}

interface EventLoopIsMainThreadCb : Callback {
    companion object {
        /** Passes its Boolean as a C bool; see [UapmdTypeMapper]. */
        @JvmField val TYPE_MAPPER: TypeMapper = UapmdTypeMapper
    }
    fun invoke(userData: Pointer?): Boolean
}

// The C side passes (task_fn: Pointer, task_ctx: Pointer, user_data: Pointer).
// task_fn is a void(*)(void*) C function pointer; call it via JNA Function.
interface EventLoopEnqueueCb : Callback {
    fun invoke(taskFn: Pointer?, taskCtx: Pointer?, userData: Pointer?)
}

// ─── JNA Structure types ─────────────────────────────────────────────────────

// ── Framebuffer plugin editors ───────────────────────────────────────────────

@FieldOrder("width", "height", "strideBytes", "format", "serial")
open class UapmdFbuiFrameInfo : Structure() {
    @JvmField var width: Int = 0
    @JvmField var height: Int = 0
    @JvmField var strideBytes: Int = 0
    @JvmField var format: Int = 0
    @JvmField var serial: Long = 0
}

@FieldOrder("pointerX", "pointerY", "buttons", "modifiers", "wheel", "horizontalWheel",
            "hasFocus", "visible", "pointerOver")
open class UapmdFbuiInput : Structure(), Structure.ByReference {
    @JvmField var pointerX: Int = 0
    @JvmField var pointerY: Int = 0
    @JvmField var buttons: Int = 0
    @JvmField var modifiers: Int = 0
    @JvmField var wheel: Double = 0.0
    @JvmField var horizontalWheel: Double = 0.0
    // Byte rather than Boolean throughout: JNA lays a Java boolean out as four bytes and
    // C++ bool is one, which does not merely mistranslate the flag -- it moves every
    // field after it, so the struct the plugin reads is not the one that was written.
    @JvmField var hasFocus: Byte = 0
    @JvmField var visible: Byte = 1
    @JvmField var pointerOver: Byte = 0
}

@FieldOrder("modifiers", "character", "key", "pressed")
open class UapmdFbuiKeyEvent : Structure() {
    @JvmField var modifiers: Int = 0
    @JvmField var character: Int = 0
    @JvmField var key: Int = 0
    @JvmField var pressed: Byte = 0
}

@FieldOrder("label", "id", "disabled", "checked", "separator", "childCount")
open class UapmdFbuiMenuItem : Structure {
    // The pointer form is how an array handed over by C is read back.
    constructor() : super()
    constructor(p: Pointer) : super(p)

    @JvmField var label: String? = null
    @JvmField var id: Int = 0
    @JvmField var disabled: Byte = 0
    @JvmField var checked: Byte = 0
    @JvmField var separator: Byte = 0
    @JvmField var childCount: Int = 0
}

interface FbuiMenuCb : Callback {
    fun invoke(request: Pointer?, items: Pointer?, itemCount: Long, x: Int, y: Int, userData: Pointer?)
}

interface FbuiCursorCb : Callback {
    fun invoke(cursor: Int, userData: Pointer?)
}

interface FbuiDroppedFileCb : Callback {
    fun invoke(index: Int, buf: Pointer?, bufSize: Long, userData: Pointer?): Long
}

@FieldOrder("value", "name")
open class UapmdParameterNamedValue : Structure() {
    @JvmField var value: Double = 0.0
    @JvmField var name: String? = null
}

@FieldOrder(
    "index", "stable_id", "name", "path",
    "default_plain_value", "min_plain_value", "max_plain_value",
    "automatable", "hidden", "discrete",
    "named_values_count", "named_values"
)
open class UapmdParameterMetadata : Structure() {
    @JvmField var index: Int = 0
    @JvmField var stable_id: String? = null
    @JvmField var name: String? = null
    @JvmField var path: String? = null
    @JvmField var default_plain_value: Double = 0.0
    @JvmField var min_plain_value: Double = 0.0
    @JvmField var max_plain_value: Double = 0.0
    @JvmField var automatable: Byte = 0   // C99 bool = 1 byte
    @JvmField var hidden: Byte = 0
    @JvmField var discrete: Byte = 0
    @JvmField var named_values_count: Int = 0
    @JvmField var named_values: Pointer? = null  // const uapmd_parameter_named_value_t*
}

@FieldOrder("bank", "index", "stable_id", "name", "path")
open class UapmdPresetMetadata : Structure() {
    @JvmField var bank: Byte = 0
    @JvmField var index: Int = 0
    @JvmField var stable_id: String? = null
    @JvmField var name: String? = null
    @JvmField var path: String? = null
}

@FieldOrder("plugin_package_name", "plugin_local_name", "instance_id")
open class UapmdAapUiHostDetails : Structure() {
    @JvmField var plugin_package_name: String? = null
    @JvmField var plugin_local_name: String? = null
    @JvmField var instance_id: Int = 0
}

@FieldOrder(
    "has_ui_support",
    "supports_embedded_presentations",
    "supports_floating_presentations",
    "supports_multiple_presentations"
)
open class UapmdUiCapabilities : Structure() {
    @JvmField var has_ui_support: Byte = 0
    @JvmField var supports_embedded_presentations: Byte = 0
    @JvmField var supports_floating_presentations: Byte = 0
    @JvmField var supports_multiple_presentations: Byte = 0
}

@FieldOrder("host_kind", "role", "parent_handle", "web_container_id")
open class UapmdUiPresentationRequest : Structure() {
    @JvmField var host_kind: Int = 0
    @JvmField var role: Int = 1
    @JvmField var parent_handle: Pointer? = null
    @JvmField var web_container_id: String? = null
}

@FieldOrder("samples", "legacy_beats")
open class UapmdTimelinePosition : Structure() {
    @JvmField var samples: Long = 0L
    @JvmField var legacy_beats: Double = 0.0

    class ByVal : UapmdTimelinePosition(), Structure.ByValue
}

@FieldOrder(
    "playhead_position", "is_playing", "loop_enabled",
    "loop_start", "loop_end",
    "tempo", "time_signature_numerator", "time_signature_denominator", "sample_rate"
)
open class UapmdTimelineState : Structure() {
    @JvmField var playhead_position: UapmdTimelinePosition = UapmdTimelinePosition()
    @JvmField var is_playing: Byte = 0
    @JvmField var loop_enabled: Byte = 0
    @JvmField var loop_start: UapmdTimelinePosition = UapmdTimelinePosition()
    @JvmField var loop_end: UapmdTimelinePosition = UapmdTimelinePosition()
    @JvmField var tempo: Double = 0.0
    @JvmField var time_signature_numerator: Int = 0
    @JvmField var time_signature_denominator: Int = 0
    @JvmField var sample_rate: Int = 0
}

@FieldOrder("tick_position", "bpm")
open class UapmdMidiTempoChange : Structure {
    constructor() : super()
    constructor(p: Pointer) : super(p) { read() }

    @JvmField var tick_position: Long = 0L
    @JvmField var bpm: Double = 120.0
}

@FieldOrder("tick_position", "numerator", "denominator", "clocks_per_click", "thirty_seconds_per_quarter")
open class UapmdMidiTimeSigChange : Structure {
    constructor() : super()
    constructor(p: Pointer) : super(p) { read() }

    @JvmField var tick_position: Long = 0L
    @JvmField var numerator: Byte = 4
    @JvmField var denominator: Byte = 4
    @JvmField var clocks_per_click: Byte = 24
    @JvmField var thirty_seconds_per_quarter: Byte = 8
}

@FieldOrder(
    "output_path", "start_seconds", "end_seconds", "has_end_seconds",
    "use_content_fallback", "content_bounds_valid",
    "content_start_seconds", "content_end_seconds", "tail_seconds",
    "enable_silence_stop", "silence_duration_seconds", "silence_threshold_db", "output_handle"
)
open class UapmdAppRenderSettings : Structure() {
    @JvmField var output_path: String? = null
    @JvmField var start_seconds: Double = 0.0
    @JvmField var end_seconds: Double = 0.0
    @JvmField var has_end_seconds: Byte = 0
    @JvmField var use_content_fallback: Byte = 0
    @JvmField var content_bounds_valid: Byte = 0
    @JvmField var content_start_seconds: Double = 0.0
    @JvmField var content_end_seconds: Double = 0.0
    @JvmField var tail_seconds: Double = 0.0
    @JvmField var enable_silence_stop: Byte = 0
    @JvmField var silence_duration_seconds: Double = 0.0
    @JvmField var silence_threshold_db: Double = 0.0
    @JvmField var output_handle: UapmdDocumentHandle.ByReference? = null
}

@FieldOrder("running", "completed", "success", "progress", "rendered_seconds", "message", "output_path")
open class UapmdAppRenderStatus : Structure() {
    @JvmField var running: Byte = 0
    @JvmField var completed: Byte = 0
    @JvmField var success: Byte = 0
    @JvmField var progress: Double = 0.0
    @JvmField var rendered_seconds: Double = 0.0
    @JvmField var message: String? = null
    @JvmField var output_path: String? = null

    class ByVal : UapmdAppRenderStatus(), Structure.ByValue
}

@FieldOrder("success", "json", "error")
open class UapmdJsResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var json: String? = null
    @JvmField var error: String? = null

    class ByVal : UapmdJsResult(), Structure.ByValue
}

@FieldOrder("clip_id", "source_node_id", "success", "error")
open class UapmdClipAddResult : Structure() {
    @JvmField var clip_id: Int = 0
    @JvmField var source_node_id: Int = 0
    @JvmField var success: Byte = 0
    @JvmField var error: String? = null

    class ByVal : UapmdClipAddResult(), Structure.ByValue
}

@FieldOrder("success", "error")
open class UapmdProjectResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var error: String? = null

    class ByVal : UapmdProjectResult(), Structure.ByValue
}

@FieldOrder("has_content", "first_sample", "last_sample", "first_seconds", "last_seconds")
open class UapmdContentBounds : Structure() {
    @JvmField var has_content: Byte = 0
    @JvmField var first_sample: Long = 0L
    @JvmField var last_sample: Long = 0L
    @JvmField var first_seconds: Double = 0.0
    @JvmField var last_seconds: Double = 0.0

    class ByVal : UapmdContentBounds(), Structure.ByValue
}

@FieldOrder("start_seconds", "duration_seconds", "velocity", "note", "_pad")
open class UapmdMidiNote : Structure() {
    @JvmField var start_seconds: Double = 0.0
    @JvmField var duration_seconds: Double = 0.0
    @JvmField var velocity: Float = 0f
    @JvmField var note: Byte = 0
    @JvmField var _pad: ByteArray = ByteArray(3)
}

// Maps uapmd_clip_data_t — only the fields needed for UI; pointer fields for markers/warps
// are mapped as Pointer? (they are read-only and owned by ClipManager).
@FieldOrder(
    "clip_id", "reference_id", "position", "duration_samples",
    "source_node_instance_id", "gain", "muted", "name", "filepath",
    "needs_file_save", "clip_type", "tick_resolution", "clip_tempo",
    "nrpn_to_parameter_mapping", "anchor_reference_id", "anchor_origin",
    "anchor_offset", "marker_count", "markers", "audio_warp_count", "audio_warps",
    "source_offset_samples"
)
open class UapmdClipData : Structure() {
    @JvmField var clip_id: Int = 0
    @JvmField var reference_id: String? = null
    @JvmField var position: UapmdTimelinePosition = UapmdTimelinePosition()
    @JvmField var duration_samples: Long = 0L
    @JvmField var source_node_instance_id: Int = 0
    @JvmField var gain: Double = 1.0
    @JvmField var muted: Byte = 0
    @JvmField var name: String? = null
    @JvmField var filepath: String? = null
    @JvmField var needs_file_save: Byte = 0
    @JvmField var clip_type: Int = 0
    @JvmField var tick_resolution: Int = 0
    @JvmField var clip_tempo: Double = 120.0
    @JvmField var nrpn_to_parameter_mapping: Byte = 0
    @JvmField var anchor_reference_id: String? = null
    @JvmField var anchor_origin: Int = 0
    @JvmField var anchor_offset: UapmdTimelinePosition = UapmdTimelinePosition()
    @JvmField var marker_count: Int = 0
    @JvmField var markers: Pointer? = null
    @JvmField var audio_warp_count: Int = 0
    @JvmField var audio_warps: Pointer? = null
    @JvmField var source_offset_samples: Long = 0L
}

@FieldOrder("directions", "id", "name", "sample_rate", "channels")
open class UapmdAudioDeviceInfo : Structure() {
    @JvmField var directions: Int = 0
    @JvmField var id: Int = 0
    @JvmField var name: String? = null
    @JvmField var sample_rate: Int = 0
    @JvmField var channels: Int = 0
}

@FieldOrder(
    "output_path", "start_seconds", "end_seconds",
    "has_end_seconds", "use_content_fallback", "content_bounds_valid",
    "content_start_seconds", "content_end_seconds", "tail_seconds",
    "enable_silence_stop", "silence_duration_seconds", "silence_threshold_db",
    "sample_rate", "buffer_size", "output_channels", "ump_buffer_size"
)
open class UapmdOfflineRenderSettings : Structure() {
    @JvmField var output_path: String? = null
    @JvmField var start_seconds: Double = 0.0
    @JvmField var end_seconds: Double = 0.0
    @JvmField var has_end_seconds: Byte = 0
    @JvmField var use_content_fallback: Byte = 0
    @JvmField var content_bounds_valid: Byte = 0
    @JvmField var content_start_seconds: Double = 0.0
    @JvmField var content_end_seconds: Double = 0.0
    @JvmField var tail_seconds: Double = 0.0
    @JvmField var enable_silence_stop: Byte = 0
    @JvmField var silence_duration_seconds: Double = 0.0
    @JvmField var silence_threshold_db: Double = 0.0
    @JvmField var sample_rate: Int = 0
    @JvmField var buffer_size: Int = 0
    @JvmField var output_channels: Int = 0
    @JvmField var ump_buffer_size: Int = 0
}

@FieldOrder("progress", "rendered_seconds", "total_seconds", "rendered_frames", "total_frames")
open class UapmdOfflineRenderProgress : Structure() {
    @JvmField var progress: Double = 0.0
    @JvmField var rendered_seconds: Double = 0.0
    @JvmField var total_seconds: Double = 0.0
    @JvmField var rendered_frames: Long = 0L
    @JvmField var total_frames: Long = 0L
}

@FieldOrder("start_sample", "frames", "channels", "peak", "rms")
open class UapmdFrozenAudioSummary : Structure() {
    @JvmField var start_sample: Long = 0L
    @JvmField var frames: Long = 0L
    @JvmField var channels: Int = 0
    @JvmField var peak: Float = 0f
    @JvmField var rms: Double = 0.0
}

@FieldOrder("success", "canceled", "rendered_seconds", "error_message", "plugin_processing_restored")
open class UapmdOfflineRenderResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var canceled: Byte = 0
    @JvmField var rendered_seconds: Double = 0.0
    @JvmField var error_message: String? = null
    @JvmField var plugin_processing_restored: Byte = 1

    class ByVal : UapmdOfflineRenderResult(), Structure.ByValue
}

@FieldOrder("num_frames", "num_channels", "sample_rate")
open class UapmdAudioFileProperties : Structure() {
    @JvmField var num_frames: Long = 0L  // uint64_t
    @JvmField var num_channels: Int = 0
    @JvmField var sample_rate: Int = 0
}

@FieldOrder("time_seconds", "tick_position", "bpm")
open class UapmdTempoPoint : Structure() {
    @JvmField var time_seconds: Double = 0.0
    @JvmField var tick_position: Long = 0L
    @JvmField var bpm: Double = 0.0
}

@FieldOrder("time_seconds", "tick_position", "numerator", "denominator")
open class UapmdTimeSignaturePoint : Structure() {
    @JvmField var time_seconds: Double = 0.0
    @JvmField var tick_position: Long = 0L
    @JvmField var numerator: Byte = 4
    @JvmField var denominator: Byte = 4
}

@FieldOrder("id", "format", "plugin_id", "reason")
open class UapmdBlocklistEntry : Structure() {
    @JvmField var id: String? = null
    @JvmField var format: String? = null
    @JvmField var plugin_id: String? = null
    @JvmField var reason: String? = null
}

@FieldOrder("id", "display_name", "mime_type")
open class UapmdDocumentHandle(p: Pointer? = null) : Structure(p) {
    @JvmField var id: String? = null
    @JvmField var display_name: String? = null
    @JvmField var mime_type: String? = null

    class ByValue : UapmdDocumentHandle(), Structure.ByValue
    class ByReference : UapmdDocumentHandle(), Structure.ByReference
}

@FieldOrder("label", "mime_types", "mime_type_count", "extensions", "extension_count")
open class UapmdDocumentFilter : Structure() {
    @JvmField var label: String? = null
    @JvmField var mime_types: Pointer? = null
    @JvmField var mime_type_count: Int = 0
    @JvmField var extensions: Pointer? = null
    @JvmField var extension_count: Int = 0
}

@FieldOrder("success", "handle_count", "handles", "error")
open class UapmdDocumentPickResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var handle_count: Int = 0
    @JvmField var handles: Pointer? = null
    @JvmField var error: String? = null

    class ByValue : UapmdDocumentPickResult(), Structure.ByValue
}

@FieldOrder("success", "error")
open class UapmdDocumentIoResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var error: String? = null

    class ByValue : UapmdDocumentIoResult(), Structure.ByValue
}

@FieldOrder(
    "user_data",
    "slow_scan_started", "bundle_scan_started", "bundle_scan_completed",
    "slow_scan_completed", "error_occurred", "should_cancel"
)
open class UapmdScanObserver : Structure() {
    @JvmField var user_data: Pointer? = null
    @JvmField var slow_scan_started: ScanStartedCb? = null
    @JvmField var bundle_scan_started: BundleScanCb? = null
    @JvmField var bundle_scan_completed: BundleScanCb? = null
    @JvmField var slow_scan_completed: ScanCompletedCb? = null
    @JvmField var error_occurred: ScanErrorCb? = null
    @JvmField var should_cancel: ScanShouldCancelCb? = null
}

// ─── Library interface ───────────────────────────────────────────────────────


// ─── Project history structs ─────────────────────────────────────────────────

@FieldOrder("status", "error")
open class UapmdUndoResult : Structure() {
    @JvmField var status: Int = 0
    @JvmField var error: String? = null

    class ByVal : UapmdUndoResult(), Structure.ByValue
}

@FieldOrder(
    "busy", "compound_open", "gesture_open", "can_undo", "can_redo", "dirty",
    "compound_description", "undo_description", "redo_description",
    "history_size_in_bytes", "maximum_history_size_in_bytes",
    "current_state_id", "saved_state_id"
)
open class UapmdUndoState : Structure() {
    @JvmField var busy: Byte = 0
    @JvmField var compound_open: Byte = 0
    @JvmField var gesture_open: Byte = 0
    @JvmField var can_undo: Byte = 0
    @JvmField var can_redo: Byte = 0
    @JvmField var dirty: Byte = 0
    @JvmField var compound_description: String? = null
    @JvmField var undo_description: String? = null
    @JvmField var redo_description: String? = null
    @JvmField var history_size_in_bytes: Long = 0L
    @JvmField var maximum_history_size_in_bytes: Long = 0L
    @JvmField var current_state_id: Long = 0L
    @JvmField var saved_state_id: Long = 0L
}

@FieldOrder("track_reference_id", "clip_reference_id")
open class UapmdClipAddress : Structure() {
    @JvmField var track_reference_id: String? = null
    @JvmField var clip_reference_id: String? = null

    class ByVal : UapmdClipAddress(), Structure.ByValue
}

@FieldOrder("id_policy", "insertion_index", "include_plugins", "include_plugin_state", "include_clips")
open class UapmdTrackAttachOptions : Structure() {
    @JvmField var id_policy: Int = 1
    @JvmField var insertion_index: Int = -1
    @JvmField var include_plugins: Byte = 1
    @JvmField var include_plugin_state: Byte = 1
    @JvmField var include_clips: Byte = 1

    class ByVal : UapmdTrackAttachOptions(), Structure.ByValue
}

@FieldOrder("type", "reference_id", "offset")
open class UapmdTimeReference : Structure() {
    @JvmField var type: Int = 0
    @JvmField var reference_id: String? = null
    @JvmField var offset: Double = 0.0

    class ByVal : UapmdTimeReference(), Structure.ByValue
}

@FieldOrder("marker_id", "clip_position_offset", "reference_type", "reference_clip_id", "reference_marker_id", "name")
open class UapmdClipMarker : Structure {
    constructor() : super()
    /** Reads one element of a C array in place. */
    constructor(p: Pointer) : super(p) { read() }

    @JvmField var marker_id: String? = null
    @JvmField var clip_position_offset: Double = 0.0
    @JvmField var reference_type: Int = 0
    @JvmField var reference_clip_id: String? = null
    @JvmField var reference_marker_id: String? = null
    @JvmField var name: String? = null
}

@FieldOrder("clip_position_offset", "speed_ratio", "reference_type", "reference_clip_id", "reference_marker_id")
open class UapmdAudioWarpPoint : Structure {
    constructor() : super()
    constructor(p: Pointer) : super(p) { read() }

    @JvmField var clip_position_offset: Double = 0.0
    @JvmField var speed_ratio: Double = 1.0
    @JvmField var reference_type: Int = 0
    @JvmField var reference_clip_id: String? = null
    @JvmField var reference_marker_id: String? = null
}

@FieldOrder("node_id", "plugin_id", "format", "display_name", "group_index", "state_size", "state")
open class UapmdTrackPluginFragment : Structure() {
    @JvmField var node_id: String? = null
    @JvmField var plugin_id: String? = null
    @JvmField var format: String? = null
    @JvmField var display_name: String? = null
    @JvmField var group_index: Int = -1
    @JvmField var state_size: Int = 0
    @JvmField var state: Pointer? = null
}

@FieldOrder("package_id", "addin_id", "name", "path", "library_path", "built_in", "state", "message")
open class UapmdAddinInfo : Structure() {
    @JvmField var package_id: String? = null
    @JvmField var addin_id: String? = null
    @JvmField var name: String? = null
    @JvmField var path: String? = null
    @JvmField var library_path: String? = null
    @JvmField var built_in: Byte = 0
    @JvmField var state: Int = 0
    @JvmField var message: String? = null
}

// ─── Project history callbacks ───────────────────────────────────────────────

interface UndoCompletionCb : Callback {
    fun invoke(result: UapmdUndoResult.ByVal, userData: Pointer?)
}

interface TrackMutationCb : Callback {
    fun invoke(trackIndex: Int, error: String?, userData: Pointer?)
}

@FieldOrder("api_name", "device_name", "manufacturer", "version", "state_file")
open class UapmdPluginInstanceConfig : Structure() {
    @JvmField var api_name: String? = null
    @JvmField var device_name: String? = null
    @JvmField var manufacturer: String? = null
    @JvmField var version: String? = null
    @JvmField var state_file: String? = null
}

@FieldOrder("instance_id", "plugin_name", "error")
open class UapmdPluginInstanceResult : Structure() {
    @JvmField var instance_id: Int = 0
    @JvmField var plugin_name: String? = null
    @JvmField var error: String? = null

    class ByVal : UapmdPluginInstanceResult(), Structure.ByValue
}

@FieldOrder("success", "error")
open class UapmdAppProjectResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var error: String? = null

    class ByVal : UapmdAppProjectResult(), Structure.ByValue
}

@FieldOrder("tick", "word_count", "words")
open class UapmdUmpEvent : Structure {
    constructor() : super()
    /** Reads one element of a C array in place; Structure.useMemory is protected. */
    constructor(p: Pointer) : super(p) { read() }

    @JvmField var tick: Long = 0
    @JvmField var word_count: Int = 0
    @JvmField var words: Pointer? = null
}

@FieldOrder("success", "error", "event_count", "events", "tick_resolution", "clip_tempo")
open class UapmdUmpEventsResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var error: String? = null
    @JvmField var event_count: Int = 0
    @JvmField var events: Pointer? = null
    @JvmField var tick_resolution: Int = 0
    @JvmField var clip_tempo: Double = 0.0

    class ByVal : UapmdUmpEventsResult(), Structure.ByValue
}

@FieldOrder("type", "node_id", "instance_id", "bus_index")
open class UapmdGraphEndpoint : Structure {
    constructor() : super()
    constructor(p: Pointer) : super(p) { read() }
    @JvmField var type: Int = 0
    @JvmField var node_id: String? = null
    @JvmField var instance_id: Int = 0
    @JvmField var bus_index: Int = 0
}

/* Each struct carries its own @FieldOrder — an annotation applies to the class
 * that immediately follows it, so a struct inserted in between silently steals
 * the previous one's field names and JNA then rejects it at runtime. */
@FieldOrder("running", "processed_bundles", "total_bundles", "current_bundle")
open class UapmdSlowScanProgress : Structure() {
    @JvmField var running: Byte = 0
    @JvmField var processed_bundles: Int = 0
    @JvmField var total_bundles: Int = 0
    @JvmField var current_bundle: String? = null

    class ByVal : UapmdSlowScanProgress(), Structure.ByValue
}

@FieldOrder("name", "role", "enabled", "channel_layout_name", "channel_count")
open class UapmdGraphAudioBus : Structure {
    constructor() : super()
    constructor(p: Pointer) : super(p) { read() }
    @JvmField var name: String? = null
    @JvmField var role: Int = 0
    @JvmField var enabled: Byte = 0
    @JvmField var channel_layout_name: String? = null
    @JvmField var channel_count: Int = 0
}

@FieldOrder(
    "node_id", "node_type", "display_name", "instance_id", "bypassed",
    "latency_in_samples", "tail_length_in_seconds", "has_audio_buses",
    "has_event_inputs", "has_event_outputs", "audio_bus_offset",
    "audio_input_bus_count", "audio_output_bus_count",
    "main_input_bus_index", "main_output_bus_index"
)
open class UapmdGraphNode : Structure {
    constructor() : super()
    constructor(p: Pointer) : super(p) { read() }
    @JvmField var node_id: String? = null
    @JvmField var node_type: String? = null
    @JvmField var display_name: String? = null
    @JvmField var instance_id: Int = 0
    @JvmField var bypassed: Byte = 0
    @JvmField var latency_in_samples: Int = 0
    @JvmField var tail_length_in_seconds: Double = 0.0
    @JvmField var has_audio_buses: Byte = 0
    @JvmField var has_event_inputs: Byte = 0
    @JvmField var has_event_outputs: Byte = 0
    @JvmField var audio_bus_offset: Int = 0
    @JvmField var audio_input_bus_count: Int = 0
    @JvmField var audio_output_bus_count: Int = 0
    @JvmField var main_input_bus_index: Int = 0
    @JvmField var main_output_bus_index: Int = 0
}

@FieldOrder("audio_node_id_count", "audio_node_ids", "implicit_audio_passthrough")
open class UapmdGraphOutputProcessing : Structure() {
    @JvmField var audio_node_id_count: Int = 0
    @JvmField var audio_node_ids: Pointer? = null
    @JvmField var implicit_audio_passthrough: Byte = 0
}

@FieldOrder(
    "success", "error", "count", "nodes", "audio_bus_count", "audio_buses",
    "graph_audio_input_bus_count", "graph_audio_output_bus_count",
    "graph_event_input_bus_count", "graph_event_output_bus_count"
)
open class UapmdGraphNodesResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var error: String? = null
    @JvmField var count: Int = 0
    @JvmField var nodes: Pointer? = null
    @JvmField var audio_bus_count: Int = 0
    @JvmField var audio_buses: Pointer? = null
    @JvmField var graph_audio_input_bus_count: Int = 0
    @JvmField var graph_audio_output_bus_count: Int = 0
    @JvmField var graph_event_input_bus_count: Int = 0
    @JvmField var graph_event_output_bus_count: Int = 0

    class ByVal : UapmdGraphNodesResult(), Structure.ByValue
}

@FieldOrder("id", "bus_type", "source", "target")
open class UapmdGraphConnection : Structure {
    constructor() : super()
    constructor(p: Pointer) : super(p) { read() }
    @JvmField var id: Long = 0
    @JvmField var bus_type: Int = 0
    @JvmField var source: UapmdGraphEndpoint = UapmdGraphEndpoint()
    @JvmField var target: UapmdGraphEndpoint = UapmdGraphEndpoint()
}

@FieldOrder("success", "error", "count", "connections")
open class UapmdGraphConnectionsResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var error: String? = null
    @JvmField var count: Int = 0
    @JvmField var connections: Pointer? = null

    class ByVal : UapmdGraphConnectionsResult(), Structure.ByValue
}

@FieldOrder("success", "error", "marker_count", "markers", "audio_warp_count", "audio_warps")
open class UapmdClipAudioEventsResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var error: String? = null
    @JvmField var marker_count: Int = 0
    @JvmField var markers: Pointer? = null
    @JvmField var audio_warp_count: Int = 0
    @JvmField var audio_warps: Pointer? = null

    class ByVal : UapmdClipAudioEventsResult(), Structure.ByValue
}

@FieldOrder(
    "implementation_id", "playback_compensation_mode", "input_monitoring_policy",
    "monitored_track_indexes", "monitored_track_count",
    "record_armed_track_indexes", "record_armed_track_count",
    "implementation_properties", "property_count"
)
open class UapmdLatencyCompensationSettings : Structure() {
    @JvmField var implementation_id: String? = null
    @JvmField var playback_compensation_mode: Int = 0
    @JvmField var input_monitoring_policy: Int = 0
    @JvmField var monitored_track_indexes: Pointer? = null
    @JvmField var monitored_track_count: Int = 0
    @JvmField var record_armed_track_indexes: Pointer? = null
    @JvmField var record_armed_track_count: Int = 0
    /** Flat key, value, key, value... array; property_count counts pairs. */
    @JvmField var implementation_properties: Pointer? = null
    @JvmField var property_count: Int = 0
}

@FieldOrder("start_beat", "end_beat", "numerator", "denominator")
open class UapmdEffectiveSignature : Structure() {
    @JvmField var start_beat: Double = 0.0
    @JvmField var end_beat: Double = 0.0
    @JvmField var numerator: Int = 0
    @JvmField var denominator: Int = 0
}

@FieldOrder("id", "title", "order", "enabled")
open class UapmdAddinCommandInfo : Structure() {
    @JvmField var id: String? = null
    @JvmField var title: String? = null
    @JvmField var order: Int = 0
    @JvmField var enabled: Byte = 0
}

@FieldOrder("track_index", "clip_id", "midi_clip", "master_track")
open class UapmdClipCommandTarget : Structure() {
    @JvmField var track_index: Int = 0
    @JvmField var clip_id: Int = 0
    @JvmField var midi_clip: Byte = 0
    @JvmField var master_track: Byte = 0

    class ByVal : UapmdClipCommandTarget(), Structure.ByValue
}

@FieldOrder("id", "name")
open class UapmdClipEditorInfo : Structure() {
    @JvmField var id: String? = null
    @JvmField var name: String? = null
}

@FieldOrder("id", "name", "model_file_label", "model_file_extension_count")
open class UapmdStemSeparatorInfo : Structure() {
    @JvmField var id: String? = null
    @JvmField var name: String? = null
    @JvmField var model_file_label: String? = null
    @JvmField var model_file_extension_count: Int = 0
}

@FieldOrder("stem_name", "filepath", "clip_display_name")
open class UapmdAudioStemImport : Structure {
    constructor() : super()
    constructor(p: Pointer) : super(p) { read() }
    @JvmField var stem_name: String? = null
    @JvmField var filepath: String? = null
    @JvmField var clip_display_name: String? = null
}

@FieldOrder("success", "canceled", "error", "warning_count", "warnings", "stem_count", "stems")
open class UapmdAudioImportResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var canceled: Byte = 0
    @JvmField var error: String? = null
    @JvmField var warning_count: Int = 0
    @JvmField var warnings: Pointer? = null
    @JvmField var stem_count: Int = 0
    @JvmField var stems: Pointer? = null

    class ByVal : UapmdAudioImportResult(), Structure.ByValue
}

/** Return false to cancel the import. Called from the worker thread. */
interface ImportProgressCb : Callback {
    companion object {
        /** Passes its Boolean as a C bool; see [UapmdTypeMapper]. */
        @JvmField val TYPE_MAPPER: TypeMapper = UapmdTypeMapper
    }
    fun invoke(progress: Float, message: String?, userData: Pointer?): Boolean
}

@FieldOrder(
    "start_seconds", "duration_seconds", "velocity", "note", "channel", "deleted",
    "edit_id", "ump_group", "release_velocity", "attribute_type", "attribute_value",
    "automation_event_count"
)
open class UapmdPianoRollNote : Structure() {
    @JvmField var start_seconds: Double = 0.0
    @JvmField var duration_seconds: Double = 0.0
    @JvmField var velocity: Float = 0f
    @JvmField var note: Byte = 0
    @JvmField var channel: Byte = 0
    @JvmField var deleted: Byte = 0
    @JvmField var edit_id: Long = 0
    @JvmField var ump_group: Byte = 0
    @JvmField var release_velocity: Short = 0
    @JvmField var attribute_type: Byte = 0
    @JvmField var attribute_value: Short = 0
    @JvmField var automation_event_count: Int = 0
}

@FieldOrder("instance_id", "success", "error", "filepath")
open class UapmdPluginStateResult : Structure() {
    @JvmField var instance_id: Int = 0
    @JvmField var success: Byte = 0
    @JvmField var error: String? = null
    @JvmField var filepath: String? = null

    class ByVal : UapmdPluginStateResult(), Structure.ByValue
}

interface PluginStateCb : Callback {
    fun invoke(result: UapmdPluginStateResult.ByVal, userData: Pointer?)
}

@FieldOrder("id", "display_name")
open class UapmdMidiPortInfo : Structure() {
    @JvmField var id: String? = null
    @JvmField var display_name: String? = null
}

@FieldOrder("port_id", "track_id")
open class UapmdMidiPortTrackConnection : Structure() {
    @JvmField var port_id: String? = null
    @JvmField var track_id: String? = null
}

@FieldOrder("has_content", "start_seconds", "end_seconds", "duration_seconds")
open class UapmdTimelineContentBounds : Structure() {
    @JvmField var has_content: Byte = 0
    @JvmField var start_seconds: Double = 0.0
    @JvmField var end_seconds: Double = 0.0
    @JvmField var duration_seconds: Double = 0.0

    class ByVal : UapmdTimelineContentBounds(), Structure.ByValue
}

@FieldOrder("id", "label", "api_name", "status_message", "running", "instantiating", "has_error")
open class UapmdDeviceEntry : Structure() {
    @JvmField var id: Int = 0
    @JvmField var label: String? = null
    @JvmField var api_name: String? = null
    @JvmField var status_message: String? = null
    @JvmField var running: Byte = 0
    @JvmField var instantiating: Byte = 0
    @JvmField var has_error: Byte = 0
}

@FieldOrder("track_index", "clip_id")
open class UapmdTimelineClipTarget : Structure {
    constructor() : super()
    constructor(p: Pointer) : super(p) { read() }
    @JvmField var track_index: Int = 0
    @JvmField var clip_id: Int = 0
}

@FieldOrder("success", "error")
open class UapmdOpResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var error: String? = null

    class ByVal : UapmdOpResult(), Structure.ByValue
}

interface ProjectSaveCb : Callback {
    fun invoke(result: UapmdAppProjectResult.ByVal, userData: Pointer?)
}

interface InstanceCreatedCb : Callback {
    fun invoke(result: UapmdPluginInstanceResult.ByVal, userData: Pointer?)
}

interface TrackClearCb : Callback {
    fun invoke(error: String?, userData: Pointer?)
}

interface HistoryMutationCb : Callback {
    fun invoke(error: String?, userData: Pointer?)
}

/** Error-only completions: NULL on success. */
interface ErrorOnlyCb : Callback {
    fun invoke(error: String?, userData: Pointer?)
}

interface InstanceIdCb : Callback {
    fun invoke(instanceId: Int, userData: Pointer?)
}

interface VoidUserDataCb : Callback {
    fun invoke(userData: Pointer?)
}

interface ProjectLoadCb : Callback {
    companion object {
        /** Passes its Boolean as a C bool; see [UapmdTypeMapper]. */
        @JvmField val TYPE_MAPPER: TypeMapper = UapmdTypeMapper
    }
    fun invoke(success: Boolean, error: String?, userData: Pointer?)
}

interface RecoveryAudioPathCb : Callback {
    fun invoke(source: String?, result: Pointer?, userData: Pointer?)
}

interface ProjectDocumentEventCb : Callback {
    fun invoke(event: UapmdProjectDocumentEvent?, userData: Pointer?)
}

@FieldOrder("key", "type", "bool_value", "int64_value", "double_value", "string_value",
    "string_list_count", "string_list_value")
open class UapmdProjectDocumentEventDetail @JvmOverloads constructor(p: Pointer? = null) : Structure(p) {
    @JvmField var key: String? = null
    @JvmField var type: Int = 0
    @JvmField var bool_value: Byte = 0
    @JvmField var int64_value: Long = 0L
    @JvmField var double_value: Double = 0.0
    @JvmField var string_value: String? = null
    @JvmField var string_list_count: Int = 0
    @JvmField var string_list_value: Pointer? = null
    init { if (p != null) read() }
}

@FieldOrder("kind", "type", "revision", "previous_revision", "full_resync_recommended",
    "project_id", "track_id", "clip_id", "audio_source_id",
    "has_track_index", "track_index", "has_clip_numeric_id", "clip_numeric_id",
    "detail_count", "details")
open class UapmdProjectDocumentEvent @JvmOverloads constructor(p: Pointer? = null) : Structure(p) {
    @JvmField var kind: Int = 0
    @JvmField var type: String? = null
    @JvmField var revision: Long = 0L
    @JvmField var previous_revision: Long = 0L
    @JvmField var full_resync_recommended: Byte = 0
    @JvmField var project_id: String? = null
    @JvmField var track_id: String? = null
    @JvmField var clip_id: String? = null
    @JvmField var audio_source_id: String? = null
    @JvmField var has_track_index: Byte = 0
    @JvmField var track_index: Int = 0
    @JvmField var has_clip_numeric_id: Byte = 0
    @JvmField var clip_numeric_id: Int = 0
    @JvmField var detail_count: Int = 0
    @JvmField var details: Pointer? = null
    init { if (p != null) read() }
}

interface TrackFragmentCb : Callback {
    fun invoke(fragment: Pointer?, error: String?, userData: Pointer?)
}

// ─── uapmd f5d490d: virtual MIDI devices addin, audio workers, Augene2 ─────────

interface ShowVirtualMidiDevicesCb : Callback {
    fun invoke(userData: Pointer?)
}

@FieldOrder("path", "external_path", "compile")
open class UapmdAugene2Source : Structure() {
    @JvmField var path: String? = null
    @JvmField var external_path: String? = null
    @JvmField var compile: Byte = 0
}

@FieldOrder("key", "track_index")
open class UapmdAugene2TrackMapping : Structure() {
    @JvmField var key: String? = null
    @JvmField var track_index: Int = -1
}

// ─── JSFX and document provider folders ──────────────────────────────────────

@FieldOrder("success", "files_written", "destination", "error")
open class UapmdJsfxImportResult : Structure() {
    @JvmField var success: Byte = 0
    @JvmField var files_written: Int = 0
    @JvmField var destination: String? = null
    @JvmField var error: String? = null
}

@FieldOrder("token", "name")
open class UapmdJsfxRegisteredFolder : Structure() {
    @JvmField var token: String? = null
    @JvmField var name: String? = null
}

@FieldOrder("success", "path", "document_count", "documents", "token", "display_name", "error")
open class UapmdFolderPickResult(p: Pointer? = null) : Structure(p) {
    @JvmField var success: Byte = 0
    @JvmField var path: String? = null
    @JvmField var document_count: Int = 0
    @JvmField var documents: Pointer? = null
    @JvmField var token: String? = null
    @JvmField var display_name: String? = null
    @JvmField var error: String? = null
}

interface FolderPickCb : Callback {
    fun invoke(result: Pointer?, userData: Pointer?)
}

interface DocumentReadCb : Callback {
    fun invoke(result: UapmdDocumentIoResult.ByValue, data: Pointer?, dataSize: Long, userData: Pointer?)
}

interface CatalogRefreshCb : Callback {
    fun invoke(error: String?, userData: Pointer?)
}

interface JsfxFolderSyncCb : Callback {
    fun invoke(filesWritten: Int, error: String?, userData: Pointer?)
}

/**
 * Maps Kotlin `Boolean` to a one-byte C `bool` of 0 or 1.
 *
 * JNA's default passes a Boolean as an `int` whose `true` is -1. A C `bool` parameter then holds
 * the byte 0xFF, which is not a valid bool: storing it (AppModel::setAudioEngineEnabled keeps it
 * in an atomic<bool>) and reading it back is undefined behaviour, and after a plug-in reload the
 * engine read back as off while its device ran. Results and callback returns had the same
 * problem in the other direction. Callbacks outside [UapmdLibrary] carry a `TYPE_MAPPER` field so
 * JNA applies this to them too.
 */
object UapmdTypeMapper : DefaultTypeMapper() {
    init {
        val boolAsByte = object : TypeConverter {
            override fun nativeType(): Class<*> = java.lang.Byte::class.java
            override fun toNative(value: Any?, context: ToNativeContext?): Any =
                if (value == true) 1.toByte() else 0.toByte()
            override fun fromNative(nativeValue: Any?, context: FromNativeContext?): Any =
                (nativeValue as Byte).toInt() != 0
        }
        addTypeConverter(java.lang.Boolean::class.java, boolAsByte)
        addTypeConverter(java.lang.Boolean.TYPE, boolAsByte)
    }
}

interface UapmdLibrary : Library {

    companion object {
        const val LIB_NAME = "uapmd-c-api"

        val INSTANCE: UapmdLibrary by lazy {
            JNE.loadLibrary(LIB_NAME)
            @Suppress("UNCHECKED_CAST")
            Native.load(LIB_NAME, UapmdLibrary::class.java,
                mapOf(Library.OPTION_TYPE_MAPPER to UapmdTypeMapper)) as UapmdLibrary
        }
    }

    // ── Timeline position helpers ────────────────────────────────────────────

    fun uapmd_position_from_samples(samples: Long, sampleRate: Int, tempo: Double): UapmdTimelinePosition.ByVal
    fun uapmd_position_from_beats(beats: Double, sampleRate: Int, tempo: Double): UapmdTimelinePosition.ByVal
    fun uapmd_position_from_seconds(seconds: Double, sampleRate: Int, tempo: Double): UapmdTimelinePosition.ByVal
    fun uapmd_position_to_seconds(pos: UapmdTimelinePosition.ByVal, sampleRate: Int): Double

    // ── AudioFileReader ──────────────────────────────────────────────────────

    interface MidiTracksImportCb : com.sun.jna.Callback {
        fun invoke(success: Boolean, error: String?, importedTrackCount: Int, userData: Pointer?)
    }
    fun uapmd_app_import_midi_tracks_from_file(app: Pointer, filepath: String, userData: Pointer?, cb: MidiTracksImportCb)
    fun uapmd_engine_track_freeze_policy(engine: Pointer, trackIndex: Int): Int
    fun uapmd_engine_track_freeze_state(engine: Pointer, trackIndex: Int): Int
    fun uapmd_engine_track_freeze_render_progress(engine: Pointer, trackIndex: Int,
                                                  outProgress: UapmdOfflineRenderProgress): Boolean
    fun uapmd_engine_is_track_busy(engine: Pointer, trackIndex: Int): Boolean
    fun uapmd_engine_track_freeze_error_message(engine: Pointer, trackIndex: Int, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_engine_track_frozen_audio_summary(engine: Pointer, trackIndex: Int,
                                                outSummary: UapmdFrozenAudioSummary): Boolean
    fun uapmd_tt_channel_count(tt: Pointer): Int
    fun uapmd_tt_properties_has_color(tt: Pointer): Boolean
    fun uapmd_tt_properties_color(tt: Pointer): Int
    fun uapmd_tt_properties_path(tt: Pointer, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_tt_properties_order(tt: Pointer): Double
    fun uapmd_tt_set_properties(tt: Pointer, hasColor: Boolean, color: Int, path: String?, order: Double): Boolean
    fun uapmd_audio_file_reader_create(filepath: String): Pointer?
    fun uapmd_audio_file_reader_create_silent(numFrames: Long, numChannels: Int, sampleRate: Int): Pointer?
    fun uapmd_audio_file_reader_destroy(reader: Pointer?)
    fun uapmd_audio_file_reader_get_properties(reader: Pointer?, out: UapmdAudioFileProperties): Boolean
    fun uapmd_audio_file_reader_read_frames(
        reader: Pointer?,
        startFrame: Long,
        framesToRead: Long,
        dest: Array<Pointer?>,
        numChannels: Int
    )

    // ── DocumentProvider ────────────────────────────────────────────────────

    fun uapmd_document_provider_create(): Pointer?
    fun uapmd_document_provider_destroy(provider: Pointer?)
    fun uapmd_document_provider_pick_open(
        provider: Pointer?,
        filters: Array<UapmdDocumentFilter>?,
        filterCount: Int,
        allowMultiple: Boolean,
        userData: Pointer?,
        callback: DocumentPickCb?
    )
    fun uapmd_document_provider_pick_save(
        provider: Pointer?,
        defaultName: String,
        filters: Array<UapmdDocumentFilter>?,
        filterCount: Int,
        userData: Pointer?,
        callback: DocumentPickCb?
    )
    fun uapmd_document_provider_resolve_to_path(
        provider: Pointer?,
        handle: UapmdDocumentHandle.ByValue,
        userData: Pointer?,
        callback: DocumentPathCb?
    )
    fun uapmd_document_provider_tick(provider: Pointer?)
    fun uapmd_prepare_project_load(filePath: String): Pointer?
    fun uapmd_prepared_project_success(prepared: Pointer?): Boolean
    fun uapmd_prepared_project_path(prepared: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_prepared_project_error(prepared: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_prepared_project_destroy(prepared: Pointer?)

    // ── PluginInstance ───────────────────────────────────────────────────────

    fun uapmd_instance_display_name(inst: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_instance_format_name(inst: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_instance_plugin_id(inst: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_instance_get_aap_ui_host_details(inst: Pointer?, out: UapmdAapUiHostDetails): Boolean

    fun uapmd_instance_has_framebuffer_ui(inst: Pointer?): Boolean
    fun uapmd_instance_fbui_preferred_size(inst: Pointer?, outWidth: IntByReference, outHeight: IntByReference): Boolean
    fun uapmd_instance_fbui_set_surface_size(inst: Pointer?, width: Int, height: Int, scaleFactor: Double)
    fun uapmd_instance_fbui_frame_info(inst: Pointer?, outInfo: UapmdFbuiFrameInfo): Boolean
    fun uapmd_instance_fbui_copy_frame(inst: Pointer?, dst: ByteArray?, dstCapacityBytes: Long,
                                       dstStrideBytes: Int, outInfo: UapmdFbuiFrameInfo): Boolean
    fun uapmd_instance_fbui_deliver_input(inst: Pointer?, input: UapmdFbuiInput,
                                          keys: Pointer?, keyCount: Long)
    // Byte, not Boolean: JNA marshals a Java boolean as a 4-byte int, and this takes a
    // C++ bool, which is one byte.
    fun uapmd_instance_fbui_set_displayed(inst: Pointer?, displayed: Byte)
    fun uapmd_instance_fbui_set_host(inst: Pointer?, menuCallback: FbuiMenuCb?,
                                     cursorCallback: FbuiCursorCb?,
                                     droppedFileCallback: FbuiDroppedFileCb?,
                                     userData: Pointer?)
    fun uapmd_instance_fbui_complete_menu(request: Pointer?, chosenItem: Int)

    fun uapmd_instance_get_bypassed(inst: Pointer?): Boolean
    fun uapmd_instance_set_bypassed(inst: Pointer?, value: Boolean)

    fun uapmd_instance_start_processing(inst: Pointer?): Int
    fun uapmd_instance_stop_processing(inst: Pointer?): Int
    fun uapmd_instance_get_audio_processing_mode(inst: Pointer?): Int
    fun uapmd_instance_set_audio_processing_mode(inst: Pointer?, mode: Int)

    fun uapmd_instance_latency_in_samples(inst: Pointer?): Int
    fun uapmd_instance_tail_length_in_seconds(inst: Pointer?): Double
    fun uapmd_instance_requires_realtime_processing(inst: Pointer?): Byte
    fun uapmd_instance_requires_replacing_process(inst: Pointer?): Boolean

    fun uapmd_instance_parameter_count(inst: Pointer?): Int
    fun uapmd_instance_get_parameter_metadata(inst: Pointer?, listIndex: Int, out: UapmdParameterMetadata): Boolean
    fun uapmd_instance_get_parameter_value(inst: Pointer?, index: Int): Double
    fun uapmd_instance_set_parameter_value(inst: Pointer?, index: Int, value: Double)
    fun uapmd_instance_get_parameter_value_string(inst: Pointer?, index: Int, value: Double, buf: ByteArray?, bufSize: Long): Long

    fun uapmd_instance_set_per_note_controller_value(inst: Pointer?, note: Byte, index: Byte, value: Double)
    fun uapmd_instance_get_per_note_controller_value_string(inst: Pointer?, note: Byte, index: Byte, value: Double, buf: ByteArray?, bufSize: Long): Long

    fun uapmd_instance_preset_count(inst: Pointer?): Int
    fun uapmd_instance_get_preset_metadata(inst: Pointer?, listIndex: Int, out: UapmdPresetMetadata): Boolean
    fun uapmd_instance_load_preset(inst: Pointer?, presetIndex: Int)

    fun uapmd_instance_save_state_sync(inst: Pointer?, buf: Pointer?, bufSize: Long): Long
    fun uapmd_instance_load_state_sync(inst: Pointer?, data: ByteArray, dataSize: Long)

    fun uapmd_instance_request_state(
        inst: Pointer?,
        ctx: Int,
        includeUiState: Boolean,
        userData: Pointer?,
        callback: RequestStateCb?
    )
    fun uapmd_instance_load_state(
        inst: Pointer?,
        state: ByteArray,
        stateSize: Long,
        ctx: Int,
        includeUiState: Boolean,
        userData: Pointer?,
        callback: LoadStateCb?
    )

    fun uapmd_instance_has_ui_support(inst: Pointer?): Boolean
    fun uapmd_instance_get_ui_capabilities(inst: Pointer?, out: UapmdUiCapabilities)
    fun uapmd_instance_create_ui_presentation(
        inst: Pointer?,
        request: UapmdUiPresentationRequest,
        resizeUserData: Pointer?,
        resizeHandler: UiResizeHandler?
    ): Pointer?
    fun uapmd_internal_ui_presentation_bind_instance_owner(
        presentation: Pointer?,
        host: Pointer?,
        instanceId: Int
    )
    /**
     * Runs [taskFn] on the main thread's run loop, not on the main dispatch
     * queue. See `perform_on_main_run_loop` in `c-api/src/uapmd-c-api.cpp` for
     * why the difference decides whether AUv3 instantiation can complete.
     */
    fun uapmd_internal_enqueue_on_main_thread(taskFn: Pointer?, taskCtx: Pointer?)
    fun uapmd_internal_preserve_jvm_signal_handlers()
    fun uapmd_instance_create_ui(
        inst: Pointer?,
        isFloating: Boolean,
        parentHandle: Pointer?,
        resizeUserData: Pointer?,
        resizeHandler: UiResizeHandler?
    ): Boolean
    fun uapmd_instance_destroy_ui(inst: Pointer?)
    fun uapmd_instance_show_ui(inst: Pointer?): Boolean
    fun uapmd_instance_hide_ui(inst: Pointer?)
    fun uapmd_instance_is_ui_visible(inst: Pointer?): Boolean
    fun uapmd_instance_set_ui_size(inst: Pointer?, width: Int, height: Int): Boolean
    fun uapmd_instance_get_ui_size(inst: Pointer?, width: IntByReference, height: IntByReference): Boolean
    fun uapmd_instance_can_ui_resize(inst: Pointer?): Boolean
    fun uapmd_ui_presentation_destroy(presentation: Pointer?)
    fun uapmd_ui_presentation_show(presentation: Pointer?): Boolean
    fun uapmd_ui_presentation_hide(presentation: Pointer?)
    fun uapmd_ui_presentation_is_visible(presentation: Pointer?): Boolean
    fun uapmd_ui_presentation_set_size(presentation: Pointer?, width: Int, height: Int): Boolean
    fun uapmd_ui_presentation_get_size(presentation: Pointer?, width: IntByReference, height: IntByReference): Boolean
    fun uapmd_ui_presentation_can_resize(presentation: Pointer?): Boolean

    // ── PluginHost ───────────────────────────────────────────────────────────

    fun uapmd_plugin_host_create(): Pointer?
    fun uapmd_plugin_host_destroy(host: Pointer?)

    fun uapmd_plugin_host_catalog_entry_count(host: Pointer?): Int
    fun uapmd_plugin_host_get_catalog_entry(
        host: Pointer?, index: Int,
        formatBuf: ByteArray, formatBufSize: Long,
        pluginIdBuf: ByteArray, pluginIdBufSize: Long,
        displayNameBuf: ByteArray, displayNameBufSize: Long,
        vendorBuf: ByteArray, vendorBufSize: Long,
        productUrlBuf: ByteArray, productUrlBufSize: Long,
        bundlePathBuf: ByteArray, bundlePathBufSize: Long
    ): Boolean
    fun uapmd_plugin_host_format_count(host: Pointer?): Int
    fun uapmd_plugin_host_get_format_name(host: Pointer?, index: Int, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_plugin_host_save_catalog(host: Pointer?, path: String)
    fun uapmd_plugin_host_perform_scanning(host: Pointer?, rescan: Boolean)
    fun uapmd_plugin_host_reload_catalog_from_cache(host: Pointer?)

    fun uapmd_plugin_host_create_instance(
        host: Pointer?,
        sampleRate: Int,
        bufferSize: Int,
        mainInputChannels: Int,
        mainOutputChannels: Int,
        offlineMode: Boolean,
        format: String,
        pluginId: String,
        userData: Pointer?,
        callback: CreateInstanceCallback?
    )
    fun uapmd_plugin_host_delete_instance(host: Pointer?, instanceId: Int)
    fun uapmd_plugin_host_recreate_instance(host: Pointer?, instanceId: Int, sampleRate: Int, bufferSize: Int,
                                            mainInputChannels: Int, mainOutputChannels: Int, offlineMode: Boolean,
                                            format: String, pluginId: String, userData: Pointer?, completed: ErrorOnlyCb?)
    fun uapmd_plugin_host_get_instance(host: Pointer?, instanceId: Int): Pointer?

    fun uapmd_plugin_host_instance_id_count(host: Pointer?): Int
    fun uapmd_plugin_host_get_instance_ids(host: Pointer?, out: IntArray, outCount: Int): Boolean

    // ── PluginNode ───────────────────────────────────────────────────────────

    fun uapmd_node_instance_id(node: Pointer?): Int
    fun uapmd_node_instance(node: Pointer?): Pointer?
    fun uapmd_node_schedule_events(node: Pointer?, timestamp: Long, events: ByteArray, size: Long): Boolean
    fun uapmd_node_send_all_notes_off(node: Pointer?)
    fun uapmd_node_set_event_output_observer(node: Pointer?, userData: Pointer?, callback: EventOutputCb?)
    fun uapmd_node_add_parameter_update_listener(node: Pointer?, userData: Pointer?, cb: ParameterUpdateCb?): Long
    fun uapmd_node_remove_parameter_update_listener(node: Pointer?, listenerId: Long)
    fun uapmd_node_add_parameter_metadata_refresh_listener(node: Pointer?, userData: Pointer?, cb: ParameterMetadataRefreshCb?): Long
    fun uapmd_node_remove_parameter_metadata_refresh_listener(node: Pointer?, listenerId: Long)

    // ── PluginGraph ──────────────────────────────────────────────────────────

    fun uapmd_graph_create(eventBufferSizeInBytes: Long): Pointer?
    fun uapmd_graph_destroy(graph: Pointer?)

    fun uapmd_graph_append_node(
        graph: Pointer?,
        instanceId: Int,
        instance: Pointer?,
        deleteUserData: Pointer?,
        onDelete: GraphDeleteCb?
    ): Int
    fun uapmd_graph_remove_node(graph: Pointer?, instanceId: Int): Boolean

    fun uapmd_graph_plugin_count(graph: Pointer?): Int
    fun uapmd_graph_get_plugin_node(graph: Pointer?, instanceId: Int): Pointer?

    fun uapmd_graph_notify_latency_changed(graph: Pointer?)
    fun uapmd_graph_notify_tail_length_changed(graph: Pointer?)

    fun uapmd_graph_output_bus_count(graph: Pointer?): Int
    fun uapmd_graph_output_latency_in_samples(graph: Pointer?, busIndex: Int): Int
    fun uapmd_graph_output_tail_length_in_seconds(graph: Pointer?, busIndex: Int): Double
    fun uapmd_graph_render_lead_in_samples(graph: Pointer?): Int
    fun uapmd_graph_main_output_latency_in_samples(graph: Pointer?): Int
    fun uapmd_graph_main_output_tail_length_in_seconds(graph: Pointer?): Double
    fun uapmd_graph_output_processing(graph: Pointer?, out: UapmdGraphOutputProcessing?): Boolean

    // ── MidiIO ───────────────────────────────────────────────────────────────

    fun uapmd_midi_io_add_input_handler(io: Pointer?, receiver: UmpReceiverCallback?, userData: Pointer?)
    fun uapmd_midi_io_remove_input_handler(io: Pointer?, receiver: UmpReceiverCallback?)
    fun uapmd_midi_io_send(io: Pointer?, messages: IntArray, length: Long, timestamp: Long)

    // ── FunctionBlock ────────────────────────────────────────────────────────

    fun uapmd_fb_midi_io(fb: Pointer?): Pointer?
    fun uapmd_fb_get_group(fb: Pointer?): Byte
    fun uapmd_fb_set_group(fb: Pointer?, groupId: Byte)
    fun uapmd_fb_detach_output_mapper(fb: Pointer?)
    fun uapmd_fb_initialize(fb: Pointer?)

    // ── FunctionBlockManager ─────────────────────────────────────────────────

    fun uapmd_fbm_count(mgr: Pointer?): Long
    fun uapmd_fbm_create_device(mgr: Pointer?): Long
    fun uapmd_fbm_get_device_by_index(mgr: Pointer?, index: Int): Pointer?
    fun uapmd_fbm_get_device_for_instance(mgr: Pointer?, instanceId: Int): Pointer?
    fun uapmd_fbm_delete_empty_devices(mgr: Pointer?)
    fun uapmd_fbm_detach_all_output_mappers(mgr: Pointer?)
    fun uapmd_fbm_clear_all_devices(mgr: Pointer?)

    // ── UmpInputMapper ───────────────────────────────────────────────────────

    fun uapmd_ump_in_set_parameter_value(m: Pointer?, index: Int, value: Double)
    fun uapmd_ump_in_get_parameter_value(m: Pointer?, index: Int): Double
    fun uapmd_ump_in_set_per_note_controller_value(m: Pointer?, note: Byte, index: Byte, value: Double)
    fun uapmd_ump_in_request_preset_load(m: Pointer?, index: Int)

    // ── UmpOutputMapper ──────────────────────────────────────────────────────

    fun uapmd_ump_out_send_parameter_value(m: Pointer?, index: Int, value: Double)
    fun uapmd_ump_out_send_per_note_controller_value(m: Pointer?, note: Byte, index: Byte, value: Double)
    fun uapmd_ump_out_send_preset_index_change(m: Pointer?, index: Int)

    // ── SequencerEngine ──────────────────────────────────────────────────────

    fun uapmd_engine_create(sampleRate: Int, audioBufferSize: Int, umpBufferSize: Int): Pointer?
    fun uapmd_engine_destroy(engine: Pointer?)

    fun uapmd_engine_enqueue_ump(engine: Pointer?, instanceId: Int, ump: IntArray, sizeInBytes: Long, timestamp: Long)

    fun uapmd_engine_plugin_host(engine: Pointer?): Pointer?
    fun uapmd_engine_get_plugin_instance(engine: Pointer?, instanceId: Int): Pointer?
    fun uapmd_engine_notify_plugin_editor_visibility_changed(engine: Pointer?, instanceId: Int, visible: Boolean)
    fun uapmd_engine_function_block_manager(engine: Pointer?): Pointer?

    fun uapmd_engine_track_count(engine: Pointer?): Int
    fun uapmd_engine_get_track(engine: Pointer?, index: Int): Pointer?
    fun uapmd_engine_master_track(engine: Pointer?): Pointer?
    fun uapmd_engine_add_empty_track(engine: Pointer?): Int

    fun uapmd_engine_platform_midi_connections(engine: Pointer?, isInput: Boolean, out: UapmdMidiPortTrackConnection?, count: Int): Int
    fun uapmd_engine_set_platform_midi_connection(engine: Pointer?, isInput: Boolean, portId: String, trackId: String, connected: Boolean): Boolean

    fun uapmd_engine_add_plugin_to_track(
        engine: Pointer?,
        trackIndex: Int,
        format: String,
        pluginId: String,
        userData: Pointer?,
        callback: AddPluginCb?
    )

    fun uapmd_engine_remove_plugin_instance(engine: Pointer?, instanceId: Int): Boolean
    fun uapmd_engine_remove_track(engine: Pointer?, trackIndex: Int): Boolean
    fun uapmd_engine_cleanup_empty_tracks(engine: Pointer?)

    fun uapmd_engine_find_track_for_instance(engine: Pointer?, instanceId: Int): Int
    fun uapmd_engine_get_instance_group(engine: Pointer?, instanceId: Int): Byte
    fun uapmd_engine_set_instance_group(engine: Pointer?, instanceId: Int, group: Byte): Boolean

    fun uapmd_engine_track_latency(engine: Pointer?, trackIndex: Int): Int
    fun uapmd_engine_master_track_latency(engine: Pointer?): Int
    fun uapmd_engine_track_render_lead(engine: Pointer?, trackIndex: Int): Int
    fun uapmd_engine_master_track_render_lead(engine: Pointer?): Int

    fun uapmd_engine_set_default_channels(engine: Pointer?, inputChannels: Int, outputChannels: Int)
    fun uapmd_engine_set_sample_rate(engine: Pointer?, sampleRate: Int)
    fun uapmd_engine_get_offline_rendering(engine: Pointer?): Boolean
    fun uapmd_engine_set_offline_rendering(engine: Pointer?, enabled: Boolean)
    fun uapmd_engine_set_audio_processing_mode(engine: Pointer?, instanceId: Int, mode: Int, restartProcessing: Boolean): Int
    fun uapmd_engine_set_active(engine: Pointer?, active: Boolean)
    fun uapmd_engine_set_external_pump(engine: Pointer?, enabled: Boolean)

    fun uapmd_engine_is_playback_active(engine: Pointer?): Boolean
    fun uapmd_engine_get_playback_position(engine: Pointer?): Long
    fun uapmd_engine_set_playback_position(engine: Pointer?, samples: Long)
    fun uapmd_engine_render_playback_position(engine: Pointer?): Long
    fun uapmd_engine_start_playback(engine: Pointer?)
    fun uapmd_engine_stop_playback(engine: Pointer?)
    fun uapmd_engine_pause_playback(engine: Pointer?)
    fun uapmd_engine_resume_playback(engine: Pointer?)

    fun uapmd_engine_send_note_on(engine: Pointer?, instanceId: Int, note: Int)
    fun uapmd_engine_send_note_off(engine: Pointer?, instanceId: Int, note: Int)
    fun uapmd_engine_send_pitch_bend(engine: Pointer?, instanceId: Int, value: Float)
    fun uapmd_engine_send_channel_pressure(engine: Pointer?, instanceId: Int, pressure: Float)
    fun uapmd_engine_send_per_note_pitch_bend(engine: Pointer?, instanceId: Int, note: Int, value: Float)
    fun uapmd_engine_send_poly_pressure(engine: Pointer?, instanceId: Int, note: Int, pressure: Float)
    fun uapmd_engine_set_parameter_value(engine: Pointer?, instanceId: Int, index: Int, value: Double)

    fun uapmd_engine_get_input_spectrum(engine: Pointer?, outSpectrum: FloatArray, numBars: Int)
    fun uapmd_engine_get_output_spectrum(engine: Pointer?, outSpectrum: FloatArray, numBars: Int)

    fun uapmd_engine_timeline(engine: Pointer?): Pointer?

    // ── SequencerTrack ───────────────────────────────────────────────────────

    fun uapmd_track_graph(track: Pointer?): Pointer?
    fun uapmd_track_unresolved_graph_type(track: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_track_unresolved_graph_payload(track: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_track_latency_in_samples(track: Pointer?): Int
    fun uapmd_track_render_lead_in_samples(track: Pointer?): Int
    fun uapmd_track_tail_length_in_seconds(track: Pointer?): Double
    fun uapmd_engine_midi_recorder(engine: Pointer?): Pointer?
    fun uapmd_midi_recorder_start(rec: Pointer?, trackReferenceId: String?, clipId: Int, startSample: Long): Boolean
    fun uapmd_midi_recorder_stop(rec: Pointer?)
    fun uapmd_midi_recorder_cancel(rec: Pointer?)
    fun uapmd_midi_recorder_is_recording(rec: Pointer?): Boolean
    fun uapmd_engine_capture_mixer_peaks(handle: Pointer?, enabled: Boolean): Unit
    fun uapmd_engine_set_track_stereo_balance(handle: Pointer?, trackIndex: Int, bus: Int, balance: Double): Boolean
    fun uapmd_track_output_bus_count(handle: Pointer?): Int
    fun uapmd_track_output_channel_count(handle: Pointer?, bus: Int): Int
    fun uapmd_track_consume_output_peak(handle: Pointer?, bus: Int, channel: Int): Double
    fun uapmd_track_stereo_balance(handle: Pointer?, bus: Int): Double
    fun uapmd_engine_set_track_output_panner(handle: Pointer?, trackIndex: Int, bus: Int, nodeType: String?, parametersJson: String?): Boolean
    fun uapmd_engine_track_output_bus_route(handle: Pointer?, trackIndex: Int, bus: Int, buf: ByteArray?, size: Long): Long
    fun uapmd_track_output_panner_field(handle: Pointer?, bus: Int, parameters: Boolean, buf: ByteArray?, size: Long): Long
    fun uapmd_track_get_gain(track: Pointer?): Double
    fun uapmd_track_get_muted(track: Pointer?): Boolean
    fun uapmd_track_get_solo(track: Pointer?): Boolean
    fun uapmd_track_get_bypassed(track: Pointer?): Boolean
    fun uapmd_track_get_frozen(track: Pointer?): Boolean
    fun uapmd_track_set_bypassed(track: Pointer?, value: Boolean)
    fun uapmd_track_set_frozen(track: Pointer?, value: Boolean)
    fun uapmd_track_ordered_instance_id_count(track: Pointer?): Int
    fun uapmd_track_get_ordered_instance_ids(track: Pointer?, out: IntArray, outCount: Int): Boolean
    fun uapmd_track_set_instance_group(track: Pointer?, instanceId: Int, group: Byte)
    fun uapmd_track_get_instance_group(track: Pointer?, instanceId: Int): Byte
    fun uapmd_track_find_available_group(track: Pointer?): Byte
    fun uapmd_track_remove_instance(track: Pointer?, instanceId: Int)

    // ── TimelineFacade ───────────────────────────────────────────────────────

    fun uapmd_tl_get_state(tl: Pointer?, out: UapmdTimelineState): Boolean
    fun uapmd_tl_set_tempo(tl: Pointer?, tempo: Double)
    fun uapmd_tl_set_time_signature(tl: Pointer?, numerator: Int, denominator: Int)
    fun uapmd_tl_set_loop(tl: Pointer?, enabled: Boolean, start: UapmdTimelinePosition.ByVal, end: UapmdTimelinePosition.ByVal)

    fun uapmd_tl_track_count(tl: Pointer?): Int
    fun uapmd_tl_get_track(tl: Pointer?, index: Int): Pointer?
    fun uapmd_tl_master_timeline_track(tl: Pointer?): Pointer?

    fun uapmd_tl_add_audio_clip(
        tl: Pointer?,
        trackIndex: Int,
        position: UapmdTimelinePosition.ByVal,
        reader: Pointer?,
        filepath: String?
    ): UapmdClipAddResult.ByVal

    fun uapmd_tl_add_midi_clip_from_file(
        tl: Pointer?,
        trackIndex: Int,
        position: UapmdTimelinePosition.ByVal,
        filepath: String?,
        nrpnToParameterMapping: Boolean
    ): UapmdClipAddResult.ByVal

    fun uapmd_tl_remove_clip(tl: Pointer?, trackIndex: Int, clipId: Int): Boolean

    fun uapmd_tl_load_project(tl: Pointer?, filePath: String?): UapmdProjectResult.ByVal
    fun uapmd_tl_new_project(tl: Pointer?): UapmdProjectResult.ByVal
    fun uapmd_tl_has_active_project_io(tl: Pointer?): Boolean
    fun uapmd_recovery_audio_path_set_result(result: Pointer?, path: String?, error: String?)
    fun uapmd_tl_save_project(tl: Pointer?, filePath: String, excludedTrackIndexes: IntArray?, excludedTrackCount: Int,
                              emitDocumentEvent: Boolean, markHistorySaved: Boolean,
                              copyMediaFiles: Boolean, preserveEmptyTracks: Boolean,
                              recoveryAudioPath: RecoveryAudioPathCb?, userData: Pointer?, callback: ProjectLoadCb?)
    fun uapmd_tl_add_project_document_event_listener(tl: Pointer?, userData: Pointer?, callback: ProjectDocumentEventCb): Pointer?
    fun uapmd_tl_remove_project_document_event_listener(tl: Pointer?, listener: Pointer?)
    fun uapmd_tl_project_document_revision(tl: Pointer?): Long
    fun uapmd_engine_is_reloading_plugins(engine: Pointer?): Boolean
    fun uapmd_engine_plugin_reload_blocker(engine: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_engine_has_unloaded_plugin_state(engine: Pointer?, instanceId: Int): Boolean
    fun uapmd_engine_unloaded_plugin_state(engine: Pointer?, instanceId: Int, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_engine_reload_all_plugins(engine: Pointer?, userData: Pointer?, beforeRelease: InstanceIdCb?, completed: ErrorOnlyCb?)
    fun uapmd_app_is_reloading_plugins(app: Pointer?): Boolean
    fun uapmd_app_reload_all_plugins(app: Pointer?, userData: Pointer?, completed: ErrorOnlyCb?)
    fun uapmd_app_plugin_state_revision(app: Pointer?): Long
    fun uapmd_app_add_project_loaded_listener(app: Pointer?, userData: Pointer?, callback: VoidUserDataCb): Pointer?
    fun uapmd_app_remove_project_loaded_listener(app: Pointer?, listener: Pointer?)
    fun uapmd_tl_master_tempo_map(tl: Pointer?): Pointer?
    fun uapmd_tempo_map_has_tempo_data(map: Pointer?): Boolean
    fun uapmd_tempo_map_is_empty(map: Pointer?): Boolean
    fun uapmd_tempo_map_seconds_to_beats(map: Pointer?, seconds: Double): Double
    fun uapmd_tempo_map_beats_to_seconds(map: Pointer?, beats: Double): Double
    fun uapmd_tempo_map_effective_signature_count(map: Pointer?): Int
    fun uapmd_tempo_map_get_effective_signature(map: Pointer?, index: Int, out: UapmdEffectiveSignature): Boolean
    fun uapmd_tempo_map_bar_length_beats(numerator: Int, denominator: Int): Double
    fun uapmd_tl_calculate_content_bounds(tl: Pointer?): UapmdContentBounds.ByVal

    fun uapmd_tl_get_clip_midi_notes(tl: Pointer?, trackIndex: Int, clipId: Int,
                                      outNotes: UapmdMidiNote?, maxNotes: Int,
                                      outMinNote: com.sun.jna.ptr.IntByReference?, outMaxNote: com.sun.jna.ptr.IntByReference?): Int
    fun uapmd_tl_set_timeline_changed_callback(tl: Pointer?, cb: TimelineChangedCb?, userData: Pointer?)

    // ── TimelineTrack / ClipManager ──────────────────────────────────────────

    fun uapmd_tt_clip_manager(tt: Pointer?): Pointer?
    fun uapmd_cm_clip_count(cm: Pointer?): Long   // size_t
    fun uapmd_cm_get_all_clips(cm: Pointer?, out: UapmdClipData, outCount: Int): Int

    // ── AudioIODeviceManager ─────────────────────────────────────────────────

    fun uapmd_audio_device_mgr_instance(driverName: String?): Pointer?
    fun uapmd_audio_device_mgr_device_count(mgr: Pointer?): Int
    fun uapmd_audio_device_mgr_get_device_info(mgr: Pointer?, index: Int, out: UapmdAudioDeviceInfo): Boolean
    fun uapmd_audio_device_mgr_open(
        mgr: Pointer?,
        inputDeviceIndex: Int,
        outputDeviceIndex: Int,
        sampleRate: Int,
        bufferSize: Int
    ): Pointer?

    // ── AudioIODevice ────────────────────────────────────────────────────────

    fun uapmd_audio_device_sample_rate(dev: Pointer?): Double
    fun uapmd_audio_device_channels(dev: Pointer?): Int
    fun uapmd_audio_device_input_channels(dev: Pointer?): Int
    fun uapmd_audio_device_output_channels(dev: Pointer?): Int
    fun uapmd_audio_device_start(dev: Pointer?): Int
    fun uapmd_audio_device_stop(dev: Pointer?): Int
    fun uapmd_audio_device_is_playing(dev: Pointer?): Boolean

    // ── MidiIODevice ─────────────────────────────────────────────────────────

    fun uapmd_midi_device_instance(driverName: String?): Pointer?

    // ── DeviceIODispatcher ───────────────────────────────────────────────────

    fun uapmd_default_device_io_dispatcher(): Pointer?
    fun uapmd_dispatcher_start(disp: Pointer?): Int
    fun uapmd_dispatcher_stop(disp: Pointer?): Int
    fun uapmd_dispatcher_is_playing(disp: Pointer?): Boolean
    fun uapmd_dispatcher_clear_output_buffers(disp: Pointer?)

    // ── RealtimeSequencer ────────────────────────────────────────────────────

    fun uapmd_rt_sequencer_create(
        bufferSize: Int,
        umpBufferSize: Int,
        sampleRate: Int,
        dispatcher: Pointer?
    ): Pointer?
    fun uapmd_rt_sequencer_destroy(seq: Pointer?)
    fun uapmd_rt_sequencer_engine(seq: Pointer?): Pointer?
    fun uapmd_rt_sequencer_start_audio(seq: Pointer?): Int
    fun uapmd_rt_sequencer_stop_audio(seq: Pointer?): Int
    fun uapmd_rt_sequencer_is_audio_playing(seq: Pointer?): Int
    fun uapmd_rt_sequencer_clear_output_buffers(seq: Pointer?)
    fun uapmd_rt_sequencer_sample_rate(seq: Pointer?): Int
    fun uapmd_rt_sequencer_set_sample_rate(seq: Pointer?, newSampleRate: Int): Boolean
    fun uapmd_rt_sequencer_reconfigure_audio_device(
        seq: Pointer?,
        inputDeviceIndex: Int,
        outputDeviceIndex: Int,
        sampleRate: Int,
        bufferSize: Int
    ): Boolean

    // ── Offline Renderer ─────────────────────────────────────────────────────

    fun uapmd_render_offline(
        engine: Pointer?,
        settings: UapmdOfflineRenderSettings,
        userData: Pointer?,
        progressCb: RenderProgressCb?,
        cancelCb: RenderShouldCancelCb?
    ): UapmdOfflineRenderResult.ByVal

    // ── ScanTool ─────────────────────────────────────────────────────────────

    fun uapmd_scan_tool_create(): Pointer?
    fun uapmd_scan_tool_destroy(tool: Pointer?)

    fun uapmd_scan_tool_catalog_entry_count(tool: Pointer?): Int
    fun uapmd_scan_tool_format_count(tool: Pointer?): Int
    fun uapmd_scan_tool_get_format_name(tool: Pointer?, index: Int, buf: ByteArray?, bufSize: Long): Long

    fun uapmd_application_data_directory_set(path: String)
    fun uapmd_application_data_directory_get(buf: ByteArray?, bufSize: Long): Long
    fun uapmd_application_cache_directory_set(path: String)
    fun uapmd_event_loop_process_queued_tasks()
    fun uapmd_application_cache_directory_get(buf: ByteArray?, bufSize: Long): Long

    fun uapmd_scan_tool_get_search_path_settings_file(tool: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_scan_tool_load_search_path_settings(tool: Pointer?)
    fun uapmd_scan_tool_save_search_path_settings(tool: Pointer?)

    fun uapmd_scan_tool_format_uses_search_paths(tool: Pointer?, formatIndex: Int): Boolean
    fun uapmd_scan_tool_format_default_search_path_count(tool: Pointer?, formatIndex: Int): Int
    fun uapmd_scan_tool_format_get_default_search_path(tool: Pointer?, formatIndex: Int, pathIndex: Int, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_scan_tool_format_search_path_count(tool: Pointer?, formatIndex: Int): Int
    fun uapmd_scan_tool_format_get_search_path(tool: Pointer?, formatIndex: Int, pathIndex: Int, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_scan_tool_format_add_search_path(tool: Pointer?, formatIndex: Int, path: String)
    fun uapmd_scan_tool_format_set_search_paths(tool: Pointer?, formatIndex: Int, paths: Array<String>?, count: Int)
    fun uapmd_scan_tool_format_get_use_default_search_paths(tool: Pointer?, formatIndex: Int): Boolean
    fun uapmd_scan_tool_format_set_use_default_search_paths(tool: Pointer?, formatIndex: Int, value: Boolean)

    fun uapmd_scan_tool_get_cache_file(tool: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_scan_tool_set_cache_file(tool: Pointer?, path: String)
    fun uapmd_scan_tool_save_cache(tool: Pointer?)
    fun uapmd_scan_tool_save_cache_to(tool: Pointer?, path: String)

    fun uapmd_scan_tool_perform_scanning(tool: Pointer?, requireFastScanning: Boolean, observer: UapmdScanObserver?)

    fun uapmd_scan_tool_blocklist_count(tool: Pointer?): Int
    fun uapmd_scan_tool_get_blocklist_entry(tool: Pointer?, index: Int, out: UapmdBlocklistEntry): Boolean
    fun uapmd_scan_tool_flush_blocklist(tool: Pointer?)
    fun uapmd_scan_tool_unblock_bundle(tool: Pointer?, entryId: String): Boolean
    fun uapmd_scan_tool_clear_blocklist(tool: Pointer?)
    fun uapmd_scan_tool_add_to_blocklist(tool: Pointer?, formatName: String, pluginId: String, reason: String)

    fun uapmd_scan_tool_last_scan_error(tool: Pointer?, buf: ByteArray?, bufSize: Long): Long

    // ── PluginInstancing ─────────────────────────────────────────────────────

    fun uapmd_instancing_create(tool: Pointer?, format: String, pluginId: String): Pointer?
    fun uapmd_instancing_destroy(inst: Pointer?)
    fun uapmd_instancing_make_alive(inst: Pointer?, userData: Pointer?, callback: InstancingCb?)
    fun uapmd_instancing_state(inst: Pointer?): Int

    // ── FormatManager ────────────────────────────────────────────────────────

    fun uapmd_format_manager_create(): Pointer?
    fun uapmd_format_manager_destroy(mgr: Pointer?)
    fun uapmd_format_manager_format_count(mgr: Pointer?): Int
    fun uapmd_format_manager_get_format_name(mgr: Pointer?, index: Int, buf: ByteArray?, bufSize: Long): Long

    // ── Custom EventLoop ─────────────────────────────────────────────────────

    fun uapmd_set_event_loop(
        userData: Pointer?,
        onInitialize: EventLoopInitializeCb?,
        isMainThread: EventLoopIsMainThreadCb,
        enqueueTask: EventLoopEnqueueCb
    )

    // ══ Project history: ProjectCommandManager ══════════════════════════════

    fun uapmd_command_manager_get_state(cm: Pointer?, out: UapmdUndoState): Boolean
    fun uapmd_command_manager_undo(cm: Pointer?, userData: Pointer?, callback: UndoCompletionCb?)
    fun uapmd_command_manager_redo(cm: Pointer?, userData: Pointer?, callback: UndoCompletionCb?)
    fun uapmd_command_manager_begin_step(cm: Pointer?, description: String?, origin: Int, batching: Int): UapmdUndoResult.ByVal
    fun uapmd_command_manager_end_step(cm: Pointer?, userData: Pointer?, callback: UndoCompletionCb?)
    fun uapmd_command_manager_cancel_step(cm: Pointer?, userData: Pointer?, callback: UndoCompletionCb?)
    fun uapmd_command_manager_begin_gesture(cm: Pointer?, description: String?, origin: Int, batching: Int): UapmdUndoResult.ByVal
    fun uapmd_command_manager_end_gesture(cm: Pointer?, userData: Pointer?, callback: UndoCompletionCb?)
    fun uapmd_command_manager_cancel_gesture(cm: Pointer?, userData: Pointer?, callback: UndoCompletionCb?)
    fun uapmd_command_manager_mark_saved(cm: Pointer?): Boolean
    fun uapmd_command_manager_mark_state_saved(cm: Pointer?, stateId: Long): Boolean
    fun uapmd_command_manager_clear(cm: Pointer?, markCurrentStateSaved: Boolean): Boolean
    fun uapmd_command_manager_set_maximum_history_size(cm: Pointer?, bytes: Long): Boolean
    fun uapmd_command_manager_shutdown(cm: Pointer?)

    // ══ Project history: ProjectCommands ════════════════════════════════════

    fun uapmd_commands_history(cmd: Pointer?): Pointer?
    fun uapmd_commands_set_clip_enabled(cmd: Pointer?, trackIndex: Int, clipId: Int, enabled: Boolean, origin: Int): Boolean
    fun uapmd_commands_set_clip_anchor(cmd: Pointer?, trackIndex: Int, clipId: Int, anchor: UapmdTimeReference.ByVal, origin: Int): Boolean
    fun uapmd_commands_set_clip_gain(cmd: Pointer?, trackIndex: Int, clipId: Int, gain: Double, origin: Int): Boolean
    fun uapmd_commands_set_clip_muted(cmd: Pointer?, trackIndex: Int, clipId: Int, muted: Boolean, origin: Int): Boolean
    fun uapmd_commands_resize_clip(cmd: Pointer?, trackIndex: Int, clipId: Int, newDurationSamples: Long, origin: Int): Boolean
    fun uapmd_commands_trim_clip_start(cmd: Pointer?, trackIndex: Int, clipId: Int, deltaSamples: Long, origin: Int): Boolean
    fun uapmd_commands_set_clip_name(cmd: Pointer?, trackIndex: Int, clipId: Int, name: String?, origin: Int): Boolean
    fun uapmd_commands_set_clip_filepath(cmd: Pointer?, trackIndex: Int, clipId: Int, filepath: String?, origin: Int): Boolean
    fun uapmd_commands_set_clip_needs_file_save(cmd: Pointer?, trackIndex: Int, clipId: Int, needsSave: Boolean, origin: Int): Boolean
    fun uapmd_commands_set_clip_markers(cmd: Pointer?, trackIndex: Int, clipId: Int, markers: UapmdClipMarker?, markerCount: Int, origin: Int): Boolean
    fun uapmd_commands_set_clip_audio_warps(cmd: Pointer?, trackIndex: Int, clipId: Int, warps: UapmdAudioWarpPoint?, warpCount: Int, origin: Int): Boolean
    fun uapmd_commands_set_track_properties(cmd: Pointer?, trackIndex: Int, hasColor: Boolean, color: Int, path: String?, order: Double, origin: Int): Boolean
    fun uapmd_commands_set_track_gain(cmd: Pointer?, trackIndex: Int, gain: Double, origin: Int): Boolean
    fun uapmd_commands_set_track_muted(cmd: Pointer?, trackIndex: Int, muted: Boolean, origin: Int): Boolean
    fun uapmd_commands_set_track_solo(cmd: Pointer?, trackIndex: Int, solo: Boolean, origin: Int): Boolean
    fun uapmd_commands_set_track_bypassed(cmd: Pointer?, trackIndex: Int, bypassed: Boolean, origin: Int): Boolean
    fun uapmd_commands_set_track_freeze_policy_enabled(cmd: Pointer?, trackIndex: Int, enabled: Boolean, origin: Int): Boolean
    fun uapmd_commands_set_plugin_bypassed(cmd: Pointer?, instanceId: Int, bypassed: Boolean, origin: Int): Boolean
    fun uapmd_commands_set_plugin_parameter_value(cmd: Pointer?, instanceId: Int, parameterIndex: Int, value: Double, origin: Int): Boolean
    fun uapmd_commands_set_plugin_per_note_controller_value(
        cmd: Pointer?, instanceId: Int, contextType: Int,
        note: Int, channel: Int, group: Int, extra: Int,
        parameterIndex: Int, value: Double, origin: Int
    ): Boolean
    fun uapmd_commands_set_plugin_group(cmd: Pointer?, instanceId: Int, group: Byte, origin: Int): Boolean
    fun uapmd_commands_set_master_track_markers(cmd: Pointer?, markers: UapmdClipMarker?, markerCount: Int, origin: Int): Boolean
    fun uapmd_commands_add_device_input_to_track(cmd: Pointer?, trackIndex: Int, sourceNodeId: Int, channelIndices: IntArray?, channelCount: Int, origin: Int): Boolean
    fun uapmd_commands_set_device_input_channels(cmd: Pointer?, trackIndex: Int, sourceNodeId: Int, channelIndices: IntArray?, channelCount: Int, origin: Int): Boolean
    fun uapmd_commands_remove_device_input_from_track(cmd: Pointer?, trackIndex: Int, sourceNodeId: Int, origin: Int): Boolean
    fun uapmd_commands_connect_track_graph(cmd: Pointer?, trackIndex: Int, connection: UapmdGraphConnection, origin: Int): Boolean
    fun uapmd_commands_disconnect_track_graph_connection(cmd: Pointer?, trackIndex: Int, connectionId: Long, origin: Int): Boolean
    fun uapmd_commands_last_graph_error(): String?
    fun uapmd_commands_replace_track_graph_type(cmd: Pointer?, trackIndex: Int, graphTypeId: String?, eventBufferSizeInBytes: Long, origin: Int): Boolean
    fun uapmd_commands_set_latency_compensation_settings(cmd: Pointer?, settings: UapmdLatencyCompensationSettings, origin: Int): Boolean

    // ══ Project history: ProjectAddressBook ═════════════════════════════════

    fun uapmd_addresses_timeline_track(ab: Pointer?, trackReferenceId: String?): Pointer?
    fun uapmd_addresses_track_index(ab: Pointer?, trackReferenceId: String?): Int
    fun uapmd_addresses_clip_id(ab: Pointer?, address: UapmdClipAddress.ByVal): Int
    fun uapmd_addresses_track_reference_id(ab: Pointer?, trackIndex: Int): String?
    fun uapmd_addresses_clip_address(ab: Pointer?, trackIndex: Int, clipId: Int, out: UapmdClipAddress): Boolean

    // ══ Project selection ═══════════════════════════════════════════════════

    fun uapmd_tl_selections(tl: Pointer?): Pointer?
    fun uapmd_selection_service_default_context(svc: Pointer?): Long
    fun uapmd_selection_service_create_context(svc: Pointer?, ownerObjectId: String?): Long
    fun uapmd_selection_service_has_context(svc: Pointer?, context: Long): Boolean
    fun uapmd_selection_service_remove_context(svc: Pointer?, context: Long)
    fun uapmd_selection_service_snapshot(svc: Pointer?, context: Long): Pointer?
    fun uapmd_selection_service_active_selection(svc: Pointer?): Pointer?
    fun uapmd_selection_service_replace(svc: Pointer?, context: Long, selection: Pointer?): Boolean
    fun uapmd_selection_service_clear(svc: Pointer?, context: Long)
    fun uapmd_selection_service_last_error(): String?
    fun uapmd_selection_service_active_context(svc: Pointer?): Long
    fun uapmd_selection_service_set_active_context(svc: Pointer?, context: Long): Boolean
    fun uapmd_selection_service_add_listener(
        svc: Pointer?, userData: Pointer?,
        selectionChanged: SelectionChangedCb?,
        activeContextChanged: SelectionActiveContextChangedCb?,
        contextRemoved: SelectionContextRemovedCb?
    ): Long
    fun uapmd_selection_service_remove_listener(svc: Pointer?, token: Long)

    fun uapmd_selection_destroy(selection: Pointer?)
    fun uapmd_selection_object_count(selection: Pointer?): Int
    fun uapmd_selection_object_at(selection: Pointer?, index: Int): String?
    fun uapmd_selection_region_count(selection: Pointer?): Int
    fun uapmd_selection_region_kind(selection: Pointer?, region: Int): Int
    fun uapmd_selection_region_start_seconds(selection: Pointer?, region: Int): Double
    fun uapmd_selection_region_end_seconds(selection: Pointer?, region: Int): Double
    fun uapmd_selection_region_tracks_restricted(selection: Pointer?, region: Int): Boolean
    fun uapmd_selection_region_track_count(selection: Pointer?, region: Int): Int
    fun uapmd_selection_region_track_at(selection: Pointer?, region: Int, index: Int): String?
    fun uapmd_selection_region_clip_id(selection: Pointer?, region: Int): String?
    fun uapmd_selection_region_start_tick(selection: Pointer?, region: Int): Long
    fun uapmd_selection_region_end_tick(selection: Pointer?, region: Int): Long
    fun uapmd_selection_region_pitch_min(selection: Pointer?, region: Int): Int
    fun uapmd_selection_region_pitch_max(selection: Pointer?, region: Int): Int
    fun uapmd_selection_region_note_group(selection: Pointer?, region: Int): Int
    fun uapmd_selection_region_note_channel(selection: Pointer?, region: Int): Int
    fun uapmd_selection_region_lane_note_id(selection: Pointer?, region: Int): String?
    fun uapmd_selection_region_lane_group(selection: Pointer?, region: Int): Int
    fun uapmd_selection_region_lane_channel(selection: Pointer?, region: Int): Int
    fun uapmd_selection_region_lane_status(selection: Pointer?, region: Int): Int
    fun uapmd_selection_region_lane_parameter(selection: Pointer?, region: Int): Int
    fun uapmd_selection_region_has_values(selection: Pointer?, region: Int): Boolean
    fun uapmd_selection_region_value_min(selection: Pointer?, region: Int): Double
    fun uapmd_selection_region_value_max(selection: Pointer?, region: Int): Double

    fun uapmd_selection_create(): Pointer?
    fun uapmd_selection_add_object(selection: Pointer?, objectId: String?)
    fun uapmd_selection_add_timeline_region(selection: Pointer?, startSeconds: Double, endSeconds: Double): Int
    fun uapmd_selection_region_restrict_tracks(selection: Pointer?, region: Int)
    fun uapmd_selection_region_add_track(selection: Pointer?, region: Int, trackId: String?)
    fun uapmd_selection_add_midi_note_region(
        selection: Pointer?, clipId: String?, startTick: Long, endTick: Long,
        pitchMin: Int, pitchMax: Int, group: Int, channel: Int
    ): Int
    fun uapmd_selection_add_midi_automation_region(
        selection: Pointer?, clipId: String?, noteId: String?, group: Int, channel: Int,
        status: Int, parameter: Int, startTick: Long, endTick: Long,
        hasValues: Boolean, valueMin: Double, valueMax: Double
    ): Int

    fun uapmd_selection_project(tl: Pointer?, selection: Pointer?): Pointer?
    fun uapmd_selection_projection_destroy(projection: Pointer?)
    fun uapmd_selection_projection_clip_count(projection: Pointer?): Int
    fun uapmd_selection_projection_clip_at(projection: Pointer?, index: Int): String?
    fun uapmd_selection_projection_track_count(projection: Pointer?): Int
    fun uapmd_selection_projection_track_at(projection: Pointer?, index: Int): String?
    fun uapmd_selection_projection_has_time_range(projection: Pointer?): Boolean
    fun uapmd_selection_projection_range_start_seconds(projection: Pointer?): Double
    fun uapmd_selection_projection_range_end_seconds(projection: Pointer?): Double

    // ══ Fragments ═══════════════════════════════════════════════════════════

    fun uapmd_clip_fragment_destroy(fragment: Pointer?)
    fun uapmd_clip_fragment_is_midi(fragment: Pointer?): Boolean
    fun uapmd_clip_fragment_get_clip(fragment: Pointer?, out: UapmdClipData): Boolean
    fun uapmd_clip_fragment_ump_event_count(fragment: Pointer?): Int
    fun uapmd_clip_fragment_get_ump_events(fragment: Pointer?, out: IntArray?, outCount: Int): Int
    fun uapmd_clip_fragment_get_ump_tick_timestamps(fragment: Pointer?, out: LongArray?, outCount: Int): Int
    fun uapmd_clip_fragment_extension_state_count(fragment: Pointer?): Int
    fun uapmd_clip_fragment_extension_state_key(fragment: Pointer?, index: Int, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_clip_fragment_extension_state_data(fragment: Pointer?, index: Int, buf: ByteArray?, bufSize: Long): Long

    fun uapmd_track_fragment_destroy(fragment: Pointer?)
    fun uapmd_track_fragment_reference_id(fragment: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_track_fragment_volume(fragment: Pointer?): Double
    fun uapmd_track_fragment_muted(fragment: Pointer?): Boolean
    fun uapmd_track_fragment_solo(fragment: Pointer?): Boolean
    fun uapmd_track_fragment_properties_has_color(fragment: Pointer?): Boolean
    fun uapmd_track_fragment_properties_color(fragment: Pointer?): Int
    fun uapmd_track_fragment_properties_path(fragment: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_track_fragment_properties_order(fragment: Pointer?): Double
    fun uapmd_track_fragment_graph_type(fragment: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_track_fragment_graph_bytes(fragment: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_track_fragment_clip_count(fragment: Pointer?): Int
    fun uapmd_track_fragment_get_clip(fragment: Pointer?, index: Int): Pointer?
    fun uapmd_track_fragment_plugin_count(fragment: Pointer?): Int
    fun uapmd_track_fragment_get_plugin(fragment: Pointer?, index: Int, out: UapmdTrackPluginFragment): Boolean

    // ══ TimelineFacade history accessors and undoable mutations ═════════════

    fun uapmd_tl_commands(tl: Pointer?): Pointer?
    fun uapmd_tl_history(tl: Pointer?): Pointer?
    fun uapmd_tl_addresses(tl: Pointer?): Pointer?
    fun uapmd_tl_begin_document_transaction(tl: Pointer?)
    fun uapmd_tl_end_document_transaction(tl: Pointer?)
    fun uapmd_tl_remove_clip_with_origin(tl: Pointer?, trackIndex: Int, clipId: Int, origin: Int): Boolean
    fun uapmd_tl_clear_clips_from_track(tl: Pointer?, trackIndex: Int, origin: Int): Boolean
    fun uapmd_tl_clip_enabled(tl: Pointer?, trackIndex: Int, clipId: Int): Boolean
    fun uapmd_tl_replace_midi_clip_content(
        tl: Pointer?, trackIndex: Int, clipId: Int,
        umpEvents: IntArray?, umpEventCount: Int,
        tickTimestamps: LongArray?, tickCount: Int, origin: Int
    ): Boolean
    fun uapmd_tl_replace_audio_clip_content(
        tl: Pointer?, trackIndex: Int, clipId: Int, filepath: String?,
        markers: UapmdClipMarker?, markerCount: Int,
        warps: UapmdAudioWarpPoint?, warpCount: Int,
        masterMarkers: UapmdClipMarker?, masterMarkerCount: Int, origin: Int
    ): Boolean
    fun uapmd_tl_capture_clip_fragment(tl: Pointer?, trackIndex: Int, clipId: Int): Pointer?
    fun uapmd_tl_attach_clip_fragment(tl: Pointer?, trackIndex: Int, fragment: Pointer?, idPolicy: Int): UapmdClipAddResult.ByVal
    fun uapmd_tl_paste_clip_fragment(tl: Pointer?, trackIndex: Int, fragment: Pointer?): UapmdClipAddResult.ByVal
    fun uapmd_tl_capture_track_fragment(tl: Pointer?, trackIndex: Int, userData: Pointer?, callback: TrackFragmentCb?)
    fun uapmd_tl_attach_track_fragment(tl: Pointer?, fragment: Pointer?, options: UapmdTrackAttachOptions.ByVal, userData: Pointer?, callback: TrackMutationCb?)
    fun uapmd_tl_add_empty_track(tl: Pointer?, origin: Int, userData: Pointer?, callback: TrackMutationCb?)
    fun uapmd_tl_remove_track(tl: Pointer?, trackIndex: Int, origin: Int, userData: Pointer?, callback: TrackMutationCb?)
    fun uapmd_tl_record_track_addition(tl: Pointer?, trackIndex: Int, origin: Int, userData: Pointer?, callback: TrackMutationCb?)
    fun uapmd_tl_set_plugin_state(tl: Pointer?, instanceId: Int, state: ByteArray?, stateSize: Long, origin: Int, userData: Pointer?, callback: UndoCompletionCb?)
    fun uapmd_tl_load_plugin_preset(tl: Pointer?, instanceId: Int, presetIndex: Int, origin: Int, userData: Pointer?, callback: UndoCompletionCb?)
    fun uapmd_tl_record_plugin_instance_addition(tl: Pointer?, instanceId: Int, origin: Int, userData: Pointer?, callback: UndoCompletionCb?)
    fun uapmd_tl_remove_plugin_instance(tl: Pointer?, instanceId: Int, origin: Int, userData: Pointer?, callback: UndoCompletionCb?)
    fun uapmd_tl_has_pending_plugin_mutations(tl: Pointer?): Boolean

    // ══ Engine dirty state and master markers ═══════════════════════════════

    fun uapmd_engine_is_project_dirty(engine: Pointer?): Boolean
    fun uapmd_engine_is_track_dirty(engine: Pointer?, trackIndex: Int): Boolean
    fun uapmd_engine_mark_track_dirty(engine: Pointer?, trackIndex: Int, dirty: Boolean)
    fun uapmd_engine_clear_track_dirty_state(engine: Pointer?)
    fun uapmd_engine_master_marker_count(engine: Pointer?): Int
    fun uapmd_engine_get_master_marker(engine: Pointer?, index: Int, out: UapmdClipMarker): Boolean
    fun uapmd_engine_set_master_markers(engine: Pointer?, markers: UapmdClipMarker?, count: Int)

    // ══ AddinManager ════════════════════════════════════════════════════════

    fun uapmd_addin_manager_create(): Pointer?
    fun uapmd_addin_manager_destroy(mgr: Pointer?)
    fun uapmd_addin_manager_register_extension_point(mgr: Pointer?, path: String?, extensionPoint: Pointer?)

    fun uapmd_command_registry_create(): Pointer?
    fun uapmd_command_registry_destroy(reg: Pointer?)
    fun uapmd_addin_manager_register_command_registry(mgr: Pointer?, reg: Pointer?)
    fun uapmd_command_registry_count(reg: Pointer?): Int
    fun uapmd_command_registry_get(reg: Pointer?, index: Int, out: UapmdAddinCommandInfo): Boolean
    fun uapmd_command_registry_invoke(reg: Pointer?, index: Int): Boolean
    fun uapmd_command_registry_invoke_by_id(reg: Pointer?, id: String?): Boolean

    fun uapmd_clip_command_registry_create(): Pointer?
    fun uapmd_clip_command_registry_destroy(reg: Pointer?)
    fun uapmd_addin_manager_register_clip_command_registry(mgr: Pointer?, reg: Pointer?)
    fun uapmd_clip_command_registry_count(reg: Pointer?): Int
    fun uapmd_clip_command_registry_get(reg: Pointer?, index: Int, out: UapmdAddinCommandInfo): Boolean
    fun uapmd_clip_command_registry_applies_to(reg: Pointer?, index: Int, target: UapmdClipCommandTarget.ByVal): Boolean
    fun uapmd_clip_command_registry_enabled(reg: Pointer?, index: Int, target: UapmdClipCommandTarget.ByVal): Boolean
    fun uapmd_clip_command_registry_invoke(reg: Pointer?, index: Int, target: UapmdClipCommandTarget.ByVal): Boolean

    fun uapmd_clip_editor_registry_create(): Pointer?
    fun uapmd_clip_editor_registry_destroy(reg: Pointer?)
    fun uapmd_addin_manager_register_clip_editor_registry(mgr: Pointer?, reg: Pointer?)
    fun uapmd_clip_editor_registry_count(reg: Pointer?): Int
    fun uapmd_clip_editor_registry_get(reg: Pointer?, index: Int, out: UapmdClipEditorInfo): Boolean

    fun uapmd_stem_separator_registry_create(): Pointer?
    fun uapmd_stem_separator_registry_destroy(reg: Pointer?)
    fun uapmd_addin_manager_register_stem_separator_registry(mgr: Pointer?, reg: Pointer?)
    fun uapmd_stem_separator_registry_count(reg: Pointer?): Int
    fun uapmd_stem_separator_registry_get(reg: Pointer?, index: Int, out: UapmdStemSeparatorInfo): Boolean
    fun uapmd_stem_separator_registry_get_model_extension(reg: Pointer?, index: Int, extensionIndex: Int, buf: ByteArray?, bufSize: Long): Long

    fun uapmd_import_audio_file(
        reg: Pointer?, separatorId: String?, filepath: String?, outputDirectory: String?,
        modelPath: String?, userData: Pointer?, progress: ImportProgressCb?
    ): UapmdAudioImportResult.ByVal
    fun uapmd_engine_register_addin_extension_points(engine: Pointer?, mgr: Pointer?)
    fun uapmd_addin_manager_initialize(mgr: Pointer?)
    fun uapmd_addin_manager_set_enabled(mgr: Pointer?, packageId: String?, addinId: String?, enabled: Boolean): Boolean
    fun uapmd_addin_manager_shutdown(mgr: Pointer?)
    fun uapmd_addin_manager_directory_count(mgr: Pointer?): Int
    fun uapmd_addin_manager_get_directory(mgr: Pointer?, index: Int, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_addin_manager_addin_count(mgr: Pointer?): Int
    fun uapmd_addin_manager_get_addin(mgr: Pointer?, index: Int, out: UapmdAddinInfo): Boolean
    fun uapmd_addin_manager_last_error(mgr: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_addin_supports_dynamic_loading(): Boolean
    fun uapmd_addin_state_name(state: Int): String?

    // ══ AppModel / TransportController ══════════════════════════════════════

    fun uapmd_app_instantiate()
    fun uapmd_app_instance(): Pointer?
    fun uapmd_app_cleanup()

    fun uapmd_app_sequencer(app: Pointer?): Pointer?
    fun uapmd_app_transport(app: Pointer?): Pointer?
    fun uapmd_app_sample_rate(app: Pointer?): Int
    fun uapmd_app_track_count(app: Pointer?): Int

    fun uapmd_app_is_scanning(app: Pointer?): Boolean
    fun uapmd_app_is_audio_engine_enabled(app: Pointer?): Boolean
    fun uapmd_app_set_audio_engine_enabled(app: Pointer?, enabled: Boolean)
    fun uapmd_app_shutdown_audio_engine(app: Pointer?)
    fun uapmd_app_toggle_audio_engine(app: Pointer?)
    fun uapmd_app_update_audio_device_settings(app: Pointer?, sampleRate: Int, bufferSize: Int)
    fun uapmd_app_set_auto_buffer_size_enabled(app: Pointer?, enabled: Boolean)
    fun uapmd_app_auto_buffer_size_enabled(app: Pointer?): Boolean

    fun uapmd_app_notify_ui_ready(app: Pointer?)
    fun uapmd_app_notify_persistent_storage_ready(app: Pointer?)

    fun uapmd_transport_is_playing(tc: Pointer?): Boolean
    fun uapmd_transport_is_paused(tc: Pointer?): Boolean
    fun uapmd_transport_is_recording(tc: Pointer?): Boolean
    fun uapmd_transport_get_volume(tc: Pointer?): Float
    fun uapmd_transport_set_volume(tc: Pointer?, volume: Float)
    fun uapmd_transport_play(tc: Pointer?)
    fun uapmd_transport_stop(tc: Pointer?)
    fun uapmd_transport_pause(tc: Pointer?)
    fun uapmd_transport_resume(tc: Pointer?)
    fun uapmd_transport_record(tc: Pointer?)

    fun uapmd_app_perform_plugin_scanning(app: Pointer?, forceRescan: Boolean, request: Int, remoteTimeoutSeconds: Double, requireFastScanning: Boolean)
    fun uapmd_app_slow_scan_progress(app: Pointer?): UapmdSlowScanProgress.ByVal
    fun uapmd_set_remote_scanner_executable(path: String?)
    fun uapmd_app_last_plugin_scan_error(app: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_app_cancel_plugin_scanning(app: Pointer?)
    fun uapmd_app_stop_plugin_scanning(app: Pointer?)
    fun uapmd_app_generate_scan_report(app: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_app_clear_plugin_blocklist(app: Pointer?)
    fun uapmd_app_blocklist_count(app: Pointer?): Int
    fun uapmd_app_refresh_master_tempo_map(app: Pointer?): Double
    fun uapmd_app_master_tempo_point_count(app: Pointer?): Int
    fun uapmd_app_get_master_tempo_point(app: Pointer?, index: Int, out: UapmdTempoPoint): Boolean
    fun uapmd_app_master_time_signature_count(app: Pointer?): Int
    fun uapmd_app_get_master_time_signature(app: Pointer?, index: Int, out: UapmdTimeSignaturePoint): Boolean
    fun uapmd_app_get_blocklist_entry(app: Pointer?, index: Int, out: UapmdBlocklistEntry): Boolean
    fun uapmd_app_unblock_plugin_from_blocklist(app: Pointer?, entryId: String): Boolean

    fun uapmd_app_is_track_muted(app: Pointer?, trackIndex: Int): Boolean
    fun uapmd_app_is_track_solo(app: Pointer?, trackIndex: Int): Boolean
    fun uapmd_app_set_track_muted(app: Pointer?, trackIndex: Int, muted: Boolean): Boolean
    fun uapmd_app_set_track_solo(app: Pointer?, trackIndex: Int, solo: Boolean): Boolean
    // ── JS runtime ──────────────────────────────────────────────────────────
    fun uapmd_js_runtime_create(): Pointer?
    fun uapmd_js_runtime_destroy(rt: Pointer?)
    fun uapmd_js_runtime_ensure_api_bootstrapped(rt: Pointer?): Boolean
    fun uapmd_js_runtime_reinitialize(rt: Pointer?)
    fun uapmd_js_runtime_evaluate(rt: Pointer?, code: String?, userData: Pointer?, resolver: JsModuleResolver?): UapmdJsResult.ByVal
    fun uapmd_js_runtime_register_parameter_listener(rt: Pointer?, instanceId: Int)
    fun uapmd_js_runtime_unregister_parameter_listener(rt: Pointer?, instanceId: Int)
    fun uapmd_js_runtime_register_all_parameter_listeners(rt: Pointer?)
    fun uapmd_js_runtime_unregister_all_parameter_listeners(rt: Pointer?)
    fun uapmd_js_runtime_register_metadata_listener(rt: Pointer?, instanceId: Int)
    fun uapmd_js_runtime_unregister_metadata_listener(rt: Pointer?, instanceId: Int)
    fun uapmd_js_runtime_register_all_metadata_listeners(rt: Pointer?)
    fun uapmd_js_runtime_unregister_all_metadata_listeners(rt: Pointer?)

    // ── MCP ─────────────────────────────────────────────────────────────────
    fun uapmd_mcp_is_supported(): Boolean
    fun uapmd_mcp_has_http_server(): Boolean
    fun uapmd_mcp_server_create(port: Int): Pointer?
    fun uapmd_mcp_client_create(relayUrl: String?, autoReconnect: Boolean): Pointer?
    fun uapmd_mcp_server_destroy(mcp: Pointer?)
    fun uapmd_mcp_server_start(mcp: Pointer?)
    fun uapmd_mcp_server_stop(mcp: Pointer?)
    fun uapmd_mcp_server_mode(mcp: Pointer?): Int
    fun uapmd_mcp_server_connection_state(mcp: Pointer?): Int
    fun uapmd_mcp_server_port(mcp: Pointer?): Int
    fun uapmd_mcp_server_status_message(mcp: Pointer?): String?
    fun uapmd_mcp_server_process_main_thread_queue(mcp: Pointer?)

    fun uapmd_app_add_track(app: Pointer?, userData: Pointer?, callback: TrackMutationCb?)
    fun uapmd_app_remove_track(app: Pointer?, trackIndex: Int, userData: Pointer?, callback: TrackMutationCb?)
    fun uapmd_app_remove_all_tracks(app: Pointer?, userData: Pointer?, callback: TrackClearCb?)

    fun uapmd_app_timeline_track_count(app: Pointer?): Int
    fun uapmd_app_get_timeline_track(app: Pointer?, index: Int): Pointer?
    fun uapmd_app_get_master_timeline_track(app: Pointer?): Pointer?
    fun uapmd_app_get_timeline_state(app: Pointer?, out: UapmdTimelineState): Boolean

    fun uapmd_app_history_state(app: Pointer?, out: UapmdUndoState): Boolean
    fun uapmd_app_undo(app: Pointer?, userData: Pointer?, callback: HistoryMutationCb?)
    fun uapmd_app_redo(app: Pointer?, userData: Pointer?, callback: HistoryMutationCb?)

    fun uapmd_app_create_plugin_instance(app: Pointer?, format: String?, pluginId: String?, trackIndex: Int, config: UapmdPluginInstanceConfig?, userData: Pointer?, callback: InstanceCreatedCb?)
    fun uapmd_app_remove_plugin_instance(app: Pointer?, instanceId: Int)
    fun uapmd_app_set_audio_processing_mode(app: Pointer?, instanceId: Int, mode: Int): UapmdOpResult.ByVal
    fun uapmd_app_get_instance_group(app: Pointer?, instanceId: Int): Byte
    fun uapmd_app_set_instance_group(app: Pointer?, instanceId: Int, group: Byte): Boolean
    fun uapmd_app_enable_ump_device(app: Pointer?, instanceId: Int, deviceName: String?)
    fun uapmd_app_disable_ump_device(app: Pointer?, instanceId: Int)
    fun uapmd_app_request_show_instance_details(app: Pointer?, instanceId: Int)
    fun uapmd_app_request_show_plugin_ui(app: Pointer?, instanceId: Int)
    fun uapmd_app_hide_plugin_ui(app: Pointer?, instanceId: Int)

    fun uapmd_app_load_project(app: Pointer?, filePath: String?): UapmdAppProjectResult.ByVal
    fun uapmd_app_save_project_sync(app: Pointer?, filePath: String?): UapmdAppProjectResult.ByVal
    fun uapmd_app_save_project(app: Pointer?, filePath: String?, userData: Pointer?, callback: ProjectSaveCb?)
    fun uapmd_app_save_project_to_document(app: Pointer?, handle: UapmdDocumentHandle?, userData: Pointer?, callback: DocumentWriteCb?)
    fun uapmd_app_load_project_from_resolved_path(app: Pointer?, filePath: String?, bundleMediaOnSave: Boolean, userData: Pointer?, callback: ProjectSaveCb?)
    fun uapmd_app_load_project_from_document(app: Pointer?, handle: UapmdDocumentHandle?, userData: Pointer?, callback: ProjectSaveCb?)
    fun uapmd_app_new_project(app: Pointer?): UapmdAppProjectResult.ByVal

    // ══ Timeline clip selection and clipboard ═══════════════════════════════

    fun uapmd_app_is_timeline_clip_selected(app: Pointer?, trackIndex: Int, clipId: Int): Boolean
    fun uapmd_app_selected_timeline_clips(app: Pointer?, out: UapmdTimelineClipTarget?, outCount: Int): Int
    fun uapmd_app_select_timeline_clips(app: Pointer?, clips: UapmdTimelineClipTarget?, clipCount: Int, additive: Boolean, toggle: Boolean)
    fun uapmd_app_clear_timeline_clip_selection(app: Pointer?)
    fun uapmd_app_select_timeline_midi_clip(app: Pointer?, trackIndex: Int, clipId: Int): Boolean
    fun uapmd_app_selected_timeline_midi_clip(app: Pointer?, out: UapmdTimelineClipTarget): Boolean
    fun uapmd_app_timeline_clipboard_count(app: Pointer?): Int
    fun uapmd_app_clear_timeline_clipboard(app: Pointer?)
    fun uapmd_app_copy_selected_timeline_clips(app: Pointer?): Boolean
    fun uapmd_app_delete_selected_timeline_clips(app: Pointer?, cut: Boolean, changedTracks: IntArray?, changedTrackCount: IntArray): Boolean
    fun uapmd_app_timeline_paste_destinations(app: Pointer?, trackIndex: Int, originalTracks: Boolean, out: IntArray?, outCount: Int): Int
    fun uapmd_app_paste_timeline_clips(app: Pointer?, trackIndex: Int, positionSeconds: Double, originalTracks: Boolean, pasted: UapmdTimelineClipTarget?, pastedCount: IntArray): Boolean
    fun uapmd_app_last_timeline_clip_error(): String?

    // ══ Piano roll editing session ══════════════════════════════════════════

    fun uapmd_app_piano_roll_clip_snapshot(app: Pointer?, trackIndex: Int, clipId: Int, fallbackDurationSeconds: Double): Pointer?
    fun uapmd_piano_roll_snapshot_destroy(snapshot: Pointer?)
    fun uapmd_piano_roll_snapshot_ready(snapshot: Pointer?): Boolean
    fun uapmd_piano_roll_snapshot_error(snapshot: Pointer?): String?
    fun uapmd_piano_roll_snapshot_duration_seconds(snapshot: Pointer?): Double
    fun uapmd_piano_roll_snapshot_min_note(snapshot: Pointer?): Byte
    fun uapmd_piano_roll_snapshot_max_note(snapshot: Pointer?): Byte
    fun uapmd_piano_roll_snapshot_note_count(snapshot: Pointer?): Int
    fun uapmd_piano_roll_snapshot_get_note(snapshot: Pointer?, index: Int, out: UapmdPianoRollNote): Boolean

    fun uapmd_app_open_piano_roll_session(app: Pointer?, trackIndex: Int, clipId: Int): Pointer?
    fun uapmd_app_find_piano_roll_session(app: Pointer?, trackIndex: Int, clipId: Int): Pointer?
    fun uapmd_app_close_piano_roll_session(app: Pointer?, trackIndex: Int, clipId: Int)

    fun uapmd_piano_roll_session_matches_source(session: Pointer?, snapshot: Pointer?): Boolean
    fun uapmd_piano_roll_session_load_notes(session: Pointer?, snapshot: Pointer?)
    fun uapmd_piano_roll_session_note_count(session: Pointer?): Int
    fun uapmd_piano_roll_session_get_note(session: Pointer?, index: Int, out: UapmdPianoRollNote): Boolean
    fun uapmd_piano_roll_session_is_note_selected(session: Pointer?, index: Int): Boolean
    fun uapmd_piano_roll_session_selection_context(session: Pointer?): Long
    fun uapmd_piano_roll_session_clip_reference_id(session: Pointer?): String?
    fun uapmd_piano_roll_session_note_reference_id(session: Pointer?, index: Int): String?
    fun uapmd_piano_roll_session_is_object_selected(session: Pointer?, referenceId: String?): Boolean
    fun uapmd_piano_roll_session_select_object(session: Pointer?, referenceId: String?, additive: Boolean, toggle: Boolean)
    fun uapmd_piano_roll_session_sync_selection(session: Pointer?)
    fun uapmd_piano_roll_session_selected_note_count(session: Pointer?): Int
    fun uapmd_piano_roll_session_focused_note(session: Pointer?): Int
    fun uapmd_piano_roll_session_set_focused_note(session: Pointer?, index: Int)
    fun uapmd_piano_roll_session_duration_seconds(session: Pointer?): Double
    fun uapmd_piano_roll_session_min_note(session: Pointer?): Byte
    fun uapmd_piano_roll_session_max_note(session: Pointer?): Byte
    fun uapmd_piano_roll_session_clipboard_count(session: Pointer?): Int
    fun uapmd_piano_roll_session_dirty(session: Pointer?): Boolean
    fun uapmd_piano_roll_session_error(session: Pointer?): String?
    fun uapmd_piano_roll_session_select_note(session: Pointer?, index: Int, additive: Boolean, toggle: Boolean)
    fun uapmd_piano_roll_session_perform_action(session: Pointer?, action: Int, pasteSeconds: Double)
    fun uapmd_piano_roll_session_create_note(session: Pointer?, startSeconds: Double, durationSeconds: Double, note: Byte, velocity: Float)
    fun uapmd_piano_roll_session_delete_note(session: Pointer?, index: Int)
    fun uapmd_piano_roll_session_resize_note(session: Pointer?, index: Int, startSeconds: Double, durationSeconds: Double, note: Byte)
    fun uapmd_piano_roll_session_set_note_velocity(session: Pointer?, index: Int, velocity: Float)
    fun uapmd_piano_roll_session_begin_drag(session: Pointer?)
    fun uapmd_piano_roll_session_move_selection(session: Pointer?, timeDeltaSeconds: Double, pitchDelta: Int)
    fun uapmd_piano_roll_session_cancel_drag(session: Pointer?)
    fun uapmd_piano_roll_session_finish_drag(session: Pointer?, index: Int, originalStart: Double, originalEnd: Double, originalNote: Byte)
    fun uapmd_piano_roll_session_commit(session: Pointer?, app: Pointer?): Boolean
    fun uapmd_app_record_piano_roll_commit_source(app: Pointer?, trackIndex: Int, clipId: Int)
    fun uapmd_app_piano_roll_source_matches_last_edit(app: Pointer?): Boolean
    fun uapmd_app_clear_piano_roll_commit_source(app: Pointer?)

    // ══ Assorted AppModel accessors ═════════════════════════════════════════

    fun uapmd_app_get_midi_input_ports(app: Pointer?, out: UapmdMidiPortInfo?, outCount: Int): Int
    fun uapmd_app_get_midi_output_ports(app: Pointer?, out: UapmdMidiPortInfo?, outCount: Int): Int
    fun uapmd_app_is_track_hidden(app: Pointer?, trackIndex: Int): Boolean
    fun uapmd_transport_jump(tc: Pointer?, positionSeconds: Double)
    fun uapmd_transport_set_loop(tc: Pointer?, startSeconds: Double, endSeconds: Double)
    fun uapmd_transport_set_looping(tc: Pointer?, enabled: Byte)
    fun uapmd_transport_is_looping(tc: Pointer?): Boolean
    fun uapmd_transport_loop_start_seconds(tc: Pointer?): Double
    fun uapmd_transport_loop_end_seconds(tc: Pointer?): Double
    fun uapmd_app_timeline_content_bounds(app: Pointer?): UapmdTimelineContentBounds.ByVal
    fun uapmd_app_get_devices(app: Pointer?, out: UapmdDeviceEntry?, outCount: Int): Int
    fun uapmd_app_get_device_for_instance(app: Pointer?, instanceId: Int, out: UapmdDeviceEntry): Boolean
    fun uapmd_app_update_device_label(app: Pointer?, instanceId: Int, label: String?)
    fun uapmd_app_load_plugin_state_sync(app: Pointer?, instanceId: Int, filepath: String?): UapmdPluginStateResult.ByVal
    fun uapmd_app_save_plugin_state_sync(app: Pointer?, instanceId: Int, filepath: String?): UapmdPluginStateResult.ByVal
    fun uapmd_app_mark_plugin_instance_track_dirty(app: Pointer?, instanceId: Int)
    fun uapmd_app_load_plugin_state(app: Pointer?, instanceId: Int, filepath: String?, userData: Pointer?, callback: PluginStateCb?)
    fun uapmd_app_save_plugin_state(app: Pointer?, instanceId: Int, filepath: String?, userData: Pointer?, callback: PluginStateCb?)
    fun uapmd_app_load_plugin_state_from_document(app: Pointer?, instanceId: Int, handle: UapmdDocumentHandle?, userData: Pointer?, callback: PluginStateCb?)
    fun uapmd_app_save_plugin_state_to_document(app: Pointer?, instanceId: Int, handle: UapmdDocumentHandle?, userData: Pointer?, callback: PluginStateCb?)
    fun uapmd_app_master_tempo_map(app: Pointer?): Pointer?

    fun uapmd_app_get_midi_clip_ump_events(app: Pointer?, trackIndex: Int, clipId: Int): UapmdUmpEventsResult.ByVal
    fun uapmd_app_add_ump_event_to_clip(app: Pointer?, trackIndex: Int, clipId: Int, tick: Long, words: IntArray?, wordCount: Int): Boolean
    fun uapmd_app_remove_ump_event_from_clip(app: Pointer?, trackIndex: Int, clipId: Int, eventIndex: Int): Boolean
    fun uapmd_app_remove_clip_from_track(app: Pointer?, trackIndex: Int, clipId: Int): Boolean
    fun uapmd_app_add_clip_to_track(app: Pointer?, trackIndex: Int, position: UapmdTimelinePosition.ByVal, reader: Pointer?, filepath: String?): UapmdClipAddResult.ByVal
    fun uapmd_app_add_midi_clip_to_track(app: Pointer?, trackIndex: Int, position: UapmdTimelinePosition.ByVal, filepath: String?): UapmdClipAddResult.ByVal
    fun uapmd_app_add_midi_clip_from_data(
        app: Pointer?, trackIndex: Int, position: UapmdTimelinePosition.ByVal,
        umpEvents: IntArray?, umpEventCount: Int,
        tickTimestamps: LongArray?, tickCount: Int,
        tickResolution: Int, clipTempo: Double,
        tempoChanges: UapmdMidiTempoChange?, tempoChangeCount: Int,
        timeSigChanges: UapmdMidiTimeSigChange?, timeSigChangeCount: Int,
        clipName: String?, needsFileSave: Boolean
    ): UapmdClipAddResult.ByVal
    fun uapmd_app_add_device_input_to_track(app: Pointer?, trackIndex: Int, channelIndices: IntArray?, channelCount: Int): Int
    fun uapmd_app_master_marker_count(app: Pointer?): Int
    fun uapmd_app_get_master_marker(app: Pointer?, index: Int, out: UapmdClipMarker): Boolean
    fun uapmd_app_set_master_track_markers_with_validation(app: Pointer?, markers: UapmdClipMarker?, count: Int): UapmdOpResult.ByVal
    fun uapmd_app_start_render_to_file(app: Pointer?, settings: UapmdAppRenderSettings): Boolean
    fun uapmd_app_cancel_render_to_file(app: Pointer?)
    fun uapmd_app_get_render_to_file_status(app: Pointer?): UapmdAppRenderStatus.ByVal
    fun uapmd_app_clear_completed_render_status(app: Pointer?)
    fun uapmd_app_request_show_track_graph(app: Pointer?, trackIndex: Int)
    fun uapmd_app_create_empty_midi_clip(app: Pointer?, trackIndex: Int, positionSamples: Long, tickResolution: Int, bpm: Double): UapmdClipAddResult.ByVal

    fun uapmd_app_ensure_track_uses_editor_graph(app: Pointer?, trackIndex: Int): Boolean
    fun uapmd_app_revert_track_to_simple_graph(app: Pointer?, trackIndex: Int): Boolean
    fun uapmd_app_get_track_graph_connections(app: Pointer?, trackIndex: Int): UapmdGraphConnectionsResult.ByVal
    fun uapmd_app_get_track_graph_nodes(app: Pointer?, trackIndex: Int): UapmdGraphNodesResult.ByVal
    fun uapmd_app_connect_track_graph(app: Pointer?, trackIndex: Int, connection: UapmdGraphConnection?): UapmdOpResult.ByVal
    fun uapmd_app_disconnect_track_graph_connection(app: Pointer?, trackIndex: Int, connectionId: Long): UapmdOpResult.ByVal

    fun uapmd_app_get_clip_audio_events(app: Pointer?, trackIndex: Int, clipId: Int): UapmdClipAudioEventsResult.ByVal
    fun uapmd_app_set_clip_audio_events(app: Pointer?, trackIndex: Int, clipId: Int, markers: UapmdClipMarker?, markerCount: Int, warps: UapmdAudioWarpPoint?, warpCount: Int): UapmdOpResult.ByVal

    // ══ additions for uapmd f5d490d ════════════════════════════════════════════════

    fun uapmd_midi_api_supports_dynamic_ump_endpoints(apiName: String?): Boolean
    fun uapmd_engine_audio_workers_configure(engine: Pointer?, workerCount: Int): Boolean
    fun uapmd_engine_audio_workers_count(engine: Pointer?): Int
    fun uapmd_engine_audio_workers_stop_on_deadline(engine: Pointer?): Boolean
    fun uapmd_engine_audio_workers_set_stop_on_deadline(engine: Pointer?, enabled: Boolean)
    fun uapmd_engine_audio_workers_wait(engine: Pointer?)
    fun uapmd_engine_audio_workers_fault(engine: Pointer?): Int
    fun uapmd_engine_audio_workers_reset_fault(engine: Pointer?)
    fun uapmd_engine_dropped_plugin_parameter_notification_count(engine: Pointer?): Int
    fun uapmd_engine_dropped_plugin_preset_request_count(engine: Pointer?): Int

    fun uapmd_app_register_virtual_midi_devices_addin()
    fun uapmd_addin_manager_register_app_model(mgr: Pointer?, app: Pointer?)
    fun uapmd_app_virtual_midi_devices_enabled(app: Pointer?): Boolean
    fun uapmd_app_auto_create_virtual_midi_devices(app: Pointer?): Boolean
    fun uapmd_app_set_auto_create_virtual_midi_devices(app: Pointer?, enabled: Boolean)
    fun uapmd_app_set_show_virtual_midi_devices_callback(app: Pointer?, userData: Pointer?, callback: ShowVirtualMidiDevicesCb?)
    fun uapmd_app_document_provider(app: Pointer?): Pointer?

    fun uapmd_addin_manager_register_project_command_registry(mgr: Pointer?, reg: Pointer?)
    fun uapmd_panel_registry_create(): Pointer?
    fun uapmd_panel_registry_destroy(reg: Pointer?)
    fun uapmd_addin_manager_register_panel_registry(mgr: Pointer?, reg: Pointer?)
    fun uapmd_panel_registry_update(reg: Pointer?)
    fun uapmd_panel_registry_clear_retained_panels(reg: Pointer?)

    fun uapmd_augene2_available(): Boolean
    fun uapmd_augene2_register_project_service(timeline: Pointer?, panels: Pointer?)
    fun uapmd_augene2_integration(): Pointer?
    fun uapmd_augene2_integration_release(integration: Pointer?)
    fun uapmd_augene2_integration_is_open(integration: Pointer?): Boolean
    fun uapmd_augene2_integration_set_open(integration: Pointer?, open: Boolean)
    fun uapmd_augene2_integration_busy(integration: Pointer?): Boolean
    fun uapmd_augene2_integration_compiling(integration: Pointer?): Boolean
    fun uapmd_augene2_integration_source_count(integration: Pointer?): Int
    fun uapmd_augene2_integration_get_source(integration: Pointer?, index: Int, out: UapmdAugene2Source): Boolean
    fun uapmd_augene2_integration_track_mapping_count(integration: Pointer?): Int
    fun uapmd_augene2_integration_get_track_mapping(integration: Pointer?, index: Int, out: UapmdAugene2TrackMapping): Boolean
    fun uapmd_augene2_integration_status(integration: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_augene2_integration_diagnostic_count(integration: Pointer?): Int
    fun uapmd_augene2_integration_get_diagnostic(integration: Pointer?, index: Int, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_augene2_integration_resource_folder(integration: Pointer?, buf: ByteArray?, bufSize: Long): Long
    fun uapmd_augene2_integration_set_resource_folder(integration: Pointer?, folder: String?)
    fun uapmd_augene2_integration_import_sources(integration: Pointer?, compile: Boolean)
    fun uapmd_augene2_integration_relink_source(integration: Pointer?, path: String?)
    fun uapmd_augene2_integration_remove_source(integration: Pointer?, path: String?)
    fun uapmd_augene2_integration_compile(integration: Pointer?)

    fun uapmd_document_provider_read(provider: Pointer?, handle: UapmdDocumentHandle.ByValue, userData: Pointer?, callback: DocumentReadCb?)
    fun uapmd_document_provider_pick_folder(provider: Pointer?, userData: Pointer?, callback: FolderPickCb?)
    fun uapmd_document_provider_folder_paths_are_usable(provider: Pointer?): Boolean
    fun uapmd_document_provider_list_folder_documents(provider: Pointer?, token: String?, userData: Pointer?, callback: FolderPickCb?)
    fun uapmd_document_provider_release_folder(provider: Pointer?, token: String?)

    fun uapmd_app_plugin_scan_tool(app: Pointer?): Pointer?
    fun uapmd_app_refresh_fast_scanned_plugins(app: Pointer?, userData: Pointer?, callback: CatalogRefreshCb?)

    fun uapmd_jsfx_available(): Boolean
    fun uapmd_jsfx_set_editor_font_data(data: ByteArray?, size: Long)
    fun uapmd_jsfx_uses_own_font_backend(): Boolean
    fun uapmd_jsfx_user_content_directory(): String?
    fun uapmd_jsfx_looks_like_archive(fileName: String?): Boolean
    fun uapmd_jsfx_import_content(fileName: String?, data: ByteArray?, size: Long, subdirectory: String?, out: UapmdJsfxImportResult)
    fun uapmd_jsfx_folder_mirror_root(): String?
    fun uapmd_jsfx_registered_folder_count(): Int
    fun uapmd_jsfx_get_registered_folder(index: Int, out: UapmdJsfxRegisteredFolder): Boolean
    fun uapmd_jsfx_register_folder(token: String?, name: String?): String?
    fun uapmd_jsfx_unregister_folder(token: String?)
    fun uapmd_jsfx_clear_folder_mirror(name: String?): Boolean
    fun uapmd_jsfx_write_folder_mirror_file(name: String?, relativePath: String?, data: ByteArray?, size: Long, out: UapmdJsfxImportResult)
    fun uapmd_app_jsfx_plugin_format(app: Pointer?): Pointer?
    fun uapmd_jsfx_format_set_search_paths(format: Pointer?, paths: Array<String>?, count: Int, alsoUseDefaults: Boolean)
    fun uapmd_jsfx_format_search_path_count(format: Pointer?): Int
    fun uapmd_jsfx_format_get_search_path(format: Pointer?, index: Int): String?
    fun uapmd_jsfx_format_use_default_search_paths(format: Pointer?): Boolean
    fun uapmd_jsfx_format_default_search_path_count(format: Pointer?): Int
    fun uapmd_jsfx_format_get_default_search_path(format: Pointer?, index: Int): String?
    fun uapmd_jsfx_format_duplicate_listing(format: Pointer?): Int
    fun uapmd_jsfx_format_set_duplicate_listing(format: Pointer?, value: Int)
    fun uapmd_app_sync_jsfx_registered_folders(app: Pointer?, userData: Pointer?, callback: JsfxFolderSyncCb?)
}
