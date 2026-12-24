package dev.atsushieno.uapmd

// Plug-in reload, project save options and document/project-loaded listeners (uapmd 53db7413).
// Emscripten passes uint64_t results as BigInt and bool as i32.

private fun jsCString(ptr: Int): String? = if (ptr != 0) jsMod.UTF8ToString(ptr) as String else null

/** A uint64_t result, which arrives as BigInt. */
internal fun jsULong(value: dynamic): ULong = value.toString().unsafeCast<String>().toULong()

/** One-shot (const char* error, void* user_data); the table entry is freed once called. */
internal fun makeJsErrorOnce(callback: (String?) -> Unit): Int {
    var slot = 0
    val fn: (dynamic, dynamic) -> Unit = { errorPtr, _ ->
        try {
            callback(jsCString(errorPtr as Int))
        } finally {
            removeJsCallback(slot)
        }
    }
    slot = addJsCallback(fn.asDynamic(), "vii")
    return slot
}

/** Frees its table entries when closed. */
internal class JsNativeListener(
    private val slots: List<Int>,
    private val remove: () -> Unit
) : AutoCloseable {
    private var closed = false
    override fun close() {
        if (closed) return
        closed = true
        remove()
        slots.forEach { removeJsCallback(it) }
    }
}

// uapmd_project_document_event_detail_t (wasm32, emcc-verified, 48 bytes): char* key @0, i32 type @4,
// bool @8, i64 @16, double @24, char* string @32, u32 string_list_count @36, char** string_list @40.
private const val DOCUMENT_EVENT_DETAIL_SIZE = 48

private fun jsReadDocumentEventDetail(ptr: Int): Pair<String, Any> {
    fun i32(o: Int) = jsMod.getValue(ptr + o, "i32") as Int
    val value: Any = when (val type = i32(4)) {
        ProjectDocumentEventValueType.Bool -> (jsMod.getValue(ptr + 8, "i8") as Int) != 0
        ProjectDocumentEventValueType.Int64 -> (i32(16).toLong() and 0xFFFFFFFFL) or (i32(20).toLong() shl 32)
        ProjectDocumentEventValueType.Double -> jsMod.getValue(ptr + 24, "double") as Double
        ProjectDocumentEventValueType.String -> jsCString(i32(32)) ?: ""
        ProjectDocumentEventValueType.StringList -> List(i32(36)) { index ->
            jsCString(jsMod.getValue(i32(40) + index * 4, "i32") as Int) ?: ""
        }
        else -> error("Unknown document event value type $type")
    }
    return (jsCString(i32(0)) ?: "") to value
}

// uapmd_project_document_event_t (wasm32, emcc-verified): i32 kind @0, char* type @4,
// u64 revision @8, u64 previous_revision @16, bool full_resync @24, char* ids @28/@32/@36/@40,
// bool has_track_index @44, i32 track_index @48, bool has_clip_numeric_id @52, i32 clip_numeric_id @56,
// u32 detail_count @60, uapmd_project_document_event_detail_t* details @64.
private fun jsReadDocumentEvent(ptr: Int): ProjectDocumentEvent {
    fun i32(o: Int) = jsMod.getValue(ptr + o, "i32") as Int
    fun u64(o: Int): ULong = (i32(o).toLong() and 0xFFFFFFFFL).toULong() or (i32(o + 4).toLong().toULong() shl 32)
    fun bool(o: Int) = (jsMod.getValue(ptr + o, "i8") as Int) != 0
    val kind = i32(0)
    return ProjectDocumentEvent(
        kind = kind,
        type = jsCString(i32(4)) ?: "",
        revision = u64(8),
        previousRevision = u64(16),
        fullResyncRecommended = bool(24),
        projectId = jsCString(i32(28)),
        trackId = jsCString(i32(32)),
        clipId = jsCString(i32(36)),
        audioSourceId = jsCString(i32(40)),
        trackIndex = if (bool(44)) i32(48) else null,
        clipNumericId = if (bool(52)) i32(56) else null,
        details = (0 until i32(60)).associate { jsReadDocumentEventDetail(i32(64) + it * DOCUMENT_EVENT_DETAIL_SIZE) }
    )
}

