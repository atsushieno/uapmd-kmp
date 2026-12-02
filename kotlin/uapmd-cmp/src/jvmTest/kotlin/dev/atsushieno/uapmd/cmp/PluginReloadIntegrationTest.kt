package dev.atsushieno.uapmd.cmp

import dev.atsushieno.uapmd.AppModel
import dev.atsushieno.uapmd.PluginInstanceConfig
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.test.Test

/**
 * uapmd 08223e4c's plug-in reload through the binding: `AppModel::reloadAllPlugins()`,
 * `isReloadingPlugins()`, and the engine's `pluginReloadBlocker()` / `unloadedPluginState()`.
 * A reload must recreate every plug-in under its existing instance ID and keep the undo
 * history, which is what uapmd-cmp's "Reload all plugins" relies on.
 *
 * Uses a JSFX effect, and says so when the catalogue has none.
 *
 * Run with: ./gradlew :uapmd-cmp:jvmIntegrationTest --tests '*PluginReloadIntegrationTest'
 */
class PluginReloadIntegrationTest {
    @Test
    fun reloadRecreatesPluginsUnderTheirIds() = runAgainstAppModel(::checkPluginReload)
}

private fun reload(model: AppModel): Pair<Boolean, String?> {
    val done = CompletableFuture<String?>()
    model.reloadAllPlugins { done.complete(it) }
    return runCatching { true to done.get(60, TimeUnit.SECONDS) }.getOrElse { false to it.toString() }
}

private fun checkPluginReload(model: AppModel, check: (String, Boolean) -> Unit) {
    model.notifyUiReady()
    model.notifyPersistentStorageReady()
    val engine = model.sequencer.engine

    check("nothing is reloading at rest", !model.isReloadingPlugins && !engine.isReloadingPlugins)
    check("nothing blocks a reload at rest ('${engine.pluginReloadBlocker}')", engine.pluginReloadBlocker.isEmpty())

    // AppModel refuses a reload while the startup scan runs, so wait it out first.
    val scanDeadline = System.currentTimeMillis() + 120_000
    while (model.isScanning && System.currentTimeMillis() < scanDeadline)
        Thread.sleep(100)

    val pluginHost = engine.pluginHost
    val jsfx = (0 until pluginHost.catalogEntryCount.toInt())
        .mapNotNull { pluginHost.getCatalogEntry(it.toUInt()) }
        .firstOrNull { it.format == "JSFX" }
    if (jsfx == null) {
        println("SKIP  no JSFX effect in the catalogue, so nothing checked on a real instance")
        return
    }

    val created = CompletableFuture<Int>()
    model.createPluginInstance(jsfx.format, jsfx.pluginId, -1, PluginInstanceConfig()) { created.complete(it.instanceId) }
    val instanceId = runCatching { created.get(15, TimeUnit.SECONDS) }.getOrDefault(-1)
    check("${jsfx.displayName} is instantiated", instanceId >= 0)
    if (instanceId < 0) return
    val trackIndex = engine.findTrackForInstance(instanceId)
    val instanceBefore = engine.getPluginInstance(instanceId)
    val idsBefore = pluginHost.getInstanceIds().sorted()
    val historyBefore = model.historyState
    // A reload with the engine off, then the switch: JNA used to pass Kotlin's true as the int
    // -1, an invalid C bool that AppModel stored and read back as off after a reload
    // (UapmdTypeMapper fixes that). The device ran while the engine reported itself off.
    val (offDone, offError) = reload(model)
    check("a reload with the engine off completes ($offError)", offDone && offError == null)
    model.setAudioEngineEnabled(true)
    // Turning the engine on completes asynchronously.
    fun waitForEngine(on: Boolean): Boolean {
        val until = System.currentTimeMillis() + 5_000
        while (model.isAudioEngineEnabled != on && System.currentTimeMillis() < until) Thread.sleep(20)
        return model.isAudioEngineEnabled == on
    }
    val engineWasOn = waitForEngine(true)
    check("the audio engine is on before the reload", engineWasOn)

    val (done, error) = reload(model)
    check("the reload completes without an error ($error)", done && error == null)
    check("nothing is reloading afterwards", !model.isReloadingPlugins && !engine.isReloadingPlugins)
    check("the instance IDs are unchanged (${idsBefore} -> ${pluginHost.getInstanceIds().sorted()})",
        pluginHost.getInstanceIds().sorted() == idsBefore)
    check("the instance is back under its ID", engine.getPluginInstance(instanceId) != null)
    check("it is still on its track ($trackIndex)", engine.findTrackForInstance(instanceId) == trackIndex)
    check("no state is left unloaded", engine.unloadedPluginState(instanceId) == null)
    check("the undo history is kept (${historyBefore.currentStateId} -> ${model.historyState.currentStateId})",
        model.historyState.currentStateId == historyBefore.currentStateId &&
            model.historyState.canUndo == historyBefore.canUndo)
    check("the audio engine is back on", waitForEngine(engineWasOn))
    println("instance handle before ${instanceBefore != null}, after ${engine.getPluginInstance(instanceId) != null}")

    model.setAudioEngineEnabled(false)
    model.removePluginInstance(instanceId)
}
