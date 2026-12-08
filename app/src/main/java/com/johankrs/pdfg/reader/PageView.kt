package com.johankrs.pdfg.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.johankrs.pdfg.pdf.MarkupKind
import com.johankrs.pdfg.pdf.PageGeom
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.pdf.QuadF
import com.johankrs.pdfg.pdf.ShapeKind
import com.johankrs.pdfg.ui.Pd
import com.johankrs.pdfg.ui.PdButton
import com.johankrs.pdfg.ui.PdButtonStyle
import com.johankrs.pdfg.ui.toColor
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Uma página: imagem renderizada pelo MuPDF + uma camada por cima para
 * resultados da busca, pré-visualização do que está sendo desenhado e seleção.
 */
@Composable
fun PageView(
    vm: ReaderViewModel,
    index: Int,
    geom: PageGeom,
    widthPx: Float,
    renderWidth: Int,
    stylusOnly: Boolean,
    onTextRequest: (Int, PtF) -> Unit,
) {
    val density = LocalDensity.current
    val scale = widthPx / geom.w
    val heightPx = geom.h * scale
    val version = vm.versionOf(index)

    var bmp by remember(index) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(index, renderWidth, version) {
        val b = vm.render(index, renderWidth, version)
        if (b != null) bmp = b.asImageBitmap()
    }

    fun toPage(o: Offset) = PtF(o.x / scale + geom.x0, o.y / scale + geom.y0)
    fun toScreen(x: Float, y: Float) = Offset((x - geom.x0) * scale, (y - geom.y0) * scale)

    // Desenho em andamento (coordenadas de tela)
    val livePoints = remember { mutableStateListOf<Offset>() }
    var dragStart by remember { mutableStateOf<Offset?>(null) }
    var dragEnd by remember { mutableStateOf<Offset?>(null) }

    val haptic = LocalHapticFeedback.current
    val tool = vm.tool
    val gesture = when (tool) {
        null -> Modifier
        Tool.SELECT -> Modifier.pointerInput(tool, scale, geom) {
            detectTapGestures { o -> vm.selectAt(index, toPage(o), slop = 10f / scale) }
        }
        Tool.TEXT -> Modifier.pointerInput(tool, scale, geom) {
            detectTapGestures { o -> onTextRequest(index, toPage(o)) }
        }
        // Números em sequência: cada toque coloca o próximo número.
        Tool.NUMBER -> Modifier.pointerInput(tool, scale, geom, stylusOnly) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (stylusOnly && down.type != PointerType.Stylus) return@awaitEachGesture
                val start = down.position
                val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                val moved = hypot(up.position.x - start.x, up.position.y - start.y)
                if (moved < viewConfiguration.touchSlop) {
                    up.consume()
                    vm.commitNumber(index, toPage(start))
                }
            }
        }
        else -> Modifier.pointerInput(tool, scale, geom, stylusOnly) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (stylusOnly && down.type != PointerType.Stylus) return@awaitEachGesture
                down.consume()
                val start = down.position
                dragStart = start; dragEnd = start
                livePoints.clear(); livePoints.add(start)
                // Caneta, seta curva e marca-texto livre seguem o caminho do dedo.
                val freehand = tool == Tool.PEN ||
                    (tool == Tool.ARROW && vm.arrowStyle.followsPath) ||
                    (tool == Tool.HIGHLIGHT && vm.highlightFree)
                // Segurar parado no fim do traço (caneta e marca-texto livre) deixa a linha
                // reta do começo até o dedo; dá para ajustar a ponta antes de soltar.
                val canStraighten = tool == Tool.PEN || (tool == Tool.HIGHLIGHT && freehand)
                val stillRadius = 6.dp.toPx()
                var straight = false
                var anchor = start
                var stillSince = System.currentTimeMillis()
                var finished = false
                while (true) {
                    val ev = if (canStraighten && !straight) {
                        val wait = (HOLD_TO_STRAIGHTEN_MS - (System.currentTimeMillis() - stillSince)).coerceAtLeast(10L)
                        withTimeoutOrNull(wait) { awaitPointerEvent() }
                    } else {
                        awaitPointerEvent()
                    }
                    if (ev == null) {
                        // Dedo parado: vira reta se já desenhou um trecho de verdade.
                        if (System.currentTimeMillis() - stillSince >= HOLD_TO_STRAIGHTEN_MS &&
                            hypot(anchor.x - start.x, anchor.y - start.y) > stillRadius * 3
                        ) {
                            straight = true
                            livePoints.clear(); livePoints.add(start); livePoints.add(anchor)
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        } else {
                            stillSince = System.currentTimeMillis()
                        }
                        continue
                    }
                    if (ev.changes.count { it.pressed } > 1) break // dois dedos: cancela (zoom/rolagem)
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) { finished = true; break }
                    c.consume()
                    val p = c.position
                    dragEnd = p
                    if (hypot(p.x - anchor.x, p.y - anchor.y) > stillRadius) {
                        anchor = p
                        stillSince = System.currentTimeMillis()
                    }
                    if (straight) {
                        if (livePoints.size == 2) livePoints[1] = p else { livePoints.clear(); livePoints.add(start); livePoints.add(p) }
                    } else if (freehand) {
                        val last = livePoints.last()
                        if (hypot(p.x - last.x, p.y - last.y) > 1.5f) livePoints.add(p)
                    } else if (tool == Tool.HIGHLIGHT || tool == Tool.UNDERLINE || tool == Tool.STRIKE) {
                        vm.previewMarkup(index, toPage(start), toPage(p))
                    }
                }
                val end = dragEnd ?: start
                if (finished) {
                    when (tool) {
                        Tool.PEN -> vm.commitInk(index, livePoints.map { toPage(it) })
                        Tool.HIGHLIGHT ->
                            if (freehand) vm.commitFreeHighlight(index, livePoints.map { toPage(it) })
                            else vm.commitMarkup(index, MarkupKind.HIGHLIGHT, toPage(start), toPage(end))
                        Tool.UNDERLINE -> vm.commitMarkup(index, MarkupKind.UNDERLINE, toPage(start), toPage(end))
                        Tool.STRIKE -> vm.commitMarkup(index, MarkupKind.STRIKE, toPage(start), toPage(end))
                        Tool.RECT -> vm.commitShape(index, ShapeKind.RECT, toPage(start), toPage(end))
                        Tool.CIRCLE -> vm.commitShape(index, ShapeKind.CIRCLE, toPage(start), toPage(end))
                        Tool.ARROW ->
                            if (freehand) vm.commitPathArrow(index, livePoints.map { toPage(it) })
                            else vm.commitShape(index, ShapeKind.ARROW, toPage(start), toPage(end))
                        else -> {}
                    }
                } else {
                    vm.clearPreview()
                }
                dragStart = null; dragEnd = null
                livePoints.clear()
            }
        }
    }

    val wDp = with(density) { widthPx.toDp() }
    val hDp = with(density) { heightPx.toDp() }
    Box(Modifier.size(wDp, hDp).background(Pd.c.pageSheet).then(gesture)) {
        bmp?.let { Image(it, contentDescription = "Página ${index + 1}", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }

        val color = vm.currentColor().toColor()
        val selColor = Pd.c.primary
        val stroke = vm.strokeWidth * scale
        Canvas(Modifier.fillMaxSize()) {
            // Resultados da busca
            vm.searchHits.forEachIndexed { i, hit ->
                if (hit.page == index) {
                    val current = i == vm.searchIndex
                    hit.quads.forEach { q ->
                        drawQuad(q, ::toScreen, if (current) Color(0x99FF6D00) else Color(0x55FFC400))
                    }
                }
            }
            // Pré-visualização da marcação de texto
            if (vm.previewPage == index) {
                val c = when (tool) {
                    Tool.HIGHLIGHT -> color.copy(alpha = 0.4f)
                    else -> color.copy(alpha = 0.25f)
                }
                vm.previewQuads.forEach { q -> drawQuad(q, ::toScreen, c) }
            }
            val s = dragStart; val e = dragEnd
            if (s != null && e != null) {
                when (tool) {
                    Tool.PEN -> if (livePoints.size > 1) {
                        val path = Path().apply {
                            moveTo(livePoints[0].x, livePoints[0].y)
                            for (k in 1 until livePoints.size) lineTo(livePoints[k].x, livePoints[k].y)
                        }
                        drawPath(path, color, style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round))
                    }
                    Tool.RECT, Tool.CIRCLE -> drawShapeStyle(
                        tool == Tool.CIRCLE, vm.shapeStyle, Offset(minOf(s.x, e.x), minOf(s.y, e.y)),
                        Size(kotlin.math.abs(e.x - s.x), kotlin.math.abs(e.y - s.y)), color, stroke,
                    )
                    Tool.ARROW -> if (vm.arrowStyle.followsPath) {
                        drawPathArrow(livePoints.toList(), color, stroke, head = (stroke * 4.5f).coerceAtLeast(16f))
                    } else {
                        drawArrowStyle(
                            vm.arrowStyle, s, e, color, stroke,
                            head = (stroke * 4.5f).coerceAtLeast(16f),
                            fatWidth = (6f + vm.strokeWidth * 2f) * scale,
                        )
                    }
                    Tool.HIGHLIGHT -> if (vm.highlightFree) {
                        if (livePoints.size > 1) {
                            val path = Path().apply {
                                moveTo(livePoints[0].x, livePoints[0].y)
                                for (k in 1 until livePoints.size) lineTo(livePoints[k].x, livePoints[k].y)
                            }
                            drawPath(
                                path, color.copy(alpha = FREE_HIGHLIGHT_OPACITY),
                                style = Stroke(FREE_HIGHLIGHT_WIDTH * scale, cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                    } else if (vm.previewPage != index || vm.previewQuads.isEmpty()) {
                        drawRect(color.copy(alpha = 0.2f), topLeft = Offset(minOf(s.x, e.x), minOf(s.y, e.y)),
                            size = Size(kotlin.math.abs(e.x - s.x), kotlin.math.abs(e.y - s.y)))
                    }
                    Tool.UNDERLINE, Tool.STRIKE -> if (vm.previewPage != index || vm.previewQuads.isEmpty()) {
                        // Sem texto detectado ainda: mostra o retângulo do arraste.
                        drawRect(color.copy(alpha = 0.2f), topLeft = Offset(minOf(s.x, e.x), minOf(s.y, e.y)),
                            size = Size(kotlin.math.abs(e.x - s.x), kotlin.math.abs(e.y - s.y)))
                    }
                    else -> {}
                }
            }
            // Seleção
            vm.selection?.takeIf { it.page == index }?.let { sel ->
                val tl = toScreen(sel.bounds.x0, sel.bounds.y0)
                val br = toScreen(sel.bounds.x1, sel.bounds.y1)
                val pad = 6.dp.toPx()
                drawRect(
                    selColor, topLeft = Offset(tl.x - pad, tl.y - pad),
                    size = Size(br.x - tl.x + 2 * pad, br.y - tl.y + 2 * pad),
                    style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
                )
            }
        }

        vm.selection?.takeIf { it.page == index }?.let { sel ->
            val tl = toScreen(sel.bounds.x0, sel.bounds.y0)
            val br = toScreen(sel.bounds.x1, sel.bounds.y1)
            val btnY = (if (tl.y > 56 * density.density) tl.y - 52 * density.density else br.y + 8 * density.density)
            PdButton(
                "Apagar",
                onClick = { vm.deleteSelection() },
                style = PdButtonStyle.DANGER,
                leading = Icons.Filled.Delete,
                height = 42.dp,
                modifier = Modifier.offset { IntOffset(tl.x.roundToInt().coerceAtLeast(0), btnY.roundToInt()) },
            )
        }
    }
}

private fun DrawScope.drawQuad(q: QuadF, toScreen: (Float, Float) -> Offset, color: Color) {
    val p = Path().apply {
        val a = toScreen(q.ulx, q.uly); moveTo(a.x, a.y)
        val b = toScreen(q.urx, q.ury); lineTo(b.x, b.y)
        val c = toScreen(q.lrx, q.lry); lineTo(c.x, c.y)
        val d = toScreen(q.llx, q.lly); lineTo(d.x, d.y)
        close()
    }
    drawPath(p, color)
}

/** Tempo parado no fim do traço para ele virar uma linha reta. */
private const val HOLD_TO_STRAIGHTEN_MS = 550L
