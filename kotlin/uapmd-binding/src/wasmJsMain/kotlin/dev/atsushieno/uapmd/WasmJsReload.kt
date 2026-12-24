package dev.atsushieno.uapmd

// Plug-in reload, project save options and document/project-loaded listeners (uapmd 53db7413).

private fun wasmCString(ptr: Int): String? = if (ptr != 0) wasmMod.utf8ToString(ptr) else null

/** One-shot (const char* error, void* user_data); the table entry is freed once called. */
internal fun wasmErrorOncePtr(callback: (String?) -> Unit): Int {
    var ptr = 0
    ptr = makeCFunctionPtr(nextCallbackId(), "vii") { _: Int, errorPtr: Int, _: Int ->
        try {
            callback(wasmCString(errorPtr))
        } finally {
            removeCFunctionPtr(ptr)
        }
    }
    return ptr
}

/** Frees its table entries when closed. */
internal class WasmJsNativeListener(
    private val pointers: List<Int>,
    private val remove: () -> Unit
) : AutoCloseable {
    private var closed = false
    override fun close() {
        if (closed) return
        closed = true
        remove()
        pointers.forEach { removeCFunctionPtr(it) }
    }
}

// uapmd_project_document_event_detail_t (wasm32, emcc-verified, 48 bytes): char* key @0, i32 type @4,
// bool @8, i64 @16, double @24, char* string @32, u32 string_list_count @36, char** string_list @40.
private const val DOCUMENT_EVENT_DETAIL_SIZE = 48

private fun wasmReadDocumentEventDetail(ptr: Int): Pair<String, Any> {
    val mod = wasmMod
    fun i32(o: Int) = mod.getValue(ptr + o, "i32").toInt()
    val value: Any = when (val type = i32(4)) {
        ProjectDocumentEventValueType.Bool -> mod.getValue(ptr + 8, "i8").toInt() != 0
        ProjectDocumentEventValueType.Int64 -> (i32(16).toLong() and 0xFFFFFFFFL) or (i32(20).toLong() shl 32)
        ProjectDocumentEventValueType.Double -> mod.getValue(ptr + 24, "double")
        ProjectDocumentEventValueType.String -> wasmCString(i32(32)) ?: ""
        ProjectDocumentEventValueType.StringList -> List(i32(36)) { index ->
            wasmCString(mod.getValue(i32(40) + index * 4, "i32").toInt()) ?: ""
        }
        else -> error("Unknown document event value type $type")
    }
    return (wasmCString(i32(0)) ?: "") to value
}

// uapmd_project_document_event_t (wasm32, emcc-verified): i32 kind @0, char* type @4,
// u64 revision @8, u64 previous_revision @16, bool full_resync @24, char* ids @28/@32/@36/@40,
// bool has_track_index @44, i32 track_index @48, bool has_clip_numeric_id @52, i32 clip_numeric_id @56,
// u32 detail_count @60, uapmd_project_document_event_detail_t* details @64.
private fun wasmReadDocumentEvent(ptr: Int): ProjectDocumentEvent {
    val mod = wasmMod
    fun i32(o: Int) = mod.getValue(ptr + o, "i32").toInt()
    fun u64(o: Int): ULong = (i32(o).toLong() and 0xFFFFFFFFL).toULong() or (i32(o + 4).toLong().toULong() shl 32)
    fun bool(o: Int) = mod.getValue(ptr + o, "i8").toInt() != 0
    val kind = i32(0)
    return ProjectDocumentEvent(
        kind = kind,
        type = wasmCString(i32(4)) ?: "",
        revision = u64(8),
        previousRevision = u64(16),
        fullResyncRecommended = bool(24),
        projectId = wasmCString(i32(28)),
        trackId = wasmCString(i32(32)),
        clipId = wasmCString(i32(36)),
        audioSourceId = wasmCString(i32(40)),
        trackIndex = if (bool(44)) i32(48) else null,
        clipNumericId = if (bool(52)) i32(56) else null,
        details = (0 until i32(60)).associate { wasmReadDocumentEventDetail(i32(64) + it * DOCUMENT_EVENT_DETAIL_SIZE) }
    )
}

