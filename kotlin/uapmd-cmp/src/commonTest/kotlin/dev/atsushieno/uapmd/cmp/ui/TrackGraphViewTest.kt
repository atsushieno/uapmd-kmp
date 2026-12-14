package dev.atsushieno.uapmd.cmp.ui

import dev.atsushieno.uapmd.AudioBusRole
import dev.atsushieno.uapmd.GraphAudioBus
import dev.atsushieno.uapmd.GraphBusType
import dev.atsushieno.uapmd.GraphConnection
import dev.atsushieno.uapmd.GraphEndpoint
import dev.atsushieno.uapmd.GraphEndpointType
import dev.atsushieno.uapmd.GraphNode
import dev.atsushieno.uapmd.GraphNodesResult
import dev.atsushieno.uapmd.GraphOutputProcessing
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The track volume sits after the editable routes (uapmd 0e89a09d), so the editor must
 * draw it connected: Graph Output connections go into it, and it feeds Graph Output.
 */
class TrackGraphViewTest {
    private val bus = GraphAudioBus("main", AudioBusRole.Main, true, "stereo", 2u)
    private fun node(id: String, instanceId: Int, buses: Boolean) = GraphNode(
        id, "type", id, instanceId, false, 0u, 0.0, buses, buses, false,
        if (buses) listOf(bus) else emptyList(), if (buses) listOf(bus) else emptyList(), 0, 0
    )
    private fun graph(vararg nodes: GraphNode) = GraphNodesResult(true, null, nodes.toList(), 1u, 1u, 1u, 1u)
    private fun ep(type: GraphEndpointType, id: String) = GraphEndpoint(type, id, -1, 0u)
    private fun conn(id: Long, source: GraphEndpoint, target: GraphEndpoint, busType: GraphBusType = GraphBusType.Audio) =
        GraphConnection(id, busType, source, target)

    private val plugin = node("plugin:3", 3, true)
    private val volume = node("volume", -1, false)
    private val toPlugin = conn(10, ep(GraphEndpointType.GraphInput, "graph:input"), GraphEndpoint(GraphEndpointType.Plugin, "plugin:3", 3, 0u))
    private val toOutput = conn(11, GraphEndpoint(GraphEndpointType.Plugin, "plugin:3", 3, 0u), ep(GraphEndpointType.GraphOutput, "graph:output"))

    private fun TrackGraphView.nodeLabelled(label: String) = nodes.first { it.label == label }

    @Test
    fun graphOutputConnectionIsDrawnIntoTheOutputChain() {
        val view = buildTrackGraphView(graph(plugin, volume), listOf(toPlugin, toOutput), GraphOutputProcessing(listOf("volume"), false))
        val volumeNode = view.nodeLabelled("volume")
        val link = view.links.single { view.connectionFor(it.id)?.id == 11L }
        assertEquals(volumeNode.inputs.single().id, link.targetPinId)
        assertEquals(listOf(volumeNode.id), view.outputChain)
        assertTrue(volumeNode.inputs.none { it.busType == dev.atsushieno.uapmd.cmp.nodegraph.BusType.Event })
    }

    @Test
    fun outputChainFeedsGraphOutputWithAFixedLink() {
        val view = buildTrackGraphView(graph(plugin, volume), listOf(toPlugin, toOutput), GraphOutputProcessing(listOf("volume"), false))
        val volumeNode = view.nodeLabelled("volume")
        val outputNode = view.nodeLabelled("Graph Output")
        val audioIn = outputNode.inputs.first { it.busType == dev.atsushieno.uapmd.cmp.nodegraph.BusType.Audio }
        val fixed = view.links.single { it.sourcePinId == volumeNode.outputs.single().id }
        assertEquals(audioIn.id, fixed.targetPinId)
        assertTrue(fixed.id < 0)
        assertNull(view.connectionFor(fixed.id), "a fixed link is not a deletable connection")
        assertNull(view.pinFor(audioIn.id), "Graph Output is reached only through the chain")
        assertNull(view.pinFor(volumeNode.outputs.single().id))
    }

    @Test
    fun connectingToTheChainInputTargetsGraphOutput() {
        val view = buildTrackGraphView(graph(plugin, volume), emptyList(), GraphOutputProcessing(listOf("volume"), false))
        val pin = assertNotNull(view.pinFor(view.nodeLabelled("volume").inputs.single().id))
        val endpoint = view.targetEndpoint(pin)
        assertEquals(GraphEndpointType.GraphOutput, endpoint.type)
        assertEquals("graph:output", endpoint.nodeId)
    }

    @Test
    fun implicitPassthroughIsDrawnFromGraphInput() {
        val view = buildTrackGraphView(graph(volume), emptyList(), GraphOutputProcessing(listOf("volume"), true))
        val inputAudio = view.nodeLabelled("Graph Input").outputs.first { it.busType == dev.atsushieno.uapmd.cmp.nodegraph.BusType.Audio }
        val link = view.links.single { it.sourcePinId == inputAudio.id }
        assertEquals(view.nodeLabelled("volume").inputs.single().id, link.targetPinId)
        assertTrue(link.id < 0)
    }

    @Test
    fun withoutOutputProcessingGraphOutputStaysEditable() {
        val view = buildTrackGraphView(graph(plugin, volume), listOf(toPlugin, toOutput), null)
        val outputNode = view.nodeLabelled("Graph Output")
        val audioIn = outputNode.inputs.first { it.busType == dev.atsushieno.uapmd.cmp.nodegraph.BusType.Audio }
        assertEquals(audioIn.id, view.links.single { view.connectionFor(it.id)?.id == 11L }.targetPinId)
        assertNotNull(view.pinFor(audioIn.id))
        assertTrue(view.outputChain.isEmpty())
    }
}
