# Missing `uapmd-binding` API

Public uapmd API that `uapmd-binding` does not bind yet, checked against uapmd `41fbeae1`.
Remove an item once it is bound. Bound work lives in code and git, not here.

`uapmd-binding` may contain **only** bindings of the uapmd API. Anything else belongs in the app.

---

## 1 · No C wrapper

| Item | Home in uapmd |
|---|---|
| `SequencerEngine::prepareTrack`, `addPluginToPreparedTrack`, `publishPreparedTrack` (`PreparedSequencerTrack`) | `uapmd-engine/…/SequencerEngine.hpp` |
| `addPluginToTrack()` `restoreNodeId` parameter | same |
| `SequencerEngine::setOutputMuted`, `resetProcessingState` | same |
| `PluginInstanceLifecycleListener`, including `pluginEditorVisibilityChanged()` | `uapmd-engine/…/PluginInstanceLifecycleListener.hpp` |
| `LatencyCompensationManager` (record arm, monitoring, compensation mode, input monitoring, output alignment and realtime tail policies, project settings, `resetTrackOutputAlignment`) | `uapmd-engine/…/LatencyCompensationManager.hpp` |
| `AudioWorkers::diagnostic()`, `setThreadSetup()` | `uapmd-engine/…/AudioWorkers.hpp` |
| `AudioPerformanceCounter` | `uapmd-engine/…/AudioPerformanceCounter.hpp` |
| `TrackAudioProcessorExtension::supportsParallelTrackProcessing()`, `SequencerTrack` plug-in output events and processing groups | `uapmd-engine/…/TrackAudioProcessorExtension.hpp`, `SequencerTrack.hpp` |
| `TimelineFacade::replaceMidiClipData` (both overloads) | `uapmd-engine/…/TimelineFacade.hpp` |
| `ProjectDocument::midiContent()`, `MidiClipDocument` | `uapmd-data/…/ProjectDocument.hpp`, `uapmd-app-model/…/PianoRollTypes.hpp` |
| `PianoRollSession::isAutomationInSelectedRegion()`, automation `reference_id`s | `uapmd-app-model/…/PianoRollTypes.hpp` |
| `AudioGraphProvider`, `AudioGraphProviderRegistry` (including `loadWithAnyProvider()` and `LoadedProjectGraph`), `createSerializedProjectGraph()`, `loadSerializedProjectGraph()`, `TimelineFacade::audioGraphProviderRegistry()` | `uapmd-data/…/AudioGraphProvider.hpp`, `uapmd-engine/…/TimelineFacade.hpp` |
| `ProjectDocumentView::masterTrackSnapshot`, `getObject`, `clipContentTickToProjectSeconds` | `uapmd-data/…/ProjectDocumentView.hpp` |
| `ProjectDocumentEventDispatcher::setDeliveryHooks` | `uapmd-data/…/ProjectDocumentEvents.hpp` |
| `AudioThreadIdleWork`, `AudioThreadIdleRunner` | `uapmd-plugin-hosting/…/AudioThreadIdleWork.hpp` |
| `AudioPluginScanning::scanRequiresInstantiation` | `uapmd-plugin-hosting/…/AudioPluginScanning.hpp` |
| `AudioThreadScope` | `remidy/…/common.hpp` |
| `PanelRegistry::render()` | `uapmd-addin-core/uapmd-addin-core.hpp` |
| `uapmd-ara`: `AraSession` (`bindProjectDocument`, `resyncFromProjectDocument`, `loadAraState`, `attachPlugin`, `setPluginEditorVisible`, …) | `uapmd-ara/uapmd-ara.hpp` |

---

## 2 · In the C API, bound on no Kotlin platform

