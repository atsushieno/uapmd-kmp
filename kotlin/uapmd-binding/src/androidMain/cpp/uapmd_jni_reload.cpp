/*
 * JNI for plug-in reload, project save options, project-loaded and document-event listeners
 * (uapmd 53db7413).
 */
#include <jni.h>
#include <cstdint>
#include <string>
#include <vector>

#include "c-api/uapmd-c-common.h"
#include "c-api/uapmd-c-api.h"
#include "c-api/uapmd-c-engine.h"
#include "c-api/uapmd-c-app.h"

extern JNIEnv* uapmd_jni_env();

namespace {

template <typename T>
inline jlong p2j(T ptr) { return static_cast<jlong>(reinterpret_cast<uintptr_t>(ptr)); }

template <typename T>
inline T j2p(jlong handle) { return reinterpret_cast<T>(static_cast<uintptr_t>(handle)); }

struct JStr {
    JNIEnv* env;
    jstring s;
    const char* chars;
    JStr(JNIEnv* e, jstring str) : env(e), s(str), chars(str ? e->GetStringUTFChars(str, nullptr) : nullptr) {}
    ~JStr() { if (chars) env->ReleaseStringUTFChars(s, chars); }
    const char* c_str() const { return chars ? chars : ""; }
};

/* A Java object held across native callbacks, with the methods they call. */
struct Callbacks {
    jobject obj{nullptr};
    jmethodID first{nullptr};
    jmethodID second{nullptr};

    Callbacks(JNIEnv* env, jobject o, const char* firstName, const char* firstSig,
              const char* secondName = nullptr, const char* secondSig = nullptr)
        : obj(env->NewGlobalRef(o)) {
        jclass cls = env->GetObjectClass(o);
        first = env->GetMethodID(cls, firstName, firstSig);
        if (first && secondName)
            second = env->GetMethodID(cls, secondName, secondSig);
        if (!first || (secondName && !second)) {
            // Rethrow here, where the signature is known: a pending NoSuchMethodError would
            // otherwise abort the process at the next unrelated JNI call.
            env->ExceptionClear();
            if (jclass err = env->FindClass("java/lang/NoSuchMethodError"))
                env->ThrowNew(err, first ? secondSig : firstSig);
        }
        env->DeleteLocalRef(cls);
    }

