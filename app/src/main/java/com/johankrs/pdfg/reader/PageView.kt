package com.johankrs.pdfg.reader

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.layout
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.johankrs.pdfg.ui.AppFont
import com.johankrs.pdfg.ui.PdCircleButton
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
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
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
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.johankrs.pdfg.pdf.AnnotHit
import com.johankrs.pdfg.pdf.AnnotShape
import com.johankrs.pdfg.pdf.LookKind
import com.johankrs.pdfg.pdf.ShapeStyle
import com.johankrs.pdfg.pdf.EditMode
import com.johankrs.pdfg.pdf.MarkupKind
import com.johankrs.pdfg.pdf.PageGeom
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.pdf.QuadF
import com.johankrs.pdfg.pdf.RectF
import com.johankrs.pdfg.pdf.ShapeKind
import com.johankrs.pdfg.ui.Pd
import com.johankrs.pdfg.ui.PdButton
import com.johankrs.pdfg.ui.PdButtonStyle
import com.johankrs.pdfg.ui.toColor
import kotlinx.coroutines.delay
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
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
    onDoubleTap: (Int, Offset) -> Unit = { _, _ -> },
) {
    val doubleTap by rememberUpdatedState(onDoubleTap)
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

    // Depois de soltar, a prévia do desenho fica até a página redesenhada chegar.
    var holdPreview by remember { mutableStateOf(false) }
    fun dropHeldPreview() {
        if (!holdPreview) return
        holdPreview = false
        dragStart = null; dragEnd = null
        livePoints.clear()
        vm.clearPreview()
    }
    LaunchedEffect(bmp) { dropHeldPreview() }
    LaunchedEffect(holdPreview) {
        if (holdPreview) { delay(1500); dropHeldPreview() }
    }

    // Item selecionado: imagens para a prévia do arraste e o arraste em andamento.
    val selHere = vm.selection?.takeIf { it.page == index }
    var images by remember(index) { mutableStateOf<DragImages?>(null) }
    var selDrag by remember(index) { mutableStateOf<SelDrag?>(null) }
    LaunchedEffect(selHere, version, renderWidth) {
        if (selHere == null || selHere.mode == EditMode.NONE) { images = null; return@LaunchedEffect }
        val im = vm.selectionImages(selHere, renderWidth / geom.w)
        images = im?.let { DragImages(selHere, it.ghost.asImageBitmap(), it.patch.asImageBitmap(), it.rect) }
    }
    // Soltou: a prévia some quando a página nova chega (ou depois de um tempo, se algo falhar).
    LaunchedEffect(bmp) { if (selDrag?.released == true) selDrag = null }
    val released = selDrag?.released == true
    LaunchedEffect(released) {
        if (released) { delay(4000); selDrag = null }
    }
    // Seleção por área: o retângulo que o dedo está puxando (tela).
    var marquee by remember(index) { mutableStateOf<Pair<Offset, Offset>?>(null) }
    LaunchedEffect(vm.tool) { if (vm.tool != Tool.SELECT) { selDrag = null; marquee = null } }

    val haptic = LocalHapticFeedback.current
    val tool = vm.tool
    val gesture = when (tool) {
        // Sem ferramenta: toque duplo encaixa a página na largura ou na altura da tela.
        null -> Modifier.pointerInput(index) {
            detectTapGestures(onDoubleTap = { o -> doubleTap(index, o) })
        }
        // Selecionar: toque no traço do item. Com ele selecionado, arrastar o item move;
        // as bolinhas mudam o tamanho (cantos) ou as pontas (linhas e setas retas).
        // Arrastar fora de um item puxa um retângulo: seleciona tudo que ele tocar.
        Tool.SELECT -> Modifier.pointerInput(tool, scale, geom, stylusOnly) {
            fun slopFor(type: PointerType) =
                (if (type == PointerType.Stylus) STYLUS_SLOP_DP else FINGER_SLOP_DP).dp.toPx() / scale

            fun grabAt(sel: Selection, o: Offset): Grab? {
                if (sel.mode == EditMode.NONE) return null
                val pad = SEL_PAD_DP.dp.toPx()
                val touch = HANDLE_TOUCH_DP.dp.toPx()
                val hs = handlePoints(sel.mode, sel.bounds, sel.ends, pad, ::toScreen, sides = sel.isText)
                val k = hs.indices.minByOrNull { hypot(hs[it].x - o.x, hs[it].y - o.y) }
                if (k != null && hypot(hs[k].x - o.x, hs[k].y - o.y) <= touch) {
                    return when {
                        sel.mode == EditMode.ENDS -> Grab.End(k)
                        k >= 4 -> Grab.Side(k - 4)
                        else -> Grab.Corner(k)
                    }
                }
                // O próprio item (o traço, com folga de dedo), não o retângulo em volta.
                if (AnnotHit.grabs(sel.shapes, toPage(o), GRAB_SLOP_DP.dp.toPx() / scale)) return Grab.Move
                // Vários itens: qualquer ponto dentro do contorno leva o grupo todo.
                if (sel.isMulti) {
                    val a = toScreen(sel.bounds.x0, sel.bounds.y0)
                    val b = toScreen(sel.bounds.x1, sel.bounds.y1)
                    if (o.x in (a.x - pad)..(b.x + pad) && o.y in (a.y - pad)..(b.y + pad)) return Grab.Move
                }
                // Itens pequenos: qualquer ponto perto deles serve.
                val tl = toScreen(sel.bounds.x0, sel.bounds.y0)
                val br = toScreen(sel.bounds.x1, sel.bounds.y1)
                val small = SMALL_ITEM_DP.dp.toPx()
                val m = pad + 8.dp.toPx()
                if (br.x - tl.x < small && br.y - tl.y < small &&
                    o.x in (tl.x - m)..(br.x + m) && o.y in (tl.y - m)..(br.y + m)
                ) return Grab.Move
                return null
            }

            awaitEachGesture {
                val down = awaitFirstDown()
                val start = down.position
                val sel = vm.selection?.takeIf { it.page == index && selDrag?.released != true }
                val grab = sel?.let { grabAt(it, start) }
                if (sel == null || grab == null) {
                    if (stylusOnly && down.type != PointerType.Stylus) {
                        // Só a caneta edita: o dedo toca para selecionar e arrasta para rolar.
                        val up = waitForUpOrCancellation() ?: return@awaitEachGesture
                        if (hypot(up.position.x - start.x, up.position.y - start.y) < viewConfiguration.touchSlop) {
                            up.consume()
                            vm.selectAt(index, toPage(start), slopFor(down.type))
                        }
                        return@awaitEachGesture
                    }
                    // Toque fora: seleciona outro item (ou nenhum). Arrastar puxa o retângulo
                    // da seleção por área; dois dedos continuam rolando e dando zoom.
                    down.consume()
                    var end = start
                    var pulling = false
                    var finished = false
                    while (true) {
                        val ev = awaitPointerEvent()
                        if (ev.changes.count { it.pressed } > 1) break
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) { finished = true; break }
                        c.consume()
                        end = c.position
                        if (!pulling && hypot(end.x - start.x, end.y - start.y) > viewConfiguration.touchSlop) {
                            pulling = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        if (pulling) marquee = start to end
                    }
                    marquee = null
                    if (finished) {
                        if (pulling) {
                            val a = toPage(start)
                            val b = toPage(end)
                            vm.selectArea(index, RectF(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y)))
                        } else {
                            vm.selectAt(index, toPage(start), slopFor(down.type))
                        }
                    }
                    return@awaitEachGesture
                }
                down.consume()
                var drag = SelDrag(sel, grab, 0f, 0f, img = images?.takeIf { it.sel == sel })
                var moved = false
                var finished = false
                while (true) {
                    val ev = awaitPointerEvent()
                    if (ev.changes.count { it.pressed } > 1) break // dois dedos: zoom/rolagem
                    val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                    if (!c.pressed) { finished = true; break }
                    c.consume()
                    val p = c.position
                    if (!moved && hypot(p.x - start.x, p.y - start.y) > viewConfiguration.touchSlop / 2) {
                        moved = true
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    }
                    if (moved) {
                        if (drag.img == null) drag = drag.copy(img = images?.takeIf { it.sel == sel })
                        drag = drag.copy(dx = (p.x - start.x) / scale, dy = (p.y - start.y) / scale)
                        selDrag = drag
                    }
                }
                if (finished && moved) {
                    // Fica a prévia no lugar novo até a página ser redesenhada.
                    selDrag = drag.copy(released = true)
                    when (grab) {
                        Grab.Move -> vm.moveSelection(drag.dx, drag.dy)
                        is Grab.Corner -> vm.resizeSelection(previewRect(drag))
                        is Grab.Side -> previewRect(drag).let { vm.reflowSelection(it.x0, it.x1) }
                        is Grab.End -> previewEnds(drag).let { (a, b) -> vm.setSelectionEnds(a, b) }
                    }
                } else {
                    selDrag = null
                    // Toque sem arrastar em cima do item: escolhe de novo (pode ser outro por baixo).
                    // Na bolinha, um toque não faz nada.
                    if (finished && grab == Grab.Move) vm.selectAt(index, toPage(start), slopFor(down.type))
                }
            }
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
                if (holdPreview) { holdPreview = false; vm.clearPreview() }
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
                var committed = false
                if (finished) {
                    committed = true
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
                        else -> committed = false
                    }
                } else {
                    vm.clearPreview()
                }
                if (committed) {
                    // O desenho fica na tela até a página nova (com a anotação) chegar: sem piscar.
                    holdPreview = true
                } else {
                    dragStart = null; dragEnd = null
                    livePoints.clear()
                }
            }
        }
    }

    val wDp = with(density) { widthPx.toDp() }
    val hDp = with(density) { heightPx.toDp() }
    Box(Modifier.size(wDp, hDp).background(Pd.c.pageSheet).then(gesture)) {
        bmp?.let { Image(it, contentDescription = "Página ${index + 1}", modifier = Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds) }

        val color = vm.currentColor().toColor()
        val selColor = Pd.c.primary
        val handleFill = Pd.c.surface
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
            // Seleção (e o arraste do item selecionado)
            val pad = SEL_PAD_DP.dp.toPx()
            val d = selDrag
            if (d != null && d.sel.page == index) {
                val pr = previewRect(d)
                // Cobre o lugar antigo com a página sem o item.
                d.img?.let { img ->
                    drawImageIn(img.patch, toScreen(img.rect.x0, img.rect.y0), toScreen(img.rect.x1, img.rect.y1))
                }
                // Mudando o tamanho ou uma ponta, o item é desenhado de novo como na criação
                // (mesma espessura, mesma ponta de seta), sem esticar a imagem dele.
                val redrawn = d.grab != Grab.Move && drawLookPreview(d, pr, scale, ::toScreen)
                if (!redrawn) {
                    // Mover (e caixa de texto, que muda de tamanho por igual): a imagem do item.
                    d.img?.let { img ->
                        if (d.grab is Grab.Side) {
                            // Largura do texto: a letra não estica; o texto quebra de novo ao soltar.
                            val dx = pr.x0 - d.sel.bounds.x0
                            drawImageIn(
                                img.ghost, toScreen(img.rect.x0 + dx, img.rect.y0), toScreen(img.rect.x1 + dx, img.rect.y1),
                                alpha = 0.9f,
                            )
                        } else if (d.grab !is Grab.End) {
                            val map = AnnotHit.mapper(d.sel.bounds, pr)
                            val a = map(PtF(img.rect.x0, img.rect.y0))
                            val b = map(PtF(img.rect.x1, img.rect.y1))
                            drawImageIn(img.ghost, toScreen(a.x, a.y), toScreen(b.x, b.y), alpha = 0.9f)
                        }
                    }
                    if (d.grab is Grab.End || (d.img == null && d.sel.mode == EditMode.ENDS)) {
                        val (a, b) = previewEnds(d)
                        drawLine(selColor, toScreen(a.x, a.y), toScreen(b.x, b.y), 3.dp.toPx(), cap = StrokeCap.Round)
                    }
                }
                drawSelection(d.sel.mode, pr, if (d.sel.mode == EditMode.ENDS) previewEnds(d) else null, pad, selColor, handleFill, ::toScreen, d.sel.isText)
            } else if (selHere != null) {
                if (selHere.isMulti) {
                    // Vários itens: um contorno fino em cada um, além do contorno do grupo.
                    selHere.shapes.forEach { sh ->
                        val r = AnnotHit.shapeBounds(sh)
                        val tl = toScreen(r.x0, r.y0)
                        val br = toScreen(r.x1, r.y1)
                        val m = 2.dp.toPx()
                        drawRect(
                            selColor.copy(alpha = 0.7f), topLeft = Offset(tl.x - m, tl.y - m),
                            size = Size(br.x - tl.x + 2 * m, br.y - tl.y + 2 * m), style = Stroke(1.5.dp.toPx()),
                        )
                    }
                }
                drawSelection(selHere.mode, selHere.bounds, selHere.ends, pad, selColor, handleFill, ::toScreen, selHere.isText)
            }
            // Retângulo da seleção por área, enquanto o dedo puxa.
            marquee?.let { (a, b) ->
                val tl = Offset(min(a.x, b.x), min(a.y, b.y))
                val sz = Size(kotlin.math.abs(b.x - a.x), kotlin.math.abs(b.y - a.y))
                drawRect(selColor.copy(alpha = 0.12f), topLeft = tl, size = sz)
                drawRect(
                    selColor, topLeft = tl, size = sz,
                    style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
                )
            }
        }

        selHere?.takeIf { selDrag == null }?.let { sel ->
            val tl = toScreen(sel.bounds.x0, sel.bounds.y0)
            val br = toScreen(sel.bounds.x1, sel.bounds.y1)
            val pad = SEL_PAD_DP * density.density
            val top = tl.y - pad
            val btnY = if (top > 64 * density.density) top - 54 * density.density else br.y + pad + 14 * density.density
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                // Junto do item, sem sair da página pela direita.
                modifier = Modifier.layout { m, cons ->
                    val pl = m.measure(cons.copy(minWidth = 0, minHeight = 0))
                    layout(pl.width, pl.height) {
                        val x = tl.x.roundToInt().coerceAtMost(widthPx.roundToInt() - pl.width).coerceAtLeast(0)
                        pl.place(x, btnY.roundToInt())
                    }
                },
            ) {
                PdButton(
                    "Apagar",
                    onClick = { vm.deleteSelection() },
                    style = PdButtonStyle.DANGER,
                    leading = Icons.Filled.Delete,
                    height = 42.dp,
                )
                if (sel.isText) TextSizeStepper(
                    size = (sel.look?.textSize ?: 0f) / textScaleFor(geom.w),
                    onStep = { up -> vm.stepSelectionTextSize(up) },
                )
            }
        }
    }
}

