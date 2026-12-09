package dev.atsushieno.uapmd.cmp.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.Text
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

internal val CompactIconButtonSize = 30.dp
internal val CompactButtonPadding = PaddingValues(horizontal = 4.dp, vertical = 0.dp)

@Composable
internal fun OverflowButton(label: String, onClick: () -> Unit) {
    CompactIconButton(label, onClick = onClick) { tint ->
        Canvas(Modifier.size(16.dp)) {
            val radius = size.minDimension * 0.11f
            listOf(0.18f, 0.5f, 0.82f).forEach { y ->
                drawCircle(tint, radius, Offset(size.width / 2f, size.height * y))
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun CompactIconButton(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit
) {
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Above),
        tooltip = { PlainTooltip { Text(label) } },
        state = rememberTooltipState()
    ) {
        MetalButton(
            onClick = onClick,
            enabled = enabled,
            contentPadding = CompactButtonPadding,
            modifier = Modifier.size(CompactIconButtonSize).semantics { contentDescription = label }
        ) {
            icon(LocalContentColor.current)
        }
    }
}
