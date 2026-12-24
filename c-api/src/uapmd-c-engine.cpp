/* uapmd C API — implementation for the uapmd-engine module bindings */

#include "c-api/uapmd-c-engine.h"
#include "c-api-internal.h"
#include "jvm-signal-handlers.h"
#include <uapmd-engine/uapmd-engine.hpp>
#include <remidy/detail/event-loop.hpp>
#include <algorithm>
#include <cmath>
#include <cstring>
#include <exception>
#include <filesystem>
#include <functional>
#include <limits>
#include <memory>
#include <mutex>
#include <optional>
#include <atomic>
#include <deque>
#include <future>
#include <string>
#include <vector>

/* ── Cast helpers ─────────────────────────────────────────────────────────── */

static uapmd::SequencerEngine*       E(uapmd_sequencer_engine_t h)   { return reinterpret_cast<uapmd::SequencerEngine*>(h); }
static uapmd::SequencerTrack*        ST(uapmd_sequencer_track_t h)   { return reinterpret_cast<uapmd::SequencerTrack*>(h); }
static uapmd::TimelineFacade*        TF(uapmd_timeline_facade_t h)   { return reinterpret_cast<uapmd::TimelineFacade*>(h); }
static uapmd::AudioIODevice*         AD(uapmd_audio_io_device_t h)   { return reinterpret_cast<uapmd::AudioIODevice*>(h); }
static uapmd::AudioIODeviceManager*  ADM(uapmd_audio_io_device_mgr_t h) { return reinterpret_cast<uapmd::AudioIODeviceManager*>(h); }
static uapmd::MidiIODevice*          MD(uapmd_midi_io_device_t h)    { return reinterpret_cast<uapmd::MidiIODevice*>(h); }
static uapmd::DeviceIODispatcher*    DIO(uapmd_device_io_dispatcher_t h) { return reinterpret_cast<uapmd::DeviceIODispatcher*>(h); }
static uapmd::RealtimeSequencer*     RS(uapmd_realtime_sequencer_t h) { return reinterpret_cast<uapmd::RealtimeSequencer*>(h); }

/* ── C ↔ C++ position helpers ────────────────────────────────────────────── */

static uapmd::TimelinePosition to_cpp(uapmd_timeline_position_t p) {
    uapmd::TimelinePosition pos;
    pos.samples = p.samples;
    pos.legacy_beats = p.legacy_beats;
    return pos;
}

static uapmd_timeline_position_t to_c(const uapmd::TimelinePosition& p) {
    return { p.samples, p.legacy_beats };
}

uint32_t uapmd_engine_platform_midi_connections(uapmd_sequencer_engine_t engine, bool is_input,
                                                uapmd_midi_port_track_connection_t* out, uint32_t out_count) {
    if (!engine) return 0;
    thread_local std::vector<uapmd::MidiPortTrackConnection> connections;
    connections = is_input ? E(engine)->platformMidiInputConnections() : E(engine)->platformMidiOutputConnections();
    if (!out) return static_cast<uint32_t>(connections.size());
    const auto count = std::min(out_count, static_cast<uint32_t>(connections.size()));
    for (uint32_t i = 0; i < count; ++i)
        out[i] = {connections[i].portId.c_str(), connections[i].trackId.c_str()};
    return count;
}

bool uapmd_engine_set_platform_midi_connection(uapmd_sequencer_engine_t engine, bool is_input,
                                               const char* port_id, const char* track_id, bool connected) {
    if (!engine || !port_id || !*port_id || !track_id || !*track_id) return false;
    try {
        if (connected)
            return is_input ? E(engine)->connectPlatformMidiInputToTrack(port_id, track_id)
                            : E(engine)->connectPlatformMidiOutputToTrack(port_id, track_id);
        if (is_input)
            E(engine)->disconnectPlatformMidiInputFromTrack(port_id, track_id);
        else
            E(engine)->disconnectPlatformMidiOutputFromTrack(port_id, track_id);
        return true;
    } catch (const std::exception&) {
        // libremidi can throw if a port is unavailable when it is opened.
        return false;
    }
}

/* ── Ownership registry for engines ──────────────────────────────────────── */

static std::mutex s_engine_mutex;
static std::unordered_map<uapmd::SequencerEngine*, std::unique_ptr<uapmd::SequencerEngine>> s_owned_engines;

/* ── Static string storage for results that return const char* ───────────── */

static thread_local std::string tl_error;

/* ═══════════════════════════════════════════════════════════════════════════
 *  SequencerEngine
 * ═══════════════════════════════════════════════════════════════════════════ */

uapmd_sequencer_engine_t uapmd_engine_create(int32_t sample_rate, uint32_t audio_buffer_size, uint32_t ump_buffer_size) {
    auto engine = uapmd::SequencerEngine::create(sample_rate, audio_buffer_size, ump_buffer_size);
    auto raw = engine.get();
    std::lock_guard lock(s_engine_mutex);
    s_owned_engines[raw] = std::move(engine);
    return reinterpret_cast<uapmd_sequencer_engine_t>(raw);
}

void uapmd_engine_destroy(uapmd_sequencer_engine_t engine) {
    if (!engine) return;
    std::lock_guard lock(s_engine_mutex);
    s_owned_engines.erase(E(engine));
}

void uapmd_engine_enqueue_ump(uapmd_sequencer_engine_t engine, int32_t instance_id,
                               uapmd_ump_t* ump, size_t size_in_bytes, uapmd_timestamp_t timestamp) {
    E(engine)->enqueueUmp(instance_id, ump, size_in_bytes, timestamp);
}

uapmd_freeze_policy_t uapmd_engine_track_freeze_policy(uapmd_sequencer_engine_t engine,
                                                       int32_t track_index) {
    if (!engine) return UAPMD_FREEZE_POLICY_OFF;
    auto policy = E(engine)->frozenTrackManager().freezePolicyForTrack(track_index);
    return policy == uapmd::FrozenTrackManager::FreezePolicy::On
        ? UAPMD_FREEZE_POLICY_ON : UAPMD_FREEZE_POLICY_OFF;
}

uapmd_freeze_runtime_state_t uapmd_engine_track_freeze_state(uapmd_sequencer_engine_t engine,
                                                             int32_t track_index) {
    if (!engine) return UAPMD_FREEZE_STATE_LIVE;
    using RS = uapmd::FrozenTrackManager::RuntimeState;
    switch (E(engine)->frozenTrackManager().runtimeStateForTrack(track_index)) {
        case RS::Rendering: return UAPMD_FREEZE_STATE_RENDERING;
        case RS::Frozen:    return UAPMD_FREEZE_STATE_FROZEN;
        case RS::Error:     return UAPMD_FREEZE_STATE_ERROR;
        case RS::Live:
        default:            return UAPMD_FREEZE_STATE_LIVE;
    }
}

bool uapmd_engine_track_freeze_render_progress(uapmd_sequencer_engine_t engine,
                                               int32_t track_index,
                                               uapmd_offline_render_progress_t* out_progress) {
    if (!engine || !out_progress) return false;
    const auto progress = E(engine)->frozenTrackManager().renderProgressForTrack(track_index);
    if (!progress) return false;
    out_progress->progress         = progress->progress;
    out_progress->rendered_seconds = progress->renderedSeconds;
    out_progress->total_seconds    = progress->totalSeconds;
    out_progress->rendered_frames  = progress->renderedFrames;
    out_progress->total_frames     = progress->totalFrames;
    return true;
}

bool uapmd_engine_is_track_busy(uapmd_sequencer_engine_t engine, int32_t track_index) {
    if (!engine) return false;
    return E(engine)->frozenTrackManager().isTrackBusy(track_index);
}

static_assert(uapmd::kAudioBlockCapacityInFrames == UAPMD_AUDIO_BLOCK_CAPACITY_IN_FRAMES);
static_assert(uapmd::SequencerEngine::kProcessAudioRetry == UAPMD_PROCESS_AUDIO_RETRY);

bool uapmd_engine_track_frozen_audio_summary(uapmd_sequencer_engine_t engine,
                                             int32_t track_index,
                                             uapmd_frozen_audio_summary_t* out_summary) {
    if (!engine || !out_summary) return false;
    const auto summary = E(engine)->frozenTrackManager().frozenAudioSummaryForTrack(track_index);
    if (!summary) return false;
    out_summary->start_sample = summary->startSample;
    out_summary->frames       = summary->frames;
    out_summary->channels     = summary->channels;
    out_summary->peak         = summary->peak;
    out_summary->rms          = summary->rms;
    return true;
}