    ~Callbacks() {
        if (obj)
            if (JNIEnv* e = uapmd_jni_env())
                e->DeleteGlobalRef(obj);
    }
};

jstring newString(JNIEnv* e, const char* s) { return s ? e->NewStringUTF(s) : nullptr; }

/* (error: String?) -> Unit, once. */
void error_once_trampoline(const char* error, void* ud) {
    auto* ctx = static_cast<Callbacks*>(ud);
    if (!ctx) return;
    if (JNIEnv* e = uapmd_jni_env(); e && ctx->first) {
        jstring err = newString(e, error);
        e->CallVoidMethod(ctx->obj, ctx->first, err);
        if (err) e->DeleteLocalRef(err);
    }
    delete ctx;
}

void reload_release_trampoline(int32_t instanceId, void* ud) {
    auto* ctx = static_cast<Callbacks*>(ud);
    if (JNIEnv* e = uapmd_jni_env(); e && ctx && ctx->first)
        e->CallVoidMethod(ctx->obj, ctx->first, static_cast<jint>(instanceId));
}

void reload_completed_trampoline(const char* error, void* ud) {
    auto* ctx = static_cast<Callbacks*>(ud);
    if (!ctx) return;
    if (JNIEnv* e = uapmd_jni_env(); e && ctx->second) {
        jstring err = newString(e, error);
        e->CallVoidMethod(ctx->obj, ctx->second, err);
        if (err) e->DeleteLocalRef(err);
    }
    delete ctx;
}

/* SaveCallbacks: mapPath(String): Array<String?> (path, error); done(Boolean, String?). */
void recovery_audio_path_trampoline(const char* source, uapmd_recovery_audio_path_result_t result, void* ud) {
    auto* ctx = static_cast<Callbacks*>(ud);
    JNIEnv* e = uapmd_jni_env();
    if (!ctx || !e || !ctx->first) return;
    jstring src = newString(e, source ? source : "");
    auto answer = static_cast<jobjectArray>(e->CallObjectMethod(ctx->obj, ctx->first, src));
    if (src) e->DeleteLocalRef(src);
    if (e->ExceptionCheck()) {
        e->ExceptionClear();
        uapmd_recovery_audio_path_set_result(result, nullptr, "The recovery audio path callback threw.");
        return;
    }
    if (!answer) return;
    auto path = static_cast<jstring>(e->GetObjectArrayElement(answer, 0));
    auto error = static_cast<jstring>(e->GetObjectArrayElement(answer, 1));
    {
        JStr p(e, path), err(e, error);
        uapmd_recovery_audio_path_set_result(result, path ? p.c_str() : nullptr, error ? err.c_str() : nullptr);
    }
    if (path) e->DeleteLocalRef(path);
    if (error) e->DeleteLocalRef(error);
    e->DeleteLocalRef(answer);
}

void save_done_trampoline(bool success, const char* error, void* ud) {
    auto* ctx = static_cast<Callbacks*>(ud);
    if (!ctx) return;
    if (JNIEnv* e = uapmd_jni_env(); e && ctx->second) {
        jstring err = newString(e, error);
        e->CallVoidMethod(ctx->obj, ctx->second, static_cast<jboolean>(success), err);
        if (err) e->DeleteLocalRef(err);
    }
    delete ctx;
}

/* A Runnable. */
void project_loaded_trampoline(void* ud) {
    auto* ctx = static_cast<Callbacks*>(ud);
    if (JNIEnv* e = uapmd_jni_env(); e && ctx && ctx->first)
        e->CallVoidMethod(ctx->obj, ctx->first);
}

/* Boxes a scalar with its class's static valueOf(). */
template <typename T>
jobject newBoxed(JNIEnv* e, const char* className, const char* signature, T value) {
    jclass cls = e->FindClass(className);
    jobject boxed = e->CallStaticObjectMethod(cls, e->GetStaticMethodID(cls, "valueOf", signature), value);
    e->DeleteLocalRef(cls);
    return boxed;
}

/* A Boolean, Long, Double, String or String[]. */
jobject newDocumentEventValue(JNIEnv* e, const uapmd_project_document_event_detail_t& detail) {
    switch (detail.type) {
        case UAPMD_DOCUMENT_EVENT_VALUE_BOOL:
            return newBoxed(e, "java/lang/Boolean", "(Z)Ljava/lang/Boolean;", static_cast<jboolean>(detail.bool_value));
        case UAPMD_DOCUMENT_EVENT_VALUE_INT64:
            return newBoxed(e, "java/lang/Long", "(J)Ljava/lang/Long;", static_cast<jlong>(detail.int64_value));
        case UAPMD_DOCUMENT_EVENT_VALUE_DOUBLE:
            return newBoxed(e, "java/lang/Double", "(D)Ljava/lang/Double;", static_cast<jdouble>(detail.double_value));
        case UAPMD_DOCUMENT_EVENT_VALUE_STRING:
            return newString(e, detail.string_value);
        case UAPMD_DOCUMENT_EVENT_VALUE_STRING_LIST: {
            jclass stringClass = e->FindClass("java/lang/String");
            auto list = e->NewObjectArray(static_cast<jsize>(detail.string_list_count), stringClass, nullptr);
            for (uint32_t i = 0; list && i < detail.string_list_count; ++i) {
                jstring s = newString(e, detail.string_list_value[i]);
                e->SetObjectArrayElement(list, static_cast<jsize>(i), s);
                if (s) e->DeleteLocalRef(s);
            }
            e->DeleteLocalRef(stringClass);
            return list;
        }
        default:
            return nullptr;
    }
}

constexpr const char* kDocumentEventSig =
    "(ILjava/lang/String;JJZLjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;ZIZI[Ljava/lang/Object;)V";

void document_event_trampoline(const uapmd_project_document_event_t* ev, void* ud) {
    auto* ctx = static_cast<Callbacks*>(ud);
    JNIEnv* e = uapmd_jni_env();
    if (!ctx || !e || !ctx->first || !ev) return;
    jstring type = newString(e, ev->type);
    jstring projectId = newString(e, ev->project_id);
    jstring trackId = newString(e, ev->track_id);
    jstring clipId = newString(e, ev->clip_id);
    jstring audioSourceId = newString(e, ev->audio_source_id);
    // Keys and values alternate.
    jclass objectClass = e->FindClass("java/lang/Object");
    jobjectArray details = e->NewObjectArray(static_cast<jsize>(ev->detail_count * 2), objectClass, nullptr);
    for (uint32_t i = 0; details && i < ev->detail_count; ++i) {
        jstring key = newString(e, ev->details[i].key);
        jobject value = newDocumentEventValue(e, ev->details[i]);
        e->SetObjectArrayElement(details, static_cast<jsize>(i * 2), key);
        e->SetObjectArrayElement(details, static_cast<jsize>(i * 2 + 1), value);
        if (key) e->DeleteLocalRef(key);
        if (value) e->DeleteLocalRef(value);
    }
    e->CallVoidMethod(ctx->obj, ctx->first,
        static_cast<jint>(ev->kind), type,
        static_cast<jlong>(ev->revision), static_cast<jlong>(ev->previous_revision),
        static_cast<jboolean>(ev->full_resync_recommended),
        projectId, trackId, clipId, audioSourceId,
        static_cast<jboolean>(ev->has_track_index), static_cast<jint>(ev->track_index),
        static_cast<jboolean>(ev->has_clip_numeric_id), static_cast<jint>(ev->clip_numeric_id), details);
    if (details) e->DeleteLocalRef(details);
    if (objectClass) e->DeleteLocalRef(objectClass);
    for (jstring s : {type, projectId, trackId, clipId, audioSourceId})
        if (s) e->DeleteLocalRef(s);
    if (e->ExceptionCheck()) {
        e->ExceptionDescribe();
        e->ExceptionClear();
    }
}

struct ProjectLoadedListener {
    Callbacks callbacks;
    uapmd_app_project_loaded_listener_t native{nullptr};
};

struct DocumentListener {
    Callbacks callbacks;
    uapmd_project_document_listener_t native{nullptr};
};

} // namespace

