package com.johankrs.pdfg.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.FilledIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.ui.toColor

fun Tool.icon(): ImageVector = when (this) {
    Tool.SELECT -> Icons.Filled.TouchApp
    Tool.HIGHLIGHT -> Icons.Filled.BorderColor
    Tool.UNDERLINE -> Icons.Filled.FormatUnderlined
    Tool.STRIKE -> Icons.Filled.FormatStrikethrough
    Tool.PEN -> Icons.Filled.Draw
    Tool.TEXT -> Icons.Filled.TextFields
    Tool.RECT -> Icons.Filled.CropSquare
    Tool.CIRCLE -> Icons.Filled.RadioButtonUnchecked
    Tool.ARROW -> Icons.Filled.NorthEast
}

/** Barra flutuante de anotação. */
@Composable
fun AnnotationToolbar(vm: ReaderViewModel, modifier: Modifier = Modifier) {
    val data by AppStore.data.collectAsState()
    val tool = vm.tool
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(28.dp),
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
    ) {
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Tool.entries.forEach { t ->
                FilledIconToggleButton(checked = tool == t, onCheckedChange = { vm.selectTool(t) }) {
                    Icon(t.icon(), contentDescription = t.label)
                }
            }
            if (tool != null && tool != Tool.SELECT) {
                VerticalDivider(Modifier.height(32.dp).padding(horizontal = 6.dp))
                val palette = if (tool.usesHighlightPalette) data.settings.highlightColors else data.settings.penColors
                val current = vm.currentColor()
                palette.forEach { c ->
                    ColorDot(c, selected = c == current) {
                        if (tool.usesHighlightPalette) vm.highlightColor = c else vm.penColor = c
                    }
                }
                if (tool.hasWidth) {
                    VerticalDivider(Modifier.height(32.dp).padding(horizontal = 6.dp))
                    listOf(1f to "Fina", 2f to "Média", 4.5f to "Grossa").forEach { (w, label) ->
                        WidthDot(w, selected = vm.strokeWidth == w, label = label) { vm.strokeWidth = w }
                    }
                }
            }
        }
    }
}

@Composable
fun ColorDot(color: Long, selected: Boolean, size: Int = 30, onClick: () -> Unit) {
    Box(
        Modifier.padding(3.dp).size(size.dp).clip(CircleShape)
            .background(color.toColor())
            .border(
                if (selected) 3.dp else 1.dp,
                if (selected) MaterialTheme.colorScheme.primary else Color(0x33000000),
                CircleShape,
            )
            .clickable(onClick = onClick),
    )
}

@Composable
private fun WidthDot(w: Float, selected: Boolean, label: String, onClick: () -> Unit) {
    Box(
        Modifier.padding(2.dp).size(34.dp).clip(CircleShape)
            .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        // $label
        Box(Modifier.size((4 + w * 3).dp).clip(CircleShape).background(MaterialTheme.colorScheme.onSurface))
    }
}