uapmd_plugin_host_t uapmd_engine_plugin_host(uapmd_sequencer_engine_t engine) {
    return reinterpret_cast<uapmd_plugin_host_t>(E(engine)->pluginHost());
}

uapmd_plugin_instance_t uapmd_engine_get_plugin_instance(uapmd_sequencer_engine_t engine, int32_t instance_id) {
    return reinterpret_cast<uapmd_plugin_instance_t>(E(engine)->getPluginInstance(instance_id));
}

void uapmd_engine_notify_plugin_editor_visibility_changed(uapmd_sequencer_engine_t engine, int32_t instance_id, bool visible) {
    E(engine)->notifyPluginEditorVisibilityChanged(instance_id, visible);
}

uapmd_function_block_mgr_t uapmd_engine_function_block_manager(uapmd_sequencer_engine_t engine) {
    return reinterpret_cast<uapmd_function_block_mgr_t>(E(engine)->functionBlockManager());
}

/* Track management */

uint32_t uapmd_engine_track_count(uapmd_sequencer_engine_t engine) {
    return static_cast<uint32_t>(E(engine)->tracks().size());
}

uapmd_sequencer_track_t uapmd_engine_get_track(uapmd_sequencer_engine_t engine, uint32_t index) {
    auto& tracks = E(engine)->tracks();
    if (index >= tracks.size()) return nullptr;
    return reinterpret_cast<uapmd_sequencer_track_t>(tracks[index]);
}

uapmd_sequencer_track_t uapmd_engine_master_track(uapmd_sequencer_engine_t engine) {
    return reinterpret_cast<uapmd_sequencer_track_t>(E(engine)->masterTrack());
}

int32_t uapmd_engine_add_empty_track(uapmd_sequencer_engine_t engine) {
    return E(engine)->addEmptyTrack();
}

void uapmd_engine_add_plugin_to_track(uapmd_sequencer_engine_t engine,
                                       int32_t track_index,
                                       const char* format,
                                       const char* plugin_id,
                                       void* user_data,
                                       uapmd_add_plugin_cb_t callback) {
    std::string fmt = format;
    std::string pid = plugin_id;
    E(engine)->addPluginToTrack(track_index, fmt, pid,
        [callback, user_data](int32_t instanceId, int32_t trackIdx, std::string error) {
            restoreJvmSignalHandlers();
            if (callback)
                callback(instanceId, trackIdx, error.empty() ? nullptr : error.c_str(), user_data);
        });
}

bool uapmd_engine_remove_plugin_instance(uapmd_sequencer_engine_t engine, int32_t instance_id) {
    return E(engine)->removePluginInstance(instance_id);
}

bool uapmd_engine_remove_track(uapmd_sequencer_engine_t engine, int32_t track_index) {
    return E(engine)->removeTrack(track_index);
}

void uapmd_engine_cleanup_empty_tracks(uapmd_sequencer_engine_t engine) {
    E(engine)->cleanupEmptyTracks();
}

int32_t uapmd_engine_find_track_for_instance(uapmd_sequencer_engine_t engine, int32_t instance_id) {
    return E(engine)->findTrackIndexForInstance(instance_id);
}

uint8_t uapmd_engine_get_instance_group(uapmd_sequencer_engine_t engine, int32_t instance_id) {
    return E(engine)->getInstanceGroup(instance_id);
}

bool uapmd_engine_set_instance_group(uapmd_sequencer_engine_t engine, int32_t instance_id, uint8_t group) {
    return E(engine)->setInstanceGroup(instance_id, group);
}

/* Latency */

uint32_t uapmd_engine_track_latency(uapmd_sequencer_engine_t engine, int32_t track_index)     { return E(engine)->trackLatencyInSamples(track_index); }
uint32_t uapmd_engine_master_track_latency(uapmd_sequencer_engine_t engine)                    { return E(engine)->masterTrackLatencyInSamples(); }
uint32_t uapmd_engine_track_render_lead(uapmd_sequencer_engine_t engine, int32_t track_index)  { return E(engine)->trackRenderLeadInSamples(track_index); }
uint32_t uapmd_engine_master_track_render_lead(uapmd_sequencer_engine_t engine)                { return E(engine)->masterTrackRenderLeadInSamples(); }

/* Configuration */

void uapmd_engine_set_default_channels(uapmd_sequencer_engine_t engine, uint32_t in_ch, uint32_t out_ch) { E(engine)->setDefaultChannels(in_ch, out_ch); }
void uapmd_engine_set_sample_rate(uapmd_sequencer_engine_t engine, int32_t sample_rate)                  { E(engine)->setSampleRate(sample_rate); }
bool uapmd_engine_get_offline_rendering(uapmd_sequencer_engine_t engine)          { return E(engine)->offlineRendering(); }
void uapmd_engine_set_offline_rendering(uapmd_sequencer_engine_t engine, bool en) { E(engine)->offlineRendering(en); }
uapmd_status_t uapmd_engine_set_audio_processing_mode(uapmd_sequencer_engine_t engine, int32_t instance_id,
                                                     uapmd_audio_processing_mode_t mode, bool restart_processing) {
    return E(engine)->setAudioProcessingMode(instance_id, static_cast<uapmd_plugin_hosting::AudioProcessingMode>(mode), restart_processing);
}
void uapmd_engine_set_active(uapmd_sequencer_engine_t engine, bool active)        { E(engine)->setEngineActive(active); }
/* SequencerEngine has no external pump: it runs no inline pump that a separate
 * pump thread could race with. Kept as a no-op so the C ABI and the Kotlin
 * bindings still have something to call. */
void uapmd_engine_set_external_pump(uapmd_sequencer_engine_t engine, bool en)     { (void) engine; (void) en; }

/* Playback */

bool    uapmd_engine_is_playback_active(uapmd_sequencer_engine_t engine)        { return E(engine)->isPlaybackActive(); }
int64_t uapmd_engine_get_playback_position(uapmd_sequencer_engine_t engine)     { return E(engine)->playbackPosition(); }
void    uapmd_engine_set_playback_position(uapmd_sequencer_engine_t engine, int64_t s) { E(engine)->playbackPosition(s); }
int64_t uapmd_engine_render_playback_position(uapmd_sequencer_engine_t engine)  { return E(engine)->renderPlaybackPosition(); }
void    uapmd_engine_start_playback(uapmd_sequencer_engine_t engine)            { E(engine)->startPlayback(); }
void    uapmd_engine_stop_playback(uapmd_sequencer_engine_t engine)             { E(engine)->stopPlayback(); }
void    uapmd_engine_pause_playback(uapmd_sequencer_engine_t engine)            { E(engine)->pausePlayback(); }
void    uapmd_engine_resume_playback(uapmd_sequencer_engine_t engine)           { E(engine)->resumePlayback(); }

/* Convenience MIDI */

void uapmd_engine_send_note_on(uapmd_sequencer_engine_t e, int32_t id, int32_t note)         { E(e)->sendNoteOn(id, note); }
void uapmd_engine_send_note_off(uapmd_sequencer_engine_t e, int32_t id, int32_t note)        { E(e)->sendNoteOff(id, note); }
void uapmd_engine_send_pitch_bend(uapmd_sequencer_engine_t e, int32_t id, float v)           { E(e)->sendPitchBend(id, v); }
void uapmd_engine_send_channel_pressure(uapmd_sequencer_engine_t e, int32_t id, float p)     { E(e)->sendChannelPressure(id, p); }
void uapmd_engine_send_per_note_pitch_bend(uapmd_sequencer_engine_t e, int32_t id, int32_t note, float v) { E(e)->sendPerNotePitchBend(id, note, v); }
void uapmd_engine_send_poly_pressure(uapmd_sequencer_engine_t e, int32_t id, int32_t note, float p)       { E(e)->sendPolyPressure(id, note, p); }
void uapmd_engine_set_parameter_value(uapmd_sequencer_engine_t e, int32_t id, int32_t idx, double v) { E(e)->setParameterValue(id, idx, v); }

/* Audio analysis */

/* The engine exposes spectra as AnalyserNode accessors, while the C API
 * promises "average magnitude per bar" (values in 0..1), so bucket the
 * analyser's time-domain data here. */
