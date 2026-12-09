package com.johankrs.pdfg.pdf

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Forma de uma anotação, para a seleção ser pelo traço (e não pelo retângulo em volta)
 * e para mover e redimensionar. Coordenadas em pontos da página (espaço do MuPDF).
 */
sealed interface AnnotShape {
    /** Traços abertos: caneta, linha/seta, seta curva. */
    data class Strokes(val strokes: List<List<PtF>>, val width: Float) : AnnotShape
    /** Área cheia: seta grossa/pontuda. */
    data class Area(val points: List<PtF>) : AnnotShape
    /** Quadrado ou círculo: só a borda, ou a área toda quando preenchido. */
    data class Box(val rect: RectF, val width: Float, val filled: Boolean, val oval: Boolean) : AnnotShape
    /** Marcações de texto (marca-texto, sublinhado, riscado). */
    data class Quads(val quads: List<QuadF>) : AnnotShape
    /** Caixa de texto, nota, carimbo… (o retângulo é a própria anotação). */
    data class Block(val rect: RectF) : AnnotShape
}

/** O que dá para fazer com a anotação selecionada. */
enum class EditMode {
    /** Só apagar (marcações presas ao texto). */
    NONE,
    /** Arrastar (números, notas). */
    MOVE,
    /** Arrastar e redimensionar pelos cantos. */
    BOX,
    /** Arrastar e mover cada ponta (linhas e setas retas). */
    ENDS,
}

/**
 * Anotação selecionada: índice na página, retângulo, o que dá para editar, as pontas (setas)
 * e a forma de cada parte (para saber, sem perguntar ao MuPDF, se o dedo pegou o item).
 */
data class SelInfo(
    val index: Int,
    val bounds: RectF,
    val mode: EditMode,
    val ends: Pair<PtF, PtF>? = null,
    val shapes: List<AnnotShape> = emptyList(),
    val look: AnnotLook? = null,
    /** Seleção por área com mais de um item: os índices de todos (vazio = só [index]). */
    val members: List<Int> = emptyList(),
)

/** Que tipo de desenho o item é, para a prévia do arraste. */
enum class LookKind { LINE, BOX, OVAL, PEN, PATH_ARROW, TEXT, OTHER }

/**
 * Aparência do item selecionado. Ao mudar o tamanho ou mover uma ponta, a prévia é
 * desenhada de novo como na criação (mesma espessura, mesma ponta de seta), em vez de
 * esticar a imagem do item, que deformava o traço.
 */
data class AnnotLook(
    val kind: LookKind,
    /** Cor ARGB. */
    val color: Long,
    /** Espessura do traço, em pontos da página. */
    val width: Float,
    val opacity: Float = 1f,
    val arrow: ArrowStyle? = null,
    val shape: ShapeStyle? = null,
    /** Largura da haste da seta grossa/pontuda (pontos). */
    val fatWidth: Float = 0f,
    /** Tamanho da letra da caixa de texto (pontos). */
    val textSize: Float = 0f,
)

/** Imagens para arrastar: o item sozinho ([ghost]) e o pedaço da página sem ele ([patch]), ambos cobrindo [rect]. */
class SelImages(val ghost: android.graphics.Bitmap, val patch: android.graphics.Bitmap, val rect: RectF)

object AnnotHit {

    /**
     * Redimensionar sem distorcer (caixa de texto): a mesma escala nas duas direções,
     * presa no canto oposto ao [corner] puxado (0 sup. esq., 1 sup. dir., 2 inf. dir., 3 inf. esq.).
     * [free] é o retângulo que o dedo formaria sem a trava.
     */
    fun uniformResize(b: RectF, free: RectF, corner: Int, minSize: Float): RectF {
        val w = max(1e-3f, b.x1 - b.x0)
        val h = max(1e-3f, b.y1 - b.y0)
        val sx = (free.x1 - free.x0) / w
        val sy = (free.y1 - free.y0) / h
        val k = max((sx + sy) / 2f, max(minSize / w, minSize / h))
        val nw = w * k
        val nh = h * k
        return when (corner) {
            0 -> RectF(b.x1 - nw, b.y1 - nh, b.x1, b.y1)
            1 -> RectF(b.x0, b.y1 - nh, b.x0 + nw, b.y1)
            2 -> RectF(b.x0, b.y0, b.x0 + nw, b.y0 + nh)
            else -> RectF(b.x1 - nw, b.y0, b.x1, b.y0 + nh)
        }
    }

