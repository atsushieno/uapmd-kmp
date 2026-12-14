// Compile-time checks that the C API's constants and enum values match uapmd's.
#include <cstdint>
#include <string_view>
#include <type_traits>

#include <remidy/remidy.hpp>
#include <remidy/detail/ump-dispatcher.hpp>
#include <uapmd-plugin-hosting/uapmd-plugin-hosting.hpp>
#include <uapmd-plugin-hosting/detail/plugin-api/PluginFramebufferUIExtension.hpp>
#include <uapmd-plugin-hosting/detail/plugin-api/PluginStateChangeExtension.hpp>
#include <uapmd-plugin-hosting/detail/plugin-api/AapUiHostDetailsExtension.hpp>
#include <uapmd-graph/uapmd-graph.hpp>
#include <uapmd-graph/detail/builtin/BuiltInNodeTypes.hpp>
#include <uapmd-data/uapmd-data.hpp>
#include <uapmd-engine/uapmd-engine.hpp>
#include <uapmd-engine/detail/sequencer/AudioPerformanceCounter.hpp>
#include <uapmd-engine/detail/sequencer/LatencyCompensationManager.hpp>
#include <uapmd-engine/detail/sequencer/SequencerProcessingLifecycleListener.hpp>
#include <uapmd-app-model/uapmd-app-model.hpp>
#if UAPMD_C_API_HAS_ARA
#include <uapmd-ara/uapmd-ara.hpp>
#include <uapmd-ara/ara-plugin-instance-handles.hpp>
#endif

#include "c-api/uapmd-c-app.h"
#include "c-api/uapmd-c-framebuffer-ui.h"

namespace {
    template <typename E>
    constexpr auto v(E e) { return static_cast<std::underlying_type_t<E>>(e); }
}
#define UAPMD_CHECK_VALUE(cpp, c) static_assert(v(cpp) == (c), #cpp " != " #c)
#define UAPMD_CHECK_STRING(cpp, c) static_assert(std::string_view(cpp) == std::string_view(c), #cpp " != " #c)

// ── Constants ─────────────────────────────────────────────────────────────────
UAPMD_CHECK_STRING(uapmd_plugin_hosting::kPluginFramebufferUIExtensionId, UAPMD_PLUGIN_FRAMEBUFFER_UI_EXTENSION_ID);
UAPMD_CHECK_STRING(uapmd_plugin_hosting::kPluginStateChangeExtensionId, UAPMD_PLUGIN_STATE_CHANGE_EXTENSION_ID);
UAPMD_CHECK_STRING(uapmd_plugin_hosting::kAapUiHostDetailsExtensionId, UAPMD_AAP_UI_HOST_DETAILS_EXTENSION_ID);
UAPMD_CHECK_STRING(remidy::kAAPPluginInstanceExtensionId, UAPMD_AAP_PLUGIN_INSTANCE_EXTENSION_ID);
UAPMD_CHECK_STRING(uapmd_graph::webaudio_compat::kGainNodeType, UAPMD_GAIN_NODE_TYPE);
UAPMD_CHECK_STRING(uapmd_graph::webaudio_compat::kAnalyserNodeType, UAPMD_ANALYSER_NODE_TYPE);
UAPMD_CHECK_STRING(uapmd_graph::webaudio_compat::kChannelMergerNodeType, UAPMD_CHANNEL_MERGER_NODE_TYPE);
UAPMD_CHECK_STRING(uapmd_graph::webaudio_compat::kChannelSplitterNodeType, UAPMD_CHANNEL_SPLITTER_NODE_TYPE);
static_assert(remidy::Sysex7Assembler::MAX_MESSAGE_SIZE == UAPMD_SYSEX7_MAX_MESSAGE_SIZE);
UAPMD_CHECK_STRING(uapmd::kStereoBalancePannerType, UAPMD_STEREO_BALANCE_PANNER_TYPE);
UAPMD_CHECK_STRING(uapmd::kChannelMatrixPannerType, UAPMD_CHANNEL_MATRIX_PANNER_TYPE);
UAPMD_CHECK_STRING(uapmd::kMasterMarkerReferenceId, UAPMD_MASTER_MARKER_REFERENCE_ID);
#if UAPMD_C_API_HAS_ARA
UAPMD_CHECK_STRING(uapmd::ara::kAraPluginExtensionId, UAPMD_ARA_PLUGIN_EXTENSION_ID);
UAPMD_CHECK_STRING(uapmd::ara::kAraPluginInstanceHandleExtensionId, UAPMD_ARA_PLUGIN_INSTANCE_HANDLE_EXTENSION_ID);
#endif