static void fill_spectrum_bars(uapmd_graph::webaudio_compat::AnalyserNode* analyser, float* out, int numBars) {
    if (!out || numBars <= 0)
        return;
    if (!analyser) {
        std::fill_n(out, numBars, 0.0f);
        return;
    }
    constexpr int kSamplesPerBar = 8;
    std::vector<float> samples(static_cast<size_t>(numBars) * kSamplesPerBar);
    analyser->getFloatTimeDomainData(samples.data(), static_cast<uint32_t>(samples.size()));
    for (int bar = 0; bar < numBars; ++bar) {
        float sum = 0.0f;
        for (int i = 0; i < kSamplesPerBar; ++i)
            sum += std::abs(samples[static_cast<size_t>(bar) * kSamplesPerBar + i]);
        out[bar] = sum / kSamplesPerBar;
    }
}

void uapmd_engine_get_input_spectrum(uapmd_sequencer_engine_t e, float* out, int n)  { fill_spectrum_bars(E(e)->inputAnalyser(), out, n); }
void uapmd_engine_get_output_spectrum(uapmd_sequencer_engine_t e, float* out, int n) { fill_spectrum_bars(E(e)->outputAnalyser(), out, n); }

/* Timeline */

uapmd_timeline_facade_t uapmd_engine_timeline(uapmd_sequencer_engine_t engine) {
    return reinterpret_cast<uapmd_timeline_facade_t>(&E(engine)->timeline());
}

/* ── Audio workers ────────────────────────────────────────────────────────── */

static_assert(static_cast<int>(uapmd::AudioWorkerFault::None) == UAPMD_AUDIO_WORKER_FAULT_NONE);
static_assert(static_cast<int>(uapmd::AudioWorkerFault::DeadlineExceeded) == UAPMD_AUDIO_WORKER_FAULT_DEADLINE_EXCEEDED);
static_assert(static_cast<int>(uapmd::AudioWorkerFault::PluginFailure) == UAPMD_AUDIO_WORKER_FAULT_PLUGIN_FAILURE);
static_assert(uapmd::AudioIODeviceManager::kNoDeviceIndex == UAPMD_AUDIO_NO_DEVICE_INDEX);

bool uapmd_engine_audio_workers_configure(uapmd_sequencer_engine_t engine, uint32_t worker_count) {
    return E(engine)->audioWorkers().configure(worker_count);
}
uint32_t uapmd_engine_audio_workers_count(uapmd_sequencer_engine_t engine) {
    return E(engine)->audioWorkers().count();
}
bool uapmd_engine_audio_workers_stop_on_deadline(uapmd_sequencer_engine_t engine) {
    return E(engine)->audioWorkers().stopOnDeadline();
}
void uapmd_engine_audio_workers_set_stop_on_deadline(uapmd_sequencer_engine_t engine, bool enabled) {
    E(engine)->audioWorkers().setStopOnDeadline(enabled);
}
void uapmd_engine_audio_workers_wait(uapmd_sequencer_engine_t engine) {
    E(engine)->audioWorkers().wait();
}
uapmd_audio_worker_fault_t uapmd_engine_audio_workers_fault(uapmd_sequencer_engine_t engine) {
    return static_cast<uapmd_audio_worker_fault_t>(E(engine)->audioWorkers().fault());
}
void uapmd_engine_audio_workers_reset_fault(uapmd_sequencer_engine_t engine) {
    E(engine)->audioWorkers().resetFault();
}

