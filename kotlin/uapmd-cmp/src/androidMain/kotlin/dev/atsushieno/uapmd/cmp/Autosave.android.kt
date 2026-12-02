package dev.atsushieno.uapmd.cmp

import android.util.Log
import dev.atsushieno.uapmd.AppModel
import dev.atsushieno.uapmd.AppProjectResult
import dev.atsushieno.uapmd.ProjectDocumentEvent
import dev.atsushieno.uapmd.ProjectDocumentEventListener
import dev.atsushieno.uapmd.ProjectSaveOptions
import dev.atsushieno.uapmd.applicationDataDirectory
import dev.atsushieno.uapmd.processQueuedEventLoopTasks
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardCopyOption
import java.util.TreeMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal actual fun createAutosave(model: AppModel): Autosave? = AndroidAutosave.create(model)

private const val Tag = "UAPMD"

// A port of uapmd-app's AndroidSessionPersistence.hpp (uapmd 53db7413), keeping its storage
// layout under <application data directory>/uapmd-autosave:
//   current                 the name of the committed snapshot generation
//   interval                the autosave interval in seconds
//   snapshot-<n>/           one generation: project.uapmd, clips, plugin states, and `sources`
//   media/                  audio copies shared between generations, named snapshot-<n>-<i><ext>

private data class SourceVersion(val size: Long, val modified: Long)

private fun sourceVersion(source: Path) =
    SourceVersion(Files.size(source), Files.getLastModifiedTime(source).to(TimeUnit.NANOSECONDS))

private data class StoredSource(val version: SourceVersion, val name: String)

private typealias Sources = TreeMap<String, StoredSource>

/** std::quoted: `"` and `\` escaped with a backslash. */
// Files.readString/writeString need API 33; minSdk is lower.
private fun readText(path: Path) = String(Files.readAllBytes(path), Charsets.UTF_8)
private fun writeText(path: Path, text: String) { Files.write(path, text.toByteArray(Charsets.UTF_8)) }

private fun quoted(text: String) = "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

/** Reads a generation's `sources`, or null when it is unreadable or malformed. */
private fun readSources(generation: Path?): Sources? {
    val sources = Sources()
    if (generation == null) return sources
    val text = try {
        readText(generation.resolve("sources"))
    } catch (_: IOException) {
        return null
    }
    var i = 0
    fun skipSpace() { while (i < text.length && text[i].isWhitespace()) i++ }
    fun readQuoted(): String? {
        skipSpace()
        if (i >= text.length || text[i] != '"') return null
        i++
        val sb = StringBuilder()
        while (i < text.length && text[i] != '"') {
            if (text[i] == '\\' && i + 1 < text.length) i++
            sb.append(text[i++])
        }
        if (i >= text.length) return null
        i++
        return sb.toString()
    }
    fun readLong(): Long? {
        skipSpace()
        val start = i
        if (i < text.length && text[i] == '-') i++
        while (i < text.length && text[i].isDigit()) i++
        return text.substring(start, i).toLongOrNull()
    }
    while (true) {
        skipSpace()
        if (i >= text.length) break
        val source = readQuoted() ?: return null
        val size = readLong() ?: return null
        val modified = readLong() ?: return null
        val name = readQuoted() ?: return null
        if (Paths.get(name).fileName?.toString() != name || !name.startsWith("snapshot-")) return null
        sources[source] = StoredSource(SourceVersion(size, modified), name)
    }
    return sources
}

private fun replaceTextFile(file: Path, text: String) {
    val temporary = file.resolveSibling(file.fileName.toString() + ".tmp")
    writeText(temporary, text + "\n")
    Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
}

