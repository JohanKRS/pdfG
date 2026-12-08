package com.johankrs.pdfg.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.johankrs.pdfg.pdf.ArrowStyle
import com.johankrs.pdfg.pdf.ShapeStyle
import com.johankrs.pdfg.ui.AppFont
import com.johankrs.pdfg.ui.Pd

/**
 * Botão do dock com variações: um toque escolhe a ferramenta com a última
 * variação usada; segurar abre o menu com as outras (tipo de seta, estilo da
 * forma, espessura, tamanho dos números…). O triângulo no canto avisa que há
 * variações, como nos editores de captura de tela.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun OptionTool(vm: ReaderViewModel, t: Tool, btn: Dp, horizontal: Boolean) {
    val c = Pd.c
    var open by remember { mutableStateOf(false) }
    val active = vm.tool == t
    val fg = if (active) c.onPrimary else c.text
    Box {
        Box(
            Modifier.size(btn).clip(RoundedCornerShape(12.dp))
                .background(if (active) c.primary else Color.Transparent)
                .combinedClickable(
                    onClickLabel = t.label,
                    onLongClickLabel = "Variações",
                    // O próprio combinedClickable já vibra ao segurar.
                    onLongClick = {
                        vm.pickTool(t)
                        open = true
                    },
                    onClick = { vm.tapTool(t) },
                )
                .semantics { contentDescription = t.label; role = Role.Button },
            contentAlignment = Alignment.Center,
        ) {
            ToolGlyph(vm, t, fg, active, (btn * 0.55f).coerceIn(17.dp, 22.dp))
            // Triângulo no canto: segure para ver as variações.
            Canvas(Modifier.align(Alignment.BottomEnd).padding(4.dp).size(5.dp)) {
                val p = Path().apply {
                    moveTo(size.width, 0f); lineTo(size.width, size.height); lineTo(0f, size.height); close()
                }
                drawPath(p, fg.copy(alpha = 0.55f))
            }
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            // Na barra vertical o menu abre ao lado do botão; na de baixo, por cima.
            offset = if (horizontal) DpOffset(0.dp, 4.dp) else DpOffset(btn + 6.dp, -btn),
        ) { ToolOptions(vm, t) { open = false } }
    }
}

/** Ícone da ferramenta mostrando a variação atual. */
@Composable
private fun ToolGlyph(vm: ReaderViewModel, t: Tool, fg: Color, active: Boolean, icon: Dp) {
    val c = Pd.c
    when (t) {
        Tool.ARROW -> Canvas(Modifier.size(icon)) {
            val w = size.width
            drawArrowStyle(
                vm.arrowStyle, Offset(w * 0.1f, w * 0.9f), Offset(w * 0.9f, w * 0.1f), fg,
                width = 2.2.dp.toPx(), head = 7.dp.toPx(), fatWidth = 4.dp.toPx(),
            )
        }
        Tool.RECT, Tool.CIRCLE -> Canvas(Modifier.size(icon)) {
            val inset = 2.5.dp.toPx()
            drawShapeStyle(
                t == Tool.CIRCLE, vm.shapeStyle, Offset(inset, inset),
                Size(size.width - inset * 2, size.height - inset * 2), fg, 2.2.dp.toPx(),
            )
        }
        Tool.UNDERLINE -> Box(Modifier.size(icon)) {
            Text(
                "U", color = fg, fontFamily = AppFont, fontWeight = FontWeight.ExtraBold,
                fontSize = if (icon >= 20.dp) 15.sp else 13.sp, lineHeight = 15.sp,
                modifier = Modifier.align(Alignment.TopCenter),
            )
            Canvas(Modifier.align(Alignment.BottomCenter).width(icon * 0.8f).height(5.dp)) {
                drawUnderline(vm.underlineWavy, Offset(0f, size.height / 2), Offset(size.width, size.height / 2), fg, 2.dp.toPx())
            }
        }
        Tool.NUMBER -> {
            val label = sequenceLabel(vm.nextNumber, vm.numberLetters)
            Box(Modifier.size(icon).clip(CircleShape).background(fg), contentAlignment = Alignment.Center) {
                Text(
                    label, color = if (active) c.primary else c.surface, fontFamily = AppFont,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = when (label.length) { 1 -> 12.sp; 2 -> 10.sp; else -> 8.sp },
                    lineHeight = 12.sp, maxLines = 1,
                )
            }
        }
        else -> Icon(t.icon(), null, tint = fg, modifier = Modifier.size(icon))
    }
}