/** –/+ da letra da caixa de texto selecionada, com o tamanho atual no meio. */
@Composable
private fun TextSizeStepper(size: Float, onStep: (Boolean) -> Unit) {
    val c = Pd.c
    Row(
        Modifier.height(42.dp).clip(RoundedCornerShape(21.dp)).background(c.surface).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PdCircleButton(Icons.Filled.Remove, "Letra menor", { onStep(false) }, size = 34.dp, enabled = size > MIN_TEXT_PT + 0.5f)
        Text(
            if (size > 0f) size.roundToInt().toString() else "–",
            color = c.text,
            fontFamily = AppFont,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 16.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(36.dp),
        )
        PdCircleButton(Icons.Filled.Add, "Letra maior", { onStep(true) }, size = 34.dp, enabled = size < MAX_TEXT_PT - 0.5f)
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

/** Folga para selecionar tocando o traço: caneta é precisa, dedo nem tanto. */
private const val STYLUS_SLOP_DP = 6f
private const val FINGER_SLOP_DP = 12f
/** Folga para pegar (arrastar) o item já selecionado. */
private const val GRAB_SLOP_DP = 16f
/** Itens menores que isso (na tela) podem ser pegos em qualquer ponto perto deles. */
private const val SMALL_ITEM_DP = 48f
/** Espaço entre o item e o contorno tracejado da seleção. */
private const val SEL_PAD_DP = 6f
/** Raio de toque das bolinhas (cantos e pontas). */
private const val HANDLE_TOUCH_DP = 24f
private const val HANDLE_RADIUS_DP = 7f
/** Tamanho mínimo ao redimensionar (pontos da página). */
private const val MIN_SIZE = 6f
/** Largura mínima da caixa de texto ao puxar um lado (pontos da página). */
private const val MIN_TEXT_W = 24f

/** O que o dedo pegou no item selecionado. */
private sealed interface Grab {
    data object Move : Grab
    /** Canto: 0 sup. esq., 1 sup. dir., 2 inf. dir., 3 inf. esq. */
    data class Corner(val k: Int) : Grab
    /** Ponta da linha/seta: 0 começo, 1 fim. */
    data class End(val k: Int) : Grab
    /** Lado da caixa de texto: 0 esquerdo, 1 direito (muda a largura, a letra fica igual). */
    data class Side(val k: Int) : Grab
}

/** Imagens da prévia: o item sozinho e o pedaço da página sem ele, cobrindo [rect]. */
private class DragImages(val sel: Selection, val ghost: ImageBitmap, val patch: ImageBitmap, val rect: RectF)

/** Arraste do item selecionado: deslocamento em pontos da página; [released] = soltou, esperando a página nova. */
private data class SelDrag(
    val sel: Selection,
    val grab: Grab,
    val dx: Float,
    val dy: Float,
    val released: Boolean = false,
    val img: DragImages? = null,
)

/** Retângulo do item durante o arraste (pontos da página). */
private fun previewRect(d: SelDrag): RectF {
    val b = d.sel.bounds
    return when (val g = d.grab) {
        Grab.Move -> RectF(b.x0 + d.dx, b.y0 + d.dy, b.x1 + d.dx, b.y1 + d.dy)
        is Grab.Corner -> {
            val free = when (g.k) {
                0 -> RectF(min(b.x0 + d.dx, b.x1 - MIN_SIZE), min(b.y0 + d.dy, b.y1 - MIN_SIZE), b.x1, b.y1)
                1 -> RectF(b.x0, min(b.y0 + d.dy, b.y1 - MIN_SIZE), max(b.x1 + d.dx, b.x0 + MIN_SIZE), b.y1)
                2 -> RectF(b.x0, b.y0, max(b.x1 + d.dx, b.x0 + MIN_SIZE), max(b.y1 + d.dy, b.y0 + MIN_SIZE))
                else -> RectF(min(b.x0 + d.dx, b.x1 - MIN_SIZE), b.y0, b.x1, max(b.y1 + d.dy, b.y0 + MIN_SIZE))
            }
            // Caixa de texto: a letra cresce junto, então a caixa muda de tamanho por igual.
            if (d.sel.look?.kind == LookKind.TEXT) AnnotHit.uniformResize(b, free, g.k, MIN_SIZE) else free
        }
        is Grab.Side ->
            if (g.k == 0) RectF(min(b.x0 + d.dx, b.x1 - MIN_TEXT_W), b.y0, b.x1, b.y1)
            else RectF(b.x0, b.y0, max(b.x1 + d.dx, b.x0 + MIN_TEXT_W), b.y1)
        is Grab.End -> {
            val (a, c) = previewEnds(d)
            // A ponta grossa da seta fica fora da linha: mantém a folga que havia em volta.
            val e = d.sel.ends
            val padX = if (e != null) max(0f, min(e.first.x, e.second.x) - b.x0) else 0f
            val padY = if (e != null) max(0f, min(e.first.y, e.second.y) - b.y0) else 0f
            RectF(min(a.x, c.x) - padX, min(a.y, c.y) - padY, max(a.x, c.x) + padX, max(a.y, c.y) + padY)
        }
    }
}

/** Pontas da linha/seta durante o arraste (pontos da página). */
private fun previewEnds(d: SelDrag): Pair<PtF, PtF> {
    val e = d.sel.ends ?: return PtF(d.sel.bounds.x0, d.sel.bounds.y0) to PtF(d.sel.bounds.x1, d.sel.bounds.y1)
    val (a, b) = e
    return when (val g = d.grab) {
        is Grab.End -> if (g.k == 0) PtF(a.x + d.dx, a.y + d.dy) to b else a to PtF(b.x + d.dx, b.y + d.dy)
        Grab.Move -> PtF(a.x + d.dx, a.y + d.dy) to PtF(b.x + d.dx, b.y + d.dy)
        is Grab.Corner, is Grab.Side -> e
    }
}

/** Onde ficam as bolinhas (tela): cantos do contorno, ou as pontas da linha/seta. */
private fun handlePoints(
    mode: EditMode, b: RectF, ends: Pair<PtF, PtF>?, pad: Float, toScreen: (Float, Float) -> Offset,
    sides: Boolean = false,
): List<Offset> = when (mode) {
    EditMode.BOX -> {
        val tl = toScreen(b.x0, b.y0)
        val br = toScreen(b.x1, b.y1)
        val corners = listOf(
            Offset(tl.x - pad, tl.y - pad), Offset(br.x + pad, tl.y - pad),
            Offset(br.x + pad, br.y + pad), Offset(tl.x - pad, br.y + pad),
        )
        // Caixa de texto: bolinhas no meio dos lados mudam só a largura (índices 4 e 5).
        if (sides) corners + listOf(Offset(tl.x - pad, (tl.y + br.y) / 2), Offset(br.x + pad, (tl.y + br.y) / 2))
        else corners
    }
    EditMode.ENDS -> ends?.let { (a, c) -> listOf(toScreen(a.x, a.y), toScreen(c.x, c.y)) }.orEmpty()
    else -> emptyList()
}

/** Contorno tracejado (menos em linhas/setas, que mostram só as pontas) e as bolinhas. */
private fun DrawScope.drawSelection(
    mode: EditMode, b: RectF, ends: Pair<PtF, PtF>?, pad: Float, color: Color, fill: Color,
    toScreen: (Float, Float) -> Offset, sides: Boolean = false,
) {
    if (mode != EditMode.ENDS || ends == null) {
        val tl = toScreen(b.x0, b.y0)
        val br = toScreen(b.x1, b.y1)
        drawRect(
            color, topLeft = Offset(tl.x - pad, tl.y - pad),
            size = Size(br.x - tl.x + 2 * pad, br.y - tl.y + 2 * pad),
            style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))),
        )
    }
    val r = HANDLE_RADIUS_DP.dp.toPx()
    handlePoints(mode, b, ends, pad, toScreen, sides).forEachIndexed { k, h ->
        if (k >= 4) {
            // Lado da caixa de texto: pílula em pé (puxa para os lados).
            val w = r * 1.1f
            val hh = r * 2.4f
            drawRoundRect(fill, Offset(h.x - w / 2, h.y - hh / 2), Size(w, hh), androidx.compose.ui.geometry.CornerRadius(w / 2))
            drawRoundRect(
                color, Offset(h.x - w / 2, h.y - hh / 2), Size(w, hh), androidx.compose.ui.geometry.CornerRadius(w / 2),
                style = Stroke(2.5.dp.toPx()),
            )
        } else {
            drawCircle(fill, r, h)
            drawCircle(color, r, h, style = Stroke(2.5.dp.toPx()))
        }
    }
}

