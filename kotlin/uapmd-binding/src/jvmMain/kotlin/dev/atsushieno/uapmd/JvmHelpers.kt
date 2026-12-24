package dev.atsushieno.uapmd

import dev.atsushieno.uapmd.jna.UapmdLibrary
import dev.atsushieno.uapmd.jna.UapmdTimelinePosition

internal val lib: UapmdLibrary get() = UapmdLibrary.INSTANCE

/**
 * Calls a C string-getter function that follows the two-call convention:
 *   - first call with null/0 returns required buffer size (including NUL)
 *   - second call with allocated buffer fills it and returns chars written (excluding NUL)
 */
internal fun readJvmString(fn: (buf: ByteArray?, size: Long) -> Long): String {
    val needed = fn(null, 0L).toInt()
    if (needed <= 0) return ""
    val buf = ByteArray(needed)
    fn(buf, needed.toLong())
    return String(buf, 0, needed - 1, Charsets.UTF_8)
}

internal fun TimelinePosition.toJvmByVal(): UapmdTimelinePosition.ByVal =
    UapmdTimelinePosition.ByVal().also {
        it.samples = samples
        it.legacy_beats = legacyBeats
    }

internal fun UapmdTimelinePosition.toKotlin(): TimelinePosition =
    TimelinePosition(samples, legacy_beats)


/** A one-shot error-only completion, kept reachable until the native side calls it. */
internal fun errorOnceCb(callback: (String?) -> Unit): dev.atsushieno.uapmd.jna.ErrorOnlyCb {
    lateinit var cb: dev.atsushieno.uapmd.jna.ErrorOnlyCb
    cb = object : dev.atsushieno.uapmd.jna.ErrorOnlyCb {
        override fun invoke(error: String?, userData: com.sun.jna.Pointer?) {
            liveAppCallbacks.remove(cb)
            callback(error)
        }
    }
    liveAppCallbacks.add(cb)
    return cb
}

internal fun dev.atsushieno.uapmd.jna.UapmdProjectDocumentEvent.toKotlin(): ProjectDocumentEvent =
    ProjectDocumentEvent(
        kind = kind,
        type = type ?: "",
        revision = revision.toULong(),
        previousRevision = previous_revision.toULong(),
        fullResyncRecommended = full_resync_recommended != 0.toByte(),
        projectId = project_id,
        trackId = track_id,
        clipId = clip_id,
        audioSourceId = audio_source_id,
        trackIndex = if (has_track_index != 0.toByte()) track_index else null,
        clipNumericId = if (has_clip_numeric_id != 0.toByte()) clip_numeric_id else null,
        details = if (detail_count == 0) emptyMap() else
            dev.atsushieno.uapmd.jna.UapmdProjectDocumentEventDetail(details).toArray(detail_count).associate {
                val detail = it as dev.atsushieno.uapmd.jna.UapmdProjectDocumentEventDetail
                (detail.key ?: "") to detail.toKotlinValue()
            }
    )

private fun dev.atsushieno.uapmd.jna.UapmdProjectDocumentEventDetail.toKotlinValue(): Any = when (type) {
    ProjectDocumentEventValueType.Bool -> bool_value != 0.toByte()
    ProjectDocumentEventValueType.Int64 -> int64_value
    ProjectDocumentEventValueType.Double -> double_value
    ProjectDocumentEventValueType.String -> string_value ?: ""
    ProjectDocumentEventValueType.StringList ->
        string_list_value?.getStringArray(0, string_list_count)?.toList().orEmpty()
    else -> error("Unknown document event value type $type")
}

/** Keeps a native listener and its JNA callback alive until closed. */
internal class JvmNativeListener(
    private val callback: Any,
    private val remove: () -> Unit
) : AutoCloseable {
    private var closed = false
    init { liveAppCallbacks.add(callback) }
    override fun close() {
        if (closed) return
        closed = true
        remove()
        liveAppCallbacks.remove(callback)
    }
}
