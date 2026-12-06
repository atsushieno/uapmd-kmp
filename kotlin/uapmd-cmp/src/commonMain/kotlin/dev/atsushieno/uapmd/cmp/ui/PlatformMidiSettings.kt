package dev.atsushieno.uapmd.cmp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.atsushieno.uapmd.MidiPortDirection
import dev.atsushieno.uapmd.MidiPortInfo
import dev.atsushieno.uapmd.MidiPortTrackConnection
import dev.atsushieno.uapmd.SequencerEngine
import dev.atsushieno.uapmd.cmp.UapmdHost

@Composable
internal fun PlatformMidiSettings(host: UapmdHost) {
    if (host.isLoadingProject) return
    val engine = host.model.sequencer.engine
    var portRefresh by remember(host) { mutableIntStateOf(0) }
    val inputs = remember(host, portRefresh) { midiPortLabels(host.model.midiInputPorts) }
    val outputs = remember(host, portRefresh) { midiPortLabels(host.model.midiOutputPorts) }
    val tracks = remember(host, host.trackCount, host.trackPropertiesList, host.history, host.projectRevision) {
        val addresses = engine.timeline.addresses
        buildMap {
            repeat(host.trackCount) { index ->
                addresses.trackReferenceId(index)?.let { id ->
                    val path = host.trackPropertiesList.getOrNull(index)?.path.orEmpty()
                    val name = "Track ${index + 1}"
                    put(id, if (path.isBlank()) name else "$name ($path)")
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            TextButton(onClick = { portRefresh++ }) { Text("Refresh MIDI ports") }
        }
        MidiConnectionSettings(engine, MidiPortDirection.Input, "MIDI Input Connections", inputs, tracks, host.projectRevision, portRefresh)
        MidiConnectionSettings(engine, MidiPortDirection.Output, "MIDI Output Connections", outputs, tracks, host.projectRevision, portRefresh)
    }
}

private fun midiPortLabels(ports: List<MidiPortInfo>): Map<String, String> {
    val names = ports.groupingBy { it.displayName }.eachCount()
    return ports.associate { port ->
        val name = port.displayName.ifBlank { port.id }
        port.id to if (names[port.displayName] == 1) name else "$name (${port.id})"
    }
}

@Composable
private fun MidiConnectionSettings(
    engine: SequencerEngine,
    direction: MidiPortDirection,
    title: String,
    ports: Map<String, String>,
    tracks: Map<String, String>,
    projectRevision: Int,
    portRefresh: Int
) {
    var routeRefresh by remember { mutableIntStateOf(0) }
    val connections = remember(tracks, projectRevision, portRefresh, routeRefresh) {
        engine.platformMidiConnections(direction)
    }
    var portId by remember { mutableStateOf<String?>(null) }
    var trackId by remember(projectRevision) { mutableStateOf<String?>(null) }
    var error by remember(projectRevision, portRefresh) { mutableStateOf<String?>(null) }

    fun change(connection: MidiPortTrackConnection, connected: Boolean): Boolean {
        val success = engine.setPlatformMidiConnection(direction, connection, connected)
        error = when {
            success -> null
            connected -> "Could not connect ${ports[connection.portId] ?: connection.portId}."
            else -> "Could not disconnect ${ports[connection.portId] ?: connection.portId}."
        }
        routeRefresh++
        return success
    }

    fun replace(current: MidiPortTrackConnection, replacement: MidiPortTrackConnection) {
        if (current != replacement && change(replacement, connected = true))
            change(current, connected = false)
    }

    Text(title, style = MaterialTheme.typography.titleSmall)
    for (connection in connections) {
        key(connection) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                MidiConnectionPicker(
                    ports.filterKeys { it == connection.portId || connection.copy(portId = it) !in connections },
                    ports[connection.portId] ?: connection.portId,
                    Modifier.weight(1f)
                ) { replace(connection, connection.copy(portId = it)) }
                MidiConnectionPicker(
                    tracks.filterKeys { it == connection.trackId || connection.copy(trackId = it) !in connections },
                    tracks[connection.trackId] ?: connection.trackId,
                    Modifier.weight(1f)
                ) { replace(connection, connection.copy(trackId = it)) }
                TextButton(onClick = { change(connection, connected = false) }) { Text("Disconnect") }
            }
        }
    }

    val selectedPort = portId?.takeIf { it in ports }
    val selectedTrack = trackId?.takeIf { it in tracks }
    val pending = if (selectedPort != null && selectedTrack != null)
        MidiPortTrackConnection(selectedPort, selectedTrack) else null
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        MidiConnectionPicker(ports, ports[selectedPort] ?: "Select port", Modifier.weight(1f)) { portId = it }
        MidiConnectionPicker(tracks, tracks[selectedTrack] ?: "Select track", Modifier.weight(1f)) { trackId = it }
        TextButton(
            enabled = pending != null && pending !in connections,
            onClick = { if (pending != null && change(pending, connected = true)) trackId = null }
        ) { Text("Connect") }
    }
    if (ports.isEmpty()) Text("No MIDI ports available.", style = MaterialTheme.typography.bodySmall)
    if (tracks.isEmpty()) Text("Add a track to connect a MIDI port.", style = MaterialTheme.typography.bodySmall)
    error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}

@Composable
private fun MidiConnectionPicker(options: Map<String, String>, label: String, modifier: Modifier, onSelect: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier) {
        OutlinedButton(
            onClick = { expanded = true },
            enabled = options.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
        ) { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for ((id, name) in options) {
                DropdownMenuItem(text = { Text(name) }, onClick = {
                    expanded = false
                    onSelect(id)
                })
            }
        }
    }
}
