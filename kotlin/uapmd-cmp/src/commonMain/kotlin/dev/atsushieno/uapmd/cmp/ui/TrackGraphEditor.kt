package dev.atsushieno.uapmd.cmp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import dev.atsushieno.uapmd.GraphBusType
import dev.atsushieno.uapmd.GraphConnection
import dev.atsushieno.uapmd.GraphEndpoint
import dev.atsushieno.uapmd.GraphEndpointType
import dev.atsushieno.uapmd.GraphNodesResult
import dev.atsushieno.uapmd.GraphOutputProcessing
import dev.atsushieno.uapmd.cmp.UapmdHost
import dev.atsushieno.uapmd.cmp.nodegraph.BusType
import dev.atsushieno.uapmd.cmp.nodegraph.GraphLink
import dev.atsushieno.uapmd.cmp.nodegraph.GraphNode
import dev.atsushieno.uapmd.cmp.nodegraph.GraphPin
import dev.atsushieno.uapmd.cmp.nodegraph.NodeGraphEditor

private const val GraphInputKey = "graph:input"
private const val GraphOutputKey = "graph:output"

/**
 * A pin's full identity, as `PluginGraphEditor::pinKeyForDescriptor` keys it (:172): by
 * node id (instance id is -1 for both endpoints and every built-in node), bus type and
 * bus index separately (both bus types number from 0), and direction.
 */
internal data class TrackGraphPin(
    val nodeId: String,
    val endpointType: GraphEndpointType,
    val instanceId: Int,
    val busType: GraphBusType,
    val isInput: Boolean,
    val busIndex: UInt
) {
    fun toEndpoint() = GraphEndpoint(endpointType, nodeId, instanceId, busIndex)
}

/**
 * What the canvas draws for a track graph. Only editable pins resolve through [pinFor] and
 * only real connections through [connectionFor]; the fixed output chain is drawn but inert.
 */
internal class TrackGraphView(
    val nodes: List<GraphNode>,
    val links: List<GraphLink>,
    /** Canvas node ids of the output processors, in signal order. */
    val outputChain: List<Int>,
    private val editablePins: Map<Int, TrackGraphPin>,
    private val linkConnections: Map<Int, GraphConnection>,
    private val outputChainInput: String?
) {
    fun pinFor(pinId: Int): TrackGraphPin? = editablePins[pinId]
    fun connectionFor(linkId: Int): GraphConnection? = linkConnections[linkId]

    /** The first output processor's audio input stands for the graph output (:547). */
    fun targetEndpoint(pin: TrackGraphPin): GraphEndpoint =
        if (outputChainInput != null && pin.nodeId == outputChainInput)
            GraphEndpoint(GraphEndpointType.GraphOutput, GraphOutputKey, -1, pin.busIndex)
        else pin.toEndpoint()
}

/**
 * Builds the canvas model as uapmd-app's `PluginGraphEditor::renderGraph` draws it.
 *
 * The graph's built-in output processors (the track volume) sit after the editable routes,
 * so a connection to Graph Output is drawn into the first of them and the chain is drawn
 * on to Graph Output with fixed links (uapmd 0e89a09d).
 */