#define JNI_FN(ret, name) extern "C" JNIEXPORT ret JNICALL Java_dev_atsushieno_uapmd_JniBridge_##name

JNI_FN(void, uapmdEventLoopProcessQueuedTasks)(JNIEnv*, jclass) {
    uapmd_event_loop_process_queued_tasks();
}

// ── AppModel ─────────────────────────────────────────────────────────────────

JNI_FN(jboolean, uapmdAppIsReloadingPlugins)(JNIEnv*, jclass, jlong app) {
    return uapmd_app_is_reloading_plugins(j2p<uapmd_app_model_t>(app));
}

/** completed: AppErrorCallback-shaped, invoke(String?). */
JNI_FN(void, uapmdAppReloadAllPlugins)(JNIEnv* env, jclass, jlong app, jobject completed) {
    auto* ctx = new Callbacks(env, completed, "invoke", "(Ljava/lang/String;)V");
    uapmd_app_reload_all_plugins(j2p<uapmd_app_model_t>(app), ctx, error_once_trampoline);
}

JNI_FN(jlong, uapmdAppPluginStateRevision)(JNIEnv*, jclass, jlong app) {
    return static_cast<jlong>(uapmd_app_plugin_state_revision(j2p<uapmd_app_model_t>(app)));
}

/** listener: a java.lang.Runnable. Returns a handle for uapmdAppRemoveProjectLoadedListener. */
JNI_FN(jlong, uapmdAppAddProjectLoadedListener)(JNIEnv* env, jclass, jlong app, jobject listener) {
    auto* holder = new ProjectLoadedListener{Callbacks(env, listener, "run", "()V")};
    holder->native = uapmd_app_add_project_loaded_listener(j2p<uapmd_app_model_t>(app), &holder->callbacks,
                                                           project_loaded_trampoline);
    return p2j(holder);
}

JNI_FN(void, uapmdAppRemoveProjectLoadedListener)(JNIEnv*, jclass, jlong app, jlong handle) {
    auto* holder = j2p<ProjectLoadedListener*>(handle);
    if (!holder) return;
    uapmd_app_remove_project_loaded_listener(j2p<uapmd_app_model_t>(app), holder->native);
    delete holder;
}

// ── SequencerEngine ──────────────────────────────────────────────────────────

JNI_FN(jboolean, uapmdEngineIsReloadingPlugins)(JNIEnv*, jclass, jlong engine) {
    return uapmd_engine_is_reloading_plugins(j2p<uapmd_sequencer_engine_t>(engine));
}

JNI_FN(jstring, uapmdEnginePluginReloadBlocker)(JNIEnv* env, jclass, jlong engine) {
    auto e = j2p<uapmd_sequencer_engine_t>(engine);
    std::string text(uapmd_engine_plugin_reload_blocker(e, nullptr, 0), '\0');
    if (!text.empty()) {
        uapmd_engine_plugin_reload_blocker(e, text.data(), text.size());
        text.resize(text.size() - 1);
    }
    return env->NewStringUTF(text.c_str());
}

JNI_FN(jbyteArray, uapmdEngineUnloadedPluginState)(JNIEnv* env, jclass, jlong engine, jint instanceId) {
    auto e = j2p<uapmd_sequencer_engine_t>(engine);
    if (!uapmd_engine_has_unloaded_plugin_state(e, instanceId))
        return nullptr;
    std::vector<uint8_t> bytes(uapmd_engine_unloaded_plugin_state(e, instanceId, nullptr, 0));
    if (!bytes.empty())
        uapmd_engine_unloaded_plugin_state(e, instanceId, bytes.data(), bytes.size());
    auto array = env->NewByteArray(static_cast<jsize>(bytes.size()));
    if (array && !bytes.empty())
        env->SetByteArrayRegion(array, 0, static_cast<jsize>(bytes.size()), reinterpret_cast<const jbyte*>(bytes.data()));
    return array;
}