internal fun wasmAddProjectDocumentEventListener(tl: Int, listener: ProjectDocumentEventListener): AutoCloseable {
    val fn = makeCFunctionPtr(nextCallbackId(), "vii") { _: Int, eventPtr: Int, _: Int ->
        if (eventPtr != 0) {
            val kind = wasmMod.getValue(eventPtr, "i32").toInt()
            dispatchProjectDocumentEvent(listener, kind) { wasmReadDocumentEvent(eventPtr) }
        }
    }
    val native = wasmMod.uapmdTlAddProjectDocumentEventListener(tl, 0, fn)
    return WasmJsNativeListener(listOf(fn)) { wasmMod.uapmdTlRemoveProjectDocumentEventListener(tl, native) }
}

internal fun wasmAddProjectLoadedListener(app: Int, listener: () -> Unit): AutoCloseable {
    val dispatcher: (Int, Int) -> Unit = { _, _ -> listener() }
    val fn = makeCFunctionPtr(nextCallbackId(), "vi", dispatcher)
    val native = wasmMod.uapmdAppAddProjectLoadedListener(app, 0, fn)
    return WasmJsNativeListener(listOf(fn)) { wasmMod.uapmdAppRemoveProjectLoadedListener(app, native) }
}

internal fun wasmSaveProject(tl: Int, filePath: String, options: ProjectSaveOptions, callback: (ProjectResult) -> Unit) {
    val mod = wasmMod
    val map = options.recoveryAudioPath
    val pathFn = if (map == null) 0 else makeCFunctionPtr(nextCallbackId(), "viii") { _: Int, sourcePtr: Int, result: Int, _: Int ->
        val (path, error) = mapRecoveryAudioPath(map, wasmCString(sourcePtr) ?: "")
        withCStringKt(path) { p -> withCStringKt(error) { e -> mod.uapmdRecoveryAudioPathSetResult(result, p, e) } }
    }
    var doneFn = 0
    doneFn = makeCFunctionPtr(nextCallbackId(), "viii") { _: Int, success: Int, errorPtr: Int, _: Int ->
        try {
            callback(ProjectResult(success != 0, wasmCString(errorPtr)))
        } finally {
            removeCFunctionPtr(doneFn)
            if (pathFn != 0) removeCFunctionPtr(pathFn)
        }
    }
    val excluded = options.excludedTrackIndexes
    val excludedPtr = if (excluded.isEmpty()) 0 else mod.malloc(excluded.size * 4)
    try {
        excluded.forEachIndexed { i, v -> mod.setValue(excludedPtr + i * 4, v.toDouble(), "i32") }
        withCStringKt(filePath) { p ->
            mod.uapmdTlSaveProject(tl, p, excludedPtr, excluded.size,
                options.emitDocumentEvent, options.markHistorySaved, options.copyMediaFiles, options.preserveEmptyTracks,
                pathFn, 0, doneFn)
        }
    } finally {
        if (excludedPtr != 0) mod.free(excludedPtr)
    }
}

internal fun wasmReloadEnginePlugins(engine: Int, beforeRelease: (Int) -> Unit, completed: (String?) -> Unit) {
    val releaseFn = makeCFunctionPtr(nextCallbackId(), "vii") { _: Int, instanceId: Int, _: Int -> beforeRelease(instanceId) }
    val done = wasmErrorOncePtr { error ->
        removeCFunctionPtr(releaseFn)
        completed(error)
    }
    wasmMod.uapmdEngineReloadAllPlugins(engine, 0, releaseFn, done)
}

internal fun wasmUnloadedPluginState(engine: Int, instanceId: Int): ByteArray? {
    val mod = wasmMod
    if (!mod.uapmdEngineHasUnloadedPluginState(engine, instanceId)) return null
    val size = mod.uapmdEngineUnloadedPluginState(engine, instanceId, 0, 0)
    if (size <= 0) return ByteArray(0)
    val buf = mod.malloc(size)
    return try {
        mod.uapmdEngineUnloadedPluginState(engine, instanceId, buf, size)
        ByteArray(size) { mod.getValue(buf + it, "i8").toInt().toByte() }
    } finally { mod.free(buf) }
}