/** One snapshot generation being written. */
private class Save(
    val root: Path,
    val generation: Path,
    val previousSources: Sources,
    val retainedGenerations: Set<Path>
) {
    val sources = Sources()
    val copies = LinkedHashMap<String, Path>()

    /** ProjectSaveOptions.recoveryAudioPath: where the snapshot keeps its copy of [input]. */
    fun audioPath(input: String): String {
        val source = Paths.get(input).toRealPath()
        val key = source.toString()
        val media = root.resolve("media")
        sources[key]?.let { return media.resolve(it.name).toString() }

        val version = sourceVersion(source)
        val previous = previousSources[key]
        val name = when {
            source.parent == media && source.fileName.toString().startsWith("snapshot-") ->
                source.fileName.toString()
            previous != null && previous.version == version && Files.isRegularFile(media.resolve(previous.name)) ->
                previous.name
            else -> {
                val fileName = source.fileName.toString()
                val dot = fileName.lastIndexOf('.')
                val extension = if (dot > 0) fileName.substring(dot) else ""
                val copyName = generation.fileName.toString() + "-" + copies.size + extension
                copies[key] = media.resolve(copyName)
                copyName
            }
        }
        sources[key] = StoredSource(version, name)
        return media.resolve(name).toString()
    }

    fun write() {
        for ((source, target) in copies) {
            val path = Paths.get(source)
            val version = sources.getValue(source).version
            if (sourceVersion(path) != version)
                throw IOException("Audio source changed during autosave: $source")
            Files.copy(path, target)
            if (sourceVersion(path) != version)
                throw IOException("Audio source changed during autosave: $source")
        }
        writeText(generation.resolve("sources"), buildString {
            for ((source, entry) in sources)
                append("${quoted(source)} ${entry.version.size} ${entry.version.modified} ${quoted(entry.name)}\n")
        })
    }

    fun prune() {
        // Keep the committed generation until the new one is published. A recovered
        // document can hold file references until app exit.
        val retainedMedia = sources.values.mapTo(mutableSetOf()) { it.name }
        for (retained in retainedGenerations) {
            val retainedSources = readSources(retained) ?: return
            retainedSources.values.mapTo(retainedMedia) { it.name }
        }
        Files.list(root).use { entries ->
            entries.filter {
                it.fileName.toString().startsWith("snapshot-") && it != generation && it !in retainedGenerations
            }.forEach { runCatching { it.toFile().deleteRecursively() } }
        }
        Files.list(root.resolve("media")).use { entries ->
            entries.filter {
                val name = it.fileName.toString()
                name.startsWith("snapshot-") && name !in retainedMedia
            }.forEach { runCatching { Files.deleteIfExists(it) } }
        }
    }
}

private data class ChangeStamp(val history: Long, val document: Long, val plugin: ULong)

