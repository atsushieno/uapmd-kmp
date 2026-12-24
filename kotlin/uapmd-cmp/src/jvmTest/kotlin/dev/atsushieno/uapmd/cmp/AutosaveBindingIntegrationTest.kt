package dev.atsushieno.uapmd.cmp

import dev.atsushieno.uapmd.AppModel
import dev.atsushieno.uapmd.AppProjectResult
import dev.atsushieno.uapmd.OfflineRenderSettings
import dev.atsushieno.uapmd.ProjectDocumentEvent
import dev.atsushieno.uapmd.ProjectDocumentEventKind
import dev.atsushieno.uapmd.ProjectDocumentEventListener
import dev.atsushieno.uapmd.ProjectResult
import dev.atsushieno.uapmd.ProjectSaveOptions
import dev.atsushieno.uapmd.TimelinePosition
import dev.atsushieno.uapmd.createAudioFileReader
import java.io.File
import java.util.Collections
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.io.path.createTempDirectory
import kotlin.test.Test

/**
 * What uapmd-cmp's Android autosave (a port of uapmd-app's `AndroidSessionPersistence`) needs
 * from the binding, exercised on the JVM: `TimelineFacade::saveProject` with
 * `ProjectSaveOptions` (including the `recovery_audio_path` mapping uapmd 53db7413 added),
 * `hasActiveProjectIO`, the project document events and revision, `AppModel::projectLoaded`,
 * `pluginStateRevision`, and `loadProjectFromResolvedPath(bundleMediaOnSave)`.
 *
 * Run with: ./gradlew :uapmd-cmp:jvmIntegrationTest --tests '*AutosaveBindingIntegrationTest'
 */
class AutosaveBindingIntegrationTest {
    @Test
    fun recoverySnapshotsSaveAndLoadThroughTheBinding() = runAgainstAppModel(::checkRecoverySnapshot)
}

private fun <T> CompletableFuture<T>.await(label: String): T? =
    runCatching { get(30, TimeUnit.SECONDS) }.onFailure { println("TIMEOUT/ERROR  $label: $it") }.getOrNull()

