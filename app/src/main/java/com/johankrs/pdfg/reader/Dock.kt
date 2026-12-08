package com.johankrs.pdfg.reader

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BorderColor
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FormatStrikethrough
import androidx.compose.material.icons.filled.FormatUnderlined
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.NorthEast
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.ui.Bricolage
import com.johankrs.pdfg.ui.Pd
import com.johankrs.pdfg.ui.toColor

fun Tool.icon(): ImageVector = when (this) {
    Tool.SELECT -> Icons.Filled.NearMe
    Tool.HIGHLIGHT -> Icons.Filled.BorderColor
    Tool.UNDERLINE -> Icons.Filled.FormatUnderlined
    Tool.STRIKE -> Icons.Filled.FormatStrikethrough
    Tool.PEN -> Icons.Filled.Edit
    Tool.TEXT -> Icons.Filled.TextFields
    Tool.RECT -> Icons.Filled.CropSquare
    Tool.CIRCLE -> Icons.Filled.RadioButtonUnchecked
    Tool.ARROW -> Icons.Filled.NorthEast
}

/**
 * Dock vertical à esquerda (D3, tela deitada): ferramentas, cores fixas em
 * grade 2x2 sob o marca-texto, negrito/itálico do texto, formas, espessura,
 * apagar, desfazer e refazer.
 *
 * Tudo precisa caber sem rolar (pedido da Gisa): o tamanho dos botões se ajusta
 * à altura da tela (de 40 a 30 dp) e, numa tela muito baixa, a barra vira duas colunas.
 */
