package dev.atsushieno.uapmd

// Callback objects for uapmd_jni_reload.cpp. Their method names and descriptors are what the
// native side looks up, so keep them in sync with it.

internal class AndroidReloadCallbacks(
    private val release: (Int) -> Unit,
    private val done: (String?) -> Unit
) {
    @Suppress("unused") fun beforeRelease(instanceId: Int) = release(instanceId)
    @Suppress("unused") fun completed(error: String?) = done(error)
}

internal class AndroidSaveCallbacks(
    private val recoveryAudioPath: ((String) -> String)?,
    private val callback: (ProjectResult) -> Unit
) {
    @Suppress("unused")
    fun mapPath(source: String): Array<String?> {
        val map = recoveryAudioPath ?: return arrayOf(null, null)
        val (path, error) = mapRecoveryAudioPath(map, source)
        return arrayOf(path, error)
    }
    @Suppress("unused") fun done(success: Boolean, error: String?) = callback(ProjectResult(success, error))
}

internal class AndroidDocumentEventCallback(private val listener: ProjectDocumentEventListener) {
    @Suppress("unused")
    fun invoke(
        kind: Int, type: String?, revision: Long, previousRevision: Long, fullResyncRecommended: Boolean,
        projectId: String?, trackId: String?, clipId: String?, audioSourceId: String?,
        hasTrackIndex: Boolean, trackIndex: Int, hasClipNumericId: Boolean, clipNumericId: Int,
        details: Array<Any?>?
    ) = dispatchProjectDocumentEvent(listener, kind) {
        ProjectDocumentEvent(
            kind = kind,
            type = type ?: "",
            revision = revision.toULong(),
            previousRevision = previousRevision.toULong(),
            fullResyncRecommended = fullResyncRecommended,
            projectId = projectId,
            trackId = trackId,
            clipId = clipId,
            audioSourceId = audioSourceId,
            trackIndex = if (hasTrackIndex) trackIndex else null,
            clipNumericId = if (hasClipNumericId) clipNumericId else null,
            details = details.orEmpty().toList().chunked(2).associate { (key, value) ->
                key as String to if (value is Array<*>) value.map { it as String } else value!!
            }
        )
    }
}

internal class AndroidNativeListener(private val remove: () -> Unit) : AutoCloseable {
    private var closed = false
    override fun close() {
        if (closed) return
        closed = true
        remove()
    }
}
