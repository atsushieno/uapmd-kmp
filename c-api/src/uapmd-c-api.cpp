/* uapmd C API — implementation for the uapmd module bindings */

#include "c-api/uapmd-c-api.h"
#include "jvm-signal-handlers.h"
#include <uapmd-midi-service/uapmd-midi-service.hpp>
#include <uapmd-plugin-hosting/uapmd-plugin-hosting.hpp>
#include <uapmd-graph/uapmd-graph.hpp>
#include <remidy-gui/remidy-gui.hpp>
#include <cstring>
#include <memory>
#include <optional>
#include <string>
#include <type_traits>
#include <utility>
#include <variant>
#include <vector>
#if defined(__APPLE__)
#include <CoreFoundation/CoreFoundation.h>
#include <dispatch/dispatch.h>
#include <pthread.h>
#endif

/* ── Cast helpers ─────────────────────────────────────────────────────────── */

static uapmd_plugin_hosting::AudioPluginInstanceAPI* I(uapmd_plugin_instance_t h) { return reinterpret_cast<uapmd_plugin_hosting::AudioPluginInstanceAPI*>(h); }
static uapmd_plugin_hosting::AudioPluginHostingAPI*  H(uapmd_plugin_host_t h)     { return reinterpret_cast<uapmd_plugin_hosting::AudioPluginHostingAPI*>(h); }
static uapmd_graph::AudioPluginGraph*       G(uapmd_plugin_graph_t h)    { return reinterpret_cast<uapmd_graph::AudioPluginGraph*>(h); }
static uapmd_graph::AudioPluginNode*        N(uapmd_plugin_node_t h)     { return reinterpret_cast<uapmd_graph::AudioPluginNode*>(h); }
static uapmd_midi_service::MidiIOFeature*          M(uapmd_midi_io_t h)         { return reinterpret_cast<uapmd_midi_service::MidiIOFeature*>(h); }
static uapmd_midi_service::UapmdFunctionBlock*     FB(uapmd_function_block_t h) { return reinterpret_cast<uapmd_midi_service::UapmdFunctionBlock*>(h); }
static uapmd_midi_service::UapmdFunctionBlockManager* FBM(uapmd_function_block_mgr_t h) { return reinterpret_cast<uapmd_midi_service::UapmdFunctionBlockManager*>(h); }
static uapmd_midi_service::UapmdFunctionDevice*    FD(uapmd_function_device_t h) { return reinterpret_cast<uapmd_midi_service::UapmdFunctionDevice*>(h); }
static uapmd_midi_service::UapmdUmpInputMapper*    UIN(uapmd_ump_input_mapper_t h) { return reinterpret_cast<uapmd_midi_service::UapmdUmpInputMapper*>(h); }
static uapmd_midi_service::UapmdUmpOutputMapper*   UOUT(uapmd_ump_output_mapper_t h) { return reinterpret_cast<uapmd_midi_service::UapmdUmpOutputMapper*>(h); }

struct UiPresentationHandle {
    uapmd_plugin_hosting::AudioPluginInstanceAPI* instance{};
    uapmd_plugin_hosting::AudioPluginHostingAPI* instance_owner{};
    int32_t instance_id{-1};
    uapmd_ui_presentation_request_t request{};
    std::string web_container_id;
    void* resize_user_data{};
    uapmd_ui_resize_handler_t resize_handler{};
    std::unique_ptr<remidy::gui::ContainerWindow> hosted_window;
    bool applying_plugin_resize{};
};

static UiPresentationHandle* P(uapmd_ui_presentation_t h) { return reinterpret_cast<UiPresentationHandle*>(h); }

static uapmd_plugin_hosting::AudioPluginInstanceAPI* presentation_instance(UiPresentationHandle* presentation) {
    if (!presentation)
        return nullptr;
    if (!presentation->instance_owner)
        return presentation->instance;
    auto* current = presentation->instance_owner->getInstance(presentation->instance_id);
    return current == presentation->instance ? current : nullptr;
}

#if defined(__APPLE__)
// Main-thread work goes on the main **run loop**, never on the main dispatch
// queue -- the distinction that AUv3 instantiation turns on.
//
// The main queue is serial and non-reentrant: while it is draining one item,
// nothing else on it can run, not even from a nested CFRunLoopRunInMode. remidy
// leans on exactly that nesting -- PluginFormatAU.mm's createInstance spins
// `while (!instantiationCompleted) CFRunLoopRunInMode(...)` waiting for a
// completion that AVAudioUnit delivers through the main queue. Reached from
// inside a dispatch_sync/dispatch_async block, that wait can never finish and
// the app is dead -- reproduced with Mela, both the AppKit thread and the
// caller parked forever.
//
// A block performed on the run loop is a run-loop callout instead, so a nested
// run loop inside it still drains the queue and the completion arrives. It
// keeps the identity too: this runs on the AppKit main thread either way, which
// is what a JUCE-based plug-in needs -- it binds its MessageManager to whatever
// thread creates it, and takes a MessageManagerLock when its UI is created.
//
// kCFRunLoopCommonModes includes the default mode, so blocks scheduled here run
// in remidy's nested CFRunLoopRunInMode(kCFRunLoopDefaultMode, ...) as well.
static void perform_on_main_run_loop(void (*fn)(void*), void* context) {
    CFRunLoopRef main_loop = CFRunLoopGetMain();
    CFRunLoopPerformBlock(main_loop, kCFRunLoopCommonModes, ^{ fn(context); });
    CFRunLoopWakeUp(main_loop);
}
#endif

