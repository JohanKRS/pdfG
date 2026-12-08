package com.johankrs.pdfg.reader

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import com.johankrs.pdfg.pdf.ArrowStyle
import com.johankrs.pdfg.pdf.PdfEngine
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.pdf.ShapeStyle
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

/**
 * Desenhos das variações de seta, forma e sublinhado. Os mesmos servem para
 * o ícone do dock, o menu de variações e a prévia enquanto se arrasta na página,
 * para que o que se vê seja o que vai para o PDF.
 */

/** Seta de [s] até [e] no estilo [style]. [fatWidth] é a largura da haste da seta grossa. */
fun DrawScope.drawArrowStyle(
    style: ArrowStyle, s: Offset, e: Offset, color: Color, width: Float,
    head: Float = max(width * 4f, 14f), fatWidth: Float = width * 3f,
) {
    val len = hypot(e.x - s.x, e.y - s.y)
    if (len < 1f) return
    val ux = (e.x - s.x) / len
    val uy = (e.y - s.y) / len
    val h = head.coerceAtMost(len * 0.6f)
    when (style) {
        ArrowStyle.FAT, ArrowStyle.POINTY -> {
            val a = PtF(s.x, s.y)
            val b = PtF(e.x, e.y)
            val pts = if (style == ArrowStyle.FAT) PdfEngine.fatArrow(a, b, fatWidth) else PdfEngine.pointyArrow(a, b, fatWidth)
            val path = Path().apply {
                moveTo(pts[0].x, pts[0].y)
                for (k in 1 until pts.size) lineTo(pts[k].x, pts[k].y)
                close()
            }
            drawPath(path, color, style = Fill)
        }
        ArrowStyle.CURVED -> {
            // Ícone/menu: um arco de s até e (na página, a seta curva segue o dedo: drawPathArrow).
            val nx = -uy
            val ny = ux
            val bend = len * 0.32f
            val cx = (s.x + e.x) / 2 + nx * bend
            val cy = (s.y + e.y) / 2 + ny * bend
            val pts = (0..16).map { k ->
                val t = k / 16f
                val mt = 1 - t
                Offset(mt * mt * s.x + 2 * mt * t * cx + t * t * e.x, mt * mt * s.y + 2 * mt * t * cy + t * t * e.y)
            }
            drawPathArrow(pts, color, width, h)
        }
        ArrowStyle.LINE -> drawLine(color, s, e, strokeWidth = width, cap = StrokeCap.Round)
        ArrowStyle.DASHED -> drawLine(
            color, s, e, strokeWidth = width, cap = StrokeCap.Butt,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(max(width * 3f, 6f), max(width * 2f, 4f))),
        )
        ArrowStyle.OPEN -> {
            drawLine(color, s, e, strokeWidth = width, cap = StrokeCap.Round)
            openHead(e, ux, uy, h, color, width)
        }
        ArrowStyle.DOUBLE -> {
            drawLine(color, s, e, strokeWidth = width, cap = StrokeCap.Round)
            openHead(e, ux, uy, h, color, width)
            openHead(s, -ux, -uy, h, color, width)
        }
        ArrowStyle.FILLED, ArrowStyle.DOT -> {
            val base = Offset(e.x - ux * h * 0.8f, e.y - uy * h * 0.8f)
            drawLine(color, s, base, strokeWidth = width, cap = StrokeCap.Round)
            closedHead(e, ux, uy, h, color)
            if (style == ArrowStyle.DOT) drawCircle(color, radius = max(width * 1.6f, h * 0.3f), center = s)
        }
    }
}

private fun DrawScope.openHead(tip: Offset, ux: Float, uy: Float, h: Float, color: Color, width: Float) {
    val ang = kotlin.math.atan2(uy, ux) + PI.toFloat()
    for (d in listOf(-0.5f, 0.5f)) {
        val a = ang + d
        drawLine(color, tip, Offset(tip.x + h * cos(a), tip.y + h * sin(a)), strokeWidth = width, cap = StrokeCap.Round)
    }
}

private fun DrawScope.closedHead(tip: Offset, ux: Float, uy: Float, h: Float, color: Color) {
    val nx = -uy
    val ny = ux
    val bx = tip.x - ux * h
    val by = tip.y - uy * h
    val path = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(bx + nx * h * 0.55f, by + ny * h * 0.55f)
        lineTo(bx - nx * h * 0.55f, by - ny * h * 0.55f)
        close()
    }
    drawPath(path, color, style = Fill)
}

/** Quadrado ou círculo no estilo [style] (preenchido = translúcido, como no PDF). */
fun DrawScope.drawShapeStyle(circle: Boolean, style: ShapeStyle, topLeft: Offset, size: Size, color: Color, width: Float) {
    val c = if (style == ShapeStyle.FILLED) color.copy(alpha = color.alpha * 0.35f) else color
    val stroke = Stroke(
        width,
        join = StrokeJoin.Miter,
        pathEffect = if (style == ShapeStyle.DASHED) PathEffect.dashPathEffect(floatArrayOf(max(width * 3f, 6f), max(width * 2f, 4f))) else null,
    )
    if (style == ShapeStyle.FILLED) {
        if (circle) drawOval(c, topLeft, size) else drawRect(c, topLeft, size)
    }
    if (circle) drawOval(c, topLeft, size, style = stroke) else drawRect(c, topLeft, size, style = stroke)
}

/** Linha reta ou ondulada (sublinhado). */
fun DrawScope.drawUnderline(wavy: Boolean, from: Offset, to: Offset, color: Color, width: Float) {
    if (!wavy) {
        drawLine(color, from, to, strokeWidth = width, cap = StrokeCap.Round)
        return
    }
    val amp = max(width * 1.2f, 2.5f)
    val step = amp * 2f
    val path = Path().apply {
        moveTo(from.x, from.y)
        var x = from.x
        var up = true
        while (x < to.x) {
            val nx = (x + step).coerceAtMost(to.x)
            quadraticBezierTo((x + nx) / 2f, from.y + if (up) -amp * 2f else amp * 2f, nx, from.y)
            x = nx
            up = !up
        }
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
}

/** Seta que segue um caminho (seta curva), com a ponta cheia no fim. */
fun DrawScope.drawPathArrow(points: List<Offset>, color: Color, width: Float, head: Float = max(width * 4f, 14f)) {
    if (points.size < 2) return
    val end = points.last()
    // Direção da ponta: do ponto um pouco antes do fim até o fim (evita o tremido do dedo).
    val back = points.lastOrNull { hypot(end.x - it.x, end.y - it.y) >= head } ?: points.first()
    val len = hypot(end.x - back.x, end.y - back.y)
    if (len < 1f) return
    val ux = (end.x - back.x) / len
    val uy = (end.y - back.y) / len
    val base = Offset(end.x - ux * head * 0.8f, end.y - uy * head * 0.8f)
    val path = Path().apply {
        moveTo(points[0].x, points[0].y)
        for (k in 1 until points.size - 1) {
            val p = points[k]
            if (hypot(end.x - p.x, end.y - p.y) < head * 0.8f) break
            lineTo(p.x, p.y)
        }
        lineTo(base.x, base.y)
    }
    drawPath(path, color, style = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round))
    closedHead(end, ux, uy, head, color)
}
