package dev.atsushieno.uapmd.cmp

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.Density
import dev.atsushieno.uapmd.cmp.ui.DeviceSettings
import org.junit.Assume.assumeTrue
import kotlin.test.Test

/**
 * Device Settings has to show, and keep, the device the engine is using.
 *
 * Its window is discarded when it closes. While the selection lived in the
 * dialog, reopening it showed "System Default" for both directions, and the next
 * change sent that back to the engine, so the output went back to the default
 * device. This picks an output device and a buffer size through the dialog,
 * closes it, and opens it again.
 *
 *   ./gradlew :uapmd-cmp:jvmIntegrationTest --tests '*DeviceSettingsIntegrationTest'
 */
class DeviceSettingsIntegrationTest {
    @Test
    fun aPickedDeviceSurvivesReopeningTheDialog() = runAgainstAppModel { model, check ->
        model.notifyUiReady()
        val host = UapmdHost.attach(model)
        val outputs = host.audioDevices().filter { !it.isInput }
        assumeTrue("needs an audio output device", outputs.isNotEmpty())
        // Any device will do: what is checked is the selection the dialog and
        // the host keep. Which device the engine then opens was checked against
        // the C API separately, and the C API reports no device name back.
        val target = outputs.last()
        println("output devices: ${outputs.map { "${it.index}:${it.name}" }}; picking ${target.name}")

        withDialog(host) { dialog ->
            dialog.click(dialog.buttons("System Default")[1])
            dialog.click(dialog.menuItem(target.name))
            dialog.click(dialog.buttons("${host.audioBufferSize}").single())
            dialog.click(dialog.menuItem("256"))
            check("no error is shown", dialog.texts().none { it.startsWith("Failed") })
        }
        check("the engine took output #${target.index}", host.selectedOutputDevice == target.index)
        check("the engine took 256 frames", host.audioBufferSize == 256)
        check("input stayed on the system default", host.selectedInputDevice == SystemDefaultAudioDevice)

        withDialog(host) { dialog ->
            check("the reopened dialog shows ${target.name} for output",
                dialog.buttons(target.name).size == 1)
            check("the reopened dialog shows the system default for input only",
                dialog.buttons("System Default").size == 1)
            check("the reopened dialog shows 256 frames", dialog.buttons("256").size == 1)
        }

        // It runs a few seconds after app startup, by which time a device may
        // already have been picked.
        host.applyDefaultAudioBufferSize()
        check("the startup buffer size keeps the picked output", host.selectedOutputDevice == target.index)
        check("the startup buffer size applies 512 frames", host.audioBufferSize == 512)
    }
}

private class Dialog(val scene: ImageComposeScene) {
    private var now = 0L

    fun frame() { now += 16_000_000L; scene.render(now) }

    // Menus are popups, which have semantics owners of their own.
    private fun nodes(): List<SemanticsNode> =
        scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }

    private fun SemanticsNode.text(): String =
        config.getOrNull(SemanticsProperties.Text)?.joinToString("") { it.text } ?: ""

    fun texts(): List<String> = nodes().map { it.text() }

    fun buttons(label: String): List<SemanticsNode> =
        nodes().filter { it.text() == label && it.config.getOrNull(SemanticsActions.OnClick) != null }
            .sortedBy { it.boundsInRoot.top }

    fun menuItem(label: String): SemanticsNode =
        buttons(label).singleOrNull() ?: error("Expected one menu item '$label', found ${texts()}")

    fun click(node: SemanticsNode) {
        require(node.config[SemanticsActions.OnClick].action?.invoke() == true)
        repeat(3) { frame() }
    }
}

private fun withDialog(host: UapmdHost, body: (Dialog) -> Unit) {
    val scene = ImageComposeScene(width = 800, height = 900, density = Density(1f))
    try {
        scene.setContent { DeviceSettings(host) }
        val dialog = Dialog(scene)
        repeat(3) { dialog.frame() }
        body(dialog)
    } finally {
        scene.close()
    }
}