/** Conteúdo do menu de variações de cada ferramenta. Cada toque é uma escolha e fecha o menu. */
@Composable
private fun ToolOptions(vm: ReaderViewModel, t: Tool, close: () -> Unit) {
    val c = Pd.c
    Column(Modifier.padding(horizontal = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        when (t) {
            Tool.ARROW -> {
                OptionsTitle("Tipo de seta")
                ArrowStyle.entries.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        row.forEach { st ->
                            OptionTile(st.label, vm.arrowStyle == st, width = 104.dp, onClick = { vm.chooseArrowStyle(st); close() }) {
                                Canvas(Modifier.size(64.dp, 22.dp)) {
                                    val m = 5.dp.toPx()
                                    drawArrowStyle(
                                        st, Offset(m, size.height / 2), Offset(size.width - m, size.height / 2), c.text,
                                        width = 2.5.dp.toPx(), head = 9.dp.toPx(), fatWidth = 6.dp.toPx(),
                                    )
                                }
                            }
                        }
                    }
                }
                WidthOptions(vm, t, close)
            }
            Tool.RECT, Tool.CIRCLE -> {
                OptionsTitle(if (t == Tool.RECT) "Quadrado" else "Círculo")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    ShapeStyle.entries.forEach { st ->
                        OptionTile(st.label, vm.shapeStyle == st, width = 92.dp, onClick = { vm.chooseShapeStyle(st); close() }) {
                            Canvas(Modifier.size(40.dp, 26.dp)) {
                                val inset = 2.dp.toPx()
                                drawShapeStyle(
                                    t == Tool.CIRCLE, st, Offset(inset, inset),
                                    Size(size.width - inset * 2, size.height - inset * 2), c.text, 2.5.dp.toPx(),
                                )
                            }
                        }
                    }
                }
                WidthOptions(vm, t, close)
            }
            Tool.PEN -> WidthOptions(vm, t, close)
            Tool.HIGHLIGHT -> {
                OptionsTitle("Marca-texto")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(false to "No texto", true to "Livre").forEach { (free, label) ->
                        OptionTile(label, vm.highlightFree == free, onClick = { vm.chooseHighlightFree(free); close() }) {
                            Canvas(Modifier.size(64.dp, 22.dp)) {
                                val y = size.height / 2
                                val hl = Color(0xFFFFD60A)
                                if (free) {
                                    drawFreeStroke(this, hl, size.width, y)
                                } else {
                                    drawRect(hl, Offset(2.dp.toPx(), y - 8.dp.toPx()), Size(size.width - 4.dp.toPx(), 16.dp.toPx()))
                                    drawLine(Color(0xFF131A15), Offset(8.dp.toPx(), y), Offset(size.width - 8.dp.toPx(), y), strokeWidth = 3.dp.toPx())
                                }
                            }
                        }
                    }
                }
                Text(
                    "Livre: à mão, para páginas escaneadas e figuras.",
                    style = MaterialTheme.typography.bodySmall, color = c.muted,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp).width(232.dp),
                )
            }
            Tool.UNDERLINE -> {
                OptionsTitle("Sublinhado")
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf(false to "Reto", true to "Ondulado").forEach { (wavy, label) ->
                        OptionTile(label, vm.underlineWavy == wavy, onClick = { vm.chooseUnderlineWavy(wavy); close() }) {
                            Canvas(Modifier.size(64.dp, 16.dp)) {
                                drawUnderline(wavy, Offset(4.dp.toPx(), size.height / 2), Offset(size.width - 4.dp.toPx(), size.height / 2), c.text, 2.5.dp.toPx())
                            }
                        }
                    }
                }
            }
            Tool.NUMBER -> NumberOptions(vm, close)
            else -> {}
        }
        Spacer(Modifier.height(2.dp))
    }
}

