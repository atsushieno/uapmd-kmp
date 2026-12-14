package dev.atsushieno.uapmd.cmp.ui

import dev.atsushieno.uapmd.AddinState
import dev.atsushieno.uapmd.AnchorOrigin
import dev.atsushieno.uapmd.ClipType

// Display names for uapmd values. A value without a name here is shown as its number.

internal fun addinStateLabel(state: Int): String = when (state) {
    AddinState.Inactive -> "Inactive"
    AddinState.Initializing -> "Initializing"
    AddinState.Active -> "Active"
    AddinState.CleaningUp -> "CleaningUp"
    AddinState.Failed -> "Failed"
    else -> "($state)"
}

internal fun clipTypeLabel(type: Int): String = when (type) {
    ClipType.Audio -> "Audio"
    ClipType.Midi -> "Midi"
    else -> "($type)"
}

internal val anchorOrigins = listOf(AnchorOrigin.Start, AnchorOrigin.End)

internal fun anchorOriginLabel(origin: Int): String = when (origin) {
    AnchorOrigin.Start -> "Start"
    AnchorOrigin.End -> "End"
    else -> "($origin)"
}