// ── Engine ────────────────────────────────────────────────────────────────────
UAPMD_CHECK_VALUE(uapmd::SequencerTransportTransition::PositionChanged, UAPMD_SEQUENCER_TRANSPORT_TRANSITION_POSITION_CHANGED);
UAPMD_CHECK_VALUE(uapmd::SequencerTransportTransition::Started, UAPMD_SEQUENCER_TRANSPORT_TRANSITION_STARTED);
UAPMD_CHECK_VALUE(uapmd::SequencerTransportTransition::Stopped, UAPMD_SEQUENCER_TRANSPORT_TRANSITION_STOPPED);
UAPMD_CHECK_VALUE(uapmd::SequencerTransportTransition::Paused, UAPMD_SEQUENCER_TRANSPORT_TRANSITION_PAUSED);
UAPMD_CHECK_VALUE(uapmd::SequencerTransportTransition::Resumed, UAPMD_SEQUENCER_TRANSPORT_TRANSITION_RESUMED);
UAPMD_CHECK_VALUE(uapmd::AudioProcessingStage::Preparation, UAPMD_AUDIO_PROCESSING_STAGE_PREPARATION);
UAPMD_CHECK_VALUE(uapmd::AudioProcessingStage::Track, UAPMD_AUDIO_PROCESSING_STAGE_TRACK);
UAPMD_CHECK_VALUE(uapmd::AudioProcessingStage::Tracks, UAPMD_AUDIO_PROCESSING_STAGE_TRACKS);
UAPMD_CHECK_VALUE(uapmd::AudioProcessingStage::MixAndMaster, UAPMD_AUDIO_PROCESSING_STAGE_MIX_AND_MASTER);
UAPMD_CHECK_VALUE(uapmd::AudioProcessingStage::PostProcessing, UAPMD_AUDIO_PROCESSING_STAGE_POST_PROCESSING);
UAPMD_CHECK_VALUE(uapmd::AudioProcessingStage::Callback, UAPMD_AUDIO_PROCESSING_STAGE_CALLBACK);
UAPMD_CHECK_VALUE(uapmd::OfflineInfiniteTailPolicy::USE_GUARD_AND_SILENCE_STOP, UAPMD_OFFLINE_INFINITE_TAIL_USE_GUARD_AND_SILENCE_STOP);
UAPMD_CHECK_VALUE(uapmd::OfflineInfiniteTailPolicy::LATENCY_FALLBACK, UAPMD_OFFLINE_INFINITE_TAIL_LATENCY_FALLBACK);
UAPMD_CHECK_VALUE(uapmd::OfflineTrackRenderStepState::InProgress, UAPMD_OFFLINE_TRACK_RENDER_STEP_IN_PROGRESS);
UAPMD_CHECK_VALUE(uapmd::OfflineTrackRenderStepState::Complete, UAPMD_OFFLINE_TRACK_RENDER_STEP_COMPLETE);
UAPMD_CHECK_VALUE(uapmd::OfflineTrackRenderStepState::Error, UAPMD_OFFLINE_TRACK_RENDER_STEP_ERROR);
UAPMD_CHECK_VALUE(uapmd::OutputAlignmentMonitoringPolicy::LOW_LATENCY_LIVE_INPUT, UAPMD_OUTPUT_ALIGNMENT_LOW_LATENCY_LIVE_INPUT);
UAPMD_CHECK_VALUE(uapmd::OutputAlignmentMonitoringPolicy::FULLY_COMPENSATED, UAPMD_OUTPUT_ALIGNMENT_FULLY_COMPENSATED);
UAPMD_CHECK_VALUE(uapmd::RealtimeInfiniteTailPolicy::LATENCY_FALLBACK, UAPMD_REALTIME_INFINITE_TAIL_LATENCY_FALLBACK);
UAPMD_CHECK_VALUE(uapmd::RealtimeInfiniteTailPolicy::IMMEDIATE_STOP, UAPMD_REALTIME_INFINITE_TAIL_IMMEDIATE_STOP);
UAPMD_CHECK_VALUE(uapmd::AudioIODeviceChange::UAPMD_AUDIO_DEVICE_CHANGE_ADDED, UAPMD_AUDIO_DEVICE_CHANGE_ADDED);
UAPMD_CHECK_VALUE(uapmd::AudioIODeviceChange::UAPMD_AUDIO_DEVICE_CHANGE_REMOVED, UAPMD_AUDIO_DEVICE_CHANGE_REMOVED);