uint32_t uapmd_engine_dropped_plugin_parameter_notification_count(uapmd_sequencer_engine_t engine) {
    return E(engine)->droppedPluginParameterNotificationCount();
}
uint32_t uapmd_engine_dropped_plugin_preset_request_count(uapmd_sequencer_engine_t engine) {
    return E(engine)->droppedPluginPresetRequestCount();
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  Project / track dirty state
 * ═══════════════════════════════════════════════════════════════════════════ */

bool uapmd_engine_is_project_dirty(uapmd_sequencer_engine_t engine) { return E(engine)->isProjectDirty(); }
bool uapmd_engine_is_track_dirty(uapmd_sequencer_engine_t engine, int32_t track_index) { return E(engine)->isTrackDirty(track_index); }
void uapmd_engine_mark_track_dirty(uapmd_sequencer_engine_t engine, int32_t track_index, bool dirty) { E(engine)->markTrackDirty(track_index, dirty); }
void uapmd_engine_clear_track_dirty_state(uapmd_sequencer_engine_t engine) { E(engine)->clearTrackDirtyState(); }

/* ─── Master-track markers ───────────────────────────────────────────────── */

static thread_local std::vector<uapmd_clip_marker_t> tl_engine_master_markers;

uint32_t uapmd_engine_master_marker_count(uapmd_sequencer_engine_t engine) {
    auto& markers = E(engine)->masterTrackMarkers();
    tl_engine_master_markers.clear();
    tl_engine_master_markers.reserve(markers.size());
    for (auto& m : markers)
        tl_engine_master_markers.push_back({
            m.markerId.c_str(), m.clipPositionOffset,
            static_cast<uapmd_audio_warp_reference_type_t>(m.referenceType),
            m.referenceClipId.c_str(), m.referenceMarkerId.c_str(), m.name.c_str()
        });
    return static_cast<uint32_t>(tl_engine_master_markers.size());
}

bool uapmd_engine_get_master_marker(uapmd_sequencer_engine_t engine, uint32_t index, uapmd_clip_marker_t* out) {
    (void) engine; /* data cached by the preceding count call */
    if (!out || index >= tl_engine_master_markers.size()) return false;
    *out = tl_engine_master_markers[index];
    return true;
}

void uapmd_engine_set_master_markers(uapmd_sequencer_engine_t engine, const uapmd_clip_marker_t* markers, uint32_t count) {
    std::vector<uapmd::ClipMarker> result;
    result.reserve(count);
    for (uint32_t i = 0; markers && i < count; ++i) {
        uapmd::ClipMarker m;
        if (markers[i].marker_id) m.markerId = markers[i].marker_id;
        m.clipPositionOffset = markers[i].clip_position_offset;
        m.referenceType = static_cast<uapmd::AudioWarpReferenceType>(markers[i].reference_type);
        if (markers[i].reference_clip_id) m.referenceClipId = markers[i].reference_clip_id;
        if (markers[i].reference_marker_id) m.referenceMarkerId = markers[i].reference_marker_id;
        if (markers[i].name) m.name = markers[i].name;
        result.push_back(std::move(m));
    }
    E(engine)->setMasterTrackMarkers(std::move(result));
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  SequencerTrack
 * ═══════════════════════════════════════════════════════════════════════════ */

uapmd_plugin_graph_t uapmd_track_graph(uapmd_sequencer_track_t track) {
    return reinterpret_cast<uapmd_plugin_graph_t>(&ST(track)->graph());
}

/* Size-query convention: a null or zero-length buffer reports what is needed
 * (including the NUL for strings), otherwise the truncated copy is written and
 * its length returned. */
static size_t copy_out_string(const std::string& src, char* buf, size_t buf_size) {
    if (!buf || buf_size == 0)
        return src.size() + 1;
    size_t to_copy = (src.size() < buf_size) ? src.size() : (buf_size - 1);
    std::memcpy(buf, src.data(), to_copy);
    buf[to_copy] = '\0';
    return to_copy;
}

static size_t copy_out_bytes(const std::vector<uint8_t>& src, uint8_t* buf, size_t buf_size) {
    if (!buf || buf_size == 0)
        return src.size();
    size_t to_copy = (src.size() < buf_size) ? src.size() : buf_size;
    if (to_copy)
        std::memcpy(buf, src.data(), to_copy);
    return to_copy;
}

bool uapmd_engine_is_reloading_plugins(uapmd_sequencer_engine_t engine) {
    return E(engine)->isReloadingPlugins();
}

size_t uapmd_engine_plugin_reload_blocker(uapmd_sequencer_engine_t engine, char* buf, size_t buf_size) {
    return copy_out_string(E(engine)->pluginReloadBlocker(), buf, buf_size);
}

bool uapmd_engine_has_unloaded_plugin_state(uapmd_sequencer_engine_t engine, int32_t instance_id) {
    return E(engine)->unloadedPluginState(instance_id) != nullptr;
}

size_t uapmd_engine_unloaded_plugin_state(uapmd_sequencer_engine_t engine, int32_t instance_id,
                                          uint8_t* buf, size_t buf_size) {
    const auto* state = E(engine)->unloadedPluginState(instance_id);
    return state ? copy_out_bytes(*state, buf, buf_size) : 0;
}

void uapmd_engine_reload_all_plugins(uapmd_sequencer_engine_t engine, void* user_data,
                                     uapmd_engine_plugin_release_cb_t before_release,
                                     uapmd_engine_plugin_reload_cb_t completed) {
    E(engine)->reloadAllPlugins(
        [user_data, before_release](int32_t instanceId) {
            if (before_release)
                before_release(instanceId, user_data);
        },
        [user_data, completed](std::string error) {
            restoreJvmSignalHandlers();
            if (completed)
                completed(error.empty() ? nullptr : error.c_str(), user_data);
        });
}

size_t uapmd_engine_track_freeze_error_message(uapmd_sequencer_engine_t engine, int32_t track_index,
                                               char* buf, size_t buf_size) {
    return copy_out_string(engine ? E(engine)->frozenTrackManager().errorMessageForTrack(track_index)
                                  : std::string{}, buf, buf_size);
}

size_t uapmd_track_unresolved_graph_type(uapmd_sequencer_track_t track, char* buf, size_t buf_size) {
    if (!track) return 0;
    return copy_out_string(ST(track)->unresolvedGraphType(), buf, buf_size);
}

size_t uapmd_track_unresolved_graph_payload(uapmd_sequencer_track_t track, uint8_t* buf, size_t buf_size) {
    if (!track) return 0;
    return copy_out_bytes(ST(track)->unresolvedGraphPayload(), buf, buf_size);
}

uint32_t uapmd_track_latency_in_samples(uapmd_sequencer_track_t track)  { return ST(track)->latencyInSamples(); }
uint32_t uapmd_track_render_lead_in_samples(uapmd_sequencer_track_t track) { return ST(track)->renderLeadInSamples(); }
double   uapmd_track_tail_length_in_seconds(uapmd_sequencer_track_t track) { return ST(track)->tailLengthInSeconds(); }

static uapmd::MidiRecorder* MR(uapmd_midi_recorder_t h) {
    return reinterpret_cast<uapmd::MidiRecorder*>(h);
}

uapmd_midi_recorder_t uapmd_engine_midi_recorder(uapmd_sequencer_engine_t engine) {
    auto* ext = E(engine)->findPlaybackEngineExtension("midi-recorder");
    return reinterpret_cast<uapmd_midi_recorder_t>(dynamic_cast<uapmd::MidiRecorder*>(ext));
}

bool uapmd_midi_recorder_start(uapmd_midi_recorder_t rec, const char* trackReferenceId,
                                 int32_t clipId, int64_t startSample) {
    if (!rec) return false;
    uapmd::MidiRecorder::Target target;
    target.trackId = trackReferenceId ? trackReferenceId : "";
    target.clipId = clipId;
    target.startSample = startSample;
    return MR(rec)->start(std::move(target));
}

void uapmd_midi_recorder_stop(uapmd_midi_recorder_t rec)   { if (rec) MR(rec)->stop(); }
void uapmd_midi_recorder_cancel(uapmd_midi_recorder_t rec) { if (rec) MR(rec)->cancel(); }
bool uapmd_midi_recorder_is_recording(uapmd_midi_recorder_t rec) {
    return rec && MR(rec)->isRecording();
}

double uapmd_track_get_gain(uapmd_sequencer_track_t track)  { return ST(track)->trackGain(); }
bool   uapmd_track_get_muted(uapmd_sequencer_track_t track) { return ST(track)->muted(); }
bool   uapmd_track_get_solo(uapmd_sequencer_track_t track)  { return ST(track)->solo(); }

void uapmd_engine_capture_mixer_peaks(uapmd_sequencer_engine_t engine, bool enabled) {
    if (engine)
        E(engine)->captureMixerPeaks(enabled);
}

static uapmd::SequencerTrack* mixerTrack(uapmd_sequencer_engine_t engine, int32_t index) {
    if (!engine)
        return nullptr;
    if (index == uapmd::kMasterTrackIndex)
        return E(engine)->masterTrack();
    if (index < 0)
        return nullptr;
    return ST(uapmd_engine_get_track(engine, static_cast<uint32_t>(index)));
}

bool uapmd_engine_set_track_stereo_balance(
        uapmd_sequencer_engine_t engine, int32_t track_index, uint32_t bus, double balance) {
    auto* track = mixerTrack(engine, track_index);
    if (!track || !track->stereoBalance(bus) || !std::isfinite(balance) || balance < -1 || balance > 1)
        return false;
    return E(engine)->commands().setTrackOutputPanners(
        track_index, track->outputPannersWithStereoBalance(bus, static_cast<float>(balance)));
}

bool uapmd_engine_set_track_output_panner(
        uapmd_sequencer_engine_t engine, int32_t track_index, uint32_t bus,
        const char* node_type, const char* parameters_json) {
    auto* track = mixerTrack(engine, track_index);
    if (!track)
        return false;
    auto panners = track->outputPanners();
    if (node_type) {
        if (!parameters_json)
            return false;
        panners.insert_or_assign(bus, uapmd::TrackOutputPanner{node_type, parameters_json});
    } else
        panners.erase(bus);
    return E(engine)->commands().setTrackOutputPanners(track_index, std::move(panners));
}

size_t uapmd_engine_track_output_bus_route(
        uapmd_sequencer_engine_t engine, int32_t track_index, uint32_t bus, char* buf, size_t buf_size) {
    if (!mixerTrack(engine, track_index))
        return 0;
    if (track_index == uapmd::kMasterTrackIndex)
        return copy_out_string("Device output", buf, buf_size);
    const auto route = E(engine)->trackOutputBusRoutingTarget(track_index, bus);
    const char* folded = route.folded ? " (folded)" : "";
    using Type = uapmd_graph::TrackOutputRoutingTargetType;
    switch (route.type) {
    case Type::MASTER_INPUT_BUS:
        return copy_out_string("Master In " + std::to_string(route.bus_index + 1) + folded, buf, buf_size);
    case Type::MAIN_MIX_BUS:
        return copy_out_string("Main Mix " + std::to_string(route.bus_index + 1) + folded, buf, buf_size);
    default:
        return copy_out_string("Unrouted", buf, buf_size);
    }
}

uint32_t uapmd_track_output_bus_count(uapmd_sequencer_track_t track) {
    return track ? static_cast<uint32_t>(ST(track)->outputMeterBusCount()) : 0;
}

uint32_t uapmd_track_output_channel_count(uapmd_sequencer_track_t track, uint32_t bus) {
    return track ? static_cast<uint32_t>(ST(track)->outputMeterChannelCount(bus)) : 0;
}

double uapmd_track_consume_output_peak(uapmd_sequencer_track_t track, uint32_t bus, uint32_t channel) {
    return track ? ST(track)->consumeOutputPeak(bus, channel) : 0.0;
}

double uapmd_track_stereo_balance(uapmd_sequencer_track_t track, uint32_t bus) {
    const auto value = track ? ST(track)->stereoBalance(bus) : std::nullopt;
    return value ? *value : std::numeric_limits<double>::quiet_NaN();
}

size_t uapmd_track_output_panner_field(
        uapmd_sequencer_track_t track, uint32_t bus, bool parameters, char* buf, size_t buf_size) {
    if (!track)
        return 0;
    const auto& panners = ST(track)->outputPanners();
    const auto it = panners.find(bus);
    if (it == panners.end())
        return 0;
    return copy_out_string(parameters ? it->second.parameters_json : it->second.node_type, buf, buf_size);
}

bool uapmd_track_get_bypassed(uapmd_sequencer_track_t track) { return ST(track)->bypassed(); }
bool uapmd_track_get_frozen(uapmd_sequencer_track_t track)   { return ST(track)->frozen(); }
void uapmd_track_set_bypassed(uapmd_sequencer_track_t track, bool v) { ST(track)->bypassed(v); }
void uapmd_track_set_frozen(uapmd_sequencer_track_t track, bool v)   { ST(track)->frozen(v); }

uint32_t uapmd_track_ordered_instance_id_count(uapmd_sequencer_track_t track) {
    return static_cast<uint32_t>(ST(track)->orderedInstanceIds().size());
}

bool uapmd_track_get_ordered_instance_ids(uapmd_sequencer_track_t track, int32_t* out, uint32_t out_count) {
    auto& ids = ST(track)->orderedInstanceIds();
    if (out_count < ids.size()) return false;
    std::memcpy(out, ids.data(), ids.size() * sizeof(int32_t));
    return true;
}

void    uapmd_track_set_instance_group(uapmd_sequencer_track_t track, int32_t id, uint8_t g)  { ST(track)->setInstanceGroup(id, g); }
uint8_t uapmd_track_get_instance_group(uapmd_sequencer_track_t track, int32_t id)             { return ST(track)->getInstanceGroup(id); }
uint8_t uapmd_track_find_available_group(uapmd_sequencer_track_t track)                       { return ST(track)->findAvailableGroup(); }
void    uapmd_track_remove_instance(uapmd_sequencer_track_t track, int32_t instance_id)       { ST(track)->removeInstance(instance_id); }

/* ═══════════════════════════════════════════════════════════════════════════
 *  TimelineFacade
 * ═══════════════════════════════════════════════════════════════════════════ */

bool uapmd_tl_get_state(uapmd_timeline_facade_t tl, uapmd_timeline_state_t* out) {
    auto& st = TF(tl)->state();
    out->playhead_position = to_c(st.playheadPosition);
    out->is_playing = st.isPlaying;
    out->loop_enabled = st.loopEnabled;
    out->loop_start = to_c(st.loopStart);
    out->loop_end = to_c(st.loopEnd);
    out->tempo = st.tempo;
    out->time_signature_numerator = st.timeSignatureNumerator;
    out->time_signature_denominator = st.timeSignatureDenominator;
    out->sample_rate = st.sample_rate;
    return true;
}

void uapmd_tl_set_tempo(uapmd_timeline_facade_t tl, double tempo) {
    TF(tl)->state().tempo = tempo;
}

void uapmd_tl_set_time_signature(uapmd_timeline_facade_t tl, int32_t num, int32_t den) {
    TF(tl)->state().timeSignatureNumerator = num;
    TF(tl)->state().timeSignatureDenominator = den;
}

void uapmd_tl_set_loop(uapmd_timeline_facade_t tl, bool enabled, uapmd_timeline_position_t start, uapmd_timeline_position_t end) {
    auto& st = TF(tl)->state();
    st.loopEnabled = enabled;
    st.loopStart = to_cpp(start);
    st.loopEnd = to_cpp(end);
}

uint32_t uapmd_tl_track_count(uapmd_timeline_facade_t tl) {
    return static_cast<uint32_t>(TF(tl)->tracks().size());
}

uapmd_timeline_track_t uapmd_tl_get_track(uapmd_timeline_facade_t tl, uint32_t index) {
    auto tracks = TF(tl)->tracks();
    if (index >= tracks.size()) return nullptr;
    return reinterpret_cast<uapmd_timeline_track_t>(tracks[index]);
}

uapmd_timeline_track_t uapmd_tl_master_timeline_track(uapmd_timeline_facade_t tl) {
    return reinterpret_cast<uapmd_timeline_track_t>(TF(tl)->masterTimelineTrack());
}

/* ── Clip add helpers ────────────────────────────────────────────────────── */

static uapmd_clip_add_result_t to_c_clip_result(const uapmd::TimelineFacade::ClipAddResult& r) {
    tl_error = r.error;
    return { r.clipId, r.sourceNodeId, r.success, tl_error.empty() ? nullptr : tl_error.c_str() };
}

uapmd_clip_add_result_t uapmd_tl_add_audio_clip(uapmd_timeline_facade_t tl,
                                                  int32_t track_index,
                                                  uapmd_timeline_position_t position,
                                                  uapmd_audio_file_reader_t reader,
                                                  const char* filepath) {
    /* Transfer ownership of the reader from the C registry to the engine */

    auto* raw = reinterpret_cast<uapmd::AudioFileReader*>(reader);
    std::unique_ptr<uapmd::AudioFileReader> owned;
    {
        std::lock_guard lock(s_reader_mutex);
        auto it = s_owned_readers.find(raw);
        if (it != s_owned_readers.end()) {
            owned = std::move(it->second);
            s_owned_readers.erase(it);
        }
    }
    if (!owned)
        return { -1, -1, false, "reader not found or already consumed" };

    auto r = TF(tl)->addAudioClipToTrack(track_index, to_cpp(position), std::move(owned), filepath ? filepath : "");
    return to_c_clip_result(r);
}

uapmd_clip_add_result_t uapmd_tl_add_midi_clip_from_file(uapmd_timeline_facade_t tl,
                                                          int32_t track_index,
                                                          uapmd_timeline_position_t position,
                                                          const char* filepath,
                                                          bool nrpn_to_parameter_mapping) {
    auto r = TF(tl)->addMidiClipToTrack(track_index, to_cpp(position), filepath, nrpn_to_parameter_mapping);
    return to_c_clip_result(r);
}

uapmd_clip_add_result_t uapmd_tl_add_midi_clip_from_data(uapmd_timeline_facade_t tl,
                                                          int32_t track_index,
                                                          uapmd_timeline_position_t position,
                                                          const uapmd_ump_t* ump_events,
                                                          uint32_t ump_event_count,
                                                          const uint64_t* tick_timestamps,
                                                          uint32_t tick_count,
                                                          uint32_t tick_resolution,
                                                          double clip_tempo,
                                                          const uapmd_midi_tempo_change_t* tempo_changes,
                                                          uint32_t tempo_change_count,
                                                          const uapmd_midi_time_sig_change_t* time_sig_changes,
                                                          uint32_t time_sig_change_count,
                                                          const char* clip_name,
                                                          bool nrpn_to_parameter_mapping,
                                                          bool needs_file_save) {
    std::vector<uapmd_ump_t> ump(ump_events, ump_events + ump_event_count);
    std::vector<uint64_t> ticks(tick_timestamps, tick_timestamps + tick_count);
    std::vector<uapmd::MidiTempoChange> tc(tempo_change_count);
    for (uint32_t i = 0; i < tempo_change_count; ++i) {
        tc[i].tickPosition = tempo_changes[i].tick_position;
        tc[i].bpm = tempo_changes[i].bpm;
    }
    std::vector<uapmd::MidiTimeSignatureChange> tsc(time_sig_change_count);
    for (uint32_t i = 0; i < time_sig_change_count; ++i) {
        tsc[i].tickPosition = time_sig_changes[i].tick_position;
        tsc[i].numerator = time_sig_changes[i].numerator;
        tsc[i].denominator = time_sig_changes[i].denominator;
        tsc[i].clocksPerClick = time_sig_changes[i].clocks_per_click;
        tsc[i].thirtySecondsPerQuarter = time_sig_changes[i].thirty_seconds_per_quarter;
    }

    auto r = TF(tl)->addMidiClipToTrack(track_index, to_cpp(position),
        std::move(ump), std::move(ticks), tick_resolution, clip_tempo,
        std::move(tc), std::move(tsc),
        clip_name ? clip_name : "", nrpn_to_parameter_mapping, needs_file_save);
    return to_c_clip_result(r);
}

bool uapmd_tl_remove_clip(uapmd_timeline_facade_t tl, int32_t track_index, int32_t clip_id) {
    return TF(tl)->removeClipFromTrack(track_index, clip_id);
}

uapmd_project_result_t uapmd_tl_load_project(uapmd_timeline_facade_t tl, const char* file_path) {
    auto promise = std::make_shared<std::promise<uapmd::TimelineFacade::ProjectResult>>();
    TF(tl)->loadProject(file_path, [promise](uapmd::TimelineFacade::ProjectResult r) mutable {
        promise->set_value(std::move(r));
    });
    auto r = waitDrainingMainThread(promise->get_future());
    tl_error = r.error;
    return { r.success, tl_error.empty() ? nullptr : tl_error.c_str() };
}

void uapmd_tl_load_project_async(uapmd_timeline_facade_t tl, const char* file_path,
                                 void* user_data, uapmd_project_load_cb_t callback) {
    TF(tl)->loadProject(file_path ? file_path : "", [callback, user_data](uapmd::TimelineFacade::ProjectResult r) {
        if (!callback)
            return;
        callback(r.success, r.error.empty() ? nullptr : r.error.c_str(), user_data);
    });
}

uapmd_project_result_t uapmd_tl_new_project(uapmd_timeline_facade_t tl) {
    auto promise = std::make_shared<std::promise<uapmd::TimelineFacade::ProjectResult>>();
    TF(tl)->newProject([promise](uapmd::TimelineFacade::ProjectResult r) mutable {
        promise->set_value(std::move(r));
    });
    auto r = promise->get_future().get();
    tl_error = r.error;
    return { r.success, tl_error.empty() ? nullptr : tl_error.c_str() };
}

bool uapmd_tl_has_active_project_io(uapmd_timeline_facade_t tl) {
    return TF(tl)->hasActiveProjectIO();
}

struct uapmd_recovery_audio_path_result {
    std::optional<std::string> path;
    std::optional<std::string> error;
};

void uapmd_recovery_audio_path_set_result(uapmd_recovery_audio_path_result_t result,
                                          const char* path, const char* error) {
    if (!result) return;
    if (error)
        result->error = error;
    else if (path)
        result->path = path;
}

void uapmd_tl_save_project(uapmd_timeline_facade_t tl, const char* file_path,
                           const int32_t* excluded_track_indexes, uint32_t excluded_track_count,
                           bool emit_document_event, bool mark_history_saved,
                           bool copy_media_files, bool preserve_empty_tracks,
                           uapmd_recovery_audio_path_cb_t recovery_audio_path,
                           void* user_data, uapmd_project_load_cb_t callback) {
    uapmd::TimelineFacade::ProjectSaveOptions options;
    if (excluded_track_indexes)
        options.excludedTrackIndexes.assign(excluded_track_indexes, excluded_track_indexes + excluded_track_count);
    options.emitDocumentEvent = emit_document_event;
    options.markHistorySaved = mark_history_saved;
    options.copy_media_files = copy_media_files;
    options.preserve_empty_tracks = preserve_empty_tracks;
    if (recovery_audio_path)
        options.recovery_audio_path = [recovery_audio_path, user_data](const std::filesystem::path& source,
                                                                       std::string& error) -> std::filesystem::path {
            uapmd_recovery_audio_path_result result;
            const auto sourceString = source.string();
            recovery_audio_path(sourceString.c_str(), &result, user_data);
            if (result.error) {
                error = *result.error;
                return {};
            }
            return result.path ? std::filesystem::path{*result.path} : source;
        };
    TF(tl)->saveProject(file_path ? file_path : "", std::move(options),
        [callback, user_data](uapmd::TimelineFacade::ProjectResult r) {
            if (callback)
                callback(r.success, r.error.empty() ? nullptr : r.error.c_str(), user_data);
        });
}

namespace {
    template<int32_t type, typename T>
    constexpr bool isDocumentEventValueType =
        std::is_same_v<std::variant_alternative_t<type, uapmd::ProjectDocumentEventValue>, T>;
    static_assert(std::variant_size_v<uapmd::ProjectDocumentEventValue> == 5);
    static_assert(isDocumentEventValueType<UAPMD_DOCUMENT_EVENT_VALUE_BOOL, bool>);
    static_assert(isDocumentEventValueType<UAPMD_DOCUMENT_EVENT_VALUE_INT64, int64_t>);
    static_assert(isDocumentEventValueType<UAPMD_DOCUMENT_EVENT_VALUE_DOUBLE, double>);
    static_assert(isDocumentEventValueType<UAPMD_DOCUMENT_EVENT_VALUE_STRING, std::string>);
    static_assert(isDocumentEventValueType<UAPMD_DOCUMENT_EVENT_VALUE_STRING_LIST, std::vector<std::string>>);

    // Borrows everything but the list pointers, which go to `listPointers`.
    uapmd_project_document_event_detail_t toDocumentEventDetail(
        const std::string& key, const uapmd::ProjectDocumentEventValue& value,
        std::vector<const char*>& listPointers) {
        uapmd_project_document_event_detail_t d{};
        d.key = key.c_str();
        d.type = static_cast<int32_t>(value.index());
        if (const auto* boolValue = std::get_if<bool>(&value))
            d.bool_value = *boolValue;
        else if (const auto* intValue = std::get_if<int64_t>(&value))
            d.int64_value = *intValue;
        else if (const auto* doubleValue = std::get_if<double>(&value))
            d.double_value = *doubleValue;
        else if (const auto* stringValue = std::get_if<std::string>(&value))
            d.string_value = stringValue->c_str();
        else if (const auto* listValue = std::get_if<std::vector<std::string>>(&value)) {
            for (const auto& item : *listValue)
                listPointers.push_back(item.c_str());
            d.string_list_count = static_cast<uint32_t>(listPointers.size());
            d.string_list_value = listPointers.data();
        }
        return d;
    }

    class CProjectDocumentEventListener final : public uapmd::ProjectDocumentEventListener {
        void* user_data_;
        uapmd_project_document_event_cb_t callback_;

        void marker(int32_t kind) const {
            uapmd_project_document_event_t e{};
            e.kind = kind;
            callback_(&e, user_data_);
        }

        void forward(const uapmd::ProjectDocumentEvent& event) const {
            const auto optionalString = [](const std::optional<uapmd::ProjectObjectId>& value) {
                return value ? value->c_str() : nullptr;
            };
            const std::string type{event.type()};
            uapmd_project_document_event_t e{};
            e.kind = static_cast<int32_t>(event.kind());
            e.type = type.empty() ? nullptr : type.c_str();
            e.revision = event.revision();
            e.previous_revision = event.previousRevision();
            e.full_resync_recommended = event.fullResyncRecommended();
            e.project_id = optionalString(event.projectId());
            e.track_id = optionalString(event.trackId());
            e.clip_id = optionalString(event.clipId());
            e.audio_source_id = optionalString(event.audioSourceId());
            e.has_track_index = event.trackIndex().has_value();
            e.track_index = event.trackIndex().value_or(-1);
            e.has_clip_numeric_id = event.clipNumericId().has_value();
            e.clip_numeric_id = event.clipNumericId().value_or(-1);
            const auto keys = event.details().keys();
            std::vector<std::vector<const char*>> listPointers(keys.size());
            std::vector<uapmd_project_document_event_detail_t> details;
            for (size_t i = 0; i < keys.size(); ++i)
                details.push_back(toDocumentEventDetail(keys[i], *event.details().get(keys[i]), listPointers[i]));
            e.detail_count = static_cast<uint32_t>(details.size());
            e.details = details.data();
            callback_(&e, user_data_);
        }

    public:
        CProjectDocumentEventListener(void* userData, uapmd_project_document_event_cb_t callback)
            : user_data_(userData), callback_(callback) {}

        void transactionBegan() override { marker(UAPMD_DOCUMENT_EVENT_TRANSACTION_BEGAN); }
        void transactionEnded() override { marker(UAPMD_DOCUMENT_EVENT_TRANSACTION_ENDED); }
        void projectLoaded(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void projectClosing(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void projectSaved(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void masterTrackChanged(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void trackAdded(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void trackRemoved(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void trackChanged(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void clipAdded(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void clipRemoved(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void clipChanged(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void audioSourceAdded(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void audioSourceRemoved(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void audioSourceChanged(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
        void pluginGraphChanged(const uapmd::ProjectDocumentEvent& e) override { forward(e); }
    };
}

static_assert(static_cast<int>(uapmd::ProjectDocumentEventKind::ProjectLoaded) == UAPMD_DOCUMENT_EVENT_PROJECT_LOADED);
static_assert(static_cast<int>(uapmd::ProjectDocumentEventKind::MasterTrackChanged) == UAPMD_DOCUMENT_EVENT_MASTER_TRACK_CHANGED);
static_assert(static_cast<int>(uapmd::ProjectDocumentEventKind::ClipAdded) == UAPMD_DOCUMENT_EVENT_CLIP_ADDED);
static_assert(static_cast<int>(uapmd::ProjectDocumentEventKind::AudioSourceAdded) == UAPMD_DOCUMENT_EVENT_AUDIO_SOURCE_ADDED);
static_assert(static_cast<int>(uapmd::ProjectDocumentEventKind::PluginGraphChanged) == UAPMD_DOCUMENT_EVENT_PLUGIN_GRAPH_CHANGED);

struct uapmd_project_document_listener {
    CProjectDocumentEventListener listener;
    uapmd::ProjectDocumentEventListenerToken token{};
};

uapmd_project_document_listener_t uapmd_tl_add_project_document_event_listener(
    uapmd_timeline_facade_t tl, void* user_data, uapmd_project_document_event_cb_t callback) {
    if (!callback) return nullptr;
    auto* holder = new uapmd_project_document_listener{CProjectDocumentEventListener{user_data, callback}};
    holder->token = TF(tl)->projectDocumentEvents().addProjectDocumentEventListener(holder->listener);
    return holder;
}

void uapmd_tl_remove_project_document_event_listener(uapmd_timeline_facade_t tl,
                                                     uapmd_project_document_listener_t listener) {
    if (!listener) return;
    TF(tl)->projectDocumentEvents().removeProjectDocumentEventListener(listener->token);
    delete listener;
}

uint64_t uapmd_tl_project_document_revision(uapmd_timeline_facade_t tl) {
    return TF(tl)->projectDocumentEvents().currentRevision();
}

/* ── Master tempo map ─────────────────────────────────────────────────────── */

static const uapmd::TempoMap* TM(uapmd_tempo_map_t h) {
    return reinterpret_cast<const uapmd::TempoMap*>(h);
}

uapmd_tempo_map_t uapmd_tl_master_tempo_map(uapmd_timeline_facade_t tl) {
    if (!tl) return nullptr;
    return reinterpret_cast<uapmd_tempo_map_t>(
        const_cast<uapmd::TempoMap*>(&TF(tl)->masterTempoMap()));
}

bool uapmd_tempo_map_has_tempo_data(uapmd_tempo_map_t map) {
    return map && TM(map)->hasTempoData();
}

bool uapmd_tempo_map_is_empty(uapmd_tempo_map_t map) {
    return !map || TM(map)->empty();
}

double uapmd_tempo_map_seconds_to_beats(uapmd_tempo_map_t map, double seconds) {
    return map ? TM(map)->secondsToBeats(seconds) : 0.0;
}

double uapmd_tempo_map_beats_to_seconds(uapmd_tempo_map_t map, double beats) {
    return map ? TM(map)->beatsToSeconds(beats) : 0.0;
}

uint32_t uapmd_tempo_map_effective_signature_count(uapmd_tempo_map_t map) {
    return map ? static_cast<uint32_t>(TM(map)->effectiveSignatures().size()) : 0;
}

bool uapmd_tempo_map_get_effective_signature(uapmd_tempo_map_t map, uint32_t index, uapmd_effective_signature_t* out) {
    if (!map || !out) return false;
    const auto& list = TM(map)->effectiveSignatures();
    if (index >= list.size()) return false;
    const auto& s = list[index];
    out->start_beat = s.startBeat;
    out->end_beat = s.endBeat;
    out->numerator = s.numerator;
    out->denominator = s.denominator;
    return true;
}

double uapmd_tempo_map_bar_length_beats(int32_t numerator, int32_t denominator) {
    uapmd::TempoMap::EffectiveSignature s;
    s.numerator = static_cast<uint8_t>(numerator);
    s.denominator = static_cast<uint8_t>(denominator);
    return uapmd::TempoMap::barLengthBeats(s);
}

uapmd_content_bounds_t uapmd_tl_calculate_content_bounds(uapmd_timeline_facade_t tl) {
    auto b = TF(tl)->calculateContentBounds();
    return { b.hasContent, b.firstSample, b.lastSample, b.firstSeconds, b.lastSeconds };
}

int32_t uapmd_tl_get_clip_midi_notes(uapmd_timeline_facade_t tl,
                                       int32_t track_index,
                                       int32_t clip_id,
                                       uapmd_midi_note_t* out_notes,
                                       int32_t max_notes,
                                       int32_t* out_min_note,
                                       int32_t* out_max_note) {
    auto result = TF(tl)->getMidiClipNotes(track_index, clip_id);
    if (!result.has_value()) return -1;
    const auto& notes = *result;
    const int32_t count = static_cast<int32_t>(notes.size());
    if (out_notes && max_notes > 0) {
        const int32_t n = std::min(count, max_notes);
        for (int32_t i = 0; i < n; ++i) {
            out_notes[i].start_seconds    = notes[i].startSeconds;
            out_notes[i].duration_seconds = notes[i].durationSeconds;
            out_notes[i].velocity         = notes[i].velocity;
            out_notes[i].note             = notes[i].note;
            out_notes[i]._pad[0] = out_notes[i]._pad[1] = out_notes[i]._pad[2] = 0;
        }
    }
    if (out_min_note || out_max_note) {
        uint8_t mn = 127, mx = 0;
        for (const auto& n : notes) { mn = std::min(mn, n.note); mx = std::max(mx, n.note); }
        if (out_min_note) *out_min_note = notes.empty() ? 60 : mn;
        if (out_max_note) *out_max_note = notes.empty() ? 72 : mx;
    }
    return count;
}

void uapmd_tl_set_timeline_changed_callback(uapmd_timeline_facade_t tl,
                                              uapmd_timeline_changed_cb_t cb,
                                              void* user_data) {
    if (cb)
        TF(tl)->setTimelineChangedCallback([cb, user_data]{ cb(user_data); });
    else
        TF(tl)->setTimelineChangedCallback(nullptr);
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioIODeviceManager
 * ═══════════════════════════════════════════════════════════════════════════ */

uapmd_audio_io_device_mgr_t uapmd_audio_device_mgr_instance(const char* driver_name) {
    return reinterpret_cast<uapmd_audio_io_device_mgr_t>(uapmd::AudioIODeviceManager::instance(driver_name ? driver_name : ""));
}

static thread_local std::vector<uapmd::AudioIODeviceInfo> tl_devices;

uint32_t uapmd_audio_device_mgr_device_count(uapmd_audio_io_device_mgr_t mgr) {
    tl_devices = ADM(mgr)->devices();
    return static_cast<uint32_t>(tl_devices.size());
}

bool uapmd_audio_device_mgr_get_device_info(uapmd_audio_io_device_mgr_t mgr, uint32_t index, uapmd_audio_device_info_t* out) {
    if (tl_devices.empty())
        tl_devices = ADM(mgr)->devices();
    if (index >= tl_devices.size()) return false;
    auto& d = tl_devices[index];
    out->directions = static_cast<uapmd_audio_io_direction_t>(d.directions);
    out->id = d.id;
    out->name = d.name.c_str();
    out->sample_rate = d.sampleRate;
    out->channels = d.channels;
    return true;
}

uapmd_audio_io_device_t uapmd_audio_device_mgr_open(uapmd_audio_io_device_mgr_t mgr,
                                                      int input_device_index,
                                                      int output_device_index,
                                                      uint32_t sample_rate,
                                                      uint32_t buffer_size) {
    return reinterpret_cast<uapmd_audio_io_device_t>(ADM(mgr)->open(input_device_index, output_device_index, sample_rate, buffer_size));
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioIODevice
 * ═══════════════════════════════════════════════════════════════════════════ */

double   uapmd_audio_device_sample_rate(uapmd_audio_io_device_t dev)      { return AD(dev)->sampleRate(); }
/* AudioIODevice has no single channel count; this entry point means the output
 * channel count. */
uint32_t uapmd_audio_device_channels(uapmd_audio_io_device_t dev)         { return AD(dev)->outputChannels(); }
uint32_t uapmd_audio_device_input_channels(uapmd_audio_io_device_t dev)   { return AD(dev)->inputChannels(); }
uint32_t uapmd_audio_device_output_channels(uapmd_audio_io_device_t dev)  { return AD(dev)->outputChannels(); }
uapmd_status_t uapmd_audio_device_start(uapmd_audio_io_device_t dev)      { return AD(dev)->start(); }
uapmd_status_t uapmd_audio_device_stop(uapmd_audio_io_device_t dev)       { return AD(dev)->stop(); }
bool     uapmd_audio_device_is_playing(uapmd_audio_io_device_t dev)       { return AD(dev)->isPlaying(); }

/* ═══════════════════════════════════════════════════════════════════════════
 *  MidiIODevice
 * ═══════════════════════════════════════════════════════════════════════════ */

uapmd_midi_io_device_t uapmd_midi_device_instance(const char* driver_name) {
    return reinterpret_cast<uapmd_midi_io_device_t>(uapmd::MidiIODevice::instance(driver_name ? driver_name : ""));
}

bool uapmd_midi_api_supports_dynamic_ump_endpoints(const char* api_name) {
    return uapmd::midiApiSupportsDynamicUmpEndpoints(api_name ? api_name : "");
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  DeviceIODispatcher
 * ═══════════════════════════════════════════════════════════════════════════ */

uapmd_device_io_dispatcher_t uapmd_default_device_io_dispatcher() {
    return reinterpret_cast<uapmd_device_io_dispatcher_t>(uapmd::defaultDeviceIODispatcher());
}

uapmd_status_t uapmd_dispatcher_start(uapmd_device_io_dispatcher_t disp)       { return DIO(disp)->start(); }
uapmd_status_t uapmd_dispatcher_stop(uapmd_device_io_dispatcher_t disp)        { return DIO(disp)->stop(); }
bool uapmd_dispatcher_is_playing(uapmd_device_io_dispatcher_t disp)            { return DIO(disp)->isPlaying(); }
void uapmd_dispatcher_clear_output_buffers(uapmd_device_io_dispatcher_t disp)  { DIO(disp)->clearOutputBuffers(); }

/* ═══════════════════════════════════════════════════════════════════════════
 *  RealtimeSequencer
 * ═══════════════════════════════════════════════════════════════════════════ */

static std::mutex s_rt_seq_mutex;
static std::unordered_map<uapmd::RealtimeSequencer*, std::unique_ptr<uapmd::RealtimeSequencer>> s_owned_rt_seqs;

uapmd_realtime_sequencer_t uapmd_rt_sequencer_create(uint32_t buffer_size, uint32_t ump_buffer_size,
                                                       int32_t sample_rate, uapmd_device_io_dispatcher_t dispatcher) {
    auto seq = std::make_unique<uapmd::RealtimeSequencer>(buffer_size, ump_buffer_size, sample_rate, DIO(dispatcher));
    auto raw = seq.get();
    std::lock_guard lock(s_rt_seq_mutex);
    s_owned_rt_seqs[raw] = std::move(seq);
    return reinterpret_cast<uapmd_realtime_sequencer_t>(raw);
}

void uapmd_rt_sequencer_destroy(uapmd_realtime_sequencer_t seq) {
    if (!seq) return;
    std::lock_guard lock(s_rt_seq_mutex);
    s_owned_rt_seqs.erase(RS(seq));
}

uapmd_sequencer_engine_t uapmd_rt_sequencer_engine(uapmd_realtime_sequencer_t seq) {
    return reinterpret_cast<uapmd_sequencer_engine_t>(RS(seq)->engine());
}

uapmd_status_t uapmd_rt_sequencer_start_audio(uapmd_realtime_sequencer_t seq)   { return RS(seq)->startAudio(); }
uapmd_status_t uapmd_rt_sequencer_stop_audio(uapmd_realtime_sequencer_t seq)    { return RS(seq)->stopAudio(); }
uapmd_status_t uapmd_rt_sequencer_is_audio_playing(uapmd_realtime_sequencer_t seq) { return RS(seq)->isAudioPlaying(); }
void uapmd_rt_sequencer_clear_output_buffers(uapmd_realtime_sequencer_t seq)    { RS(seq)->clearOutputBuffers(); }
int32_t uapmd_rt_sequencer_sample_rate(uapmd_realtime_sequencer_t seq)          { return RS(seq)->sampleRate(); }

bool uapmd_rt_sequencer_set_sample_rate(uapmd_realtime_sequencer_t seq, int32_t new_sr) {
    return RS(seq)->sampleRate(new_sr);
}

bool uapmd_rt_sequencer_reconfigure_audio_device(uapmd_realtime_sequencer_t seq,
                                                   int input_device_index,
                                                   int output_device_index,
                                                   uint32_t sample_rate,
                                                   uint32_t buffer_size) {
    return RS(seq)->reconfigureAudioDevice(input_device_index, output_device_index, sample_rate, buffer_size);
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  Offline Renderer
 * ═══════════════════════════════════════════════════════════════════════════ */

uapmd_offline_render_result_t uapmd_render_offline(uapmd_sequencer_engine_t engine,
                                                     const uapmd_offline_render_settings_t* settings,
                                                     void* user_data,
                                                     uapmd_render_progress_cb_t progress_cb,
                                                     uapmd_render_should_cancel_cb_t cancel_cb) {
    uapmd::OfflineRenderSettings s;
    s.outputPath = settings->output_path;
    s.startSeconds = settings->start_seconds;
    if (settings->has_end_seconds)
        s.endSeconds = settings->end_seconds;
    s.useContentFallback = settings->use_content_fallback;
    s.contentBoundsValid = settings->content_bounds_valid;
    s.contentStartSeconds = settings->content_start_seconds;
    s.contentEndSeconds = settings->content_end_seconds;
    s.tailSeconds = settings->tail_seconds;
    s.enableSilenceStop = settings->enable_silence_stop;
    s.silenceDurationSeconds = settings->silence_duration_seconds;
    s.silenceThresholdDb = settings->silence_threshold_db;
    s.sampleRate = settings->sample_rate;
    s.bufferSize = settings->buffer_size;
    s.outputChannels = settings->output_channels;
    s.umpBufferSize = settings->ump_buffer_size;

    uapmd::OfflineRenderCallbacks cb;
    if (progress_cb)
        cb.onProgress = [progress_cb, user_data](const uapmd::OfflineRenderProgress& p) {
            uapmd_offline_render_progress_t cp = { p.progress, p.renderedSeconds, p.totalSeconds, p.renderedFrames, p.totalFrames };
            progress_cb(&cp, user_data);
        };
    if (cancel_cb)
        cb.shouldCancel = [cancel_cb, user_data]() { return cancel_cb(user_data); };

    auto r = uapmd::renderOfflineProject(*E(engine), s, cb);
    tl_error = r.errorMessage;
    return { r.success, r.canceled, r.renderedSeconds, tl_error.empty() ? nullptr : tl_error.c_str(), r.plugin_processing_restored };
}

/* ═══════════════════════════════════════════════════════════════════════════
 *  Custom EventLoop bridge
 *
 *  Wraps the four C callbacks (initialize, is_main_thread, enqueue_task,
 *  start/stop no-ops) into a remidy::EventLoop subclass and installs it.
 * ═══════════════════════════════════════════════════════════════════════════ */

namespace {

class CApiEventLoop : public remidy::EventLoop {
    // A task is handed to the host's queue, and also kept here so that
    // processQueuedTasks() can run it without waiting for the host: uapmd calls that
    // while the main thread waits for work that may itself be waiting on a queued
    // task (AppModel::stopPluginScanning() at teardown), and the host's queue does
    // not drain while its main thread is blocked there. Whichever path comes first
    // runs it; both only run on the main thread.
    struct Task {
        std::function<void()> func;
        std::atomic<bool> claimed{false};
        void runOnce() {
            if (claimed.exchange(true))
                return;
            RestoreJvmSignalHandlersOnExit restore;
            func();
        }
    };

    void* user_data_;
    uapmd_event_loop_initialize_fn_t    on_initialize_;
    uapmd_event_loop_is_main_thread_fn_t is_main_thread_;
    uapmd_event_loop_enqueue_fn_t        enqueue_task_;
    std::mutex pending_mutex_;
    std::deque<std::shared_ptr<Task>> pending_;

protected:
    void initializeOnUIThreadImpl() override {
        if (on_initialize_) on_initialize_(user_data_);
    }

    bool runningOnMainThreadImpl() override {
        return is_main_thread_(user_data_);
    }

    void enqueueTaskOnMainThreadImpl(std::function<void()>&& func) override {
        auto task = std::make_shared<Task>();
        task->func = std::move(func);
        {
            std::lock_guard lock(pending_mutex_);
            while (!pending_.empty() && pending_.front()->claimed.load())
                pending_.pop_front();
            pending_.push_back(task);
        }
        // Heap-allocated so the task survives the C callback boundary.
        enqueue_task_(
            [](void* ctx) {
                auto* t = static_cast<std::shared_ptr<Task>*>(ctx);
                (*t)->runOnce();
                delete t;
            },
            new std::shared_ptr<Task>(std::move(task)),
            user_data_
        );
    }

    void processQueuedTasksImpl() override {
        // Only the main thread may run them; elsewhere the host's queue will.
        if (!is_main_thread_(user_data_))
            return;
        while (true) {
            std::shared_ptr<Task> task;
            {
                std::lock_guard lock(pending_mutex_);
                if (pending_.empty())
                    return;
                task = std::move(pending_.front());
                pending_.pop_front();
            }
            task->runOnce();
        }
    }

    void startImpl() override {}
    void stopImpl() override {}

public:
    CApiEventLoop(void* ud,
                  uapmd_event_loop_initialize_fn_t init,
                  uapmd_event_loop_is_main_thread_fn_t imt,
                  uapmd_event_loop_enqueue_fn_t enq)
        : user_data_(ud), on_initialize_(init), is_main_thread_(imt), enqueue_task_(enq) {}
};

static CApiEventLoop* s_c_api_event_loop = nullptr;

} // anonymous namespace

void uapmd_set_event_loop(
    void* user_data,
    uapmd_event_loop_initialize_fn_t on_initialize,
    uapmd_event_loop_is_main_thread_fn_t is_main_thread,
    uapmd_event_loop_enqueue_fn_t enqueue_task)
{
    auto* old = s_c_api_event_loop;
    s_c_api_event_loop = new CApiEventLoop(user_data, on_initialize, is_main_thread, enqueue_task);
    remidy::setEventLoop(s_c_api_event_loop);
    delete old;
}

void uapmd_event_loop_process_queued_tasks(void) {
    remidy::EventLoop::processQueuedTasks();
}
