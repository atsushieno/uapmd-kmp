@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package dev.atsushieno.uapmd

import kotlinx.cinterop.*
import uapmd.*

// Callback plumbing for plug-in reload, project save options and document events.

/** One-shot error-only completion; user_data is a StableRef to `(String?) -> Unit`. */
internal val nativeErrorOnceTrampoline =
    staticCFunction<CPointer<ByteVar>?, COpaquePointer?, Unit> { error, userData ->
        if (userData != null) {
            val ref = userData.asStableRef<(String?) -> Unit>()
            ref.get()(error?.toKString())
            ref.dispose()
        }
    }

internal class NativeReloadCallbacks(
    val beforeRelease: (Int) -> Unit,
    val completed: (String?) -> Unit
)

internal val nativeReleaseTrampoline =
    staticCFunction<Int, COpaquePointer?, Unit> { instanceId, userData ->
        userData?.asStableRef<NativeReloadCallbacks>()?.get()?.beforeRelease?.invoke(instanceId)
    }

internal val nativeReloadCompletedTrampoline =
    staticCFunction<CPointer<ByteVar>?, COpaquePointer?, Unit> { error, userData ->
        if (userData != null) {
            val ref = userData.asStableRef<NativeReloadCallbacks>()
            ref.get().completed(error?.toKString())
            ref.dispose()
        }
    }

internal class NativeSaveCallbacks(
    val recoveryAudioPath: ((String) -> String)?,
    val callback: (ProjectResult) -> Unit
)

internal val nativeRecoveryAudioPathTrampoline =
    staticCFunction<CPointer<ByteVar>?, uapmd_recovery_audio_path_result_t?, COpaquePointer?, Unit> { source, result, userData ->
        val map = userData?.asStableRef<NativeSaveCallbacks>()?.get()?.recoveryAudioPath ?: return@staticCFunction
        val (path, error) = mapRecoveryAudioPath(map, source?.toKString() ?: "")
        uapmd_recovery_audio_path_set_result(result, path, error)
    }

internal val nativeSaveDoneTrampoline =
    staticCFunction<Boolean, CPointer<ByteVar>?, COpaquePointer?, Unit> { success, error, userData ->
        if (userData != null) {
            val ref = userData.asStableRef<NativeSaveCallbacks>()
            ref.get().callback(ProjectResult(success, error?.toKString()))
            ref.dispose()
        }
    }

internal val nativeProjectLoadedTrampoline =
    staticCFunction<COpaquePointer?, Unit> { userData ->
        userData?.asStableRef<() -> Unit>()?.get()?.invoke()
    }

private fun uapmd_project_document_event_detail_t.toKotlinValue(): Any = when (type) {
    ProjectDocumentEventValueType.Bool -> bool_value
    ProjectDocumentEventValueType.Int64 -> int64_value
    ProjectDocumentEventValueType.Double -> double_value
    ProjectDocumentEventValueType.String -> string_value?.toKString() ?: ""
    ProjectDocumentEventValueType.StringList ->
        List(string_list_count.toInt()) { string_list_value!![it]?.toKString() ?: "" }
    else -> error("Unknown document event value type $type")
}

internal val nativeDocumentEventTrampoline =
    staticCFunction<CPointer<uapmd_project_document_event_t>?, COpaquePointer?, Unit> { event, userData ->
        val listener = userData?.asStableRef<ProjectDocumentEventListener>()?.get() ?: return@staticCFunction
        val e = event?.pointed ?: return@staticCFunction
        dispatchProjectDocumentEvent(listener, e.kind) {
            ProjectDocumentEvent(
                kind = e.kind,
                type = e.type?.toKString() ?: "",
                revision = e.revision,
                previousRevision = e.previous_revision,
                fullResyncRecommended = e.full_resync_recommended,
                projectId = e.project_id?.toKString(),
                trackId = e.track_id?.toKString(),
                clipId = e.clip_id?.toKString(),
                audioSourceId = e.audio_source_id?.toKString(),
                trackIndex = if (e.has_track_index) e.track_index else null,
                clipNumericId = if (e.has_clip_numeric_id) e.clip_numeric_id else null,
                details = (0 until e.detail_count.toInt()).associate {
                    val detail = e.details!![it]
                    (detail.key?.toKString() ?: "") to detail.toKotlinValue()
                }
            )
        }
    }

/** Keeps a native listener's StableRef until closed. */
internal class NativeListenerHandle(
    private val ref: StableRef<*>,
    private val remove: () -> Unit
) : AutoCloseable {
    private var closed = false
    override fun close() {
        if (closed) return
        closed = true
        remove()
        ref.dispose()
    }
}
