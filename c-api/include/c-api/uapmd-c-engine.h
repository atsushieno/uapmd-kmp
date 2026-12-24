/* uapmd C API — bindings for the uapmd-engine module */
#ifndef UAPMD_C_ENGINE_H
#define UAPMD_C_ENGINE_H

#include "uapmd-c-common.h"
#include "uapmd-c-data.h"

#ifdef __cplusplus
extern "C" {
#endif

/* ── Opaque handles (uapmd-engine) ───────────────────────────────────────── */

typedef struct uapmd_sequencer_engine*   uapmd_sequencer_engine_t;
typedef struct uapmd_sequencer_track*    uapmd_sequencer_track_t;
typedef struct uapmd_timeline_facade*    uapmd_timeline_facade_t;
typedef struct uapmd_audio_io_device*    uapmd_audio_io_device_t;
typedef struct uapmd_audio_io_device_mgr* uapmd_audio_io_device_mgr_t;
typedef struct uapmd_midi_io_device*     uapmd_midi_io_device_t;
typedef struct uapmd_device_io_dispatcher* uapmd_device_io_dispatcher_t;
typedef struct uapmd_realtime_sequencer* uapmd_realtime_sequencer_t;

/* ── Constants ───────────────────────────────────────────────────────────── */

#define UAPMD_MASTER_TRACK_INDEX INT32_MIN

/* ═══════════════════════════════════════════════════════════════════════════
 *  Audio device enums and structs
 * ═══════════════════════════════════════════════════════════════════════════ */

typedef enum uapmd_audio_io_direction {
    UAPMD_AUDIO_DIRECTION_INPUT  = 1,
    UAPMD_AUDIO_DIRECTION_OUTPUT = 2,
    UAPMD_AUDIO_DIRECTION_DUPLEX = 3
} uapmd_audio_io_direction_t;

typedef enum uapmd_audio_device_change {
    UAPMD_AUDIO_DEVICE_CHANGE_ADDED   = 1,
    UAPMD_AUDIO_DEVICE_CHANGE_REMOVED = 2
} uapmd_audio_device_change_t;

typedef struct uapmd_audio_device_info {
    uapmd_audio_io_direction_t directions;
    int32_t id;
    const char* name;
    uint32_t sample_rate;
    uint32_t channels;
} uapmd_audio_device_info_t;

/* ═══════════════════════════════════════════════════════════════════════════
 *  SequencerEngine
 * ═══════════════════════════════════════════════════════════════════════════ */

/* uapmd::kAudioBlockCapacityInFrames: the largest block the graph and plug-ins are prepared for.
 * The audio device can use any smaller buffer; offline rendering uses this size. uapmd's own
 * RealtimeSequencer creates its engine with max(device buffer, this) as audio_buffer_size. */
#define UAPMD_AUDIO_BLOCK_CAPACITY_IN_FRAMES 8192

/* uapmd::SequencerEngine::kProcessAudioRetry: the status processAudio() returns when an offline
 * caller should retry the same block after a control-thread mutation. */
#define UAPMD_PROCESS_AUDIO_RETRY INT32_MIN

UAPMD_C_EXPORT uapmd_sequencer_engine_t uapmd_engine_create(int32_t sample_rate,
                                                              uint32_t audio_buffer_size,
                                                              uint32_t ump_buffer_size);
UAPMD_C_EXPORT void uapmd_engine_destroy(uapmd_sequencer_engine_t engine);

UAPMD_C_EXPORT void uapmd_engine_enqueue_ump(uapmd_sequencer_engine_t engine,
                                               int32_t instance_id,
                                               uapmd_ump_t* ump,
                                               size_t size_in_bytes,
                                               uapmd_timestamp_t timestamp);

UAPMD_C_EXPORT uapmd_plugin_host_t uapmd_engine_plugin_host(uapmd_sequencer_engine_t engine);

/* ── FrozenTrackManager ─────────────────────────────────────────────────────
 * Track freeze state, which the track legend's freeze button renders: the
 * requested policy, the runtime state, and whether a render is in flight. */

typedef enum uapmd_freeze_policy {
    UAPMD_FREEZE_POLICY_OFF = 0,
    UAPMD_FREEZE_POLICY_ON  = 1
} uapmd_freeze_policy_t;

typedef enum uapmd_freeze_runtime_state {
    UAPMD_FREEZE_STATE_LIVE      = 0,
    UAPMD_FREEZE_STATE_RENDERING = 1,
    UAPMD_FREEZE_STATE_FROZEN    = 2,
    UAPMD_FREEZE_STATE_ERROR     = 3
} uapmd_freeze_runtime_state_t;

UAPMD_C_EXPORT uapmd_freeze_policy_t uapmd_engine_track_freeze_policy(uapmd_sequencer_engine_t engine,
                                                                     int32_t track_index);
UAPMD_C_EXPORT uapmd_freeze_runtime_state_t uapmd_engine_track_freeze_state(uapmd_sequencer_engine_t engine,
                                                                           int32_t track_index);
UAPMD_C_EXPORT bool uapmd_engine_is_track_busy(uapmd_sequencer_engine_t engine, int32_t track_index);
/* FrozenTrackManager::errorMessageForTrack(): why the track's last freeze failed (runtime state
 * Error), or an empty string. Returns the required size (including the NUL) when buf is NULL or
 * buf_size is 0, otherwise the length written. */
UAPMD_C_EXPORT size_t uapmd_engine_track_freeze_error_message(uapmd_sequencer_engine_t engine,
                                                              int32_t track_index,
                                                              char* buf, size_t buf_size);

/* FrozenTrackManager::FrozenAudioSummary: a measurement of a track's published frozen audio. */
typedef struct uapmd_frozen_audio_summary {
    int64_t start_sample;
    uint64_t frames;
    uint32_t channels;
    float peak;
    double rms;
} uapmd_frozen_audio_summary_t;

/* FrozenTrackManager::frozenAudioSummaryForTrack(). Returns false when the track has no frozen
 * audio, in which case out_summary is untouched (the C++ API returns an empty optional). */
UAPMD_C_EXPORT bool uapmd_engine_track_frozen_audio_summary(uapmd_sequencer_engine_t engine,
                                                            int32_t track_index,
                                                            uapmd_frozen_audio_summary_t* out_summary);
UAPMD_C_EXPORT uapmd_plugin_instance_t uapmd_engine_get_plugin_instance(uapmd_sequencer_engine_t engine, int32_t instance_id);

/* ── Plug-in reload ─────────────────────────────────────────────────────────
 * SequencerEngine's low-level reload. Applications normally use AppModel's
 * uapmd_app_reload_all_plugins(), which stops the device and plug-in processing first and
 * re-registers MIDI devices afterwards. */
UAPMD_C_EXPORT bool uapmd_engine_is_reloading_plugins(uapmd_sequencer_engine_t engine);
/* SequencerEngine::pluginReloadBlocker(): why a reload cannot start now, or an empty string.
 * Returns the required size (including the NUL) when buf is NULL, otherwise the length written. */
UAPMD_C_EXPORT size_t uapmd_engine_plugin_reload_blocker(uapmd_sequencer_engine_t engine, char* buf, size_t buf_size);
/* SequencerEngine::unloadedPluginState(): during a reload, the captured state of an instance
 * that is not recreated yet. has_ is false when there is none; the getter returns the required
 * size when buf is NULL, otherwise the bytes written. */
UAPMD_C_EXPORT bool   uapmd_engine_has_unloaded_plugin_state(uapmd_sequencer_engine_t engine, int32_t instance_id);
UAPMD_C_EXPORT size_t uapmd_engine_unloaded_plugin_state(uapmd_sequencer_engine_t engine, int32_t instance_id,
                                                         uint8_t* buf, size_t buf_size);
/* SequencerEngine::reloadAllPlugins(): run on the control thread with the device and plug-in
 * processing stopped. before_release runs for each instance just before it is released;
 * completed runs once at the end with NULL on success or the error (valid only during the
 * call). user_data must stay valid until completed has run. */
typedef void (*uapmd_engine_plugin_release_cb_t)(int32_t instance_id, void* user_data);
typedef void (*uapmd_engine_plugin_reload_cb_t)(const char* error, void* user_data);
UAPMD_C_EXPORT void uapmd_engine_reload_all_plugins(uapmd_sequencer_engine_t engine, void* user_data,
                                                    uapmd_engine_plugin_release_cb_t before_release,
                                                    uapmd_engine_plugin_reload_cb_t completed);
/* SequencerEngine::notifyPluginEditorVisibilityChanged(). A host that shows or hides a plug-in
 * editor itself (rather than through uapmd_app_show_plugin_ui()/uapmd_app_hide_plugin_ui(),
 * which notify on its behalf) must call this: send visible = true before the editor is shown
 * (so an ARA editor view receives the current selection during setup) and false when it is
 * hidden or fails to show. */
UAPMD_C_EXPORT void uapmd_engine_notify_plugin_editor_visibility_changed(uapmd_sequencer_engine_t engine, int32_t instance_id, bool visible);
UAPMD_C_EXPORT uapmd_function_block_mgr_t uapmd_engine_function_block_manager(uapmd_sequencer_engine_t engine);

/* Track management */
UAPMD_C_EXPORT uint32_t uapmd_engine_track_count(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT uapmd_sequencer_track_t uapmd_engine_get_track(uapmd_sequencer_engine_t engine, uint32_t index);
UAPMD_C_EXPORT uapmd_sequencer_track_t uapmd_engine_master_track(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT int32_t  uapmd_engine_add_empty_track(uapmd_sequencer_engine_t engine);

typedef void (*uapmd_add_plugin_cb_t)(int32_t instance_id, int32_t track_index, const char* error, void* user_data);

UAPMD_C_EXPORT void uapmd_engine_add_plugin_to_track(uapmd_sequencer_engine_t engine,
                                                       int32_t track_index,
                                                       const char* format,
                                                       const char* plugin_id,
                                                       void* user_data,
                                                       uapmd_add_plugin_cb_t callback);

UAPMD_C_EXPORT bool uapmd_engine_remove_plugin_instance(uapmd_sequencer_engine_t engine, int32_t instance_id);
UAPMD_C_EXPORT bool uapmd_engine_remove_track(uapmd_sequencer_engine_t engine, int32_t track_index);
UAPMD_C_EXPORT void uapmd_engine_cleanup_empty_tracks(uapmd_sequencer_engine_t engine);

UAPMD_C_EXPORT int32_t uapmd_engine_find_track_for_instance(uapmd_sequencer_engine_t engine, int32_t instance_id);
UAPMD_C_EXPORT uint8_t uapmd_engine_get_instance_group(uapmd_sequencer_engine_t engine, int32_t instance_id);
UAPMD_C_EXPORT bool    uapmd_engine_set_instance_group(uapmd_sequencer_engine_t engine, int32_t instance_id, uint8_t group);

/* Platform MIDI routes, keyed by MIDI port ID and timeline track reference ID. */
typedef struct uapmd_midi_port_track_connection {
    const char* port_id;
    const char* track_id;
} uapmd_midi_port_track_connection_t;

/* Pass NULL to get the count. Returned strings are valid until the next call
 * to this getter on the same thread. Call both functions on the control thread. */
UAPMD_C_EXPORT uint32_t uapmd_engine_platform_midi_connections(uapmd_sequencer_engine_t engine, bool is_input, uapmd_midi_port_track_connection_t* out, uint32_t out_count);
/* Returns false if a connection could not be opened or the track is invalid. */
UAPMD_C_EXPORT bool uapmd_engine_set_platform_midi_connection(uapmd_sequencer_engine_t engine, bool is_input, const char* port_id, const char* track_id, bool connected);

/* Latency */
UAPMD_C_EXPORT uint32_t uapmd_engine_track_latency(uapmd_sequencer_engine_t engine, int32_t track_index);
UAPMD_C_EXPORT uint32_t uapmd_engine_master_track_latency(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT uint32_t uapmd_engine_track_render_lead(uapmd_sequencer_engine_t engine, int32_t track_index);
UAPMD_C_EXPORT uint32_t uapmd_engine_master_track_render_lead(uapmd_sequencer_engine_t engine);

/* Configuration */
UAPMD_C_EXPORT void uapmd_engine_set_default_channels(uapmd_sequencer_engine_t engine, uint32_t input_channels, uint32_t output_channels);
UAPMD_C_EXPORT void uapmd_engine_set_sample_rate(uapmd_sequencer_engine_t engine, int32_t sample_rate);
UAPMD_C_EXPORT bool uapmd_engine_get_offline_rendering(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT void uapmd_engine_set_offline_rendering(uapmd_sequencer_engine_t engine, bool enabled);
/* A control-thread operation: excludes audio callbacks while stopping, selecting the mode and
 * restarting this instance. Pass false for restart_processing only when the caller already owns a
 * stopped plug-in lifecycle (engine disabled). */
UAPMD_C_EXPORT uapmd_status_t uapmd_engine_set_audio_processing_mode(uapmd_sequencer_engine_t engine, int32_t instance_id,
                                                                     uapmd_audio_processing_mode_t mode, bool restart_processing);
UAPMD_C_EXPORT void uapmd_engine_set_active(uapmd_sequencer_engine_t engine, bool active);
UAPMD_C_EXPORT void uapmd_engine_set_external_pump(uapmd_sequencer_engine_t engine, bool enabled);

/* Playback */
UAPMD_C_EXPORT bool    uapmd_engine_is_playback_active(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT int64_t uapmd_engine_get_playback_position(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT void    uapmd_engine_set_playback_position(uapmd_sequencer_engine_t engine, int64_t samples);
UAPMD_C_EXPORT int64_t uapmd_engine_render_playback_position(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT void    uapmd_engine_start_playback(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT void    uapmd_engine_stop_playback(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT void    uapmd_engine_pause_playback(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT void    uapmd_engine_resume_playback(uapmd_sequencer_engine_t engine);

/* Convenience MIDI */
UAPMD_C_EXPORT void uapmd_engine_send_note_on(uapmd_sequencer_engine_t engine, int32_t instance_id, int32_t note);
UAPMD_C_EXPORT void uapmd_engine_send_note_off(uapmd_sequencer_engine_t engine, int32_t instance_id, int32_t note);
UAPMD_C_EXPORT void uapmd_engine_send_pitch_bend(uapmd_sequencer_engine_t engine, int32_t instance_id, float value);
UAPMD_C_EXPORT void uapmd_engine_send_channel_pressure(uapmd_sequencer_engine_t engine, int32_t instance_id, float pressure);
UAPMD_C_EXPORT void uapmd_engine_send_per_note_pitch_bend(uapmd_sequencer_engine_t engine, int32_t instance_id, int32_t note, float value);
UAPMD_C_EXPORT void uapmd_engine_send_poly_pressure(uapmd_sequencer_engine_t engine, int32_t instance_id, int32_t note, float pressure);
UAPMD_C_EXPORT void uapmd_engine_set_parameter_value(uapmd_sequencer_engine_t engine, int32_t instance_id, int32_t index, double value);

/* Audio analysis */
UAPMD_C_EXPORT void uapmd_engine_get_input_spectrum(uapmd_sequencer_engine_t engine, float* out_spectrum, int num_bars);
UAPMD_C_EXPORT void uapmd_engine_get_output_spectrum(uapmd_sequencer_engine_t engine, float* out_spectrum, int num_bars);

/* Timeline facade access */
UAPMD_C_EXPORT uapmd_timeline_facade_t uapmd_engine_timeline(uapmd_sequencer_engine_t engine);

/* Mixer capture is opt-in. Peak readings are linear amplitudes and are consumed
 * when read. Stereo balance is NaN when the bus has no stereo control. Both
 * setters are undoable. Pass a null node type to remove an authored panner. */
UAPMD_C_EXPORT void uapmd_engine_capture_mixer_peaks(uapmd_sequencer_engine_t engine, bool enabled);
UAPMD_C_EXPORT bool uapmd_engine_set_track_stereo_balance(uapmd_sequencer_engine_t engine, int32_t track_index, uint32_t bus, double balance);
UAPMD_C_EXPORT bool uapmd_engine_set_track_output_panner(uapmd_sequencer_engine_t engine, int32_t track_index, uint32_t bus, const char* node_type, const char* parameters_json);
UAPMD_C_EXPORT size_t uapmd_engine_track_output_bus_route(uapmd_sequencer_engine_t engine, int32_t track_index, uint32_t bus, char* buf, size_t buf_size);

/* Audio workers (SequencerEngine::audioWorkers()): independent tracks processed
 * in parallel. A count of 0 processes serially. configure() and wait() are
 * control-thread operations and may wait for outstanding workers. */
typedef enum uapmd_audio_worker_fault {
    UAPMD_AUDIO_WORKER_FAULT_NONE              = 0,
    UAPMD_AUDIO_WORKER_FAULT_DEADLINE_EXCEEDED = 1,
    UAPMD_AUDIO_WORKER_FAULT_PLUGIN_FAILURE    = 2
} uapmd_audio_worker_fault_t;

UAPMD_C_EXPORT bool     uapmd_engine_audio_workers_configure(uapmd_sequencer_engine_t engine, uint32_t worker_count);
UAPMD_C_EXPORT uint32_t uapmd_engine_audio_workers_count(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT bool     uapmd_engine_audio_workers_stop_on_deadline(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT void     uapmd_engine_audio_workers_set_stop_on_deadline(uapmd_sequencer_engine_t engine, bool enabled);
UAPMD_C_EXPORT void     uapmd_engine_audio_workers_wait(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT uapmd_audio_worker_fault_t uapmd_engine_audio_workers_fault(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT void     uapmd_engine_audio_workers_reset_fault(uapmd_sequencer_engine_t engine);

/* Lifetime counters of notifications and preset requests the engine had to drop
 * (bounded audio-to-control handoff). Both wrap modulo 2^32. */
UAPMD_C_EXPORT uint32_t uapmd_engine_dropped_plugin_parameter_notification_count(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT uint32_t uapmd_engine_dropped_plugin_preset_request_count(uapmd_sequencer_engine_t engine);

/* ═══════════════════════════════════════════════════════════════════════════
 *  SequencerTrack
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT uapmd_plugin_graph_t uapmd_track_graph(uapmd_sequencer_track_t track);

/* A graph this build could not construct, because no provider claimed its type
 * when the project loaded -- typically an addin that is absent or disabled. The
 * track runs a substitute graph, and these carry the original definition
 * verbatim so that saving writes it back rather than replacing it with the
 * substitute. Both are empty for every track whose graph did load, which is how
 * a UI tells "this track is running what the project asked for" from "this
 * track is standing in for something this build cannot make".
 *
 * Both follow the usual size-query convention: pass a null buffer to learn the
 * required length. */
UAPMD_C_EXPORT size_t uapmd_track_unresolved_graph_type(uapmd_sequencer_track_t track, char* buf, size_t buf_size);
UAPMD_C_EXPORT size_t uapmd_track_unresolved_graph_payload(uapmd_sequencer_track_t track, uint8_t* buf, size_t buf_size);

UAPMD_C_EXPORT uint32_t uapmd_track_latency_in_samples(uapmd_sequencer_track_t track);
UAPMD_C_EXPORT uint32_t uapmd_track_render_lead_in_samples(uapmd_sequencer_track_t track);
UAPMD_C_EXPORT double   uapmd_track_tail_length_in_seconds(uapmd_sequencer_track_t track);

/* Mixer state. The setters live on ProjectCommands (uapmd-c-undo.h) so edits are
 * undoable; these getters exist so a UI can draw the current value. */
UAPMD_C_EXPORT double uapmd_track_get_gain(uapmd_sequencer_track_t track);
UAPMD_C_EXPORT bool   uapmd_track_get_muted(uapmd_sequencer_track_t track);
UAPMD_C_EXPORT bool   uapmd_track_get_solo(uapmd_sequencer_track_t track);

UAPMD_C_EXPORT uint32_t uapmd_track_output_bus_count(uapmd_sequencer_track_t track);
UAPMD_C_EXPORT uint32_t uapmd_track_output_channel_count(uapmd_sequencer_track_t track, uint32_t bus);
UAPMD_C_EXPORT double uapmd_track_consume_output_peak(uapmd_sequencer_track_t track, uint32_t bus, uint32_t channel);
UAPMD_C_EXPORT double uapmd_track_stereo_balance(uapmd_sequencer_track_t track, uint32_t bus);
/* Size-query string getter. Pass parameters=true for the JSON object, false for
 * the node type. Returns zero when the bus has no authored node. */
UAPMD_C_EXPORT size_t uapmd_track_output_panner_field(uapmd_sequencer_track_t track, uint32_t bus, bool parameters, char* buf, size_t buf_size);

UAPMD_C_EXPORT bool uapmd_track_get_bypassed(uapmd_sequencer_track_t track);
UAPMD_C_EXPORT bool uapmd_track_get_frozen(uapmd_sequencer_track_t track);
UAPMD_C_EXPORT void uapmd_track_set_bypassed(uapmd_sequencer_track_t track, bool value);
UAPMD_C_EXPORT void uapmd_track_set_frozen(uapmd_sequencer_track_t track, bool value);

UAPMD_C_EXPORT uint32_t uapmd_track_ordered_instance_id_count(uapmd_sequencer_track_t track);
UAPMD_C_EXPORT bool     uapmd_track_get_ordered_instance_ids(uapmd_sequencer_track_t track, int32_t* out, uint32_t out_count);

UAPMD_C_EXPORT void    uapmd_track_set_instance_group(uapmd_sequencer_track_t track, int32_t instance_id, uint8_t group);
UAPMD_C_EXPORT uint8_t uapmd_track_get_instance_group(uapmd_sequencer_track_t track, int32_t instance_id);
UAPMD_C_EXPORT uint8_t uapmd_track_find_available_group(uapmd_sequencer_track_t track);
UAPMD_C_EXPORT void    uapmd_track_remove_instance(uapmd_sequencer_track_t track, int32_t instance_id);

/* ═══════════════════════════════════════════════════════════════════════════
 *  Project / track dirty state
 * ═══════════════════════════════════════════════════════════════════════════ */

/* True when the project document differs from its saved history node, or an
 * asynchronous project mutation is still being committed. */
UAPMD_C_EXPORT bool uapmd_engine_is_project_dirty(uapmd_sequencer_engine_t engine);
/* Track render/cache dirtiness: runtime state owned by the engine, separate
 * from project-document history dirtiness. */
UAPMD_C_EXPORT bool uapmd_engine_is_track_dirty(uapmd_sequencer_engine_t engine, int32_t track_index);
UAPMD_C_EXPORT void uapmd_engine_mark_track_dirty(uapmd_sequencer_engine_t engine, int32_t track_index, bool dirty);
UAPMD_C_EXPORT void uapmd_engine_clear_track_dirty_state(uapmd_sequencer_engine_t engine);

/* ─── Master-track markers ───────────────────────────────────────────────── */
/* Project-wide markers, owned by the engine alongside the master track.
 * uapmd_engine_master_marker_count() snapshots them into per-thread storage
 * which uapmd_engine_get_master_marker() then reads, so call the count first.
 * The setter applies markers directly; use uapmd_commands_set_master_track_markers()
 * instead when the change should be undoable. */
UAPMD_C_EXPORT uint32_t uapmd_engine_master_marker_count(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT bool     uapmd_engine_get_master_marker(uapmd_sequencer_engine_t engine, uint32_t index, uapmd_clip_marker_t* out);
UAPMD_C_EXPORT void     uapmd_engine_set_master_markers(uapmd_sequencer_engine_t engine, const uapmd_clip_marker_t* markers, uint32_t count);

/* ═══════════════════════════════════════════════════════════════════════════
 *  TimelineFacade
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT bool uapmd_tl_get_state(uapmd_timeline_facade_t tl, uapmd_timeline_state_t* out);
UAPMD_C_EXPORT void uapmd_tl_set_tempo(uapmd_timeline_facade_t tl, double tempo);
UAPMD_C_EXPORT void uapmd_tl_set_time_signature(uapmd_timeline_facade_t tl, int32_t numerator, int32_t denominator);
UAPMD_C_EXPORT void uapmd_tl_set_loop(uapmd_timeline_facade_t tl, bool enabled, uapmd_timeline_position_t start, uapmd_timeline_position_t end);

UAPMD_C_EXPORT uint32_t uapmd_tl_track_count(uapmd_timeline_facade_t tl);
UAPMD_C_EXPORT uapmd_timeline_track_t uapmd_tl_get_track(uapmd_timeline_facade_t tl, uint32_t index);
UAPMD_C_EXPORT uapmd_timeline_track_t uapmd_tl_master_timeline_track(uapmd_timeline_facade_t tl);

/* Clip add results */
typedef struct uapmd_clip_add_result {
    int32_t clip_id;
    int32_t source_node_id;
    bool success;
    const char* error;
} uapmd_clip_add_result_t;

UAPMD_C_EXPORT uapmd_clip_add_result_t uapmd_tl_add_audio_clip(uapmd_timeline_facade_t tl,
                                                                  int32_t track_index,
                                                                  uapmd_timeline_position_t position,
                                                                  uapmd_audio_file_reader_t reader,
                                                                  const char* filepath);

UAPMD_C_EXPORT uapmd_clip_add_result_t uapmd_tl_add_midi_clip_from_file(uapmd_timeline_facade_t tl,
                                                                          int32_t track_index,
                                                                          uapmd_timeline_position_t position,
                                                                          const char* filepath,
                                                                          bool nrpn_to_parameter_mapping);

UAPMD_C_EXPORT uapmd_clip_add_result_t uapmd_tl_add_midi_clip_from_data(uapmd_timeline_facade_t tl,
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
                                                                          bool needs_file_save);

UAPMD_C_EXPORT bool uapmd_tl_remove_clip(uapmd_timeline_facade_t tl, int32_t track_index, int32_t clip_id);

/* Project loading */
typedef struct uapmd_project_result {
    bool success;
    const char* error;
} uapmd_project_result_t;

/* Blocks the calling thread until the load finishes. A load instantiates plug-ins, and some
 * formats do that through the host's event loop (WebCLAP in a browser is fetched and
 * compiled by JavaScript), so on a thread that has to keep that loop running this never
 * returns: use uapmd_tl_load_project_async() there. */
UAPMD_C_EXPORT uapmd_project_result_t uapmd_tl_load_project(uapmd_timeline_facade_t tl, const char* file_path);

/* Starts the load and returns at once; `callback` reports the outcome, on whichever thread
 * completes the last plug-in (the calling thread, before this returns, when no plug-in has to
 * wait). `error` is NULL on success and valid only during the call. */
typedef void (*uapmd_project_load_cb_t)(bool success, const char* error, void* user_data);
UAPMD_C_EXPORT void uapmd_tl_load_project_async(uapmd_timeline_facade_t tl, const char* file_path,
                                                 void* user_data, uapmd_project_load_cb_t callback);

/* Discards the current document and starts an empty one: no tracks, a fresh
 * master track, no undo history, nothing dirty. Observers see the same
 * closing/loaded pair a load emits, so state owned outside the timeline is
 * dropped the same way. Whether unsaved changes may be discarded is the
 * caller's decision, not this one -- check uapmd_engine_is_project_dirty()
 * first if that matters. */
UAPMD_C_EXPORT uapmd_project_result_t uapmd_tl_new_project(uapmd_timeline_facade_t tl);

/* TimelineFacade::hasActiveProjectIO(): a project save or load is in progress. */
UAPMD_C_EXPORT bool uapmd_tl_has_active_project_io(uapmd_timeline_facade_t tl);

/* TimelineFacade::saveProject() with ProjectSaveOptions, flattened.
 *
 * recovery_audio_path (ProjectSaveOptions::recovery_audio_path), when not NULL, maps each audio
 * source to the file the saved project refers to instead (a recovery snapshot's own copy). It is
 * called on the calling thread during this call, and answers through
 * uapmd_recovery_audio_path_set_result() on the given `result` before it returns: a path, or an
 * error that fails the save. Not answering keeps the source path.
 *
 * `callback` reports the outcome (error valid only during the call), possibly before this
 * returns and possibly on another thread. user_data serves both callbacks and must stay valid
 * until `callback` has run. */
typedef struct uapmd_recovery_audio_path_result* uapmd_recovery_audio_path_result_t;
typedef void (*uapmd_recovery_audio_path_cb_t)(const char* source, uapmd_recovery_audio_path_result_t result,
                                               void* user_data);
UAPMD_C_EXPORT void uapmd_recovery_audio_path_set_result(uapmd_recovery_audio_path_result_t result,
                                                         const char* path, const char* error);
UAPMD_C_EXPORT void uapmd_tl_save_project(uapmd_timeline_facade_t tl, const char* file_path,
                                          const int32_t* excluded_track_indexes, uint32_t excluded_track_count,
                                          bool emit_document_event, bool mark_history_saved,
                                          bool copy_media_files, bool preserve_empty_tracks,
                                          uapmd_recovery_audio_path_cb_t recovery_audio_path,
                                          void* user_data, uapmd_project_load_cb_t callback);

/* ── Project document events (ProjectDocumentEventSource) ───────────────────── */

typedef enum uapmd_project_document_event_kind {
    UAPMD_DOCUMENT_EVENT_PROJECT_LOADED       = 0,
    UAPMD_DOCUMENT_EVENT_PROJECT_CLOSING      = 1,
    UAPMD_DOCUMENT_EVENT_PROJECT_SAVED        = 2,
    UAPMD_DOCUMENT_EVENT_MASTER_TRACK_CHANGED = 3,
    UAPMD_DOCUMENT_EVENT_TRACK_ADDED          = 4,
    UAPMD_DOCUMENT_EVENT_TRACK_REMOVED        = 5,
    UAPMD_DOCUMENT_EVENT_TRACK_CHANGED        = 6,
    UAPMD_DOCUMENT_EVENT_CLIP_ADDED           = 7,
    UAPMD_DOCUMENT_EVENT_CLIP_REMOVED         = 8,
    UAPMD_DOCUMENT_EVENT_CLIP_CHANGED         = 9,
    UAPMD_DOCUMENT_EVENT_AUDIO_SOURCE_ADDED   = 10,
    UAPMD_DOCUMENT_EVENT_AUDIO_SOURCE_REMOVED = 11,
    UAPMD_DOCUMENT_EVENT_AUDIO_SOURCE_CHANGED = 12,
    UAPMD_DOCUMENT_EVENT_PLUGIN_GRAPH_CHANGED = 13,
    /* ProjectDocumentEventListener::transactionBegan()/transactionEnded(): bracket each
     * delivered batch. Only `kind` is meaningful for these two. */
    UAPMD_DOCUMENT_EVENT_TRANSACTION_BEGAN    = 100,
    UAPMD_DOCUMENT_EVENT_TRANSACTION_ENDED    = 101
} uapmd_project_document_event_kind_t;

/* The alternatives of uapmd::ProjectDocumentEventValue. */
typedef enum uapmd_project_document_event_value_type {
    UAPMD_DOCUMENT_EVENT_VALUE_BOOL        = 0,
    UAPMD_DOCUMENT_EVENT_VALUE_INT64       = 1,
    UAPMD_DOCUMENT_EVENT_VALUE_DOUBLE      = 2,
    UAPMD_DOCUMENT_EVENT_VALUE_STRING      = 3,
    UAPMD_DOCUMENT_EVENT_VALUE_STRING_LIST = 4
} uapmd_project_document_event_value_type_t;

/* One entry of uapmd::ProjectDocumentEventDetails. Only the value that `type` names is set. */
typedef struct uapmd_project_document_event_detail {
    const char* key;
    int32_t type; /* uapmd_project_document_event_value_type_t */
    bool bool_value;
    int64_t int64_value;
    double double_value;
    const char* string_value;
    uint32_t string_list_count;
    const char* const* string_list_value;
} uapmd_project_document_event_detail_t;

/* uapmd::ProjectDocumentEvent. Strings are NULL when absent and, like `details`, valid only
 * during the callback. `details` is in no particular order. */
typedef struct uapmd_project_document_event {
    int32_t kind; /* uapmd_project_document_event_kind_t */
    const char* type;
    uint64_t revision;
    uint64_t previous_revision;
    bool full_resync_recommended;
    const char* project_id;
    const char* track_id;
    const char* clip_id;
    const char* audio_source_id;
    bool has_track_index;
    int32_t track_index;
    bool has_clip_numeric_id;
    int32_t clip_numeric_id;
    uint32_t detail_count;
    const uapmd_project_document_event_detail_t* details;
} uapmd_project_document_event_t;

typedef struct uapmd_project_document_listener* uapmd_project_document_listener_t;
typedef void (*uapmd_project_document_event_cb_t)(const uapmd_project_document_event_t* event, void* user_data);
/* ProjectDocumentEventSource::addProjectDocumentEventListener(). Events arrive on whichever
 * thread emits them (normally the model thread). Remove the listener before user_data goes away. */
UAPMD_C_EXPORT uapmd_project_document_listener_t uapmd_tl_add_project_document_event_listener(
    uapmd_timeline_facade_t tl, void* user_data, uapmd_project_document_event_cb_t callback);
UAPMD_C_EXPORT void uapmd_tl_remove_project_document_event_listener(uapmd_timeline_facade_t tl,
                                                                    uapmd_project_document_listener_t listener);
/* ProjectDocumentEventSource::currentRevision(). */
UAPMD_C_EXPORT uint64_t uapmd_tl_project_document_revision(uapmd_timeline_facade_t tl);

/* ─── Master tempo map ───────────────────────────────────────────────────────
 *
 * The project's seconds<->beats curve, owned by the master track. This is the
 * one the engine schedules playback against, so a display that converts through
 * it can never disagree with what is heard. "Beat" is always a quarter note,
 * matching BPM and tick-resolution conventions.
 *
 * Model thread only. The handle borrows the timeline's map and stays valid until
 * the next project change; do not retain it across a load, a new project, or a
 * tempo edit. */

typedef struct uapmd_tempo_map* uapmd_tempo_map_t;

/* One meter region of the curve. `end_beat` is +inf for the last one. */
typedef struct uapmd_effective_signature {
    double  start_beat;
    double  end_beat;
    int32_t numerator;
    int32_t denominator;
} uapmd_effective_signature_t;

UAPMD_C_EXPORT uapmd_tempo_map_t uapmd_tl_master_tempo_map(uapmd_timeline_facade_t tl);

/* True when the map carries real tempo data. A map without it still converts,
 * at the default BPM it was built with. */
UAPMD_C_EXPORT bool   uapmd_tempo_map_has_tempo_data(uapmd_tempo_map_t map);
UAPMD_C_EXPORT bool   uapmd_tempo_map_is_empty(uapmd_tempo_map_t map);
UAPMD_C_EXPORT double uapmd_tempo_map_seconds_to_beats(uapmd_tempo_map_t map, double seconds);
UAPMD_C_EXPORT double uapmd_tempo_map_beats_to_seconds(uapmd_tempo_map_t map, double beats);
UAPMD_C_EXPORT uint32_t uapmd_tempo_map_effective_signature_count(uapmd_tempo_map_t map);
UAPMD_C_EXPORT bool     uapmd_tempo_map_get_effective_signature(uapmd_tempo_map_t map, uint32_t index, uapmd_effective_signature_t* out);
/* How many quarter notes one bar of this meter spans (3.5 for 7/8). */
UAPMD_C_EXPORT double   uapmd_tempo_map_bar_length_beats(int32_t numerator, int32_t denominator);

/* Content bounds */
typedef struct uapmd_content_bounds {
    bool has_content;
    int64_t first_sample;
    int64_t last_sample;
    double first_seconds;
    double last_seconds;
} uapmd_content_bounds_t;

UAPMD_C_EXPORT uapmd_content_bounds_t uapmd_tl_calculate_content_bounds(uapmd_timeline_facade_t tl);

/* ─── MIDI clip note preview ─────────────────────────────────────────────── */

typedef struct uapmd_midi_note {
    double  start_seconds;
    double  duration_seconds;
    float   velocity;        /* 0.0 – 1.0 */
    uint8_t note;            /* 0 – 127   */
    uint8_t _pad[3];
} uapmd_midi_note_t;

/* Returns the number of notes in the clip, or -1 if the track/clip is not
 * found or is not a MIDI clip. If out_notes is non-NULL and max_notes > 0,
 * fills up to max_notes entries. Call with out_notes=NULL/max_notes=0 first
 * to query the count, then allocate and call again. */
UAPMD_C_EXPORT int32_t uapmd_tl_get_clip_midi_notes(
    uapmd_timeline_facade_t tl,
    int32_t  track_index,    /* UAPMD_MASTER_TRACK_INDEX for the master track */
    int32_t  clip_id,
    uapmd_midi_note_t* out_notes,   /* nullable */
    int32_t  max_notes,
    int32_t* out_min_note,          /* nullable */
    int32_t* out_max_note           /* nullable */);

/* ─── Timeline change notification ──────────────────────────────────────── */

typedef void (*uapmd_timeline_changed_cb_t)(void* user_data);

/* Register a callback that is invoked (on the calling thread, synchronously)
 * after any clip is added or removed, and after loadProject() completes.
 * Pass cb=NULL to unregister. */
UAPMD_C_EXPORT void uapmd_tl_set_timeline_changed_callback(
    uapmd_timeline_facade_t tl,
    uapmd_timeline_changed_cb_t cb,
    void* user_data);

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioIODeviceManager
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT uapmd_audio_io_device_mgr_t uapmd_audio_device_mgr_instance(const char* driver_name);

/* AudioIODeviceManager::kNoDeviceIndex. Passed as an input or output device
 * index, it leaves that direction closed entirely instead of falling back to the
 * system default (-1). */
#define UAPMD_AUDIO_NO_DEVICE_INDEX (-2)

UAPMD_C_EXPORT uint32_t uapmd_audio_device_mgr_device_count(uapmd_audio_io_device_mgr_t mgr);
UAPMD_C_EXPORT bool     uapmd_audio_device_mgr_get_device_info(uapmd_audio_io_device_mgr_t mgr, uint32_t index, uapmd_audio_device_info_t* out);

UAPMD_C_EXPORT uapmd_audio_io_device_t uapmd_audio_device_mgr_open(uapmd_audio_io_device_mgr_t mgr,
                                                                      int input_device_index,
                                                                      int output_device_index,
                                                                      uint32_t sample_rate,
                                                                      uint32_t buffer_size);

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioIODevice
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT double   uapmd_audio_device_sample_rate(uapmd_audio_io_device_t dev);
UAPMD_C_EXPORT uint32_t uapmd_audio_device_channels(uapmd_audio_io_device_t dev);
UAPMD_C_EXPORT uint32_t uapmd_audio_device_input_channels(uapmd_audio_io_device_t dev);
UAPMD_C_EXPORT uint32_t uapmd_audio_device_output_channels(uapmd_audio_io_device_t dev);
UAPMD_C_EXPORT uapmd_status_t uapmd_audio_device_start(uapmd_audio_io_device_t dev);
UAPMD_C_EXPORT uapmd_status_t uapmd_audio_device_stop(uapmd_audio_io_device_t dev);
UAPMD_C_EXPORT bool     uapmd_audio_device_is_playing(uapmd_audio_io_device_t dev);

/* ═══════════════════════════════════════════════════════════════════════════
 *  MidiIODevice
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT uapmd_midi_io_device_t uapmd_midi_device_instance(const char* driver_name);

/* uapmd::midiApiSupportsDynamicUmpEndpoints(): whether virtual MIDI 2.0 devices
 * can be created through this MIDI API ("default" or a libremidi API name).
 * Always false on Android. */
UAPMD_C_EXPORT bool uapmd_midi_api_supports_dynamic_ump_endpoints(const char* api_name);

/* ═══════════════════════════════════════════════════════════════════════════
 *  DeviceIODispatcher
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT uapmd_device_io_dispatcher_t uapmd_default_device_io_dispatcher(void);
UAPMD_C_EXPORT uapmd_status_t uapmd_dispatcher_start(uapmd_device_io_dispatcher_t disp);
UAPMD_C_EXPORT uapmd_status_t uapmd_dispatcher_stop(uapmd_device_io_dispatcher_t disp);
UAPMD_C_EXPORT bool uapmd_dispatcher_is_playing(uapmd_device_io_dispatcher_t disp);
UAPMD_C_EXPORT void uapmd_dispatcher_clear_output_buffers(uapmd_device_io_dispatcher_t disp);

/* ═══════════════════════════════════════════════════════════════════════════
 *  RealtimeSequencer
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT uapmd_realtime_sequencer_t uapmd_rt_sequencer_create(uint32_t buffer_size,
                                                                       uint32_t ump_buffer_size,
                                                                       int32_t sample_rate,
                                                                       uapmd_device_io_dispatcher_t dispatcher);
UAPMD_C_EXPORT void uapmd_rt_sequencer_destroy(uapmd_realtime_sequencer_t seq);

UAPMD_C_EXPORT uapmd_sequencer_engine_t uapmd_rt_sequencer_engine(uapmd_realtime_sequencer_t seq);
UAPMD_C_EXPORT uapmd_status_t uapmd_rt_sequencer_start_audio(uapmd_realtime_sequencer_t seq);
UAPMD_C_EXPORT uapmd_status_t uapmd_rt_sequencer_stop_audio(uapmd_realtime_sequencer_t seq);
UAPMD_C_EXPORT uapmd_status_t uapmd_rt_sequencer_is_audio_playing(uapmd_realtime_sequencer_t seq);
UAPMD_C_EXPORT void uapmd_rt_sequencer_clear_output_buffers(uapmd_realtime_sequencer_t seq);
UAPMD_C_EXPORT int32_t uapmd_rt_sequencer_sample_rate(uapmd_realtime_sequencer_t seq);
UAPMD_C_EXPORT bool    uapmd_rt_sequencer_set_sample_rate(uapmd_realtime_sequencer_t seq, int32_t new_sample_rate);
UAPMD_C_EXPORT bool uapmd_rt_sequencer_reconfigure_audio_device(uapmd_realtime_sequencer_t seq,
                                                                   int input_device_index,
                                                                   int output_device_index,
                                                                   uint32_t sample_rate,
                                                                   uint32_t buffer_size);

/* ═══════════════════════════════════════════════════════════════════════════
 *  Offline Renderer
 * ═══════════════════════════════════════════════════════════════════════════ */

typedef struct uapmd_offline_render_settings {
    const char* output_path;
    double start_seconds;
    double end_seconds;         /* 0 for unset */
    bool has_end_seconds;
    bool use_content_fallback;
    bool content_bounds_valid;
    double content_start_seconds;
    double content_end_seconds;
    double tail_seconds;
    bool enable_silence_stop;
    double silence_duration_seconds;
    double silence_threshold_db;
    int32_t sample_rate;
    uint32_t buffer_size;
    uint32_t output_channels;
    uint32_t ump_buffer_size;
} uapmd_offline_render_settings_t;

typedef struct uapmd_offline_render_progress {
    double progress;
    double rendered_seconds;
    double total_seconds;
    int64_t rendered_frames;
    int64_t total_frames;
} uapmd_offline_render_progress_t;

typedef void (*uapmd_render_progress_cb_t)(const uapmd_offline_render_progress_t* progress, void* user_data);

/* Render progress for a track whose freeze render is running.
 * Returns false when the track is not currently rendering, in which case
 * out_progress is untouched. Mirrors FrozenTrackManager::renderProgressForTrack,
 * which returns an optional for exactly this reason. */
UAPMD_C_EXPORT bool uapmd_engine_track_freeze_render_progress(uapmd_sequencer_engine_t engine,
                                                              int32_t track_index,
                                                              uapmd_offline_render_progress_t* out_progress);

typedef bool (*uapmd_render_should_cancel_cb_t)(void* user_data);

typedef struct uapmd_offline_render_result {
    bool success;
    bool canceled;
    double rendered_seconds;
    const char* error_message;
    /* False when the render could not restart its plug-ins' processing afterwards; AppModel then
     * keeps the audio engine off. */
    bool plugin_processing_restored;
} uapmd_offline_render_result_t;

UAPMD_C_EXPORT uapmd_offline_render_result_t uapmd_render_offline(uapmd_sequencer_engine_t engine,
                                                                     const uapmd_offline_render_settings_t* settings,
                                                                     void* user_data,
                                                                     uapmd_render_progress_cb_t progress_cb,
                                                                     uapmd_render_should_cancel_cb_t cancel_cb);

/* ═══════════════════════════════════════════════════════════════════════════
 *  MIDI recorder (uapmd::MidiRecorder, a playback engine extension)
 *
 *  Captures live MIDI input into one selected clip. `uapmd_engine_recorder()`
 *  returns NULL when the extension is not installed.
 * ═══════════════════════════════════════════════════════════════════════════ */

typedef struct uapmd_midi_recorder* uapmd_midi_recorder_t;

UAPMD_C_EXPORT uapmd_midi_recorder_t uapmd_engine_midi_recorder(uapmd_sequencer_engine_t engine);
UAPMD_C_EXPORT bool uapmd_midi_recorder_start(uapmd_midi_recorder_t rec,
                                                 const char* track_reference_id,
                                                 int32_t clip_id,
                                                 int64_t start_sample);
UAPMD_C_EXPORT void uapmd_midi_recorder_stop(uapmd_midi_recorder_t rec);
UAPMD_C_EXPORT void uapmd_midi_recorder_cancel(uapmd_midi_recorder_t rec);
UAPMD_C_EXPORT bool uapmd_midi_recorder_is_recording(uapmd_midi_recorder_t rec);

/* ═══════════════════════════════════════════════════════════════════════════
 *  Custom Event Loop
 *
 *  Call uapmd_set_event_loop() once — before creating any engine or
 *  sequencer — FROM the thread that should be treated as the "native main"
 *  thread (i.e. the thread on which is_main_thread returns true).
 *
 *  remidy's EventLoop::runTaskOnMainThread() blocks the calling thread until
 *  the designated main thread executes the task, which is how plugin
 *  initialisation on GUI frameworks (Cocoa, Win32, GTK, …) is serialised.
 *  remidy's default implementation uses an internal message-loop backend that
 *  requires a native Cocoa/Win32 run-loop; that loop is absent in JVM/Compose
 *  apps, so plugin loading deadlocks.  Registering a custom loop fixes it.
 * ═══════════════════════════════════════════════════════════════════════════ */

typedef void (*uapmd_event_loop_task_fn_t)(void* task_ctx);
typedef void (*uapmd_event_loop_initialize_fn_t)(void* user_data);
typedef bool (*uapmd_event_loop_is_main_thread_fn_t)(void* user_data);

/* The enqueue callback receives the task function pointer plus its opaque
 * context; the host must schedule task(task_ctx) on the main thread and
 * return immediately (the C++ side blocks until task() completes).
 *
 * remidy's EventLoop::processQueuedTasks() needs no host support: the adapter
 * keeps every task it enqueues and runs the pending ones itself when uapmd
 * calls it on the main thread (e.g. AppModel::stopPluginScanning() while the
 * main thread waits for a scan). A task runs once, whichever comes first.  */
typedef void (*uapmd_event_loop_enqueue_fn_t)(
    uapmd_event_loop_task_fn_t task, void* task_ctx, void* user_data);

UAPMD_C_EXPORT void uapmd_set_event_loop(
    void* user_data,
    uapmd_event_loop_initialize_fn_t on_initialize,   /* nullable */
    uapmd_event_loop_is_main_thread_fn_t is_main_thread,
    uapmd_event_loop_enqueue_fn_t enqueue_task);

/* remidy::EventLoop::processQueuedTasks(): runs the tasks queued for the main thread now. Call it
 * on the main thread while that thread waits for work that completes through those tasks, as
 * uapmd-app's autosave flush does on its way to the background. */
UAPMD_C_EXPORT void uapmd_event_loop_process_queued_tasks(void);

/* ═══════════════════════════════════════════════════════════════════════════
 *  Engine constants and enum values
 * ═══════════════════════════════════════════════════════════════════════════ */

/* uapmd::SequencerTransportTransition. */
typedef enum uapmd_sequencer_transport_transition {
    UAPMD_SEQUENCER_TRANSPORT_TRANSITION_POSITION_CHANGED = 0,
    UAPMD_SEQUENCER_TRANSPORT_TRANSITION_STARTED          = 1,
    UAPMD_SEQUENCER_TRANSPORT_TRANSITION_STOPPED          = 2,
    UAPMD_SEQUENCER_TRANSPORT_TRANSITION_PAUSED           = 3,
    UAPMD_SEQUENCER_TRANSPORT_TRANSITION_RESUMED          = 4
} uapmd_sequencer_transport_transition_t;

/* uapmd::AudioProcessingStage. */
typedef enum uapmd_audio_processing_stage {
    UAPMD_AUDIO_PROCESSING_STAGE_PREPARATION     = 0,
    UAPMD_AUDIO_PROCESSING_STAGE_TRACK           = 1,
    UAPMD_AUDIO_PROCESSING_STAGE_TRACKS          = 2,
    UAPMD_AUDIO_PROCESSING_STAGE_MIX_AND_MASTER  = 3,
    UAPMD_AUDIO_PROCESSING_STAGE_POST_PROCESSING = 4,
    UAPMD_AUDIO_PROCESSING_STAGE_CALLBACK        = 5
} uapmd_audio_processing_stage_t;

/* uapmd::OfflineInfiniteTailPolicy. */
typedef enum uapmd_offline_infinite_tail_policy {
    UAPMD_OFFLINE_INFINITE_TAIL_USE_GUARD_AND_SILENCE_STOP = 0,
    UAPMD_OFFLINE_INFINITE_TAIL_LATENCY_FALLBACK           = 1
} uapmd_offline_infinite_tail_policy_t;

/* uapmd::OfflineTrackRenderStepState. */
typedef enum uapmd_offline_track_render_step_state {
    UAPMD_OFFLINE_TRACK_RENDER_STEP_IN_PROGRESS = 0,
    UAPMD_OFFLINE_TRACK_RENDER_STEP_COMPLETE    = 1,
    UAPMD_OFFLINE_TRACK_RENDER_STEP_ERROR       = 2
} uapmd_offline_track_render_step_state_t;

/* uapmd::OutputAlignmentMonitoringPolicy. */
typedef enum uapmd_output_alignment_monitoring_policy {
    UAPMD_OUTPUT_ALIGNMENT_LOW_LATENCY_LIVE_INPUT = 0,
    UAPMD_OUTPUT_ALIGNMENT_FULLY_COMPENSATED      = 1
} uapmd_output_alignment_monitoring_policy_t;

/* uapmd::RealtimeInfiniteTailPolicy. */
typedef enum uapmd_realtime_infinite_tail_policy {
    UAPMD_REALTIME_INFINITE_TAIL_LATENCY_FALLBACK = 0,
    UAPMD_REALTIME_INFINITE_TAIL_IMMEDIATE_STOP   = 1
} uapmd_realtime_infinite_tail_policy_t;

#ifdef __cplusplus
}
#endif

#endif /* UAPMD_C_ENGINE_H */
