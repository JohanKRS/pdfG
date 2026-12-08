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
)

/** Imagens para arrastar: o item sozinho ([ghost]) e o pedaço da página sem ele ([patch]), ambos cobrindo [rect]. */
class SelImages(val ghost: android.graphics.Bitmap, val patch: android.graphics.Bitmap, val rect: RectF)

object AnnotHit {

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