    /** O ponto [p] toca a forma, com folga [slop] (em pontos da página)? */
    fun hits(shape: AnnotShape, p: PtF, slop: Float): Boolean = when (shape) {
        is AnnotShape.Strokes -> shape.strokes.any { nearPolyline(it, p, shape.width / 2 + slop) }
        is AnnotShape.Area -> insidePolygon(shape.points, p) || nearPolyline(shape.points + shape.points.take(1), p, slop)
        is AnnotShape.Box -> hitsBox(shape, p, slop)
        is AnnotShape.Quads -> shape.quads.any { q ->
            p.x >= min(q.ulx, q.llx) - slop && p.x <= max(q.urx, q.lrx) + slop &&
                p.y >= min(q.uly, q.ury) - slop && p.y <= max(q.lly, q.lry) + slop
        }
        is AnnotShape.Block -> shape.rect.contains(p, slop)
    }

    /**
     * Para ARRASTAR o item já selecionado: o traço (com folga) ou, em quadrados e
     * círculos, também o miolo. Um ponto qualquer dentro do retângulo de uma curva não conta.
     */
    fun grabs(shapes: List<AnnotShape>, p: PtF, slop: Float): Boolean = shapes.any { s ->
        when (s) {
            is AnnotShape.Box -> hits(s.copy(filled = true), p, slop)
            else -> hits(s, p, slop)
        }
    }