// ── Plug-in hosting, graph, remidy ────────────────────────────────────────────
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::AudioPluginScanning::ScanningStrategy::Never, UAPMD_SCANNING_STRATEGY_NEVER);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::AudioPluginScanning::ScanningStrategy::Maybe, UAPMD_SCANNING_STRATEGY_MAYBE);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::AudioPluginScanning::ScanningStrategy::Always, UAPMD_SCANNING_STRATEGY_ALWAYS);
UAPMD_CHECK_VALUE(remidy::PluginScanning::ScanningStrategyValue::NEVER, UAPMD_SCANNING_STRATEGY_NEVER);
UAPMD_CHECK_VALUE(remidy::PluginScanning::ScanningStrategyValue::MAYBE, UAPMD_SCANNING_STRATEGY_MAYBE);
UAPMD_CHECK_VALUE(remidy::PluginScanning::ScanningStrategyValue::ALWAYS, UAPMD_SCANNING_STRATEGY_ALWAYS);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::UIThreadNotRequired, UAPMD_UI_THREAD_NOT_REQUIRED);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::UIThreadForInstanceControl, UAPMD_UI_THREAD_FOR_INSTANCE_CONTROL);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::UIThreadForParameters, UAPMD_UI_THREAD_FOR_PARAMETERS);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::UIThreadForState, UAPMD_UI_THREAD_FOR_STATE);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::UIThreadForAllNonAudioOperation, UAPMD_UI_THREAD_FOR_ALL_NON_AUDIO_OPERATION);
UAPMD_CHECK_VALUE(remidy::PluginUIThreadRequirement::None, UAPMD_UI_THREAD_NOT_REQUIRED);
UAPMD_CHECK_VALUE(remidy::PluginUIThreadRequirement::InstanceControl, UAPMD_UI_THREAD_FOR_INSTANCE_CONTROL);
UAPMD_CHECK_VALUE(remidy::PluginUIThreadRequirement::Parameters, UAPMD_UI_THREAD_FOR_PARAMETERS);
UAPMD_CHECK_VALUE(remidy::PluginUIThreadRequirement::State, UAPMD_UI_THREAD_FOR_STATE);
UAPMD_CHECK_VALUE(remidy::PluginUIThreadRequirement::AllNonAudioOperation, UAPMD_UI_THREAD_FOR_ALL_NON_AUDIO_OPERATION);
static_assert(std::is_same_v<std::underlying_type_t<uapmd_plugin_hosting::AudioPluginUIThreadRequirement>, uapmd_ui_thread_requirement_t>);
static_assert(std::is_same_v<std::underlying_type_t<remidy::PluginUIThreadRequirement>, uapmd_ui_thread_requirement_t>);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::FramebufferCursor::Arrow, UAPMD_FBUI_CURSOR_ARROW);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::FramebufferCursor::IBeam, UAPMD_FBUI_CURSOR_IBEAM);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::FramebufferCursor::Crosshair, UAPMD_FBUI_CURSOR_CROSSHAIR);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::FramebufferCursor::Hand, UAPMD_FBUI_CURSOR_HAND);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::FramebufferCursor::SizeHorizontal, UAPMD_FBUI_CURSOR_SIZE_HORIZONTAL);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::FramebufferCursor::SizeVertical, UAPMD_FBUI_CURSOR_SIZE_VERTICAL);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::FramebufferCursor::SizeNESW, UAPMD_FBUI_CURSOR_SIZE_NESW);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::FramebufferCursor::SizeNWSE, UAPMD_FBUI_CURSOR_SIZE_NWSE);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::FramebufferCursor::SizeAll, UAPMD_FBUI_CURSOR_SIZE_ALL);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::FramebufferCursor::Wait, UAPMD_FBUI_CURSOR_WAIT);
UAPMD_CHECK_VALUE(uapmd_plugin_hosting::FramebufferCursor::NotAllowed, UAPMD_FBUI_CURSOR_NOT_ALLOWED);
UAPMD_CHECK_VALUE(uapmd_graph::TrackOutputRoutingTargetType::DISABLED, UAPMD_TRACK_OUTPUT_ROUTING_DISABLED);
UAPMD_CHECK_VALUE(uapmd_graph::TrackOutputRoutingTargetType::MASTER_INPUT_BUS, UAPMD_TRACK_OUTPUT_ROUTING_MASTER_INPUT_BUS);
UAPMD_CHECK_VALUE(uapmd_graph::TrackOutputRoutingTargetType::MAIN_MIX_BUS, UAPMD_TRACK_OUTPUT_ROUTING_MAIN_MIX_BUS);
UAPMD_CHECK_VALUE(remidy::PluginBundlePool::RetentionPolicy::Retain, UAPMD_RETENTION_POLICY_RETAIN);
UAPMD_CHECK_VALUE(remidy::PluginBundlePool::RetentionPolicy::UnloadImmediately, UAPMD_RETENTION_POLICY_UNLOAD_IMMEDIATELY);
UAPMD_CHECK_VALUE(remidy::StatusCode::OK, UAPMD_STATUS_CODE_OK);
UAPMD_CHECK_VALUE(remidy::StatusCode::NOT_IMPLEMENTED, UAPMD_STATUS_CODE_NOT_IMPLEMENTED);
UAPMD_CHECK_VALUE(remidy::StatusCode::BUNDLE_NOT_FOUND, UAPMD_STATUS_CODE_BUNDLE_NOT_FOUND);
UAPMD_CHECK_VALUE(remidy::StatusCode::FAILED_TO_INSTANTIATE, UAPMD_STATUS_CODE_FAILED_TO_INSTANTIATE);
UAPMD_CHECK_VALUE(remidy::StatusCode::ALREADY_INSTANTIATED, UAPMD_STATUS_CODE_ALREADY_INSTANTIATED);
UAPMD_CHECK_VALUE(remidy::StatusCode::FAILED_TO_CONFIGURE, UAPMD_STATUS_CODE_FAILED_TO_CONFIGURE);
UAPMD_CHECK_VALUE(remidy::StatusCode::FAILED_TO_START_PROCESSING, UAPMD_STATUS_CODE_FAILED_TO_START_PROCESSING);
UAPMD_CHECK_VALUE(remidy::StatusCode::FAILED_TO_STOP_PROCESSING, UAPMD_STATUS_CODE_FAILED_TO_STOP_PROCESSING);
UAPMD_CHECK_VALUE(remidy::StatusCode::FAILED_TO_PROCESS, UAPMD_STATUS_CODE_FAILED_TO_PROCESS);
UAPMD_CHECK_VALUE(remidy::StatusCode::UNSUPPORTED_CHANNEL_LAYOUT_REQUESTED, UAPMD_STATUS_CODE_UNSUPPORTED_CHANNEL_LAYOUT_REQUESTED);
UAPMD_CHECK_VALUE(remidy::StatusCode::ALREADY_INVALID_STATE, UAPMD_STATUS_CODE_ALREADY_INVALID_STATE);
UAPMD_CHECK_VALUE(remidy::StatusCode::INVALID_PARAMETER_OPERATION, UAPMD_STATUS_CODE_INVALID_PARAMETER_OPERATION);
UAPMD_CHECK_VALUE(remidy::StatusCode::INSUFFICIENT_MEMORY, UAPMD_STATUS_CODE_INSUFFICIENT_MEMORY);
UAPMD_CHECK_VALUE(remidy::Logger::LogLevel::DIAGNOSTIC, UAPMD_LOG_LEVEL_DIAGNOSTIC);
UAPMD_CHECK_VALUE(remidy::Logger::LogLevel::INFO, UAPMD_LOG_LEVEL_INFO);
UAPMD_CHECK_VALUE(remidy::Logger::LogLevel::WARNING, UAPMD_LOG_LEVEL_WARNING);
UAPMD_CHECK_VALUE(remidy::Logger::LogLevel::ERROR, UAPMD_LOG_LEVEL_ERROR);
UAPMD_CHECK_VALUE(remidy::AudioContentType::Float32, UAPMD_AUDIO_CONTENT_TYPE_FLOAT32);
UAPMD_CHECK_VALUE(remidy::AudioContentType::Float64, UAPMD_AUDIO_CONTENT_TYPE_FLOAT64);
UAPMD_CHECK_VALUE(remidy::PER_NOTE_CONTROLLER_NONE, UAPMD_PER_NOTE_CONTROLLER_NONE);
UAPMD_CHECK_VALUE(remidy::PER_NOTE_CONTROLLER_PER_CHANNEL, UAPMD_PER_NOTE_CONTROLLER_PER_CHANNEL);
UAPMD_CHECK_VALUE(remidy::PER_NOTE_CONTROLLER_PER_NOTE, UAPMD_PER_NOTE_CONTROLLER_PER_NOTE);
UAPMD_CHECK_VALUE(remidy::PER_NOTE_CONTROLLER_PER_GROUP, UAPMD_PER_NOTE_CONTROLLER_PER_GROUP);
UAPMD_CHECK_VALUE(remidy::PER_NOTE_CONTROLLER_PER_EXTRA, UAPMD_PER_NOTE_CONTROLLER_PER_EXTRA);
#if UAPMD_C_API_HAS_ARA
UAPMD_CHECK_VALUE(uapmd::ara::AraStatus::Ok, UAPMD_ARA_STATUS_OK);
UAPMD_CHECK_VALUE(uapmd::ara::AraStatus::UnsupportedPlugin, UAPMD_ARA_STATUS_UNSUPPORTED_PLUGIN);
UAPMD_CHECK_VALUE(uapmd::ara::AraStatus::InvalidDocument, UAPMD_ARA_STATUS_INVALID_DOCUMENT);
UAPMD_CHECK_VALUE(uapmd::ara::AraStatus::InvalidObject, UAPMD_ARA_STATUS_INVALID_OBJECT);
UAPMD_CHECK_VALUE(uapmd::ara::AraStatus::BackendError, UAPMD_ARA_STATUS_BACKEND_ERROR);
UAPMD_CHECK_VALUE(uapmd::ara::AraStatus::Cancelled, UAPMD_ARA_STATUS_CANCELLED);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentKind::Unknown, UAPMD_ARA_CONTENT_KIND_UNKNOWN);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentKind::AudioSourceSamples, UAPMD_ARA_CONTENT_KIND_AUDIO_SOURCE_SAMPLES);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentKind::AudioSourcePeaks, UAPMD_ARA_CONTENT_KIND_AUDIO_SOURCE_PEAKS);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentKind::TempoMap, UAPMD_ARA_CONTENT_KIND_TEMPO_MAP);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentKind::TimeSignatures, UAPMD_ARA_CONTENT_KIND_TIME_SIGNATURES);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentKind::ClipMarkers, UAPMD_ARA_CONTENT_KIND_CLIP_MARKERS);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentKind::AudioWarps, UAPMD_ARA_CONTENT_KIND_AUDIO_WARPS);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentKind::Notes, UAPMD_ARA_CONTENT_KIND_NOTES);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentKind::Chords, UAPMD_ARA_CONTENT_KIND_CHORDS);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentKind::Keys, UAPMD_ARA_CONTENT_KIND_KEYS);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentKind::Lyrics, UAPMD_ARA_CONTENT_KIND_LYRICS);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentScope::AudioSource, UAPMD_ARA_CONTENT_SCOPE_AUDIO_SOURCE);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentScope::AudioModification, UAPMD_ARA_CONTENT_SCOPE_AUDIO_MODIFICATION);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentScope::PlaybackRegion, UAPMD_ARA_CONTENT_SCOPE_PLAYBACK_REGION);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentGrade::Initial, UAPMD_ARA_CONTENT_GRADE_INITIAL);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentGrade::Detected, UAPMD_ARA_CONTENT_GRADE_DETECTED);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentGrade::Adjusted, UAPMD_ARA_CONTENT_GRADE_ADJUSTED);
UAPMD_CHECK_VALUE(uapmd::ara::AraContentGrade::Approved, UAPMD_ARA_CONTENT_GRADE_APPROVED);
UAPMD_CHECK_VALUE(uapmd::ara::AraPluginInstanceHandleKind::VST3Factory, UAPMD_ARA_HANDLE_KIND_VST3_FACTORY);
UAPMD_CHECK_VALUE(uapmd::ara::AraPluginInstanceHandleKind::VST3Component, UAPMD_ARA_HANDLE_KIND_VST3_COMPONENT);
UAPMD_CHECK_VALUE(uapmd::ara::AraPluginInstanceHandleKind::VST3AudioProcessor, UAPMD_ARA_HANDLE_KIND_VST3_AUDIO_PROCESSOR);
UAPMD_CHECK_VALUE(uapmd::ara::AraPluginInstanceHandleKind::VST3Unknown, UAPMD_ARA_HANDLE_KIND_VST3_UNKNOWN);
UAPMD_CHECK_VALUE(uapmd::ara::AraPluginInstanceHandleKind::CLAPPlugin, UAPMD_ARA_HANDLE_KIND_CLAP_PLUGIN);
UAPMD_CHECK_VALUE(uapmd::ara::AraPluginInstanceHandleKind::AudioUnitV2, UAPMD_ARA_HANDLE_KIND_AUDIO_UNIT_V2);
UAPMD_CHECK_VALUE(uapmd::ara::AraPluginInstanceHandleKind::AudioUnitV3, UAPMD_ARA_HANDLE_KIND_AUDIO_UNIT_V3);
UAPMD_CHECK_VALUE(uapmd::ara::AraPluginInstanceHandleKind::AudioUnitV3BridgedV2, UAPMD_ARA_HANDLE_KIND_AUDIO_UNIT_V3_BRIDGED_V2);
UAPMD_CHECK_VALUE(uapmd::ara::AraPluginInstanceHandleKind::AAPRemotePluginInstance, UAPMD_ARA_HANDLE_KIND_AAP_REMOTE_PLUGIN_INSTANCE);
#endif