internal fun buildTrackGraphView(
    graph: GraphNodesResult,
    connections: List<GraphConnection>,
    output: GraphOutputProcessing?
): TrackGraphView {
    val outputNodes = output?.audioNodeIds.orEmpty()
    val pinIds = mutableMapOf<TrackGraphPin, Int>()
    val editable = mutableMapOf<Int, TrackGraphPin>()
    fun pinId(d: TrackGraphPin, isEditable: Boolean): Int =
        pinIds.getOrPut(d) { pinIds.size + 1 }.also { if (isEditable) editable[it] = d }

    val nodeIds = mutableMapOf<String, Int>()
    fun nodeId(key: String): Int = nodeIds.getOrPut(key) { nodeIds.size + 1 }

    fun keyOf(n: dev.atsushieno.uapmd.GraphNode) =
        n.nodeId.ifEmpty { if (n.instanceId >= 0) "plugin:${n.instanceId}" else "" }
    val instanceOf = graph.nodes.associate { keyOf(it) to it.instanceId }

    fun pinsFor(
        nodeKey: String,
        endpointType: GraphEndpointType,
        instanceId: Int,
        audioCount: UInt,
        eventCount: UInt,
        isInput: Boolean,
        isEditable: Boolean = true
    ): List<GraphPin> {
        val out = mutableListOf<GraphPin>()
        fun pin(busType: GraphBusType, bus: Int) =
            pinId(TrackGraphPin(nodeKey, endpointType, instanceId, busType, isInput, bus.toUInt()), isEditable)
        // Event pins first on the input side, last on the output side: the order
        // uapmd-app draws them in (PluginGraphEditor.cpp:353-415).
        if (isInput) repeat(eventCount.toInt()) { bus ->
            out += GraphPin(pin(GraphBusType.Event, bus), "Event In $bus", true, BusType.Event)
        }
        repeat(audioCount.toInt()) { bus ->
            out += GraphPin(pin(GraphBusType.Audio, bus), if (isInput) "Audio In $bus" else "Audio Out $bus", isInput)
        }
        if (!isInput) repeat(eventCount.toInt()) { bus ->
            out += GraphPin(pin(GraphBusType.Event, bus), "Event Out $bus", false, BusType.Event)
        }
        return out
    }

    val nodes = mutableListOf<GraphNode>()
    // The graph's own two endpoints. Their direction is inverted: what the graph
    // takes in is what the nodes inside it read from, so Graph Input has outputs.
    nodes += GraphNode(
        id = nodeId(GraphInputKey), label = "Graph Input",
        inputs = emptyList(),
        outputs = pinsFor(
            GraphInputKey, GraphEndpointType.GraphInput, -1,
            graph.graphAudioInputBusCount, graph.graphEventInputBusCount, isInput = false
        )
    )
    graph.nodes.forEach { n ->
        val key = keyOf(n)
        val chainIndex = outputNodes.indexOf(key)
        val inputs: List<GraphPin>
        val outputs: List<GraphPin>
        if (chainIndex >= 0) {
            // An output processor carries the graph's output buses through; only the
            // first one's input is connectable, and it stands for Graph Output.
            val busCount = graph.graphAudioOutputBusCount
            inputs = pinsFor(key, GraphEndpointType.Plugin, n.instanceId, busCount, 0u, true, chainIndex == 0)
            outputs = pinsFor(key, GraphEndpointType.Plugin, n.instanceId, busCount, 0u, false, false)
        } else {
            // uapmd-app's pin rules, applied here because they are presentation
            // (PluginGraphEditor.cpp:353-450): a hosted plugin shows a pin per *enabled*
            // audio bus and at most one event pin per direction, while a node with no
            // buses of its own takes the graph's own layout.
            val audioIn: UInt
            val audioOut: UInt
            val eventIn: UInt
            val eventOut: UInt
            if (n.hasAudioBuses) {
                audioIn = n.audioInputBuses.count { it.enabled }.toUInt()
                audioOut = n.audioOutputBuses.count { it.enabled }.toUInt()
                eventIn = if (n.hasEventInputs) 1u else 0u
                eventOut = if (n.hasEventOutputs) 1u else 0u
            } else {
                audioIn = graph.graphAudioInputBusCount
                audioOut = graph.graphAudioOutputBusCount
                eventIn = graph.graphEventInputBusCount
                eventOut = graph.graphEventOutputBusCount
            }
            inputs = pinsFor(key, GraphEndpointType.Plugin, n.instanceId, audioIn, eventIn, isInput = true)
            outputs = pinsFor(key, GraphEndpointType.Plugin, n.instanceId, audioOut, eventOut, isInput = false)
        }
        nodes += GraphNode(nodeId(key), n.displayName.ifEmpty { key }, inputs, outputs)
    }
    nodes += GraphNode(
        id = nodeId(GraphOutputKey), label = "Graph Output",
        inputs = pinsFor(
            GraphOutputKey, GraphEndpointType.GraphOutput, -1,
            graph.graphAudioOutputBusCount, graph.graphEventOutputBusCount, isInput = true,
            isEditable = outputNodes.isEmpty()
        ),
        outputs = emptyList()
    )

    // Links come after the nodes so that every pin a connection names is interned; a
    // connection that still misses one names a bus the graph no longer reports, and is
    // dropped rather than drawn to a phantom pin.
    val chainInputKey = outputNodes.firstOrNull()
    fun audioIn(key: String?, bus: UInt) =
        if (key == null) TrackGraphPin(GraphOutputKey, GraphEndpointType.GraphOutput, -1, GraphBusType.Audio, true, bus)
        else TrackGraphPin(key, GraphEndpointType.Plugin, instanceOf[key] ?: -1, GraphBusType.Audio, true, bus)

    val links = mutableListOf<GraphLink>()
    val linkConnections = mutableMapOf<Int, GraphConnection>()
    connections.forEachIndexed { i, c ->
        if (c.source.resolvedNodeId in outputNodes || c.target.resolvedNodeId in outputNodes)
            return@forEachIndexed
        val source = TrackGraphPin(
            c.source.resolvedNodeId, c.source.type, c.source.instanceId, c.busType, false, c.source.busIndex
        )
        val target =
            if (c.busType == GraphBusType.Audio && c.target.type == GraphEndpointType.GraphOutput)
                audioIn(chainInputKey, c.target.busIndex)
            else TrackGraphPin(
                c.target.resolvedNodeId, c.target.type, c.target.instanceId, c.busType, true, c.target.busIndex
            )
        val s = pinIds[source] ?: return@forEachIndexed
        val t = pinIds[target] ?: return@forEachIndexed
        links += GraphLink(i + 1, s, t)
        linkConnections[i + 1] = c
    }

    // Fixed links take negative ids, so they never resolve to a connection.
    var fixedLinkId = -1
    fun span(source: (UInt) -> TrackGraphPin, target: (UInt) -> TrackGraphPin, busCount: UInt) {
        for (bus in 0u until busCount) {
            val s = pinIds[source(bus)] ?: continue
            val t = pinIds[target(bus)] ?: continue
            links += GraphLink(fixedLinkId--, s, t)
        }
    }
    if (output?.implicitAudioPassthrough == true)
        span(
            { TrackGraphPin(GraphInputKey, GraphEndpointType.GraphInput, -1, GraphBusType.Audio, false, it) },
            { audioIn(chainInputKey, it) },
            minOf(graph.graphAudioInputBusCount, graph.graphAudioOutputBusCount)
        )
    var downstream: String? = null
    for (key in outputNodes.asReversed()) {
        val target = downstream
        span(
            { TrackGraphPin(key, GraphEndpointType.Plugin, instanceOf[key] ?: -1, GraphBusType.Audio, false, it) },
            { audioIn(target, it) },
            graph.graphAudioOutputBusCount
        )
        downstream = key
    }

    return TrackGraphView(
        nodes, links, outputNodes.mapNotNull { nodeIds[it] }, editable, linkConnections, chainInputKey
    )
}