@Composable
fun Dock(vm: ReaderViewModel, modifier: Modifier = Modifier) {
    val c = Pd.c
    BoxWithConstraints(modifier.fillMaxHeight()) {
        // Uma coluna mede 13,75 botões + cores, divisórias, espaços e margens (~130 dp).
        val fit = ((maxHeight - 136.dp) / 13.75f).coerceAtMost(40.dp)
        val twoColumns = fit < 30.dp
        val btn = if (twoColumns) 36.dp else fit
        val shape = Modifier.fillMaxHeight().clip(RoundedCornerShape(18.dp)).background(c.surface)
        if (twoColumns) {
            Row(
                shape.verticalScroll(rememberScrollState()).padding(horizontal = 4.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                DockColumn { ToolsTop(vm, horizontal = false, btn = btn) }
                DockColumn { ToolsBottom(vm, horizontal = false, btn = btn) }
            }
        } else {
            Column(
                shape.width(52.dp).verticalScroll(rememberScrollState()).padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                ToolsTop(vm, horizontal = false, btn = btn)
                DockDivider(horizontal = false)
                ToolsBottom(vm, horizontal = false, btn = btn)
            }
        }
    }
}

@Composable
private fun DockColumn(content: @Composable () -> Unit) {
    Column(
        Modifier.width(48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) { content() }
}

/**
 * Barra de ferramentas embaixo (D3, tela em pé): as mesmas ferramentas numa
 * linha, para a página usar a largura toda. Os botões encolhem um pouco para
 * caber; só numa tela estreita (celular) a barra rola para o lado.
 */
@Composable
fun BottomToolbar(vm: ReaderViewModel, modifier: Modifier = Modifier) {
    val c = Pd.c
    BoxWithConstraints(modifier.fillMaxWidth()) {
        // Uma linha mede 15 botões + cores, divisórias, espaços e margens (~170 dp).
        val btn = ((maxWidth - 172.dp) / 15f).coerceIn(32.dp, 40.dp)
        Row(
            Modifier
                .fillMaxWidth()
                .height(58.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(c.surface)
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            ToolsTop(vm, horizontal = true, btn = btn)
            DockDivider(horizontal = true)
            ToolsBottom(vm, horizontal = true, btn = btn)
        }
    }
}

/** Seleção, marca-texto com as cores, caneta, sublinhar, riscar e texto. */
@Composable
private fun ToolsTop(vm: ReaderViewModel, horizontal: Boolean, btn: Dp) {
    val data by AppStore.data.collectAsState()
    val tool = vm.tool
    DockTool(vm, Tool.SELECT, btn, Modifier.rotate(-90f))
    DockTool(vm, Tool.HIGHLIGHT, btn)
    val usesHighlight = tool == null || tool == Tool.HIGHLIGHT || tool == Tool.SELECT
    ColorGrid(
        palette = if (usesHighlight) data.settings.highlightColors else data.settings.penColors,
        current = if (usesHighlight) vm.highlightColor else vm.penColor,
        onPick = { col -> if (usesHighlight) vm.highlightColor = col else vm.penColor = col },
        horizontal = horizontal,
    )
    DockDivider(horizontal)
    DockTool(vm, Tool.PEN, btn)
    DockTool(vm, Tool.UNDERLINE, btn)
    DockTool(vm, Tool.STRIKE, btn)
    DockDivider(horizontal)
    DockTool(vm, Tool.TEXT, btn)
    // Negrito e itálico lado a lado (na vertical, numa linha mais baixa).
    val letterW = if (horizontal) btn else 22.dp
    val letterH = if (horizontal) btn else btn * 0.75f
    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        DockLetter("N", "Negrito", vm.textBold, letterW, letterH, bold = true) { vm.textBold = !vm.textBold }
        DockLetter("I", "Itálico", vm.textItalic, letterW, letterH, italic = true) { vm.textItalic = !vm.textItalic }
    }
}

/** Formas, espessura, apagar, desfazer e refazer. */
@Composable
private fun ToolsBottom(vm: ReaderViewModel, horizontal: Boolean, btn: Dp) {
    val c = Pd.c
    DockTool(vm, Tool.ARROW, btn)
    DockTool(vm, Tool.RECT, btn)
    DockTool(vm, Tool.CIRCLE, btn)
    StrokeWidthButton(vm, btn)
    DockDivider(horizontal)
    DockButton(Icons.Outlined.Delete, "Apagar selecionado", active = false, size = btn, enabled = vm.selection != null, tint = c.danger) {
        vm.deleteSelection()
    }
    DockButton(Icons.AutoMirrored.Filled.Undo, "Desfazer", active = false, size = btn, enabled = vm.canUndo) { vm.undo() }
    DockButton(Icons.AutoMirrored.Filled.Redo, "Refazer", active = false, size = btn, enabled = vm.canRedo) { vm.redo() }
}

private val STROKE_WIDTHS = listOf(1f, 2f, 4.5f)

/** Espessura da caneta e das formas: um botão fixo (a barra não muda de tamanho) que abre as opções. */
@Composable
private fun StrokeWidthButton(vm: ReaderViewModel, btn: Dp) {
    val c = Pd.c
    val enabled = vm.tool?.hasWidth == true
    var open by remember { mutableStateOf(false) }
    Box {
        Box(
            Modifier.size(btn).clip(RoundedCornerShape(12.dp))
                .clickable(enabled = enabled, onClickLabel = "Espessura") { open = true }
                .alpha(if (enabled) 1f else 0.35f),
            contentAlignment = Alignment.Center,
        ) { Box(Modifier.size((4 + vm.strokeWidth * 2.5f).dp).clip(CircleShape).background(c.text)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Text(
                "Espessura", style = MaterialTheme.typography.labelMedium, color = c.muted,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
            )
            Row(Modifier.padding(horizontal = 8.dp)) {
                STROKE_WIDTHS.forEach { w ->
                    val sel = vm.strokeWidth == w
                    Box(
                        Modifier.size(44.dp).clip(CircleShape)
                            .background(if (sel) c.raised else Color.Transparent)
                            .clickable { vm.strokeWidth = w; open = false },
                        contentAlignment = Alignment.Center,
                    ) { Box(Modifier.size((4 + w * 2.5f).dp).clip(CircleShape).background(c.text)) }
                }
            }
        }
    }
}

@Composable
private fun DockTool(vm: ReaderViewModel, t: Tool, size: Dp, iconModifier: Modifier = Modifier) {
    DockButton(t.icon(), t.label, active = vm.tool == t, size = size, iconModifier = iconModifier) { vm.selectTool(t) }
}

@Composable
private fun DockButton(
    icon: ImageVector, description: String, active: Boolean, size: Dp = 40.dp, enabled: Boolean = true,
    tint: Color? = null, iconModifier: Modifier = Modifier, onClick: () -> Unit,
) {
    val c = Pd.c
    Box(
        Modifier.size(size).clip(RoundedCornerShape(12.dp))
            .background(if (active) c.primary else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.35f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon, description, tint = if (active) c.onPrimary else tint ?: c.text,
            modifier = iconModifier.size((size * 0.55f).coerceIn(17.dp, 22.dp)),
        )
    }
}

@Composable
private fun DockLetter(
    letter: String, description: String, active: Boolean, width: Dp, height: Dp,
    bold: Boolean = false, italic: Boolean = false, onClick: () -> Unit,
) {
    val c = Pd.c
    Box(
        Modifier.size(width, height).clip(RoundedCornerShape(10.dp))
            .background(if (active) c.primary else Color.Transparent)
            .clickable(onClickLabel = description, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            letter,
            color = if (active) c.onPrimary else c.text,
            fontFamily = Bricolage,
            fontWeight = if (bold) FontWeight.ExtraBold else FontWeight.Bold,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            fontSize = if (height < 36.dp) 16.sp else 18.sp,
        )
    }
}

@Composable
private fun DockDivider(horizontal: Boolean) {
    val m = if (horizontal) Modifier.padding(horizontal = 4.dp).width(2.dp).height(24.dp)
    else Modifier.padding(vertical = 2.dp).width(24.dp).height(2.dp)
    Box(m.clip(CircleShape).background(Pd.c.track))
}

/**
 * Cores fixas: na vertical, 2x2 com o "+" embaixo; na barra de baixo,
 * grade 3x2 com o "+" na última casa.
 */
@Composable
private fun ColorGrid(palette: List<Long>, current: Long, onPick: (Long) -> Unit, horizontal: Boolean) {
    var more by remember { mutableStateOf(false) }
    val plus: @Composable () -> Unit = {
        Box {
            Box(
                Modifier.size(if (horizontal) 16.dp else 18.dp).clip(CircleShape).background(Pd.c.raised).clickable { more = true },
                contentAlignment = Alignment.Center,
            ) { Icon(Icons.Filled.Add, "Mais cores", tint = Pd.c.text, modifier = Modifier.size(if (horizontal) 12.dp else 14.dp)) }
            DropdownMenu(expanded = more, onDismissRequest = { more = false }) {
                Text("Cores fixas", style = MaterialTheme.typography.labelMedium, color = Pd.c.muted, modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
                palette.chunked(4).forEach { row ->
                    Row(Modifier.padding(horizontal = 8.dp)) {
                        row.forEach { col -> ColorDot(col, selected = col == current, size = 30) { onPick(col); more = false } }
                    }
                }
                Text(
                    "Edite as cores em Ajustes.", style = MaterialTheme.typography.bodySmall, color = Pd.c.muted,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
    if (horizontal) {
        // 5 primeiras cores + "+", em duas linhas de três.
        val cells: List<Long?> = palette.take(5) + listOf(null)
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            cells.chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                    row.forEach { col ->
                        if (col == null) Box(Modifier.padding(2.dp)) { plus() }
                        else ColorDot(col, selected = col == current, size = 14) { onPick(col) }
                    }
                }
            }
        }
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(2.dp)) {
            palette.take(4).chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    row.forEach { col -> ColorDot(col, selected = col == current, size = 14) { onPick(col) } }
                }
            }
            plus()
        }
    }
}

@Composable
fun ColorDot(color: Long, selected: Boolean, size: Int = 30, onClick: () -> Unit) {
    val c = Pd.c
    Box(
        Modifier.padding(2.dp).size(size.dp).clip(CircleShape)
            .background(color.toColor())
            .border(
                if (selected) 2.5.dp else 1.dp,
                if (selected) c.text else Color(0x33000000),
                CircleShape,
            )
            .clickable(onClick = onClick),
    )
}