internal fun jsAddProjectDocumentEventListener(tl: Int, listener: ProjectDocumentEventListener): AutoCloseable {
    val fn: (dynamic, dynamic) -> Unit = { eventPtr, _ ->
        val ptr = eventPtr as Int
        if (ptr != 0) {
            val kind = jsMod.getValue(ptr, "i32") as Int
            dispatchProjectDocumentEvent(listener, kind) { jsReadDocumentEvent(ptr) }
        }
    }
    val slot = addJsCallback(fn.asDynamic(), "vii")
    val native = jsMod._uapmd_tl_add_project_document_event_listener(tl, 0, slot) as Int
    return JsNativeListener(listOf(slot)) { jsMod._uapmd_tl_remove_project_document_event_listener(tl, native) }
}

internal fun jsAddProjectLoadedListener(app: Int, listener: () -> Unit): AutoCloseable {
    val fn: (dynamic) -> Unit = { _ -> listener() }
    val slot = addJsCallback(fn.asDynamic(), "vi")
    val native = jsMod._uapmd_app_add_project_loaded_listener(app, 0, slot) as Int
    return JsNativeListener(listOf(slot)) { jsMod._uapmd_app_remove_project_loaded_listener(app, native) }
}

internal fun jsSaveProject(tl: Int, filePath: String, options: ProjectSaveOptions, callback: (ProjectResult) -> Unit) {
    val mod = jsMod
    var pathSlot = 0
    var doneSlot = 0
    val map = options.recoveryAudioPath
    if (map != null) {
        val pathFn: (dynamic, dynamic, dynamic) -> Unit = { sourcePtr, result, _ ->
            val (path, error) = mapRecoveryAudioPath(map, jsCString(sourcePtr as Int) ?: "")
            withJsCString(path) { p -> withJsCString(error) { e -> mod._uapmd_recovery_audio_path_set_result(result, p, e) } }
        }
        pathSlot = addJsCallback(pathFn.asDynamic(), "viii")
    }
    val doneFn: (dynamic, dynamic, dynamic) -> Unit = { success, errorPtr, _ ->
        try {
            callback(ProjectResult((success as Int) != 0, jsCString(errorPtr as Int)))
        } finally {
            removeJsCallback(doneSlot)
            removeJsCallback(pathSlot)
        }
    }
    doneSlot = addJsCallback(doneFn.asDynamic(), "viii")
    val excluded = options.excludedTrackIndexes
    val excludedPtr = if (excluded.isEmpty()) 0 else mod._malloc(excluded.size * 4) as Int
    try {
        excluded.forEachIndexed { i, v -> mod.setValue(excludedPtr + i * 4, v, "i32") }
        withJsCString(filePath) { p ->
            mod._uapmd_tl_save_project(tl, p, excludedPtr, excluded.size,
                options.emitDocumentEvent, options.markHistorySaved, options.copyMediaFiles, options.preserveEmptyTracks,
                pathSlot, 0, doneSlot)
        }
    } finally {
        if (excludedPtr != 0) mod._free(excludedPtr)
    }
}

internal fun jsReloadEnginePlugins(engine: Int, beforeRelease: (Int) -> Unit, completed: (String?) -> Unit) {
    val releaseFn: (dynamic, dynamic) -> Unit = { instanceId, _ -> beforeRelease(instanceId as Int) }
    val releaseSlot = addJsCallback(releaseFn.asDynamic(), "vii")
    val done = makeJsErrorOnce { error ->
        removeJsCallback(releaseSlot)
        completed(error)
    }
    jsMod._uapmd_engine_reload_all_plugins(engine, 0, releaseSlot, done)
}

internal fun jsUnloadedPluginState(engine: Int, instanceId: Int): ByteArray? {
    val mod = jsMod
    if (mod._uapmd_engine_has_unloaded_plugin_state(engine, instanceId) != true) return null
    val size = mod._uapmd_engine_unloaded_plugin_state(engine, instanceId, 0, 0) as Int
    if (size <= 0) return ByteArray(0)
    val buf = mod._malloc(size) as Int
    return try {
        mod._uapmd_engine_unloaded_plugin_state(engine, instanceId, buf, size)
        ByteArray(size) { (mod.getValue(buf + it, "i8") as Int).toByte() }
    } finally { mod._free(buf) }
}