| Header | Functions |
|---|---|
| `uapmd-c-api.h` | `uapmd_instance_has_ui_support`, `_create_ui`, `_destroy_ui`, `_show_ui`, `_hide_ui`, `_is_ui_visible`, `_set_ui_size`, `_get_ui_size`, `_can_ui_resize` |
| `uapmd-c-app.h` | `uapmd_app_show_plugin_ui` |
| `uapmd-c-addin.h` | `uapmd_addin_manager_register_extension_point`, `uapmd_addin_state_name` |
| `uapmd-c-engine.h` | `uapmd_engine_destroy`, `uapmd_tl_add_midi_clip_from_data`, `uapmd_tempo_map_bar_length_beats` |
| `uapmd-c-undo.h` | `uapmd_tl_history`, `uapmd_clip_fragment_ump_event_count` |
| `uapmd-c-file.h` | `uapmd_document_provider_create`, `_destroy`, `_supports_create_file_internal`, `_write`, `_persist_handle`, `_restore_handle`, `uapmd_document_pick_result_free` |
| `uapmd-c-gui.h` | `uapmd_container_window_create`, `_destroy`, `_show`, `_resize`, `_set_resize_callback`, `_set_resizable`, `_get_bounds`, `_get_handle`; `uapmd_gl_context_guard_create`, `_destroy` |
| `uapmd-c-data.h`: positions | `uapmd_position_from_samples`, `_from_beats`, `_from_seconds`, `_to_seconds` |
| `uapmd-c-data.h`: clip manager | `uapmd_cm_add_clip`, `_remove_clip`, `_get_clip`, `_clear_all`, `_move_clip`, `_resize_clip`, `_set_clip_gain`, `_set_clip_muted`, `_set_clip_name`, `_set_clip_filepath`, `_set_clip_anchor`, `_set_clip_markers`, `_set_audio_warps` |
| `uapmd-c-data.h`: timeline track | `uapmd_tt_sample_rate`, `_reference_id`, `_has_device_input_source`, `_remove_clip` |
| `uapmd-c-data.h`: source nodes | `uapmd_sn_instance_id`, `_node_type`, `_get_disabled`, `_set_disabled`; `uapmd_asn_seek`, `_current_position`, `_total_length`, `_is_playing`, `_set_playing`, `_process_audio`, `_channel_count`; `uapmd_afsn_sample_rate`, `_num_frames`, `_audio_warp_count`, `_get_audio_warp`; `uapmd_mcsn_seek`, `_current_position`, `_total_length`, `_is_playing`, `_set_playing`, `_tick_resolution`, `_clip_tempo`, `_ump_event_count`, `_ump_events`; `uapmd_disn_set_device_input_buffers` |
| `uapmd-c-data.h`: SMF and clip readers | `uapmd_smf_convert_to_ump`, `_convert_track_to_ump`, `_convert_result_free`; `uapmd_midi_clip_read_any_format`, `_read_smf2_clip`, `_is_valid_smf2`, `_is_valid_smf` |
| `uapmd-c-data.h`: project data | `uapmd_project_data_create`, `_destroy`, `_track_count`, `_get_track`, `_master_track`, `_remove_track`, `_write`, `_read`; `uapmd_project_graph_data_create`, `uapmd_project_graph_get_graph_type`, `_set_graph_type`, `_get_external_file`, `_set_external_file` |

---

## 3 · Bound on some Kotlin platforms only

| Functions | Missing on |
|---|---|
| `uapmd_instance_has_framebuffer_ui`, all eight `uapmd_instance_fbui_*` | native, JS, Android |
| `uapmd_ump_in_set_parameter_value`, `_get_parameter_value`, `_set_per_note_controller_value`, `_request_preset_load`; `uapmd_ump_out_send_parameter_value`, `_send_per_note_controller_value`, `_send_preset_index_change` | JS, WasmJs |
| `uapmd_engine_get_input_spectrum`, `_get_output_spectrum` (Kotlin returns zeros) | JS, WasmJs |
| `uapmd_render_offline` (Kotlin throws) | JS, WasmJs |
| `uapmd_prepare_project_load`, `uapmd_prepared_project_success`, `_path`, `_error`, `_destroy` | JS, WasmJs |
| `uapmd_instance_get_aap_ui_host_details` | JS, WasmJs |
| `uapmd_tl_set_timeline_changed_callback` | native, JS, WasmJs |
| `uapmd_set_event_loop` | native, JS, WasmJs |
| `uapmd_set_remote_scanner_executable` | native, JS, WasmJs, Android |
| `uapmd_project_archive_is_archive`, `_extract`, `_extract_result_free` | JVM, native, JS, Android |
| `uapmd_tl_load_project_async` (Kotlin wraps the blocking call) | JVM, native, Android |
| `uapmd_recovery_audio_path_set_result` | Android |
| `uapmd_app_import_midi_tracks_from_file`, `uapmd_tl_get_clip_midi_notes`, `uapmd_tt_clip_manager`, `uapmd_cm_clip_count`, `uapmd_cm_get_all_clips` | JS |