/**
 * uapmd-app's per-track Plugin Graph Editor, on the ported NodeGraph canvas.
 *
 * A track starts on the simple linear chain; editing requires switching it to
 * the editable graph first, which is what "Use Editor Graph" does.
 *
 * The C API reports the graph as the C++ API models it — every bus, with its own
 * `enabled` flag — so which buses earn a pin is decided in [buildTrackGraphView].
 */
@Composable
fun TrackGraphEditor(host: UapmdHost, trackIndex: Int) {
    var revision by remember { mutableStateOf(0) }
    var status by remember { mutableStateOf<String?>(null) }

    // Opening the editor converts the track to the editable DAG, as uapmd-app does
    // before it ever shows the window (`PluginGraphEditor::showTrack`, :131). It runs a
    // project command, which uapmd refuses off the model thread, so not in the background.
    LaunchedEffect(trackIndex) {
        if (!host.model.ensureTrackUsesEditorGraph(trackIndex))
            status = "Could not switch this track to the editor graph."
        revision++
    }

    val connections = remember(trackIndex, revision) { host.model.getTrackGraphConnections(trackIndex) }
    val graph = remember(trackIndex, revision) { host.model.getTrackGraphNodes(trackIndex) }
    val output = remember(trackIndex, revision) { host.trackGraphOutputProcessing(trackIndex) }
    val view = remember(connections, graph, output) {
        buildTrackGraphView(graph, connections.connections, output)
    }

    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MetalButton(onClick = {
                status = if (host.model.ensureTrackUsesEditorGraph(trackIndex)) null
                else "Could not switch this track to the editor graph."
                revision++
            }) { Text("Use Editor Graph") }
            MetalButton(onClick = {
                status = if (host.model.revertTrackToSimpleGraph(trackIndex)) null
                else "Could not revert to the simple graph."
                revision++
            }) { Text("Revert to Simple Graph") }
        }
        Text(
            "track $trackIndex · ${graph.nodes.size} node(s) · ${connections.connections.size} connection(s)" +
                (connections.error?.let { " · $it" } ?: "") + (graph.error?.let { " · $it" } ?: ""),
            style = MaterialTheme.typography.bodySmall
        )
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }

        NodeGraphEditor(
            nodes = view.nodes,
            links = view.links,
            modifier = Modifier.fillMaxSize(),
            chain = view.outputChain,
            onLinkCreated = { sourcePinId, targetPinId ->
                var source = view.pinFor(sourcePinId)
                var target = view.pinFor(targetPinId)
                // Dragged output-to-input or input-to-output; uapmd-app swaps
                // rather than refuse (PluginGraphEditor.cpp:494).
                if (source != null && target != null && source.isInput && !target.isInput) {
                    val t = source; source = target; target = t
                }
                when {
                    source == null || target == null -> Unit
                    source.isInput || !target.isInput -> Unit
                    source.busType != target.busType ->
                        status = "An audio pin cannot connect to an event pin."
                    else -> {
                        val r = host.model.connectTrackGraph(
                            trackIndex,
                            GraphConnection(0L, source.busType, source.toEndpoint(), view.targetEndpoint(target))
                        )
                        status = r.error
                        revision++
                    }
                }
            },
            onLinkDeleted = { linkId ->
                view.connectionFor(linkId)?.let { c ->
                    val r = host.model.disconnectTrackGraphConnection(trackIndex, c.id)
                    status = r.error
                    revision++
                }
            }
        )
    }
}