/**
 * O item com o tamanho ou as pontas novas, desenhado como na criação: a espessura
 * do traço e o tamanho da ponta da seta não mudam. Retorna false quando o tipo não
 * tem desenho próprio (aí a prévia usa a imagem do item).
 */
private fun DrawScope.drawLookPreview(d: SelDrag, pr: RectF, scale: Float, toScreen: (Float, Float) -> Offset): Boolean {
    val look = d.sel.look ?: return false
    val base = look.color.toColor()
    // O preenchido já sai translúcido no drawShapeStyle (como no PDF).
    val color = if (look.opacity < 1f && look.shape != ShapeStyle.FILLED) base.copy(alpha = look.opacity) else base
    val w = max(1f, look.width * scale)
    val head = (w * 4.5f).coerceAtLeast(16f)
    fun o(p: PtF) = toScreen(p.x, p.y)
    return when (look.kind) {
        LookKind.LINE -> {
            val arrow = look.arrow ?: return false
            val (a, b) = previewEnds(d)
            drawArrowStyle(arrow, o(a), o(b), color, w, head = head, fatWidth = look.fatWidth * scale)
            true
        }
        LookKind.BOX, LookKind.OVAL -> {
            // A borda fica por dentro do retângulo, como o MuPDF desenha.
            val half = look.width / 2f
            val tl = toScreen(pr.x0 + half, pr.y0 + half)
            val br = toScreen(pr.x1 - half, pr.y1 - half)
            drawShapeStyle(
                look.kind == LookKind.OVAL, look.shape ?: ShapeStyle.OUTLINE, tl,
                Size(max(1f, br.x - tl.x), max(1f, br.y - tl.y)), color, w,
            )
            true
        }
        LookKind.PEN, LookKind.PATH_ARROW -> {
            val strokes = d.sel.shapes.filterIsInstance<AnnotShape.Strokes>().flatMap { it.strokes }
            if (strokes.isEmpty()) return false
            val map = AnnotHit.mapper(d.sel.bounds, pr)
            strokes.forEach { pts ->
                val sp = pts.map { o(map(it)) }
                if (look.kind == LookKind.PATH_ARROW) {
                    drawPathArrow(sp, color, w, head = head)
                } else if (sp.size > 1) {
                    val path = Path().apply {
                        moveTo(sp[0].x, sp[0].y)
                        for (k in 1 until sp.size) lineTo(sp[k].x, sp[k].y)
                    }
                    drawPath(path, color, style = Stroke(w, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
            }
            true
        }
        else -> false
    }
}

/** Desenha [img] esticada entre [tl] e [br] (tela). */
private fun DrawScope.drawImageIn(img: ImageBitmap, tl: Offset, br: Offset, alpha: Float = 1f) {
    val w = (br.x - tl.x).roundToInt()
    val h = (br.y - tl.y).roundToInt()
    if (w < 1 || h < 1) return
    drawImage(
        img, srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height),
        dstOffset = IntOffset(tl.x.roundToInt(), tl.y.roundToInt()), dstSize = IntSize(w, h),
        alpha = alpha, filterQuality = FilterQuality.Low,
    )
}