    fun distToSegment(p: PtF, a: PtF, b: PtF): Float {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val len2 = dx * dx + dy * dy
        if (len2 < 1e-6f) return hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / len2).coerceIn(0f, 1f)
        return hypot(p.x - (a.x + t * dx), p.y - (a.y + t * dy))
    }

    private fun nearPolyline(pts: List<PtF>, p: PtF, tol: Float): Boolean {
        if (pts.isEmpty()) return false
        if (pts.size == 1) return hypot(p.x - pts[0].x, p.y - pts[0].y) <= tol
        for (k in 0 until pts.size - 1) if (distToSegment(p, pts[k], pts[k + 1]) <= tol) return true
        return false
    }

    fun insidePolygon(pts: List<PtF>, p: PtF): Boolean {
        var inside = false
        var j = pts.size - 1
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[j]
            if ((a.y > p.y) != (b.y > p.y) && p.x < (b.x - a.x) * (p.y - a.y) / (b.y - a.y) + a.x) inside = !inside
            j = i
        }
        return inside
    }

    private fun hitsBox(b: AnnotShape.Box, p: PtF, slop: Float): Boolean {
        val r = b.rect
        // O traço fica por dentro do retângulo, centrado a meia espessura da borda.
        val half = b.width / 2
        val x0 = r.x0 + half
        val y0 = r.y0 + half
        val x1 = r.x1 - half
        val y1 = r.y1 - half
        val tol = half + slop
        if (!b.oval) {
            val inside = p.x in x0..x1 && p.y in y0..y1
            if (b.filled) return r.contains(p, slop)
            if (!r.contains(p, slop)) return false
            if (!inside) return true // na borda (entre o contorno e a folga)
            val d = minOf(p.x - x0, x1 - p.x, p.y - y0, y1 - p.y)
            return d <= tol
        }
        val cx = (x0 + x1) / 2
        val cy = (y0 + y1) / 2
        val rx = max((x1 - x0) / 2, 0.5f)
        val ry = max((y1 - y0) / 2, 0.5f)
        val dx = p.x - cx
        val dy = p.y - cy
        val k = sqrt((dx / rx) * (dx / rx) + (dy / ry) * (dy / ry))
        if (b.filled && k <= 1f) return true
        if (k < 1e-4f) return min(rx, ry) <= tol
        // Distância aproximada até a elipse, ao longo do raio que passa pelo ponto.
        val dist = abs(k - 1f) * hypot(dx, dy) / k
        return dist <= tol
    }

    /**
     * O MuPDF devolve um quadrilátero por palavra (ou por pedaço de linha). Em texto
     * justificado os espaços ficam largos e o marca-texto saía "picotado". Aqui os
     * pedaços seguidos da mesma linha viram uma faixa só. Não junta colunas diferentes
     * (vão maior que [maxGapRatio] vezes a altura da linha) nem texto inclinado.
     */
    fun mergeLineQuads(quads: List<QuadF>, maxGapRatio: Float = 1.6f): List<QuadF> {
        val out = ArrayList<QuadF>(quads.size)
        var cur: QuadF? = null
        for (q in quads) {
            val c = cur
            cur = if (c != null && sameLine(c, q, maxGapRatio)) {
                QuadF.fromRect(min(c.left, q.left), min(c.top, q.top), max(c.right, q.right), max(c.bottom, q.bottom))
            } else {
                if (c != null) out += c
                q
            }
        }
        cur?.let { out += it }
        return out
    }

    /**
     * Quebra [text] em linhas que cabem em [maxW] (mesma unidade de [measure]): por
     * palavras, mantendo as quebras de linha que a pessoa digitou. Uma palavra maior que
     * a largura é cortada por letras.
     */
    fun wrapText(text: String, maxW: Float, measure: (String) -> Float): List<String> {
        val out = ArrayList<String>()
        for (para in text.split('\n')) {
            var line = ""
            for (word in para.split(' ')) {
                val cand = if (line.isEmpty()) word else "$line $word"
                if (line.isEmpty() || measure(cand) <= maxW) {
                    line = cand
                } else {
                    out += line
                    line = word
                }
                // Palavra comprida demais sozinha: corta por letras.
                while (line.length > 1 && measure(line) > maxW) {
                    var k = line.length - 1
                    while (k > 1 && measure(line.substring(0, k)) > maxW) k--
                    out += line.substring(0, k)
                    line = line.substring(k)
                }
            }
            out += line
        }
        return out
    }

    /** Mesma linha de texto: as faixas se sobrepõem em pelo menos metade da altura. */
    fun sameRow(a: QuadF, b: QuadF): Boolean {
        val overlap = min(a.bottom, b.bottom) - max(a.top, b.top)
        return overlap >= 0.5f * min(a.bottom - a.top, b.bottom - b.top)
    }

    /**
     * Junta as faixas de marca-texto da mesma linha que se tocam (ou ficam a um vão curto),
     * em qualquer ordem: marcar de novo um trecho já marcado não empilha a cor.
     */
    fun unionBands(quads: List<QuadF>, maxGapRatio: Float = 1.6f): List<QuadF> {
        val rows = ArrayList<MutableList<QuadF>>()
        for (q in quads.sortedWith(compareBy({ it.top }, { it.left }))) {
            val row = if (upright(q)) rows.firstOrNull { r -> upright(r[0]) && sameRow(r[0], q) } else null
            if (row != null) row += q else rows += mutableListOf(q)
        }
        return rows.flatMap { r -> mergeLineQuads(r.sortedBy { it.left }, maxGapRatio) }
    }

    /** As duas faixas estão na mesma linha e se tocam (ou têm um vão curto entre elas). */
    fun bandsTouch(a: QuadF, b: QuadF, maxGapRatio: Float = 1.6f): Boolean {
        if (!upright(a) || !upright(b) || !sameRow(a, b)) return false
        val h = max(a.bottom - a.top, b.bottom - b.top)
        val gap = max(a.left, b.left) - min(a.right, b.right)
        return gap <= maxGapRatio * h
    }

    /**
     * Quanto a ponta arredondada do marca-texto do MuPDF passa da faixa, em alturas de linha
     * (curva com controle a h/4,2425: o meio dela vai 0,75 disso para fora).
     */
    const val HIGHLIGHT_CAP = 0.75f / 4.2425f

    /**
     * Marca-texto por cima de outro (de outra cor): fica só o que ainda não estava marcado.
     * O pedaço novo para antes da ponta arredondada do vizinho, para as cores não se somarem.
     * Pedaços menores que um terço da altura da linha somem.
     */
    fun subtractBands(news: List<QuadF>, covered: List<QuadF>): List<QuadF> {
        val out = ArrayList<QuadF>(news.size)
        for (q in news) {
            if (!upright(q)) { out += q; continue }
            val h = q.bottom - q.top
            var pieces = listOf(q.left to q.right)
            for (c in covered) {
                if (!upright(c) || !sameRow(q, c)) continue
                val margin = HIGHLIGHT_CAP * (h + (c.bottom - c.top))
                val a = c.left - margin
                val b = c.right + margin
                pieces = pieces.flatMap { (l, r) ->
                    if (b <= l || a >= r) listOf(l to r)
                    else listOfNotNull((l to a).takeIf { a > l }, (b to r).takeIf { b < r })
                }
            }
            pieces.filter { (l, r) -> r - l >= h / 3f }.forEach { (l, r) -> out += QuadF.fromRect(l, q.top, r, q.bottom) }
        }
        return out
    }

    private fun upright(q: QuadF): Boolean {
        val h = q.bottom - q.top
        return h > 0f && abs(q.uly - q.ury) <= h * 0.15f && abs(q.lly - q.lry) <= h * 0.15f &&
            abs(q.ulx - q.llx) <= h * 0.15f && abs(q.urx - q.lrx) <= h * 0.15f
    }

    private fun sameLine(a: QuadF, b: QuadF, maxGapRatio: Float): Boolean {
        if (!upright(a) || !upright(b)) return false
        val ha = a.bottom - a.top
        val hb = b.bottom - b.top
        val overlap = min(a.bottom, b.bottom) - max(a.top, b.top)
        if (overlap < 0.5f * min(ha, hb)) return false
        // Da esquerda para a direita, com um vão de no máximo algumas letras.
        val gap = b.left - a.right
        return gap >= -0.5f * max(ha, hb) && gap <= maxGapRatio * max(ha, hb)
    }

    /**
     * Seleção por área: o retângulo [r] encosta no item de verdade (no traço, na área
     * cheia ou na borda). Um retângulo inteiro dentro de um quadrado vazado não o pega.
     */
    fun touchesRect(shape: AnnotShape, r: RectF): Boolean = when (shape) {
        is AnnotShape.Strokes -> shape.strokes.any { polylineTouches(it, r, shape.width / 2) }
        is AnnotShape.Area -> polygonTouches(shape.points, r)
        is AnnotShape.Box -> {
            val outline = boxOutline(shape)
            if (shape.filled) polygonTouches(outline, r) else polylineTouches(outline + outline.take(1), r, shape.width / 2)
        }
        is AnnotShape.Quads -> shape.quads.any { q ->
            polygonTouches(listOf(PtF(q.ulx, q.uly), PtF(q.urx, q.ury), PtF(q.lrx, q.lry), PtF(q.llx, q.lly)), r)
        }
        is AnnotShape.Block -> overlaps(shape.rect, r)
    }

    /** Retângulo em volta da forma. */
    fun shapeBounds(shape: AnnotShape): RectF = when (shape) {
        is AnnotShape.Strokes -> boundsOf(shape.strokes.flatten()).let {
            val h = shape.width / 2
            RectF(it.x0 - h, it.y0 - h, it.x1 + h, it.y1 + h)
        }
        is AnnotShape.Area -> boundsOf(shape.points)
        is AnnotShape.Box -> shape.rect
        is AnnotShape.Quads -> boundsOf(shape.quads.flatMap { q ->
            listOf(PtF(q.ulx, q.uly), PtF(q.urx, q.ury), PtF(q.lrx, q.lry), PtF(q.llx, q.lly))
        })
        is AnnotShape.Block -> shape.rect
    }

    fun overlaps(a: RectF, b: RectF) = a.x0 <= b.x1 && b.x0 <= a.x1 && a.y0 <= b.y1 && b.y0 <= a.y1

    /** Contorno da borda (a meia espessura para dentro); círculos viram um polígono. */
    private fun boxOutline(b: AnnotShape.Box): List<PtF> {
        val h = b.width / 2
        val x0 = b.rect.x0 + h; val y0 = b.rect.y0 + h
        val x1 = b.rect.x1 - h; val y1 = b.rect.y1 - h
        if (!b.oval) return listOf(PtF(x0, y0), PtF(x1, y0), PtF(x1, y1), PtF(x0, y1))
        val cx = (x0 + x1) / 2; val cy = (y0 + y1) / 2
        val rx = (x1 - x0) / 2; val ry = (y1 - y0) / 2
        return (0 until 48).map { k ->
            val t = k * 2.0 * Math.PI / 48
            PtF(cx + rx * kotlin.math.cos(t).toFloat(), cy + ry * kotlin.math.sin(t).toFloat())
        }
    }

    private fun polylineTouches(pts: List<PtF>, r: RectF, tol: Float): Boolean {
        val g = RectF(r.x0 - tol, r.y0 - tol, r.x1 + tol, r.y1 + tol)
        if (pts.isEmpty()) return false
        if (pts.any { g.contains(it) }) return true
        for (k in 0 until pts.size - 1) if (segmentCrossesRect(pts[k], pts[k + 1], g)) return true
        return false
    }

    private fun polygonTouches(pts: List<PtF>, r: RectF): Boolean {
        if (pts.isEmpty()) return false
        if (pts.any { r.contains(it) }) return true
        // O retângulo inteiro dentro da área cheia.
        if (insidePolygon(pts, PtF((r.x0 + r.x1) / 2, (r.y0 + r.y1) / 2))) return true
        val closed = pts + pts.first()
        for (k in 0 until closed.size - 1) if (segmentCrossesRect(closed[k], closed[k + 1], r)) return true
        return false
    }

    private fun segmentCrossesRect(a: PtF, b: PtF, r: RectF): Boolean {
        val c = listOf(PtF(r.x0, r.y0), PtF(r.x1, r.y0), PtF(r.x1, r.y1), PtF(r.x0, r.y1))
        for (k in 0 until 4) if (segmentsCross(a, b, c[k], c[(k + 1) % 4])) return true
        return false
    }

    private fun segmentsCross(p1: PtF, p2: PtF, p3: PtF, p4: PtF): Boolean {
        fun cross(o: PtF, a: PtF, b: PtF) = (a.x - o.x) * (b.y - o.y) - (a.y - o.y) * (b.x - o.x)
        val d1 = cross(p3, p4, p1)
        val d2 = cross(p3, p4, p2)
        val d3 = cross(p1, p2, p3)
        val d4 = cross(p1, p2, p4)
        return ((d1 > 0 && d2 < 0) || (d1 < 0 && d2 > 0)) && ((d3 > 0 && d4 < 0) || (d3 < 0 && d4 > 0))
    }

    /** Retângulo que contém todos os pontos. */
    fun boundsOf(points: List<PtF>): RectF {
        var x0 = Float.MAX_VALUE
        var y0 = Float.MAX_VALUE
        var x1 = -Float.MAX_VALUE
        var y1 = -Float.MAX_VALUE
        points.forEach { x0 = min(x0, it.x); y0 = min(y0, it.y); x1 = max(x1, it.x); y1 = max(y1, it.y) }
        return RectF(x0, y0, x1, y1)
    }

    fun union(a: RectF, b: RectF) = RectF(min(a.x0, b.x0), min(a.y0, b.y0), max(a.x1, b.x1), max(a.y1, b.y1))

    /** Leva um ponto do retângulo [from] para o retângulo [to] (redimensionar). */
    fun mapper(from: RectF, to: RectF): (PtF) -> PtF {
        val sx = if (from.x1 - from.x0 > 0.5f) (to.x1 - to.x0) / (from.x1 - from.x0) else 1f
        val sy = if (from.y1 - from.y0 > 0.5f) (to.y1 - to.y0) / (from.y1 - from.y0) else 1f
        return { p -> PtF(to.x0 + (p.x - from.x0) * sx, to.y0 + (p.y - from.y0) * sy) }
    }
}
