package dev.atsushieno.uapmd

data class ParameterNamedValue(val value: Double, val name: String)

data class ParameterMetadata(
    val index: UInt,
    val stableId: String,
    val name: String,
    val path: String,
    val defaultPlainValue: Double,
    val minPlainValue: Double,
    val maxPlainValue: Double,
    val automatable: Boolean,
    val hidden: Boolean,
    val discrete: Boolean,
    val namedValues: List<ParameterNamedValue>
)

data class PresetMetadata(
    val bank: UByte,
    val index: UInt,
    val stableId: String,
    val name: String,
    val path: String
)

object StateContextType {
    const val Remember: Int = 0
    const val Copyable: Int = 1
    const val Preset: Int = 2
    const val Project: Int = 3
}

data class CatalogEntry(
    val format: String,
    val pluginId: String,
    val displayName: String,
    val vendor: String = "",
    val productUrl: String = "",
    /** A path, or a URL for remote formats (WebCLAP); empty where there is no bundle (AU). */
    val bundlePath: String = ""
)

data class UiSize(val width: UInt, val height: UInt)

object AudioIoDirection {
    const val Input: Int = 1
    const val Output: Int = 2
    const val Duplex: Int = 3
}

data class AudioDeviceInfo(
    val directions: Int,
    val id: Int,
    val name: String,
    val sampleRate: UInt,
    val channels: UInt
)

/** A tempo change on the master track; `uapmd_tempo_point_t`. */
data class TempoPoint(val timeSeconds: Double, val tickPosition: Long, val bpm: Double)

/** A time-signature change on the master track; `uapmd_time_signature_point_t`. */
data class TimeSignaturePoint(
    val timeSeconds: Double,
    val tickPosition: Long,
    val numerator: Int,
    val denominator: Int
)

data class BlocklistEntry(
    val id: String,
    val format: String,
    val pluginId: String,
    val reason: String
)

data class ClipAddResult(
    val clipId: Int,
    val sourceNodeId: Int,
    val success: Boolean,
    val error: String?
)

data class ProjectResult(val success: Boolean, val error: String?)

data class ContentBounds(
    val hasContent: Boolean,
    val firstSample: Long,
    val lastSample: Long,
    val firstSeconds: Double,
    val lastSeconds: Double
)

data class MidiNoteData(
    val startSeconds: Double,
    val durationSeconds: Double,
    val note: Int,
    val velocity: Float
)

data class TimelinePosition(val samples: Long, val legacyBeats: Double)

data class TimelineState(
    val playheadPosition: TimelinePosition,
    val isPlaying: Boolean,
    val loopEnabled: Boolean,
    val loopStart: TimelinePosition,
    val loopEnd: TimelinePosition,
    val tempo: Double,
    val timeSignatureNumerator: Int,
    val timeSignatureDenominator: Int,
    val sampleRate: Int
)

data class OfflineRenderSettings(
    val outputPath: String,
    val startSeconds: Double,
    val endSeconds: Double? = null,
    val useContentFallback: Boolean = true,
    val contentBoundsValid: Boolean = false,
    val contentStartSeconds: Double = 0.0,
    val contentEndSeconds: Double = 0.0,
    val tailSeconds: Double = 0.0,
    val enableSilenceStop: Boolean = false,
    val silenceDurationSeconds: Double = 3.0,
    val silenceThresholdDb: Double = -60.0,
    val sampleRate: Int = 44100,
    val bufferSize: UInt = 1024u,
    val outputChannels: UInt = 2u,
    val umpBufferSize: UInt = 8192u
)

data class OfflineRenderProgress(
    val progress: Double,
    val renderedSeconds: Double,
    val totalSeconds: Double,
    val renderedFrames: Long,
    val totalFrames: Long
)

/** `FrozenTrackManager::FrozenAudioSummary`: a measurement of a track's published frozen audio. */
data class FrozenAudioSummary(
    val startSample: Long,
    val frames: ULong,
    val channels: UInt,
    val peak: Float,
    val rms: Double
)

/** `uapmd_plugin_hosting::AudioProcessingMode`. */
object AudioProcessingMode {
    const val Realtime: Int = 0
    const val Offline: Int = 1
}

data class OfflineRenderResult(
    val success: Boolean,
    val canceled: Boolean,
    val renderedSeconds: Double,
    val errorMessage: String?,
    /** False when the render could not restart its plug-ins' processing afterwards; AppModel then keeps the audio engine off. */
    val pluginProcessingRestored: Boolean = true
)

data class AudioFileProperties(
    val numFrames: Long,
    val numChannels: UInt,
    val sampleRate: UInt
)

object ClipType {
    const val Audio: Int = 0
    const val Midi: Int = 1
}

/** `uapmd_anchor_origin_t`: which end of the anchor the offset is measured from. */
object AnchorOrigin {
    const val Start: Int = 0
    const val End: Int = 1
}

data class ClipData(
    val clipId: Int,
    val positionSamples: Long,
    val positionLegacyBeats: Double,
    val durationSamples: Long,
    val gain: Double,
    val muted: Boolean,
    val name: String,
    val filepath: String,
    val clipType: Int,
    /** Stable document id, the handle anchors and history refer to clips by. */
    val referenceId: String = "",
    /** Empty when the clip is anchored to its track rather than to another clip. */
    val anchorReferenceId: String = "",
    val anchorOrigin: Int = AnchorOrigin.Start,
    val anchorOffsetSamples: Long = 0L,
    /** Where in the source the clip starts; non-zero once its start is trimmed. */
    val sourceOffsetSamples: Long = 0L
)

/**
 * Progress of a slow plug-in scan, mirroring `AppModel::SlowScanProgressState`.
 *
 * A slow scan walks every bundle on the machine and can run for minutes, so
 * "scanning" on its own cannot tell a long scan from a stuck one. uapmd-app's
 * selector shows these counts and the bundle in hand throughout
 * (`PluginSelector.cpp:163-177`).
 */
data class SlowScanProgress(
    val running: Boolean = false,
    val processedBundles: UInt = 0u,
    val totalBundles: UInt = 0u,
    val currentBundle: String = ""
)

object ScanMode {
    const val InProcess: Int = 0
    const val Remote: Int = 1
}

object InstancingState {
    const val Created: Int = 0
    const val Preparing: Int = 1
    const val Ready: Int = 2
    const val Error: Int = 3
    const val Terminating: Int = 4
    const val Terminated: Int = 5
}