// Private bridge for the JVM binding's event loop: its "enqueue on the main
// thread" callback routes here rather than calling dispatch_async itself, for
// the reason above. Not in the public header -- this is binding plumbing, not a
// client-facing operation.
extern "C" UAPMD_C_EXPORT void uapmd_internal_enqueue_on_main_thread(
        void (*fn)(void*), void* context) {
    if (!fn)
        return;
#if defined(__APPLE__)
    perform_on_main_run_loop(fn, context);
#else
    fn(context);
#endif
}

// JVM/AWT and Cocoa do not share a UI thread. Keep the cross-thread hop native:
// dispatching a JNA callback to Cocoa and then invoking JNA again from that
// callback can deadlock after a plug-in view has attached. A native trampoline
// has no JVM re-entry and is also correct for non-JVM C API clients.
template <class F>
static auto on_native_ui_thread(F&& operation) -> std::invoke_result_t<F&> {
    using Result = std::invoke_result_t<F&>;
    auto perform = [&]() -> Result {
        RestoreJvmSignalHandlersOnExit restore;
        return operation();
    };
#if defined(__APPLE__)
    if (pthread_main_np() != 0)
        return perform();

    // Waiting happens here, on a thread that is never the main one, so blocking
    // is safe; the main thread stays free to run its run loop.
    struct Context {
        decltype(perform)* operation;
        dispatch_semaphore_t done;
        std::conditional_t<std::is_void_v<Result>, std::monostate, std::optional<Result>> result;
    };
    Context context{&perform, dispatch_semaphore_create(0), {}};
    perform_on_main_run_loop([](void* raw) {
        auto* ctx = static_cast<Context*>(raw);
        if constexpr (std::is_void_v<Result>)
            (*ctx->operation)();
        else
            ctx->result.emplace((*ctx->operation)());
        dispatch_semaphore_signal(ctx->done);
    }, &context);
    dispatch_semaphore_wait(context.done, DISPATCH_TIME_FOREVER);
    dispatch_release(context.done);
    if constexpr (!std::is_void_v<Result>) {
        static_assert(!std::is_reference_v<Result>);
        return std::move(*context.result);
    }
#else
    return perform();
#endif
}

/* ── String copy helper ──────────────────────────────────────────────────── */