// ── Data ──────────────────────────────────────────────────────────────────────
UAPMD_CHECK_VALUE(uapmd::ProjectObjectKind::Track, UAPMD_PROJECT_OBJECT_TRACK);
UAPMD_CHECK_VALUE(uapmd::ProjectObjectKind::Clip, UAPMD_PROJECT_OBJECT_CLIP);
UAPMD_CHECK_VALUE(uapmd::ProjectObjectKind::Note, UAPMD_PROJECT_OBJECT_NOTE);
UAPMD_CHECK_VALUE(uapmd::ProjectObjectKind::AutomationPoint, UAPMD_PROJECT_OBJECT_AUTOMATION_POINT);
UAPMD_CHECK_VALUE(uapmd::UapmdClipMoveResult::Success, UAPMD_CLIP_MOVE_SUCCESS);
UAPMD_CHECK_VALUE(uapmd::UapmdClipMoveResult::Rejected, UAPMD_CLIP_MOVE_REJECTED);
UAPMD_CHECK_VALUE(uapmd::UapmdClipMoveResult::Failed, UAPMD_CLIP_MOVE_FAILED);
static_assert(std::is_same_v<std::underlying_type_t<uapmd::MidiAutomationEvent::Type>, uapmd_midi_automation_event_type_t>);
UAPMD_CHECK_VALUE(uapmd::MidiAutomationEvent::Type::PitchBend, UAPMD_MIDI_AUTOMATION_PITCH_BEND);
UAPMD_CHECK_VALUE(uapmd::MidiAutomationEvent::Type::PerNotePitchBend, UAPMD_MIDI_AUTOMATION_PER_NOTE_PITCH_BEND);
UAPMD_CHECK_VALUE(uapmd::MidiAutomationEvent::Type::ChannelPressure, UAPMD_MIDI_AUTOMATION_CHANNEL_PRESSURE);
UAPMD_CHECK_VALUE(uapmd::MidiAutomationEvent::Type::PolyPressure, UAPMD_MIDI_AUTOMATION_POLY_PRESSURE);
UAPMD_CHECK_VALUE(uapmd::MidiAutomationEvent::Type::ControlChange, UAPMD_MIDI_AUTOMATION_CONTROL_CHANGE);
UAPMD_CHECK_VALUE(uapmd::MidiAutomationEvent::Type::RPN, UAPMD_MIDI_AUTOMATION_RPN);
UAPMD_CHECK_VALUE(uapmd::MidiAutomationEvent::Type::NRPN, UAPMD_MIDI_AUTOMATION_NRPN);
UAPMD_CHECK_VALUE(uapmd::MidiAutomationEvent::Type::PerNoteParameter, UAPMD_MIDI_AUTOMATION_PER_NOTE_PARAMETER);
UAPMD_CHECK_VALUE(uapmd::SourceNodeType::AudioFileSource, UAPMD_SOURCE_NODE_AUDIO_FILE);
UAPMD_CHECK_VALUE(uapmd::SourceNodeType::DeviceInput, UAPMD_SOURCE_NODE_DEVICE_INPUT);
UAPMD_CHECK_VALUE(uapmd::SourceNodeType::MidiClipSource, UAPMD_SOURCE_NODE_MIDI_CLIP);
UAPMD_CHECK_VALUE(uapmd::SourceNodeType::Generator, UAPMD_SOURCE_NODE_GENERATOR);

// ── App model ─────────────────────────────────────────────────────────────────
UAPMD_CHECK_VALUE(uapmd_app::AppModel::TrackLayoutChange::Type::Added, UAPMD_TRACK_LAYOUT_CHANGE_ADDED);
UAPMD_CHECK_VALUE(uapmd_app::AppModel::TrackLayoutChange::Type::Removed, UAPMD_TRACK_LAYOUT_CHANGE_REMOVED);
UAPMD_CHECK_VALUE(uapmd_app::AppModel::TrackLayoutChange::Type::Cleared, UAPMD_TRACK_LAYOUT_CHANGE_CLEARED);
UAPMD_CHECK_VALUE(uapmd_app::AppModel::PluginScanRequest::InProcess, UAPMD_PLUGIN_SCAN_IN_PROCESS);
UAPMD_CHECK_VALUE(uapmd_app::AppModel::PluginScanRequest::RemoteProcess, UAPMD_PLUGIN_SCAN_REMOTE_PROCESS);