@Composable
private fun NumberOptions(vm: ReaderViewModel, close: () -> Unit) {
    val c = Pd.c
    OptionsTitle("Próximo número")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        RoundIcon(Icons.Filled.Remove, "Diminuir", enabled = vm.nextNumber > 1) { vm.nextNumber = (vm.nextNumber - 1).coerceAtLeast(1) }
        Box(Modifier.size(40.dp).clip(CircleShape).background(c.text), contentAlignment = Alignment.Center) {
            val label = sequenceLabel(vm.nextNumber, vm.numberLetters)
            Text(
                label, color = c.surface, fontFamily = AppFont, fontWeight = FontWeight.ExtraBold,
                fontSize = if (label.length > 2) 13.sp else 17.sp, maxLines = 1,
            )
        }
        RoundIcon(Icons.Filled.Add, "Aumentar", enabled = true) { vm.nextNumber += 1 }
        Spacer(Modifier.width(4.dp))
        Row(
            Modifier.clip(RoundedCornerShape(12.dp)).background(c.raised)
                .clickable(onClickLabel = "Recomeçar do 1") { vm.restartNumbering(); close() }
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Filled.Replay, null, tint = c.text, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (vm.numberLetters) "Do A" else "Do 1", style = MaterialTheme.typography.labelLarge, color = c.text)
        }
    }
    OptionsTitle("Tamanho")
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("Pequeno", "Médio", "Grande").forEachIndexed { i, label ->
            OptionTile(label, vm.numberSize == i, width = 76.dp, onClick = { vm.chooseNumberSize(i); close() }) {
                Box(Modifier.height(30.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size((18 + i * 6).dp).clip(CircleShape).background(c.text), contentAlignment = Alignment.Center) {
                        Text(
                            if (vm.numberLetters) "A" else "1", color = c.surface, fontFamily = AppFont,
                            fontWeight = FontWeight.ExtraBold, fontSize = (10 + i * 3).sp, lineHeight = (10 + i * 3).sp,
                        )
                    }
                }
            }
        }
    }
    OptionsTitle("Contagem")
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(false to "1, 2, 3", true to "A, B, C").forEach { (letters, label) ->
            OptionTile(label, vm.numberLetters == letters, width = 116.dp, onClick = { vm.chooseNumberLetters(letters); close() }) {}
        }
    }
}

@Composable
private fun WidthOptions(vm: ReaderViewModel, t: Tool, close: () -> Unit) {
    val c = Pd.c
    OptionsTitle("Espessura")
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf("Fina", "Média", "Grossa").zip(STROKE_WIDTHS).forEach { (label, w) ->
            OptionTile(label, vm.widthOf(t) == w, width = 68.dp, onClick = { vm.setWidth(t, w); close() }) {
                Box(Modifier.height(20.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(width = 34.dp, height = (w * 1.6f).coerceAtLeast(2f).dp).clip(CircleShape).background(c.text))
                }
            }
        }
    }
}

@Composable
private fun OptionsTitle(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelMedium, color = Pd.c.muted,
        modifier = Modifier.padding(start = 4.dp, top = 6.dp, bottom = 2.dp),
    )
}

@Composable
private fun OptionTile(
    label: String, selected: Boolean, width: Dp = 112.dp, onClick: () -> Unit,
    preview: @Composable () -> Unit,
) {
    val c = Pd.c
    Column(
        Modifier.width(width).clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.raised else Color.Transparent)
            .border(2.dp, if (selected) c.primary else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        preview()
        Text(
            label, style = MaterialTheme.typography.labelMedium, color = c.text, maxLines = 1,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
private fun RoundIcon(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, enabled: Boolean, onClick: () -> Unit) {
    val c = Pd.c
    Box(
        Modifier.size(40.dp).clip(CircleShape).background(c.raised)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, description, tint = if (enabled) c.text else c.muted, modifier = Modifier.size(20.dp)) }
}

/** Traço largo e translúcido em onda (prévia do marca-texto livre). */
private fun drawFreeStroke(scope: androidx.compose.ui.graphics.drawscope.DrawScope, color: Color, w: Float, y: Float) = with(scope) {
    val p = Path().apply {
        moveTo(6.dp.toPx(), y + 3.dp.toPx())
        cubicTo(w * 0.3f, y - 9.dp.toPx(), w * 0.6f, y + 9.dp.toPx(), w - 6.dp.toPx(), y - 3.dp.toPx())
    }
    drawPath(
        p, color.copy(alpha = 0.6f),
        style = androidx.compose.ui.graphics.drawscope.Stroke(12.dp.toPx(), cap = androidx.compose.ui.graphics.StrokeCap.Round),
    )
}