private fun checkRecoverySnapshot(model: AppModel, check: (String, Boolean) -> Unit) {
    model.notifyUiReady()
    model.notifyPersistentStorageReady()
    val engine = model.sequencer.engine
    val timeline = engine.timeline
    val work = createTempDirectory("uapmd-autosave-test").toFile()
    try {
        check("no project IO at rest", !timeline.hasActiveProjectIO)
        println("plugin state revision ${model.pluginStateRevision}")

        val wavPath = File(work, "source.wav").path
        val events = Collections.synchronizedList(mutableListOf<Int>())
        var transactions = 0
        var addedFile: String? = null
        var sourceNodeId: Any? = null
        val listener = timeline.addProjectDocumentEventListener(object : ProjectDocumentEventListener {
            override fun transactionBegan() { transactions++ }
            override fun clipAdded(event: ProjectDocumentEvent) {
                events += event.kind
                if (event.details["source.file"] == wavPath) {
                    addedFile = wavPath
                    sourceNodeId = event.details["source-node-id"]
                }
            }
            override fun trackAdded(event: ProjectDocumentEvent) { events += event.kind }
            override fun projectLoaded(event: ProjectDocumentEvent) { events += event.kind }
            override fun projectSaved(event: ProjectDocumentEvent) { events += event.kind }
        })
        var projectLoadedCalls = 0
        val loadedListener = model.addProjectLoadedListener { projectLoadedCalls++ }

        // An audio source to map: a short render of the (silent) project.
        val wav = File(wavPath)
        val rendered = engine.renderOffline(
            OfflineRenderSettings(outputPath = wav.path, startSeconds = 0.0, endSeconds = 0.5, sampleRate = model.sampleRate)
        )
        check("an audio source is rendered (${rendered.errorMessage})", rendered.success && wav.isFile)

        val revisionBefore = timeline.projectDocumentRevision
        if (model.timelineTrackCount.toInt() == 0)
            engine.addEmptyTrack()
        val added = timeline.addAudioClip(0, TimelinePosition(0L, 0.0), createAudioFileReader(wav.path), wav.path)
        check("an audio clip is added (${added.error})", added.success)
        val midi = defaultMidiFile()
        if (midi.isFile)
            timeline.addMidiClipFromFile(0, TimelinePosition(0L, 0.0), midi.path)
        check("the document revision advances with edits (${revisionBefore} -> ${timeline.projectDocumentRevision})",
            timeline.projectDocumentRevision > revisionBefore)
        check("the listener saw the clip being added (${events})", ProjectDocumentEventKind.ClipAdded in events)
        check("the event's details name the added file ($addedFile)", addedFile == wav.path)
        check("a number in the details arrives as one ($sourceNodeId)", sourceNodeId is Long)
        check("events arrive in transactions ($transactions)", transactions > 0)

        // A recovery snapshot, as the autosave writes it.
        val snapshot = File(work, "snapshot-1").apply { mkdirs() }
        val media = File(work, "media").apply { mkdirs() }
        val mapped = mutableListOf<String>()
        val dirtyBefore = model.historyState.dirty
        events.clear()
        val saved = CompletableFuture<ProjectResult>()
        timeline.saveProject(File(snapshot, "project.uapmd").path, ProjectSaveOptions(
            emitDocumentEvent = false,
            markHistorySaved = false,
            copyMediaFiles = true,
            preserveEmptyTracks = true,
            recoveryAudioPath = { source ->
                mapped += source
                val copy = File(media, "snapshot-1-${mapped.size - 1}.wav")
                File(source).copyTo(copy, overwrite = true)
                copy.path
            }
        )) { saved.complete(it) }
        val savedResult = saved.await("save")
        check("the snapshot is saved (${savedResult?.error})", savedResult?.success == true)
        check("the audio source went through recoveryAudioPath ($mapped)",
            mapped.any { File(it).canonicalPath == wav.canonicalPath })
        val projectText = File(snapshot, "project.uapmd").takeIf { it.isFile }?.readText().orEmpty()
        check("the saved project refers to the mapped copy", projectText.contains("snapshot-1-0.wav"))
        check("emitDocumentEvent=false: no ProjectSaved event (${events})", ProjectDocumentEventKind.ProjectSaved !in events)
        check("markHistorySaved=false: the dirty state is unchanged", model.historyState.dirty == dirtyBefore)
        check("no project IO once the save reported", !timeline.hasActiveProjectIO)

        // A mapping that throws fails the save with its message.
        val failed = CompletableFuture<ProjectResult>()
        timeline.saveProject(File(work, "snapshot-2/project.uapmd").path,
            ProjectSaveOptions(copyMediaFiles = true, recoveryAudioPath = { throw IllegalStateException("no room") })) {
            failed.complete(it)
        }
        val failedResult = failed.await("failing save")
        check("a throwing recoveryAudioPath fails the save (${failedResult?.error})",
            failedResult?.success == false && failedResult.error.orEmpty().contains("no room"))

        // Loading the snapshot back, as "Load from autosave" does.
        events.clear()
        val loaded = CompletableFuture<AppProjectResult>()
        model.loadProjectFromResolvedPath(File(snapshot, "project.uapmd").path, bundleMediaOnSave = true) {
            loaded.complete(it)
        }
        val loadedResult = loaded.await("load")
        check("the snapshot loads (${loadedResult?.error})", loadedResult?.success == true)
        check("AppModel::projectLoaded fired ($projectLoadedCalls)", projectLoadedCalls == 1)
        check("the listener saw ProjectLoaded (${events})", ProjectDocumentEventKind.ProjectLoaded in events)
        val reloadedClips = runCatching { model.getTimelineTrack(0u).getClips() }.getOrDefault(emptyList())
        check("the loaded audio clip points at the snapshot's copy (${reloadedClips.map { it.filepath }})",
            reloadedClips.any { it.filepath.contains("snapshot-1-0.wav") })

        // Closed listeners hear nothing more.
        loadedListener.close()
        listener.close()
        events.clear()
        model.newProject()
        check("a closed projectLoaded listener is not called ($projectLoadedCalls)", projectLoadedCalls == 1)
        check("a closed document listener is not called (${events})", events.isEmpty())
    } finally {
        work.deleteRecursively()
    }
}