/** callbacks: beforeRelease(Int) and completed(String?). */
JNI_FN(void, uapmdEngineReloadAllPlugins)(JNIEnv* env, jclass, jlong engine, jobject callbacks) {
    auto* ctx = new Callbacks(env, callbacks, "beforeRelease", "(I)V", "completed", "(Ljava/lang/String;)V");
    uapmd_engine_reload_all_plugins(j2p<uapmd_sequencer_engine_t>(engine), ctx,
                                    reload_release_trampoline, reload_completed_trampoline);
}

// ── TimelineFacade ───────────────────────────────────────────────────────────

JNI_FN(jboolean, uapmdTlHasActiveProjectIo)(JNIEnv*, jclass, jlong tl) {
    return uapmd_tl_has_active_project_io(j2p<uapmd_timeline_facade_t>(tl));
}

/** callbacks: mapPath(String): Array<String?> (path, error), and done(Boolean, String?). */
JNI_FN(void, uapmdTlSaveProject)(JNIEnv* env, jclass, jlong tl, jstring path, jintArray excluded,
                                 jboolean emitDocumentEvent, jboolean markHistorySaved,
                                 jboolean copyMediaFiles, jboolean preserveEmptyTracks,
                                 jboolean hasRecoveryAudioPath, jobject callbacks) {
    std::vector<int32_t> indexes;
    if (excluded) {
        indexes.resize(env->GetArrayLength(excluded));
        if (!indexes.empty())
            env->GetIntArrayRegion(excluded, 0, static_cast<jsize>(indexes.size()), reinterpret_cast<jint*>(indexes.data()));
    }
    auto* ctx = new Callbacks(env, callbacks, "mapPath", "(Ljava/lang/String;)[Ljava/lang/String;",
                              "done", "(ZLjava/lang/String;)V");
    JStr p(env, path);
    uapmd_tl_save_project(j2p<uapmd_timeline_facade_t>(tl), p.c_str(),
                          indexes.empty() ? nullptr : indexes.data(), static_cast<uint32_t>(indexes.size()),
                          emitDocumentEvent, markHistorySaved, copyMediaFiles, preserveEmptyTracks,
                          hasRecoveryAudioPath ? recovery_audio_path_trampoline : nullptr,
                          ctx, save_done_trampoline);
}

JNI_FN(jlong, uapmdTlProjectDocumentRevision)(JNIEnv*, jclass, jlong tl) {
    return static_cast<jlong>(uapmd_tl_project_document_revision(j2p<uapmd_timeline_facade_t>(tl)));
}

/** listener: invoke(kind, type, revision, previousRevision, fullResync, projectId, trackId, clipId,
 *  audioSourceId, hasTrackIndex, trackIndex, hasClipNumericId, clipNumericId). */
JNI_FN(jlong, uapmdTlAddProjectDocumentEventListener)(JNIEnv* env, jclass, jlong tl, jobject listener) {
    auto* holder = new DocumentListener{Callbacks(env, listener, "invoke", kDocumentEventSig)};
    holder->native = uapmd_tl_add_project_document_event_listener(j2p<uapmd_timeline_facade_t>(tl),
                                                                  &holder->callbacks, document_event_trampoline);
    return p2j(holder);
}

JNI_FN(void, uapmdTlRemoveProjectDocumentEventListener)(JNIEnv*, jclass, jlong tl, jlong handle) {
    auto* holder = j2p<DocumentListener*>(handle);
    if (!holder) return;
    uapmd_tl_remove_project_document_event_listener(j2p<uapmd_timeline_facade_t>(tl), holder->native);
    delete holder;
}

// ── Plug-in host ─────────────────────────────────────────────────────────────

/** completed: invoke(String?). */
JNI_FN(void, uapmdPluginHostRecreateInstance)(JNIEnv* env, jclass, jlong host, jint instanceId,
                                              jint sampleRate, jint bufferSize,
                                              jint mainInputChannels, jint mainOutputChannels,
                                              jboolean offlineMode, jstring format, jstring pluginId,
                                              jobject completed) {
    JStr f(env, format), p(env, pluginId);
    auto* ctx = new Callbacks(env, completed, "invoke", "(Ljava/lang/String;)V");
    uapmd_plugin_host_recreate_instance(j2p<uapmd_plugin_host_t>(host), instanceId,
                                        static_cast<uint32_t>(sampleRate), static_cast<uint32_t>(bufferSize),
                                        mainInputChannels, mainOutputChannels, offlineMode,
                                        f.c_str(), p.c_str(), ctx, error_once_trampoline);
}
