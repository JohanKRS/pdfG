package com.johankrs.pdfg.reader

import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.FormatBold
import androidx.compose.material.icons.filled.FormatItalic
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.pdf.PageGeom
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.pdf.RectF
import com.johankrs.pdfg.ui.Pd
import com.johankrs.pdfg.ui.PdButton
import com.johankrs.pdfg.ui.PdButtonStyle
import com.johankrs.pdfg.ui.PdChip
import com.johankrs.pdfg.ui.PdCircleButton
import com.johankrs.pdfg.ui.pdFieldColors

data class TextStyleChoice(val text: String, val size: Float, val bold: Boolean, val italic: Boolean, val color: Long)

/** Tamanhos do texto numa página A4 (pontos); em páginas maiores crescem junto (ver [textScaleFor]). */
private val TEXT_SIZES = listOf("P" to 11f, "M" to 16f, "G" to 22f, "GG" to 30f)

/**
 * Fator de escala do texto pela largura da página: 12 pt numa página A4 é letra de livro,
 * mas numa página escaneada de 2000 pt de largura (ou num slide) fica minúsculo.
 */
fun textScaleFor(pageWidth: Float): Float = (pageWidth / 595f).coerceIn(0.6f, 6f)

@Composable
fun TextBlockDialog(
    pageWidth: Float,
    initialColor: Long,
    initialBold: Boolean = false,
    initialItalic: Boolean = false,
    onDismiss: () -> Unit,
    onConfirm: (TextStyleChoice) -> Unit,
) {
    val c = Pd.c
    var text by remember { mutableStateOf("") }
    val scale = textScaleFor(pageWidth)
    var sizeIndex by remember { mutableIntStateOf(AppStore.settings.textSizeIndex.coerceIn(0, TEXT_SIZES.lastIndex)) }
    var bold by remember { mutableStateOf(initialBold) }
    var italic by remember { mutableStateOf(initialItalic) }
    var color by remember { mutableStateOf(initialColor) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = c.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Inserir texto", style = MaterialTheme.typography.titleLarge, color = c.text) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = text, onValueChange = { text = it },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 120.dp).focusRequester(focus),
                    textStyle = TextStyle(
                        color = c.text,
                        fontSize = (15 + sizeIndex * 3).sp,
                        fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                        fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
                    ),
                    shape = RoundedCornerShape(14.dp),
                    colors = pdFieldColors(),
                    placeholder = { Text("Digite o texto…", color = c.muted) },
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PdCircleButton(Icons.Filled.FormatBold, "Negrito", { bold = !bold }, active = bold, size = 38.dp)
                    PdCircleButton(Icons.Filled.FormatItalic, "Itálico", { italic = !italic }, active = italic, size = 38.dp)
                    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TEXT_SIZES.forEachIndexed { k, (label, _) ->
                            PdChip(label, selected = sizeIndex == k, onClick = { sizeIndex = k })
                        }
                    }
                }
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AppStore.settings.penColors.forEach { pc -> ColorDot(pc, selected = pc == color) { color = pc } }
                }
            }
        },
        confirmButton = {
            PdButton("Inserir", enabled = text.isNotBlank(), onClick = {
                val k = sizeIndex
                AppStore.updateSettings { it.copy(textSizeIndex = k) }
                onConfirm(TextStyleChoice(text, TEXT_SIZES[k].second * scale, bold, italic, color))
            })
        },
        dismissButton = {
            PdButton("Cancelar", style = PdButtonStyle.RAISED, onClick = onDismiss)
        },
    )
}

/**
 * Calcula o retângulo da caixa de texto em pontos da página, com folga para
 * negrito, quebrando linhas se o texto não couber até a margem da página.
 */
fun textRect(geom: PageGeom, at: PtF, c: TextStyleChoice): RectF {
    val style = when {
        c.bold && c.italic -> Typeface.BOLD_ITALIC
        c.bold -> Typeface.BOLD
        c.italic -> Typeface.ITALIC
        else -> Typeface.NORMAL
    }
    val paint = Paint().apply { textSize = c.size; typeface = Typeface.create(Typeface.SANS_SERIF, style) }
    val pad = 4f
    val maxW = (geom.w * 0.92f).coerceAtLeast(40f)
    var lineCount = 0
    var widest = 0f
    c.text.split('\n').forEach { para ->
        val w = paint.measureText(para) * 1.12f
        if (w + 2 * pad <= maxW) {
            lineCount++; widest = maxOf(widest, w)
        } else {
            // quebra simples por palavras
            var line = ""
            para.split(' ').forEach { word ->
                val cand = if (line.isEmpty()) word else "$line $word"
                if (paint.measureText(cand) * 1.12f + 2 * pad > maxW && line.isNotEmpty()) {
                    lineCount++; widest = maxOf(widest, paint.measureText(line) * 1.12f); line = word
                } else line = cand
            }
            lineCount++; widest = maxOf(widest, paint.measureText(line) * 1.12f)
        }
    }
    val w = (widest + 2 * pad + c.size * 0.5f).coerceIn(20f, maxW)
    val h = lineCount * c.size * 1.3f + 2 * pad + c.size * 0.3f
    var x0 = at.x
    var y0 = at.y
    val right = geom.x0 + geom.w
    val bottom = geom.y0 + geom.h
    if (x0 + w > right) x0 = (right - w).coerceAtLeast(geom.x0)
    if (y0 + h > bottom) y0 = (bottom - h).coerceAtLeast(geom.y0)
    return RectF(x0, y0, x0 + w, y0 + h)
}