internal class AndroidAutosave private constructor(
    private val model: AppModel,
    private val root: Path,
    private val legacySnapshot: Path
) : Autosave {
    companion object {
        fun create(model: AppModel): AndroidAutosave? {
            val appDirectory = applicationDataDirectory
            if (appDirectory.isEmpty()) return null
            val directory = try {
                Paths.get(appDirectory).toRealPath()
            } catch (e: IOException) {
                Log.e(Tag, "Autosave cannot locate app storage: ${e.message}")
                return null
            }
            return AndroidAutosave(model, directory.resolve("uapmd-autosave"), directory.resolve("android-session.uapmdz"))
        }
    }

    private val timeline = model.sequencer.engine.timeline
    private var currentGeneration: Path? = null
    private val recoveredGenerations = mutableSetOf<Path>()
    private val documentRevision = AtomicLong(0)
    private var checkpoint = ChangeStamp(0, 0, 0u)
    private var pendingStamp = ChangeStamp(0, 0, 0u)
    private var commitEpoch = 0L
    private var pendingEpoch = 0L
    private var pending: Save? = null
    private val result = AtomicReference<AppProjectResult?>(null)
    private var nextSaveMillis = 0L
    private var interval = 30
    override val intervalSeconds: Int get() = interval
    private var paused = false
    private var closed = false

    private val documentListener = object : ProjectDocumentEventListener {
        private fun changed() { documentRevision.incrementAndGet() }
        override fun masterTrackChanged(event: ProjectDocumentEvent) = changed()
        override fun trackAdded(event: ProjectDocumentEvent) = changed()
        override fun trackRemoved(event: ProjectDocumentEvent) = changed()
        override fun trackChanged(event: ProjectDocumentEvent) = changed()
        override fun clipAdded(event: ProjectDocumentEvent) = changed()
        override fun clipRemoved(event: ProjectDocumentEvent) = changed()
        override fun clipChanged(event: ProjectDocumentEvent) = changed()
        override fun audioSourceChanged(event: ProjectDocumentEvent) = changed()
        override fun pluginGraphChanged(event: ProjectDocumentEvent) = changed()
    }
    private val documentListenerHandle: AutoCloseable
    private val projectLoadedHandle: AutoCloseable

    init {
        runCatching { readText(root.resolve("interval")).trim().toInt() }
            .getOrNull()?.takeIf { it >= 0 }?.let { interval = it }
        runCatching { readText(root.resolve("current")).trim() }.getOrNull()?.let { name ->
            if (Paths.get(name).fileName?.toString() == name && name.startsWith("snapshot-") &&
                Files.isRegularFile(root.resolve(name).resolve("project.uapmd")))
                currentGeneration = root.resolve(name)
        }
        documentListenerHandle = timeline.addProjectDocumentEventListener(documentListener)
        projectLoadedHandle = model.addProjectLoadedListener { if (!closed) resetCheckpoint() }
        resetCheckpoint()
    }

    private fun stamp(history: Long) = ChangeStamp(history, documentRevision.get(), model.pluginStateRevision)

    private fun resetCheckpoint() {
        commitEpoch++
        checkpoint = stamp(model.historyState.currentStateId)
        schedule()
    }

    private fun schedule() {
        nextSaveMillis = System.currentTimeMillis() + intervalSeconds * 1000L
    }

    private fun finishSave() {
        val save = pending ?: return
        val r = result.getAndSet(null) ?: return
        pending = null
        if (!r.success) {
            Log.e(Tag, "Autosave failed: ${r.error}")
            return
        }
        if (pendingEpoch != commitEpoch) return
        try {
            replaceTextFile(root.resolve("current"), save.generation.fileName.toString())
            currentGeneration = save.generation
            checkpoint = pendingStamp
            Log.i(Tag, "Autosaved project (${save.copies.size} audio sources copied)")
        } catch (e: IOException) {
            Log.e(Tag, "Autosave commit failed: ${e.message}")
        }
    }

    private fun beginSave() {
        if (closed || intervalSeconds == 0 || paused || pending != null || timeline.hasActiveProjectIO ||
            model.transport.isRecording)
            return
        val history = model.historyState
        val current = stamp(history.currentStateId)
        if (checkpoint == current || history.busy || history.compoundOpen || history.gestureOpen)
            return

        val save = try {
            Files.createDirectories(root.resolve("media"))
            var generationNumber = System.currentTimeMillis() * 1_000_000L
            var generation: Path
            while (true) {
                generation = root.resolve("snapshot-${generationNumber++}")
                try {
                    Files.createDirectory(generation)
                    break
                } catch (_: java.nio.file.FileAlreadyExistsException) {
                }
            }
            val retained = recoveredGenerations.toMutableSet()
            currentGeneration?.let { retained.add(it) }
            Save(root, generation, readSources(currentGeneration) ?: Sources(), retained)
        } catch (e: IOException) {
            Log.e(Tag, "Autosave setup failed: ${e.message}")
            return
        }

        result.set(null)
        pending = save
        pendingStamp = current
        pendingEpoch = commitEpoch

        val trackCount = model.sequencer.engine.trackCount.toInt()
        val options = ProjectSaveOptions(
            excludedTrackIndexes = (0 until trackCount).filter { model.isTrackHidden(it) },
            emitDocumentEvent = false,
            markHistorySaved = false,
            copyMediaFiles = true, // Write current MIDI data into this generation.
            preserveEmptyTracks = true,
            recoveryAudioPath = { source -> save.audioPath(source) }
        )
        timeline.saveProject(save.generation.resolve("project.uapmd").toString(), options) { r ->
            if (!r.success) {
                result.set(AppProjectResult(false, r.error))
                return@saveProject
            }
            Thread {
                try {
                    save.write()
                } catch (e: Exception) {
                    result.set(AppProjectResult(false, e.message ?: e.toString()))
                    return@Thread
                }
                try {
                    save.prune()
                } catch (e: Exception) {
                    Log.w(Tag, "Autosave cleanup failed: ${e.message}")
                }
                result.set(AppProjectResult(true, null))
            }.start()
        }
    }

    override fun setIntervalSeconds(seconds: Int) {
        if (seconds < 0 || seconds == intervalSeconds) return
        try {
            Files.createDirectories(root)
            replaceTextFile(root.resolve("interval"), seconds.toString())
            interval = seconds
            if (seconds == 0) commitEpoch++
            schedule()
        } catch (e: IOException) {
            Log.e(Tag, "Autosave setting failed: ${e.message}")
        }
    }

    override val canLoad: Boolean
        get() = pending == null && !timeline.hasActiveProjectIO && !model.transport.isRecording &&
            (currentGeneration != null || Files.isRegularFile(legacySnapshot))

    override fun setPaused(value: Boolean) { paused = value }

    override fun discardPendingChanges() = resetCheckpoint()

    override fun beginLoad(): String? {
        if (!canLoad) return null
        val generation = currentGeneration ?: return legacySnapshot.toString()
        recoveredGenerations.add(generation)
        return generation.resolve("project.uapmd").toString()
    }

    override fun endLoad(success: Boolean) {
        if (!success) resetCheckpoint()
    }

    override fun tick() {
        finishSave()
        if (intervalSeconds > 0 && System.currentTimeMillis() >= nextSaveMillis) {
            schedule()
            beginSave()
        }
    }

    override fun flush() {
        finishSave()
        var retry = pending != null
        beginSave()
        val deadline = System.currentTimeMillis() + 3000
        while (pending != null && System.currentTimeMillis() < deadline) {
            processQueuedEventLoopTasks()
            finishSave()
            if (pending == null && retry && System.currentTimeMillis() < deadline) {
                retry = false
                beginSave()
            }
            if (pending != null) Thread.sleep(2)
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        runCatching { projectLoadedHandle.close() }
        runCatching { documentListenerHandle.close() }
    }
}
