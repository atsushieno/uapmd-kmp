/* uapmd C API — bindings for the uapmd module */
#ifndef UAPMD_C_API_H
#define UAPMD_C_API_H

#include "uapmd-c-common.h"

#ifdef __cplusplus
extern "C" {
#endif

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioPluginInstanceAPI
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT size_t uapmd_instance_display_name(uapmd_plugin_instance_t inst, char* buf, size_t buf_size);
UAPMD_C_EXPORT size_t uapmd_instance_format_name(uapmd_plugin_instance_t inst, char* buf, size_t buf_size);
UAPMD_C_EXPORT size_t uapmd_instance_plugin_id(uapmd_plugin_instance_t inst, char* buf, size_t buf_size);
UAPMD_C_EXPORT bool uapmd_instance_get_aap_ui_host_details(uapmd_plugin_instance_t inst, uapmd_aap_ui_host_details_t* out);

UAPMD_C_EXPORT bool uapmd_instance_get_bypassed(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT void uapmd_instance_set_bypassed(uapmd_plugin_instance_t inst, bool value);

UAPMD_C_EXPORT uapmd_status_t uapmd_instance_start_processing(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT uapmd_status_t uapmd_instance_stop_processing(uapmd_plugin_instance_t inst);
/* Select while processing is stopped, before uapmd_instance_start_processing(). */
UAPMD_C_EXPORT uapmd_audio_processing_mode_t uapmd_instance_get_audio_processing_mode(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT void uapmd_instance_set_audio_processing_mode(uapmd_plugin_instance_t inst, uapmd_audio_processing_mode_t mode);

UAPMD_C_EXPORT uint32_t uapmd_instance_latency_in_samples(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT double   uapmd_instance_tail_length_in_seconds(uapmd_plugin_instance_t inst);
/* Query the realtime requirement when the linked engine exposes it. */
UAPMD_C_EXPORT bool     uapmd_instance_requires_realtime_processing(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT bool     uapmd_instance_requires_replacing_process(uapmd_plugin_instance_t inst);

/* Parameters */
UAPMD_C_EXPORT uint32_t uapmd_instance_parameter_count(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT bool     uapmd_instance_get_parameter_metadata(uapmd_plugin_instance_t inst, uint32_t list_index, uapmd_parameter_metadata_t* out);
UAPMD_C_EXPORT double   uapmd_instance_get_parameter_value(uapmd_plugin_instance_t inst, int32_t index);
UAPMD_C_EXPORT void     uapmd_instance_set_parameter_value(uapmd_plugin_instance_t inst, int32_t index, double value);
UAPMD_C_EXPORT size_t   uapmd_instance_get_parameter_value_string(uapmd_plugin_instance_t inst, int32_t index, double value, char* buf, size_t buf_size);

/* Per-note controllers */
UAPMD_C_EXPORT void   uapmd_instance_set_per_note_controller_value(uapmd_plugin_instance_t inst, uint8_t note, uint8_t index, double value);
UAPMD_C_EXPORT size_t uapmd_instance_get_per_note_controller_value_string(uapmd_plugin_instance_t inst, uint8_t note, uint8_t index, double value, char* buf, size_t buf_size);

/* Presets */
UAPMD_C_EXPORT uint32_t uapmd_instance_preset_count(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT bool     uapmd_instance_get_preset_metadata(uapmd_plugin_instance_t inst, uint32_t list_index, uapmd_preset_metadata_t* out);
UAPMD_C_EXPORT void     uapmd_instance_load_preset(uapmd_plugin_instance_t inst, int32_t preset_index);

/* State (synchronous, legacy) */
UAPMD_C_EXPORT size_t uapmd_instance_save_state_sync(uapmd_plugin_instance_t inst, uint8_t* buf, size_t buf_size);
UAPMD_C_EXPORT void   uapmd_instance_load_state_sync(uapmd_plugin_instance_t inst, const uint8_t* data, size_t data_size);

/* State (asynchronous) */
typedef void (*uapmd_request_state_cb_t)(const uint8_t* state, size_t state_size, const char* error, void* user_data);
typedef void (*uapmd_load_state_cb_t)(const char* error, void* user_data);

UAPMD_C_EXPORT void uapmd_instance_request_state(uapmd_plugin_instance_t inst,
                                                   uapmd_state_context_type_t ctx,
                                                   bool include_ui_state,
                                                   void* user_data,
                                                   uapmd_request_state_cb_t callback);

UAPMD_C_EXPORT void uapmd_instance_load_state(uapmd_plugin_instance_t inst,
                                                const uint8_t* state, size_t state_size,
                                                uapmd_state_context_type_t ctx,
                                                bool include_ui_state,
                                                void* user_data,
                                                uapmd_load_state_cb_t callback);

/* UI */
UAPMD_C_EXPORT bool uapmd_instance_has_ui_support(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT void uapmd_instance_get_ui_capabilities(uapmd_plugin_instance_t inst, uapmd_ui_capabilities_t* out);

typedef bool (*uapmd_ui_resize_handler_t)(uint32_t width, uint32_t height, void* user_data);

UAPMD_C_EXPORT uapmd_ui_presentation_t uapmd_instance_create_ui_presentation(
                                               uapmd_plugin_instance_t inst,
                                               const uapmd_ui_presentation_request_t* request,
                                               void* resize_user_data,
                                               uapmd_ui_resize_handler_t resize_handler);
UAPMD_C_EXPORT bool uapmd_instance_create_ui(uapmd_plugin_instance_t inst,
                                               bool is_floating,
                                               void* parent_handle,
                                               void* resize_user_data,
                                               uapmd_ui_resize_handler_t resize_handler);
UAPMD_C_EXPORT void uapmd_instance_destroy_ui(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT bool uapmd_instance_show_ui(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT void uapmd_instance_hide_ui(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT bool uapmd_instance_is_ui_visible(uapmd_plugin_instance_t inst);
UAPMD_C_EXPORT bool uapmd_instance_set_ui_size(uapmd_plugin_instance_t inst, uint32_t width, uint32_t height);
UAPMD_C_EXPORT bool uapmd_instance_get_ui_size(uapmd_plugin_instance_t inst, uint32_t* width, uint32_t* height);
UAPMD_C_EXPORT bool uapmd_instance_can_ui_resize(uapmd_plugin_instance_t inst);

UAPMD_C_EXPORT void uapmd_ui_presentation_destroy(uapmd_ui_presentation_t presentation);
UAPMD_C_EXPORT bool uapmd_ui_presentation_show(uapmd_ui_presentation_t presentation);
UAPMD_C_EXPORT void uapmd_ui_presentation_hide(uapmd_ui_presentation_t presentation);
UAPMD_C_EXPORT bool uapmd_ui_presentation_is_visible(uapmd_ui_presentation_t presentation);
UAPMD_C_EXPORT bool uapmd_ui_presentation_set_size(uapmd_ui_presentation_t presentation, uint32_t width, uint32_t height);
UAPMD_C_EXPORT bool uapmd_ui_presentation_get_size(uapmd_ui_presentation_t presentation, uint32_t* width, uint32_t* height);
UAPMD_C_EXPORT bool uapmd_ui_presentation_can_resize(uapmd_ui_presentation_t presentation);

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioPluginHostingAPI
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT uapmd_plugin_host_t uapmd_plugin_host_create(void);
UAPMD_C_EXPORT void uapmd_plugin_host_destroy(uapmd_plugin_host_t host);

UAPMD_C_EXPORT uint32_t uapmd_plugin_host_catalog_entry_count(uapmd_plugin_host_t host);
/* Every field AudioPluginCatalogEntry carries. `bundle_path_buf` receives a file
 * system path, or a URL for formats whose plugins are remote (WebCLAP), and is
 * empty for formats with no bundle concept (AU). Any buffer may be NULL. */
UAPMD_C_EXPORT bool uapmd_plugin_host_get_catalog_entry(uapmd_plugin_host_t host, uint32_t index,
                                                          char* format_buf, size_t format_buf_size,
                                                          char* plugin_id_buf, size_t plugin_id_buf_size,
                                                          char* display_name_buf, size_t display_name_buf_size,
                                                          char* vendor_buf, size_t vendor_buf_size,
                                                          char* product_url_buf, size_t product_url_buf_size,
                                                          char* bundle_path_buf, size_t bundle_path_buf_size);

/* The formats registered on this host, built-in ones and any the application added.
 * The name is what a catalog entry's format field holds and what create_instance
 * takes. */
UAPMD_C_EXPORT uint32_t uapmd_plugin_host_format_count(uapmd_plugin_host_t host);
UAPMD_C_EXPORT size_t   uapmd_plugin_host_get_format_name(uapmd_plugin_host_t host, uint32_t index,
                                                          char* buf, size_t buf_size);

UAPMD_C_EXPORT void uapmd_plugin_host_save_catalog(uapmd_plugin_host_t host, const char* path);
UAPMD_C_EXPORT void uapmd_plugin_host_perform_scanning(uapmd_plugin_host_t host, bool rescan);
UAPMD_C_EXPORT void uapmd_plugin_host_reload_catalog_from_cache(uapmd_plugin_host_t host);

typedef void (*uapmd_create_instance_cb_t)(int32_t instance_id, const char* error, void* user_data);

UAPMD_C_EXPORT void uapmd_plugin_host_create_instance(uapmd_plugin_host_t host,
                                                        uint32_t sample_rate,
                                                        uint32_t buffer_size,
                                                        int32_t main_input_channels,   /* -1 for none */
                                                        int32_t main_output_channels,  /* -1 for none */
                                                        bool offline_mode,
                                                        const char* format,
                                                        const char* plugin_id,
                                                        void* user_data,
                                                        uapmd_create_instance_cb_t callback);

UAPMD_C_EXPORT void uapmd_plugin_host_delete_instance(uapmd_plugin_host_t host, int32_t instance_id);

/* AudioPluginHostingAPI::recreatePluginInstance(): binds a fresh plug-in to a vacant ID this host
 * issued before (after uapmd_plugin_host_delete_instance()); an occupied ID is rejected. Call it
 * on the control thread. On success uapmd_plugin_host_get_instance(instance_id) returns the new
 * plug-in; a failure leaves the ID vacant. The caller restores state, routing and processing
 * mode. `completed` receives NULL on success or the error (valid only during the call). */
typedef void (*uapmd_recreate_instance_cb_t)(const char* error, void* user_data);
UAPMD_C_EXPORT void uapmd_plugin_host_recreate_instance(uapmd_plugin_host_t host,
                                                        int32_t instance_id,
                                                        uint32_t sample_rate,
                                                        uint32_t buffer_size,
                                                        int32_t main_input_channels,   /* -1 for none */
                                                        int32_t main_output_channels,  /* -1 for none */
                                                        bool offline_mode,
                                                        const char* format,
                                                        const char* plugin_id,
                                                        void* user_data,
                                                        uapmd_recreate_instance_cb_t completed);
UAPMD_C_EXPORT uapmd_plugin_instance_t uapmd_plugin_host_get_instance(uapmd_plugin_host_t host, int32_t instance_id);

UAPMD_C_EXPORT uint32_t uapmd_plugin_host_instance_id_count(uapmd_plugin_host_t host);
UAPMD_C_EXPORT bool     uapmd_plugin_host_get_instance_ids(uapmd_plugin_host_t host, int32_t* out, uint32_t out_count);

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioPluginNode
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT int32_t                uapmd_node_instance_id(uapmd_plugin_node_t node);
UAPMD_C_EXPORT uapmd_plugin_instance_t uapmd_node_instance(uapmd_plugin_node_t node);
UAPMD_C_EXPORT bool  uapmd_node_schedule_events(uapmd_plugin_node_t node, uapmd_timestamp_t timestamp, void* events, size_t size);
UAPMD_C_EXPORT void  uapmd_node_send_all_notes_off(uapmd_plugin_node_t node);

/* AudioPluginNode::setEventOutputObserver(). Receives the UMP words the plug-in emitted
 * in each render, on the audio thread (copy; do not block). NULL callback clears it.
 * The sequencer engine installs its own observer on every node it hosts, so setting one
 * on an engine-managed node replaces the engine's capture of that plug-in's output;
 * use it on nodes of a graph you built yourself. */
typedef void (*uapmd_event_output_cb_t)(int32_t instance_id, const uapmd_ump_t* data, size_t data_size_in_bytes, void* user_data);
UAPMD_C_EXPORT void  uapmd_node_set_event_output_observer(uapmd_plugin_node_t node, void* user_data,
                                                           uapmd_event_output_cb_t callback);

/* AudioGraphNode::parameterUpdateEvent() / parameterMetadataRefreshEvent().
 * The add functions return the EventListenerId (0 when callback is NULL); pass it
 * to the matching remove function. Listeners run on whichever thread the event is
 * notified from: value updates may arrive from a non-main (even realtime) thread,
 * metadata refreshes typically arrive on the main thread. */
typedef void (*uapmd_parameter_update_cb_t)(int32_t parameter_index, double value, void* user_data);
typedef void (*uapmd_parameter_metadata_refresh_cb_t)(void* user_data);

UAPMD_C_EXPORT int64_t uapmd_node_add_parameter_update_listener(uapmd_plugin_node_t node, void* user_data,
                                                                  uapmd_parameter_update_cb_t callback);
UAPMD_C_EXPORT void    uapmd_node_remove_parameter_update_listener(uapmd_plugin_node_t node, int64_t listener_id);
UAPMD_C_EXPORT int64_t uapmd_node_add_parameter_metadata_refresh_listener(uapmd_plugin_node_t node, void* user_data,
                                                                            uapmd_parameter_metadata_refresh_cb_t callback);
UAPMD_C_EXPORT void    uapmd_node_remove_parameter_metadata_refresh_listener(uapmd_plugin_node_t node, int64_t listener_id);

/* ═══════════════════════════════════════════════════════════════════════════
 *  AudioPluginGraph
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT uapmd_plugin_graph_t uapmd_graph_create(size_t event_buffer_size_in_bytes);
UAPMD_C_EXPORT void uapmd_graph_destroy(uapmd_plugin_graph_t graph);

typedef void (*uapmd_graph_delete_cb_t)(void* user_data);

UAPMD_C_EXPORT uapmd_status_t uapmd_graph_append_node(uapmd_plugin_graph_t graph,
                                                        int32_t instance_id,
                                                        uapmd_plugin_instance_t instance,
                                                        void* delete_user_data,
                                                        uapmd_graph_delete_cb_t on_delete);
UAPMD_C_EXPORT bool uapmd_graph_remove_node(uapmd_plugin_graph_t graph, int32_t instance_id);

UAPMD_C_EXPORT uint32_t           uapmd_graph_plugin_count(uapmd_plugin_graph_t graph);
UAPMD_C_EXPORT uapmd_plugin_node_t uapmd_graph_get_plugin_node(uapmd_plugin_graph_t graph, int32_t instance_id);

/* AudioGraph::notifyLatencyChanged() / notifyTailLengthChanged(). Call after a plug-in
 * reports a changed latency or tail so that the graph refreshes the values it reports
 * (this replaces AudioPluginGraph::refreshTimingInfo()). */
UAPMD_C_EXPORT void uapmd_graph_notify_latency_changed(uapmd_plugin_graph_t graph);
UAPMD_C_EXPORT void uapmd_graph_notify_tail_length_changed(uapmd_plugin_graph_t graph);

UAPMD_C_EXPORT uint32_t uapmd_graph_output_bus_count(uapmd_plugin_graph_t graph);
UAPMD_C_EXPORT uint32_t uapmd_graph_output_latency_in_samples(uapmd_plugin_graph_t graph, uint32_t bus_index);
UAPMD_C_EXPORT double   uapmd_graph_output_tail_length_in_seconds(uapmd_plugin_graph_t graph, uint32_t bus_index);
UAPMD_C_EXPORT uint32_t uapmd_graph_render_lead_in_samples(uapmd_plugin_graph_t graph);
UAPMD_C_EXPORT uint32_t uapmd_graph_main_output_latency_in_samples(uapmd_plugin_graph_t graph);
UAPMD_C_EXPORT double   uapmd_graph_main_output_tail_length_in_seconds(uapmd_plugin_graph_t graph);

/* uapmd_graph::GraphOutputProcessing: the fixed audio chain after the editable routes.
 * `audio_node_ids` are in signal order and stay valid until the next call on this thread. */
typedef struct uapmd_graph_output_processing {
    uint32_t audio_node_id_count;
    const char* const* audio_node_ids;
    bool implicit_audio_passthrough;
} uapmd_graph_output_processing_t;

/* GraphOutputProcessingExtension::outputProcessing(). Returns false, leaving `out`
 * untouched, when the graph has no such extension. Control thread only. */
UAPMD_C_EXPORT bool uapmd_graph_output_processing(uapmd_plugin_graph_t graph, uapmd_graph_output_processing_t* out);

/* ═══════════════════════════════════════════════════════════════════════════
 *  MidiIOFeature
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT void uapmd_midi_io_add_input_handler(uapmd_midi_io_t io, uapmd_ump_receiver_t receiver, void* user_data);
UAPMD_C_EXPORT void uapmd_midi_io_remove_input_handler(uapmd_midi_io_t io, uapmd_ump_receiver_t receiver);
UAPMD_C_EXPORT void uapmd_midi_io_send(uapmd_midi_io_t io, uapmd_ump_t* messages, size_t length, uapmd_timestamp_t timestamp);

/* ═══════════════════════════════════════════════════════════════════════════
 *  UapmdFunctionBlock
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT uapmd_midi_io_t uapmd_fb_midi_io(uapmd_function_block_t fb);
UAPMD_C_EXPORT uint8_t  uapmd_fb_get_group(uapmd_function_block_t fb);
UAPMD_C_EXPORT void     uapmd_fb_set_group(uapmd_function_block_t fb, uint8_t group_id);
UAPMD_C_EXPORT void     uapmd_fb_detach_output_mapper(uapmd_function_block_t fb);
UAPMD_C_EXPORT void     uapmd_fb_initialize(uapmd_function_block_t fb);

/* ═══════════════════════════════════════════════════════════════════════════
 *  UapmdFunctionBlockManager
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT size_t  uapmd_fbm_count(uapmd_function_block_mgr_t mgr);
UAPMD_C_EXPORT size_t  uapmd_fbm_create_device(uapmd_function_block_mgr_t mgr);
UAPMD_C_EXPORT uapmd_function_device_t uapmd_fbm_get_device_by_index(uapmd_function_block_mgr_t mgr, int32_t index);
UAPMD_C_EXPORT uapmd_function_device_t uapmd_fbm_get_device_for_instance(uapmd_function_block_mgr_t mgr, int32_t instance_id);
UAPMD_C_EXPORT void    uapmd_fbm_delete_empty_devices(uapmd_function_block_mgr_t mgr);
UAPMD_C_EXPORT void    uapmd_fbm_detach_all_output_mappers(uapmd_function_block_mgr_t mgr);
UAPMD_C_EXPORT void    uapmd_fbm_clear_all_devices(uapmd_function_block_mgr_t mgr);

/* ═══════════════════════════════════════════════════════════════════════════
 *  UapmdUmpInputMapper / UapmdUmpOutputMapper
 * ═══════════════════════════════════════════════════════════════════════════ */

UAPMD_C_EXPORT void   uapmd_ump_in_set_parameter_value(uapmd_ump_input_mapper_t m, uint16_t index, double value);
UAPMD_C_EXPORT double uapmd_ump_in_get_parameter_value(uapmd_ump_input_mapper_t m, uint16_t index);
UAPMD_C_EXPORT void   uapmd_ump_in_set_per_note_controller_value(uapmd_ump_input_mapper_t m, uint8_t note, uint8_t index, double value);
UAPMD_C_EXPORT void   uapmd_ump_in_request_preset_load(uapmd_ump_input_mapper_t m, uint32_t index);

UAPMD_C_EXPORT void uapmd_ump_out_send_parameter_value(uapmd_ump_output_mapper_t m, uint16_t index, double value);
UAPMD_C_EXPORT void uapmd_ump_out_send_per_note_controller_value(uapmd_ump_output_mapper_t m, uint8_t note, uint8_t index, double value);
UAPMD_C_EXPORT void uapmd_ump_out_send_preset_index_change(uapmd_ump_output_mapper_t m, uint32_t index);

/* ═══════════════════════════════════════════════════════════════════════════
 *  Plug-in hosting, graph and remidy constants and enum values
 * ═══════════════════════════════════════════════════════════════════════════ */

/* Plug-in instance extension ids (uapmd_plugin_hosting, remidy and uapmd::ara). */
#define UAPMD_PLUGIN_STATE_CHANGE_EXTENSION_ID       "dev.atsushieno.uapmd.plugin-instance.state-change.v1"
#define UAPMD_AAP_UI_HOST_DETAILS_EXTENSION_ID       "dev.atsushieno.uapmd.plugin-instance.aap-ui-host-details.v1"
#define UAPMD_AAP_PLUGIN_INSTANCE_EXTENSION_ID       "dev.atsushieno.remidy.aap.instance.v1"
#define UAPMD_ARA_PLUGIN_EXTENSION_ID                "dev.atsushieno.uapmd.ara.plugin.v1"
#define UAPMD_ARA_PLUGIN_INSTANCE_HANDLE_EXTENSION_ID "dev.atsushieno.uapmd-ara.plugin-instance.handles.v1"

/* uapmd_graph::webaudio_compat node types. */
#define UAPMD_GAIN_NODE_TYPE             "webaudio:GainNode"
#define UAPMD_ANALYSER_NODE_TYPE         "webaudio:AnalyserNode"
#define UAPMD_CHANNEL_MERGER_NODE_TYPE   "webaudio:ChannelMergerNode"
#define UAPMD_CHANNEL_SPLITTER_NODE_TYPE "webaudio:ChannelSplitterNode"

/* remidy::Sysex7Assembler::MAX_MESSAGE_SIZE. */
#define UAPMD_SYSEX7_MAX_MESSAGE_SIZE 1024

/* uapmd_plugin_hosting::AudioPluginScanning::ScanningStrategy and
 * remidy::PluginScanning::ScanningStrategyValue, which share these values. */
typedef enum uapmd_scanning_strategy {
    UAPMD_SCANNING_STRATEGY_NEVER  = 0,
    UAPMD_SCANNING_STRATEGY_MAYBE  = 1,
    UAPMD_SCANNING_STRATEGY_ALWAYS = 2
} uapmd_scanning_strategy_t;

/* uapmd_plugin_hosting::AudioPluginUIThreadRequirement and remidy::PluginUIThreadRequirement:
 * uint32_t bit flags, so plain defines rather than a C enum. */
typedef uint32_t uapmd_ui_thread_requirement_t;
#define UAPMD_UI_THREAD_NOT_REQUIRED                 0u
#define UAPMD_UI_THREAD_FOR_INSTANCE_CONTROL         1u
#define UAPMD_UI_THREAD_FOR_PARAMETERS               2u
#define UAPMD_UI_THREAD_FOR_STATE                    4u
#define UAPMD_UI_THREAD_FOR_ALL_NON_AUDIO_OPERATION  0xFFFFFFFFu

/* uapmd_graph::TrackOutputRoutingTargetType. */
typedef enum uapmd_track_output_routing_target_type {
    UAPMD_TRACK_OUTPUT_ROUTING_DISABLED         = 0,
    UAPMD_TRACK_OUTPUT_ROUTING_MASTER_INPUT_BUS = 1,
    UAPMD_TRACK_OUTPUT_ROUTING_MAIN_MIX_BUS     = 2
} uapmd_track_output_routing_target_type_t;

/* remidy::PluginBundlePool::RetentionPolicy. */
typedef enum uapmd_retention_policy {
    UAPMD_RETENTION_POLICY_RETAIN             = 0,
    UAPMD_RETENTION_POLICY_UNLOAD_IMMEDIATELY = 1
} uapmd_retention_policy_t;

/* remidy::StatusCode. */
typedef enum uapmd_status_code {
    UAPMD_STATUS_CODE_OK                                  = 0,
    UAPMD_STATUS_CODE_NOT_IMPLEMENTED                     = 1,
    UAPMD_STATUS_CODE_BUNDLE_NOT_FOUND                    = 2,
    UAPMD_STATUS_CODE_FAILED_TO_INSTANTIATE               = 3,
    UAPMD_STATUS_CODE_ALREADY_INSTANTIATED                = 4,
    UAPMD_STATUS_CODE_FAILED_TO_CONFIGURE                 = 5,
    UAPMD_STATUS_CODE_FAILED_TO_START_PROCESSING          = 6,
    UAPMD_STATUS_CODE_FAILED_TO_STOP_PROCESSING           = 7,
    UAPMD_STATUS_CODE_FAILED_TO_PROCESS                   = 8,
    UAPMD_STATUS_CODE_UNSUPPORTED_CHANNEL_LAYOUT_REQUESTED = 9,
    UAPMD_STATUS_CODE_ALREADY_INVALID_STATE               = 10,
    UAPMD_STATUS_CODE_INVALID_PARAMETER_OPERATION         = 11,
    UAPMD_STATUS_CODE_INSUFFICIENT_MEMORY                 = 12
} uapmd_status_code_t;

/* remidy::Logger::LogLevel. */
typedef enum uapmd_log_level {
    UAPMD_LOG_LEVEL_DIAGNOSTIC = 0,
    UAPMD_LOG_LEVEL_INFO       = 1,
    UAPMD_LOG_LEVEL_WARNING    = 2,
    UAPMD_LOG_LEVEL_ERROR      = 3
} uapmd_log_level_t;

/* remidy::AudioContentType. */
typedef enum uapmd_audio_content_type {
    UAPMD_AUDIO_CONTENT_TYPE_FLOAT32 = 0,
    UAPMD_AUDIO_CONTENT_TYPE_FLOAT64 = 1
} uapmd_audio_content_type_t;

/* remidy::PerNoteControllerContextTypes (bit flags). */
typedef enum uapmd_per_note_controller_context_type {
    UAPMD_PER_NOTE_CONTROLLER_NONE        = 0,
    UAPMD_PER_NOTE_CONTROLLER_PER_CHANNEL = 1,
    UAPMD_PER_NOTE_CONTROLLER_PER_NOTE    = 2,
    UAPMD_PER_NOTE_CONTROLLER_PER_GROUP   = 4,
    UAPMD_PER_NOTE_CONTROLLER_PER_EXTRA   = 8
} uapmd_per_note_controller_context_type_t;

/* uapmd::ara::AraStatus. */
typedef enum uapmd_ara_status {
    UAPMD_ARA_STATUS_OK                 = 0,
    UAPMD_ARA_STATUS_UNSUPPORTED_PLUGIN = 1,
    UAPMD_ARA_STATUS_INVALID_DOCUMENT   = 2,
    UAPMD_ARA_STATUS_INVALID_OBJECT     = 3,
    UAPMD_ARA_STATUS_BACKEND_ERROR      = 4,
    UAPMD_ARA_STATUS_CANCELLED          = 5
} uapmd_ara_status_t;

/* uapmd::ara::AraContentKind. */
typedef enum uapmd_ara_content_kind {
    UAPMD_ARA_CONTENT_KIND_UNKNOWN              = 0,
    UAPMD_ARA_CONTENT_KIND_AUDIO_SOURCE_SAMPLES = 1,
    UAPMD_ARA_CONTENT_KIND_AUDIO_SOURCE_PEAKS   = 2,
    UAPMD_ARA_CONTENT_KIND_TEMPO_MAP            = 3,
    UAPMD_ARA_CONTENT_KIND_TIME_SIGNATURES      = 4,
    UAPMD_ARA_CONTENT_KIND_CLIP_MARKERS         = 5,
    UAPMD_ARA_CONTENT_KIND_AUDIO_WARPS          = 6,
    UAPMD_ARA_CONTENT_KIND_NOTES                = 7,
    UAPMD_ARA_CONTENT_KIND_CHORDS               = 8,
    UAPMD_ARA_CONTENT_KIND_KEYS                 = 9,
    UAPMD_ARA_CONTENT_KIND_LYRICS               = 10
} uapmd_ara_content_kind_t;

/* uapmd::ara::AraContentScope. */
typedef enum uapmd_ara_content_scope {
    UAPMD_ARA_CONTENT_SCOPE_AUDIO_SOURCE       = 0,
    UAPMD_ARA_CONTENT_SCOPE_AUDIO_MODIFICATION = 1,
    UAPMD_ARA_CONTENT_SCOPE_PLAYBACK_REGION    = 2
} uapmd_ara_content_scope_t;

/* uapmd::ara::AraContentGrade. */
typedef enum uapmd_ara_content_grade {
    UAPMD_ARA_CONTENT_GRADE_INITIAL  = 0,
    UAPMD_ARA_CONTENT_GRADE_DETECTED = 1,
    UAPMD_ARA_CONTENT_GRADE_ADJUSTED = 2,
    UAPMD_ARA_CONTENT_GRADE_APPROVED = 3
} uapmd_ara_content_grade_t;

/* uapmd::ara::AraPluginInstanceHandleKind. */
typedef enum uapmd_ara_plugin_instance_handle_kind {
    UAPMD_ARA_HANDLE_KIND_VST3_FACTORY               = 0,
    UAPMD_ARA_HANDLE_KIND_VST3_COMPONENT             = 1,
    UAPMD_ARA_HANDLE_KIND_VST3_AUDIO_PROCESSOR       = 2,
    UAPMD_ARA_HANDLE_KIND_VST3_UNKNOWN               = 3,
    UAPMD_ARA_HANDLE_KIND_CLAP_PLUGIN                = 4,
    UAPMD_ARA_HANDLE_KIND_AUDIO_UNIT_V2              = 5,
    UAPMD_ARA_HANDLE_KIND_AUDIO_UNIT_V3              = 6,
    UAPMD_ARA_HANDLE_KIND_AUDIO_UNIT_V3_BRIDGED_V2   = 7,
    UAPMD_ARA_HANDLE_KIND_AAP_REMOTE_PLUGIN_INSTANCE = 8
} uapmd_ara_plugin_instance_handle_kind_t;

#ifdef __cplusplus
}
#endif

#endif /* UAPMD_C_API_H */