static size_t copy_string(const std::string& src, char* buf, size_t buf_size) {
    size_t required = src.size() + 1;
    if (!buf || buf_size == 0)
        return required;
    size_t to_copy = (src.size() < buf_size) ? src.size() : (buf_size - 1);
    std::memcpy(buf, src.data(), to_copy);
    buf[to_copy] = '\0';
    return to_copy;
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioPluginInstanceAPI
 * ═══════════════════════════════════════════════════════════════════════════ */

size_t uapmd_instance_display_name(uapmd_plugin_instance_t inst, char* buf, size_t buf_size) {
    return copy_string(I(inst)->displayName(), buf, buf_size);
}

size_t uapmd_instance_format_name(uapmd_plugin_instance_t inst, char* buf, size_t buf_size) {
    return copy_string(I(inst)->formatName(), buf, buf_size);
}

size_t uapmd_instance_plugin_id(uapmd_plugin_instance_t inst, char* buf, size_t buf_size) {
    return copy_string(I(inst)->pluginId(), buf, buf_size);
}

bool uapmd_instance_get_aap_ui_host_details(uapmd_plugin_instance_t inst, uapmd_aap_ui_host_details_t* out) {
    if (!inst || !out)
        return false;

    auto* extension = dynamic_cast<uapmd_plugin_hosting::AapUiHostDetailsExtension*>(
        I(inst)->extension(uapmd_plugin_hosting::kAapUiHostDetailsExtensionId));
    if (!extension)
        return false;

    auto* aap = extension->aapExtensibility();
    if (!aap)
        return false;

    out->plugin_package_name = aap->pluginPackageName().c_str();
    out->plugin_local_name = aap->pluginLocalName().c_str();
    out->instance_id = aap->instanceId();
    return true;
}

bool uapmd_instance_get_bypassed(uapmd_plugin_instance_t inst) { return I(inst)->bypassed(); }
void uapmd_instance_set_bypassed(uapmd_plugin_instance_t inst, bool value) { I(inst)->bypassed(value); }

uapmd_status_t uapmd_instance_start_processing(uapmd_plugin_instance_t inst) { return I(inst)->startProcessing(); }
uapmd_status_t uapmd_instance_stop_processing(uapmd_plugin_instance_t inst)  { return I(inst)->stopProcessing(); }
uapmd_audio_processing_mode_t uapmd_instance_get_audio_processing_mode(uapmd_plugin_instance_t inst) {
    return static_cast<uapmd_audio_processing_mode_t>(I(inst)->audioProcessingMode());
}
void uapmd_instance_set_audio_processing_mode(uapmd_plugin_instance_t inst, uapmd_audio_processing_mode_t mode) {
    I(inst)->setAudioProcessingMode(static_cast<uapmd_plugin_hosting::AudioProcessingMode>(mode));
}

template <typename Instance>
static bool instance_requires_realtime_processing(const Instance& instance) {
    if constexpr (requires { instance.requiresRealTimeProcessing(); })
        return instance.requiresRealTimeProcessing();
    return false;
}

bool uapmd_instance_requires_realtime_processing(uapmd_plugin_instance_t inst) {
    return inst && instance_requires_realtime_processing(*I(inst));
}

uint32_t uapmd_instance_latency_in_samples(uapmd_plugin_instance_t inst) { return I(inst)->latencyInSamples(); }
double   uapmd_instance_tail_length_in_seconds(uapmd_plugin_instance_t inst) { return I(inst)->tailLengthInSeconds(); }
bool     uapmd_instance_requires_replacing_process(uapmd_plugin_instance_t inst) { return I(inst)->requiresReplacingProcess(); }

/* ── Parameters ──────────────────────────────────────────────────────────── */

/* Thread-local storage for parameter metadata conversion */
static thread_local std::vector<uapmd_plugin_hosting::ParameterMetadata> tl_param_list;
static thread_local std::vector<uapmd_parameter_named_value_t> tl_named_values;
static thread_local std::vector<std::string> tl_string_store;

uint32_t uapmd_instance_parameter_count(uapmd_plugin_instance_t inst) {
    tl_param_list = I(inst)->parameterMetadataList();
    return static_cast<uint32_t>(tl_param_list.size());
}

bool uapmd_instance_get_parameter_metadata(uapmd_plugin_instance_t inst, uint32_t list_index, uapmd_parameter_metadata_t* out) {
    if (tl_param_list.empty())
        tl_param_list = I(inst)->parameterMetadataList();
    if (list_index >= tl_param_list.size())
        return false;

    auto& src = tl_param_list[list_index];
    out->index = src.index;
    out->stable_id = src.stableId.c_str();
    out->name = src.name.c_str();
    out->path = src.path.c_str();
    out->default_plain_value = src.defaultPlainValue;
    out->min_plain_value = src.minPlainValue;
    out->max_plain_value = src.maxPlainValue;
    out->automatable = src.automatable;
    out->hidden = src.hidden;
    out->discrete = src.discrete;

    tl_named_values.resize(src.namedValues.size());
    for (size_t i = 0; i < src.namedValues.size(); ++i) {
        tl_named_values[i].value = src.namedValues[i].value;
        tl_named_values[i].name = src.namedValues[i].name.c_str();
    }
    out->named_values_count = static_cast<uint32_t>(tl_named_values.size());
    out->named_values = tl_named_values.data();
    return true;
}

double uapmd_instance_get_parameter_value(uapmd_plugin_instance_t inst, int32_t index) {
    return I(inst)->getParameterValue(index);
}

void uapmd_instance_set_parameter_value(uapmd_plugin_instance_t inst, int32_t index, double value) {
    I(inst)->setParameterValue(index, value);
}

size_t uapmd_instance_get_parameter_value_string(uapmd_plugin_instance_t inst, int32_t index, double value, char* buf, size_t buf_size) {
    auto s = I(inst)->getParameterValueString(index, value);
    return copy_string(s, buf, buf_size);
}

void uapmd_instance_set_per_note_controller_value(uapmd_plugin_instance_t inst, uint8_t note, uint8_t index, double value) {
    I(inst)->setPerNoteControllerValue(note, index, value);
}

size_t uapmd_instance_get_per_note_controller_value_string(uapmd_plugin_instance_t inst, uint8_t note, uint8_t index, double value, char* buf, size_t buf_size) {
    auto s = I(inst)->getPerNoteControllerValueString(note, index, value);
    return copy_string(s, buf, buf_size);
}

/* ── Presets ─────────────────────────────────────────────────────────────── */

static thread_local std::vector<uapmd_plugin_hosting::PresetsMetadata> tl_preset_list;

uint32_t uapmd_instance_preset_count(uapmd_plugin_instance_t inst) {
    tl_preset_list = I(inst)->presetMetadataList();
    return static_cast<uint32_t>(tl_preset_list.size());
}

bool uapmd_instance_get_preset_metadata(uapmd_plugin_instance_t inst, uint32_t list_index, uapmd_preset_metadata_t* out) {
    if (tl_preset_list.empty())
        tl_preset_list = I(inst)->presetMetadataList();
    if (list_index >= tl_preset_list.size())
        return false;
    auto& src = tl_preset_list[list_index];
    out->bank = src.bank;
    out->index = src.index;
    out->stable_id = src.stableId.c_str();
    out->name = src.name.c_str();
    out->path = src.path.c_str();
    return true;
}

void uapmd_instance_load_preset(uapmd_plugin_instance_t inst, int32_t preset_index) {
    I(inst)->loadPreset(preset_index);
}

/* ── State (sync) ────────────────────────────────────────────────────────── */

static thread_local std::vector<uint8_t> tl_state_buf;

size_t uapmd_instance_save_state_sync(uapmd_plugin_instance_t inst, uint8_t* buf, size_t buf_size) {
    tl_state_buf = I(inst)->saveStateSync();
    if (!buf || buf_size == 0)
        return tl_state_buf.size();
    size_t to_copy = (tl_state_buf.size() < buf_size) ? tl_state_buf.size() : buf_size;
    std::memcpy(buf, tl_state_buf.data(), to_copy);
    return to_copy;
}

void uapmd_instance_load_state_sync(uapmd_plugin_instance_t inst, const uint8_t* data, size_t data_size) {
    std::vector<uint8_t> state(data, data + data_size);
    I(inst)->loadStateSync(state);
}

/* ── State (async) ───────────────────────────────────────────────────────── */

void uapmd_instance_request_state(uapmd_plugin_instance_t inst,
                                   uapmd_state_context_type_t ctx,
                                   bool include_ui_state,
                                   void* user_data,
                                   uapmd_request_state_cb_t callback) {
    I(inst)->requestState(
        static_cast<uapmd_plugin_hosting::StateContextType>(ctx),
        include_ui_state,
        user_data,
        [callback](std::vector<uint8_t> state, std::string error, void* ud) {
            callback(state.data(), state.size(), error.empty() ? nullptr : error.c_str(), ud);
        });
}

void uapmd_instance_load_state(uapmd_plugin_instance_t inst,
                                const uint8_t* state, size_t state_size,
                                uapmd_state_context_type_t ctx,
                                bool include_ui_state,
                                void* user_data,
                                uapmd_load_state_cb_t callback) {
    std::vector<uint8_t> data(state, state + state_size);
    I(inst)->loadState(
        std::move(data),
        static_cast<uapmd_plugin_hosting::StateContextType>(ctx),
        include_ui_state,
        user_data,
        [callback](std::string error, void* ud) {
            callback(error.empty() ? nullptr : error.c_str(), ud);
        });
}

/* ── UI ──────────────────────────────────────────────────────────────────── */

bool uapmd_instance_has_ui_support(uapmd_plugin_instance_t inst) { return I(inst)->hasUISupport(); }

void uapmd_instance_get_ui_capabilities(uapmd_plugin_instance_t inst, uapmd_ui_capabilities_t* out) {
    if (!out)
        return;
    const bool has_ui_support = I(inst)->hasUISupport();
    out->has_ui_support = has_ui_support;
    out->supports_embedded_presentations = has_ui_support;
    out->supports_floating_presentations = has_ui_support;
    out->supports_multiple_presentations = false;
}

uapmd_ui_presentation_t uapmd_instance_create_ui_presentation(
        uapmd_plugin_instance_t inst,
        const uapmd_ui_presentation_request_t* request,
        void* resize_user_data,
        uapmd_ui_resize_handler_t resize_handler) {
    return on_native_ui_thread([&]() -> uapmd_ui_presentation_t {
    if (!inst || !request)
        return nullptr;

    auto presentation = std::make_unique<UiPresentationHandle>();
    presentation->instance = I(inst);
    presentation->request = *request;
    presentation->resize_user_data = resize_user_data;
    presentation->resize_handler = resize_handler;
    if (request->web_container_id)
        presentation->web_container_id = request->web_container_id;

    // A floating request is served by a container window of our own, never by
    // remidy's floating path -- for every format, with no per-format rule.
    //
    // This is uapmd-app's policy: MainWindow::handleShowUI always creates a
    // remidy::gui::ContainerWindow and calls showPluginUI() with
    // isFloating=false, whatever the format is. It is also why uapmd-app meets
    // none of remidy's floating-path defects -- CLAP falls back to
    // guiCreate(nullptr, true) and clap-helpers strlen()s that null api string;
    // an LV2 UI is a bare widget that, given no parent, is created unattached
    // and reports success while showing nothing. Neither is reachable from a
    // host that never asks to float. The client still gets what it asked for
    // -- the UI in a window of its own -- so the public contract is unchanged.
    void* parent_handle = nullptr;
    switch (request->host_kind) {
        case UAPMD_UI_HOST_FLOATING: {
            auto* raw = presentation.get();
            const auto title = presentation->instance->displayName()
                + " (" + presentation->instance->formatName() + ")";
            presentation->hosted_window = remidy::gui::ContainerWindow::create(
                title.c_str(), 800, 600, [raw] {
                    // The window's own close button has to do what
                    // uapmd_ui_presentation_hide() does, or the plug-in's UI
                    // goes away while its window stays on screen and the button
                    // reads as dead.
                    if (auto* instance = presentation_instance(raw))
                        instance->hideUI();
                    if (raw->hosted_window)
                        raw->hosted_window->show(false);
                });
            if (!presentation->hosted_window)
                return nullptr;
            presentation->hosted_window->setResizeCallback([raw](int width, int height) {
                if (raw->applying_plugin_resize) {
                    raw->applying_plugin_resize = false;
                    return;
                }
                if (auto* instance = presentation_instance(raw); instance && width > 0 && height > 0)
                    instance->setUISize(
                        static_cast<uint32_t>(width), static_cast<uint32_t>(height));
            });
            presentation->hosted_window->show(true);
            parent_handle = presentation->hosted_window->getHandle();
            break;
        }
        case UAPMD_UI_HOST_NATIVE_EMBEDDED:
            parent_handle = request->parent_handle;
            break;
        case UAPMD_UI_HOST_WEB_EMBEDDED:
            parent_handle = presentation->web_container_id.empty() ? nullptr : const_cast<char*>(presentation->web_container_id.c_str());
            break;
        default:
            return nullptr;
    }

    auto* raw = presentation.get();
    const bool created = presentation->instance->createUI(
        false,
        parent_handle,
        [raw, resize_handler, resize_user_data](uint32_t w, uint32_t h) -> bool {
            if (raw->hosted_window && w > 0 && h > 0) {
                raw->applying_plugin_resize = true;
                raw->hosted_window->resize(static_cast<int>(w), static_cast<int>(h));
                if (auto* instance = presentation_instance(raw))
                    instance->setUISize(w, h);
            }
            if (resize_handler)
                return resize_handler(w, h, resize_user_data);
            return true;
        });
    if (!created) {
        if (presentation->hosted_window)
            presentation->hosted_window->show(false);
        return nullptr;
    }

    return reinterpret_cast<uapmd_ui_presentation_t>(presentation.release());
    });
}

// Private bridge used by the JVM binding. This deliberately is not declared in
// the public C API header: owner resolution is a binding lifetime mechanism,
// not a client-facing presentation operation.
extern "C" UAPMD_C_EXPORT void uapmd_internal_ui_presentation_bind_instance_owner(
        uapmd_ui_presentation_t presentation,
        uapmd_plugin_host_t host,
        int32_t instance_id) {
    if (!presentation)
        return;
    auto* p = P(presentation);
    p->instance_owner = host ? H(host) : nullptr;
    p->instance_id = instance_id;
}

bool uapmd_instance_create_ui(uapmd_plugin_instance_t inst,
                               bool is_floating,
                               void* parent_handle,
                               void* resize_user_data,
                               uapmd_ui_resize_handler_t resize_handler) {
    return I(inst)->createUI(is_floating, parent_handle, [resize_handler, resize_user_data](uint32_t w, uint32_t h) -> bool {
        if (resize_handler)
            return resize_handler(w, h, resize_user_data);
        return true;
    });
}

void uapmd_instance_destroy_ui(uapmd_plugin_instance_t inst) { I(inst)->destroyUI(); }
bool uapmd_instance_show_ui(uapmd_plugin_instance_t inst)    { return I(inst)->showUI(); }
void uapmd_instance_hide_ui(uapmd_plugin_instance_t inst)    { I(inst)->hideUI(); }
bool uapmd_instance_is_ui_visible(uapmd_plugin_instance_t inst) { return I(inst)->isUIVisible(); }

bool uapmd_instance_set_ui_size(uapmd_plugin_instance_t inst, uint32_t width, uint32_t height) {
    return I(inst)->setUISize(width, height);
}

bool uapmd_instance_get_ui_size(uapmd_plugin_instance_t inst, uint32_t* width, uint32_t* height) {
    return I(inst)->getUISize(*width, *height);
}

bool uapmd_instance_can_ui_resize(uapmd_plugin_instance_t inst) { return I(inst)->canUIResize(); }

void uapmd_ui_presentation_destroy(uapmd_ui_presentation_t presentation) {
    on_native_ui_thread([&] {
    if (!presentation)
        return;
    auto* p = P(presentation);
    if (auto* instance = presentation_instance(p))
        instance->destroyUI();
    if (p->hosted_window)
        p->hosted_window->show(false);
    delete p;
    });
}

bool uapmd_ui_presentation_show(uapmd_ui_presentation_t presentation) {
    return on_native_ui_thread([&] {
    if (!presentation)
        return false;
    auto* p = P(presentation);
    auto* instance = presentation_instance(p);
    if (!instance)
        return false;
    const bool shown = instance->showUI();
    if (shown && p->hosted_window)
        p->hosted_window->show(true);
    return shown;
    });
}

void uapmd_ui_presentation_hide(uapmd_ui_presentation_t presentation) {
    on_native_ui_thread([&] {
    if (!presentation)
        return;
    auto* p = P(presentation);
    if (auto* instance = presentation_instance(p))
        instance->hideUI();
    if (p->hosted_window)
        p->hosted_window->show(false);
    });
}

bool uapmd_ui_presentation_is_visible(uapmd_ui_presentation_t presentation) {
    return on_native_ui_thread([&] {
        auto* instance = presentation_instance(P(presentation));
        return instance ? instance->isUIVisible() : false;
    });
}

bool uapmd_ui_presentation_set_size(uapmd_ui_presentation_t presentation, uint32_t width, uint32_t height) {
    return on_native_ui_thread([&] {
    if (!presentation)
        return false;
    auto* p = P(presentation);
    auto* instance = presentation_instance(p);
    if (!instance)
        return false;
    const bool resized = instance->setUISize(width, height);
    uint32_t applied_width = width;
    uint32_t applied_height = height;
    instance->getUISize(applied_width, applied_height);
    if (p->hosted_window && applied_width > 0 && applied_height > 0) {
        p->applying_plugin_resize = true;
        p->hosted_window->resize(
            static_cast<int>(applied_width), static_cast<int>(applied_height));
    }
    return resized;
    });
}

bool uapmd_ui_presentation_get_size(uapmd_ui_presentation_t presentation, uint32_t* width, uint32_t* height) {
    return on_native_ui_thread([&] {
        if (!presentation || !width || !height)
            return false;
        auto* instance = presentation_instance(P(presentation));
        return instance ? instance->getUISize(*width, *height) : false;
    });
}

bool uapmd_ui_presentation_can_resize(uapmd_ui_presentation_t presentation) {
    return on_native_ui_thread([&] {
        auto* instance = presentation_instance(P(presentation));
        return instance ? instance->canUIResize() : false;
    });
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioPluginHostingAPI
 * ═══════════════════════════════════════════════════════════════════════════ */

/* Stored unique_ptrs for owned hosts */
#include <unordered_map>
#include <mutex>

static std::mutex s_host_mutex;
static std::unordered_map<uapmd_plugin_hosting::AudioPluginHostingAPI*, std::unique_ptr<uapmd_plugin_hosting::AudioPluginHostingAPI>> s_owned_hosts;

uapmd_plugin_host_t uapmd_plugin_host_create() {
    auto host = uapmd_plugin_hosting::AudioPluginHostingAPI::create();
    auto raw = host.get();
    std::lock_guard lock(s_host_mutex);
    s_owned_hosts[raw] = std::move(host);
    return reinterpret_cast<uapmd_plugin_host_t>(raw);
}

void uapmd_plugin_host_destroy(uapmd_plugin_host_t host) {
    std::lock_guard lock(s_host_mutex);
    s_owned_hosts.erase(H(host));
}

static thread_local std::vector<uapmd_plugin_hosting::AudioPluginCatalogEntry> tl_catalog;

uint32_t uapmd_plugin_host_catalog_entry_count(uapmd_plugin_host_t host) {
    tl_catalog = H(host)->pluginCatalogEntries();
    return static_cast<uint32_t>(tl_catalog.size());
}

bool uapmd_plugin_host_get_catalog_entry(uapmd_plugin_host_t host, uint32_t index,
                                          char* format_buf, size_t format_buf_size,
                                          char* plugin_id_buf, size_t plugin_id_buf_size,
                                          char* display_name_buf, size_t display_name_buf_size,
                                          char* vendor_buf, size_t vendor_buf_size,
                                          char* product_url_buf, size_t product_url_buf_size,
                                          char* bundle_path_buf, size_t bundle_path_buf_size) {
    if (tl_catalog.empty())
        tl_catalog = H(host)->pluginCatalogEntries();
    if (index >= tl_catalog.size())
        return false;
    auto& entry = tl_catalog[index];
    copy_string(entry.format(), format_buf, format_buf_size);
    copy_string(entry.pluginId(), plugin_id_buf, plugin_id_buf_size);
    copy_string(entry.displayName(), display_name_buf, display_name_buf_size);
    copy_string(entry.vendorName(), vendor_buf, vendor_buf_size);
    copy_string(entry.productUrl(), product_url_buf, product_url_buf_size);
    copy_string(entry.bundlePath().string(), bundle_path_buf, bundle_path_buf_size);
    return true;
}

static thread_local std::vector<uapmd_plugin_hosting::AudioPluginFormat*> tl_host_formats;

uint32_t uapmd_plugin_host_format_count(uapmd_plugin_host_t host) {
    tl_host_formats = H(host)->pluginFormats();
    return static_cast<uint32_t>(tl_host_formats.size());
}

size_t uapmd_plugin_host_get_format_name(uapmd_plugin_host_t host, uint32_t index,
                                          char* buf, size_t buf_size) {
    if (tl_host_formats.empty())
        tl_host_formats = H(host)->pluginFormats();
    if (index >= tl_host_formats.size())
        return 0;
    return copy_string(tl_host_formats[index]->name(), buf, buf_size);
}

void uapmd_plugin_host_save_catalog(uapmd_plugin_host_t host, const char* path) {
    H(host)->savePluginCatalogToFile(path);
}

void uapmd_plugin_host_perform_scanning(uapmd_plugin_host_t host, bool rescan) {
    H(host)->performPluginScanning(rescan);
}

void uapmd_plugin_host_reload_catalog_from_cache(uapmd_plugin_host_t host) {
    H(host)->reloadPluginCatalogFromCache();
}

void uapmd_plugin_host_create_instance(uapmd_plugin_host_t host,
                                        uint32_t sample_rate,
                                        uint32_t buffer_size,
                                        int32_t main_input_channels,
                                        int32_t main_output_channels,
                                        bool offline_mode,
                                        const char* format,
                                        const char* plugin_id,
                                        void* user_data,
                                        uapmd_create_instance_cb_t callback) {
    std::string fmt = format;
    std::string pid = plugin_id;
    std::optional<uint32_t> inCh = main_input_channels >= 0 ? std::optional<uint32_t>(main_input_channels) : std::nullopt;
    std::optional<uint32_t> outCh = main_output_channels >= 0 ? std::optional<uint32_t>(main_output_channels) : std::nullopt;
    H(host)->createPluginInstance(sample_rate, buffer_size, inCh, outCh, offline_mode, fmt, pid,
        [callback, user_data](int32_t instanceId, std::string error) {
            restoreJvmSignalHandlers();
            callback(instanceId, error.empty() ? nullptr : error.c_str(), user_data);
        });
}

void uapmd_plugin_host_delete_instance(uapmd_plugin_host_t host, int32_t instance_id) {
    H(host)->deletePluginInstance(instance_id);
}

void uapmd_plugin_host_recreate_instance(uapmd_plugin_host_t host,
                                         int32_t instance_id,
                                         uint32_t sample_rate,
                                         uint32_t buffer_size,
                                         int32_t main_input_channels,
                                         int32_t main_output_channels,
                                         bool offline_mode,
                                         const char* format,
                                         const char* plugin_id,
                                         void* user_data,
                                         uapmd_recreate_instance_cb_t completed) {
    std::optional<uint32_t> inCh = main_input_channels >= 0 ? std::optional<uint32_t>(main_input_channels) : std::nullopt;
    std::optional<uint32_t> outCh = main_output_channels >= 0 ? std::optional<uint32_t>(main_output_channels) : std::nullopt;
    H(host)->recreatePluginInstance(instance_id, sample_rate, buffer_size, inCh, outCh, offline_mode,
        format ? format : "", plugin_id ? plugin_id : "",
        [completed, user_data](std::string error) {
            restoreJvmSignalHandlers();
            if (completed)
                completed(error.empty() ? nullptr : error.c_str(), user_data);
        });
}

uapmd_plugin_instance_t uapmd_plugin_host_get_instance(uapmd_plugin_host_t host, int32_t instance_id) {
    return reinterpret_cast<uapmd_plugin_instance_t>(H(host)->getInstance(instance_id));
}

static thread_local std::vector<int32_t> tl_instance_ids;

uint32_t uapmd_plugin_host_instance_id_count(uapmd_plugin_host_t host) {
    tl_instance_ids = H(host)->instanceIds();
    return static_cast<uint32_t>(tl_instance_ids.size());
}

bool uapmd_plugin_host_get_instance_ids(uapmd_plugin_host_t host, int32_t* out, uint32_t out_count) {
    if (tl_instance_ids.empty())
        tl_instance_ids = H(host)->instanceIds();
    if (out_count < tl_instance_ids.size())
        return false;
    std::memcpy(out, tl_instance_ids.data(), tl_instance_ids.size() * sizeof(int32_t));
    return true;
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioPluginNode
 * ═══════════════════════════════════════════════════════════════════════════ */

int32_t uapmd_node_instance_id(uapmd_plugin_node_t node) { return N(node)->instanceId(); }

uapmd_plugin_instance_t uapmd_node_instance(uapmd_plugin_node_t node) {
    return reinterpret_cast<uapmd_plugin_instance_t>(N(node)->instance());
}

bool uapmd_node_schedule_events(uapmd_plugin_node_t node, uapmd_timestamp_t timestamp, void* events, size_t size) {
    return N(node)->scheduleEvents(timestamp, events, size);
}

void uapmd_node_send_all_notes_off(uapmd_plugin_node_t node) { N(node)->sendAllNotesOff(); }

void uapmd_node_set_event_output_observer(uapmd_plugin_node_t node, void* user_data,
                                          uapmd_event_output_cb_t callback) {
    if (!callback) {
        N(node)->setEventOutputObserver({});
        return;
    }
    const int32_t instance_id = N(node)->instanceId();
    N(node)->setEventOutputObserver([callback, user_data, instance_id](std::span<const uapmd_ump_t> events) {
        callback(instance_id, events.data(), events.size_bytes(), user_data);
    });
}

int64_t uapmd_node_add_parameter_update_listener(uapmd_plugin_node_t node, void* user_data,
                                                 uapmd_parameter_update_cb_t callback) {
    if (!callback)
        return 0;
    return N(node)->parameterUpdateEvent().addListener([callback, user_data](int32_t index, double value) {
        callback(index, value, user_data);
    });
}

void uapmd_node_remove_parameter_update_listener(uapmd_plugin_node_t node, int64_t listener_id) {
    N(node)->parameterUpdateEvent().removeListener(listener_id);
}

int64_t uapmd_node_add_parameter_metadata_refresh_listener(uapmd_plugin_node_t node, void* user_data,
                                                           uapmd_parameter_metadata_refresh_cb_t callback) {
    if (!callback)
        return 0;
    return N(node)->parameterMetadataRefreshEvent().addListener([callback, user_data]() {
        callback(user_data);
    });
}

void uapmd_node_remove_parameter_metadata_refresh_listener(uapmd_plugin_node_t node, int64_t listener_id) {
    N(node)->parameterMetadataRefreshEvent().removeListener(listener_id);
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioPluginGraph
 * ═══════════════════════════════════════════════════════════════════════════ */

static std::mutex s_graph_mutex;
static std::unordered_map<uapmd_graph::AudioPluginGraph*, std::unique_ptr<uapmd_graph::AudioPluginGraph>> s_owned_graphs;

uapmd_plugin_graph_t uapmd_graph_create(size_t event_buffer_size_in_bytes) {
    auto graph = uapmd_graph::AudioPluginGraph::create(event_buffer_size_in_bytes);
    auto raw = graph.get();
    std::lock_guard lock(s_graph_mutex);
    s_owned_graphs[raw] = std::move(graph);
    return reinterpret_cast<uapmd_plugin_graph_t>(raw);
}

void uapmd_graph_destroy(uapmd_plugin_graph_t graph) {
    std::lock_guard lock(s_graph_mutex);
    s_owned_graphs.erase(G(graph));
}

/* Store C callback user_data pairs for graph on-delete callbacks */
struct GraphDeleteCbData {
    void* user_data;
    uapmd_graph_delete_cb_t callback;
};

uapmd_status_t uapmd_graph_append_node(uapmd_plugin_graph_t graph,
                                        int32_t instance_id,
                                        uapmd_plugin_instance_t instance,
                                        void* delete_user_data,
                                        uapmd_graph_delete_cb_t on_delete) {
    return G(graph)->appendNodeSimple(instance_id, I(instance), [on_delete, delete_user_data]() {
        if (on_delete)
            on_delete(delete_user_data);
    });
}

bool uapmd_graph_remove_node(uapmd_plugin_graph_t graph, int32_t instance_id) {
    return G(graph)->removeNodeSimple(instance_id);
}

uint32_t uapmd_graph_plugin_count(uapmd_plugin_graph_t graph) {
    return static_cast<uint32_t>(G(graph)->plugins().size());
}

uapmd_plugin_node_t uapmd_graph_get_plugin_node(uapmd_plugin_graph_t graph, int32_t instance_id) {
    return reinterpret_cast<uapmd_plugin_node_t>(G(graph)->getPluginNode(instance_id));
}

void uapmd_graph_notify_latency_changed(uapmd_plugin_graph_t graph)     { G(graph)->notifyLatencyChanged(); }
void uapmd_graph_notify_tail_length_changed(uapmd_plugin_graph_t graph) { G(graph)->notifyTailLengthChanged(); }

uint32_t uapmd_graph_output_bus_count(uapmd_plugin_graph_t graph)                            { return G(graph)->outputBusCount(); }
uint32_t uapmd_graph_output_latency_in_samples(uapmd_plugin_graph_t graph, uint32_t idx)    { return G(graph)->outputLatencyInSamples(idx); }
double   uapmd_graph_output_tail_length_in_seconds(uapmd_plugin_graph_t graph, uint32_t idx) { return G(graph)->outputTailLengthInSeconds(idx); }
uint32_t uapmd_graph_render_lead_in_samples(uapmd_plugin_graph_t graph)                      { return G(graph)->renderLeadInSamples(); }
uint32_t uapmd_graph_main_output_latency_in_samples(uapmd_plugin_graph_t graph)              { return G(graph)->mainOutputLatencyInSamples(); }
double   uapmd_graph_main_output_tail_length_in_seconds(uapmd_plugin_graph_t graph)          { return G(graph)->mainOutputTailLengthInSeconds(); }

static thread_local std::vector<std::string> tl_output_node_ids;
static thread_local std::vector<const char*> tl_output_node_id_ptrs;

bool uapmd_graph_output_processing(uapmd_plugin_graph_t graph, uapmd_graph_output_processing_t* out) {
    auto* extension = G(graph)->getExtension<uapmd_graph::GraphOutputProcessingExtension>();
    if (!extension || !out)
        return false;
    auto processing = extension->outputProcessing();
    tl_output_node_ids = std::move(processing.audio_node_ids);
    tl_output_node_id_ptrs.clear();
    for (const auto& id : tl_output_node_ids)
        tl_output_node_id_ptrs.push_back(id.c_str());
    out->audio_node_id_count = static_cast<uint32_t>(tl_output_node_id_ptrs.size());
    out->audio_node_ids = tl_output_node_id_ptrs.empty() ? nullptr : tl_output_node_id_ptrs.data();
    out->implicit_audio_passthrough = processing.implicit_audio_passthrough;
    return true;
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  MidiIOFeature
 * ═══════════════════════════════════════════════════════════════════════════ */

void uapmd_midi_io_add_input_handler(uapmd_midi_io_t io, uapmd_ump_receiver_t receiver, void* user_data) {
    M(io)->addInputHandler(receiver, user_data);
}

void uapmd_midi_io_remove_input_handler(uapmd_midi_io_t io, uapmd_ump_receiver_t receiver) {
    M(io)->removeInputHandler(receiver);
}

void uapmd_midi_io_send(uapmd_midi_io_t io, uapmd_ump_t* messages, size_t length, uapmd_timestamp_t timestamp) {
    M(io)->send(messages, length, timestamp);
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  UapmdFunctionBlock
 * ═══════════════════════════════════════════════════════════════════════════ */

uapmd_midi_io_t uapmd_fb_midi_io(uapmd_function_block_t fb)     { return reinterpret_cast<uapmd_midi_io_t>(FB(fb)->midiIO()); }
uint8_t  uapmd_fb_get_group(uapmd_function_block_t fb)          { return FB(fb)->group(); }
void     uapmd_fb_set_group(uapmd_function_block_t fb, uint8_t gid) { FB(fb)->group(gid); }
void     uapmd_fb_detach_output_mapper(uapmd_function_block_t fb)   { FB(fb)->detachOutputMapper(); }
void     uapmd_fb_initialize(uapmd_function_block_t fb)             { FB(fb)->initialize(); }

/* ═══════════════════════════════════════════════════════════════════════════
 *  UapmdFunctionBlockManager
 * ═══════════════════════════════════════════════════════════════════════════ */

size_t uapmd_fbm_count(uapmd_function_block_mgr_t mgr) { return FBM(mgr)->count(); }
size_t uapmd_fbm_create_device(uapmd_function_block_mgr_t mgr) { return FBM(mgr)->create(); }

uapmd_function_device_t uapmd_fbm_get_device_by_index(uapmd_function_block_mgr_t mgr, int32_t index) {
    return reinterpret_cast<uapmd_function_device_t>(FBM(mgr)->getFunctionDeviceByIndex(index));
}

uapmd_function_device_t uapmd_fbm_get_device_for_instance(uapmd_function_block_mgr_t mgr, int32_t instance_id) {
    return reinterpret_cast<uapmd_function_device_t>(FBM(mgr)->getFunctionDeviceForInstance(instance_id));
}

void uapmd_fbm_delete_empty_devices(uapmd_function_block_mgr_t mgr)   { FBM(mgr)->deleteEmptyDevices(); }
void uapmd_fbm_detach_all_output_mappers(uapmd_function_block_mgr_t mgr) { FBM(mgr)->detachAllOutputMappers(); }
void uapmd_fbm_clear_all_devices(uapmd_function_block_mgr_t mgr)      { FBM(mgr)->clearAllDevices(); }

/* ═══════════════════════════════════════════════════════════════════════════
 *  UmpInputMapper / UmpOutputMapper
 * ═══════════════════════════════════════════════════════════════════════════ */

void   uapmd_ump_in_set_parameter_value(uapmd_ump_input_mapper_t m, uint16_t index, double value)     { UIN(m)->setParameterValue(index, value); }
double uapmd_ump_in_get_parameter_value(uapmd_ump_input_mapper_t m, uint16_t index)                   { return UIN(m)->getParameterValue(index); }
void   uapmd_ump_in_set_per_note_controller_value(uapmd_ump_input_mapper_t m, uint8_t note, uint8_t index, double value) { UIN(m)->setPerNoteControllerValue(note, index, value); }
void   uapmd_ump_in_request_preset_load(uapmd_ump_input_mapper_t m, uint32_t index)                    { UIN(m)->requestPresetLoad(index); }

void uapmd_ump_out_send_parameter_value(uapmd_ump_output_mapper_t m, uint16_t index, double value)     { UOUT(m)->sendParameterValue(index, value); }
void uapmd_ump_out_send_per_note_controller_value(uapmd_ump_output_mapper_t m, uint8_t note, uint8_t index, double value) { UOUT(m)->sendPerNoteControllerValue(note, index, value); }
void uapmd_ump_out_send_preset_index_change(uapmd_ump_output_mapper_t m, uint32_t index)               { UOUT(m)->sendPresetIndexChange(index); }
