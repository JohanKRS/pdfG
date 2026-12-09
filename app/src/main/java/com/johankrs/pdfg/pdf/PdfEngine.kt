package com.johankrs.pdfg.pdf

import android.graphics.Bitmap
import android.graphics.Color
import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.Cookie
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.Font
import com.artifex.mupdf.fitz.Matrix
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFObject
import com.artifex.mupdf.fitz.PDFPage
import com.artifex.mupdf.fitz.Point
import com.artifex.mupdf.fitz.Quad
import com.artifex.mupdf.fitz.Rect
import com.artifex.mupdf.fitz.StructuredText
import com.artifex.mupdf.fitz.android.AndroidDrawDevice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** Geometria de uma página no espaço do MuPDF (pontos, y para baixo). */
data class PageGeom(val x0: Float, val y0: Float, val w: Float, val h: Float)

data class PtF(val x: Float, val y: Float)

/** Quadrilátero de texto, em pontos da página. */
data class QuadF(
    val ulx: Float, val uly: Float, val urx: Float, val ury: Float,
    val llx: Float, val lly: Float, val lrx: Float, val lry: Float,
) {
    val left get() = min(min(ulx, llx), min(urx, lrx))
    val right get() = max(max(ulx, llx), max(urx, lrx))
    val top get() = min(min(uly, ury), min(lly, lry))
    val bottom get() = max(max(uly, ury), max(lly, lry))

    companion object {
        fun fromRect(x0: Float, y0: Float, x1: Float, y1: Float) = QuadF(x0, y0, x1, y0, x0, y1, x1, y1)
    }
}

data class RectF(val x0: Float, val y0: Float, val x1: Float, val y1: Float) {
    fun contains(p: PtF, slop: Float = 0f) =
        p.x >= x0 - slop && p.x <= x1 + slop && p.y >= y0 - slop && p.y <= y1 + slop
    val area get() = (x1 - x0) * (y1 - y0)
}

data class AnnotInfo(val index: Int, val type: Int, val bounds: RectF)

enum class MarkupKind { HIGHLIGHT, UNDERLINE, SQUIGGLY, STRIKE }
enum class ShapeKind { RECT, CIRCLE, ARROW }

/** Tipos de seta (como nos editores de captura de tela). */
enum class ArrowStyle(val label: String) {
    OPEN("Seta"), FILLED("Seta cheia"), POINTY("Seta pontuda"), FAT("Seta grossa"),
    DOUBLE("Seta dupla"), CURVED("Seta curva"), DOT("Ponto e seta"), LINE("Linha"), DASHED("Linha tracejada");

    /** A seta curva segue o caminho do dedo (as outras vão em linha reta). */
    val followsPath get() = this == CURVED
}

/** Estilo do quadrado e do círculo. */
enum class ShapeStyle(val label: String) { OUTLINE("Contorno"), FILLED("Preenchido"), DASHED("Tracejado") }

/**
 * Envolve o MuPDF. TODAS as chamadas ao MuPDF passam por uma única thread
 * dedicada ([dispatcher]); isso evita os problemas clássicos de concorrência
 * com bibliotecas nativas e é a base da estabilidade do app.
 */
class PdfEngine private constructor(private var doc: PDFDocument, private val workFile: File) {

    companion object {
        val dispatcher = Executors.newSingleThreadExecutor { r ->
            Thread(r, "mupdf").apply { isDaemon = true }
        }.asCoroutineDispatcher()

        /** Tipos que o usuário pode selecionar/apagar. */
        val SELECTABLE = setOf(
            PDFAnnotation.TYPE_TEXT, PDFAnnotation.TYPE_FREE_TEXT, PDFAnnotation.TYPE_LINE,
            PDFAnnotation.TYPE_SQUARE, PDFAnnotation.TYPE_CIRCLE, PDFAnnotation.TYPE_POLYGON,
            PDFAnnotation.TYPE_POLY_LINE, PDFAnnotation.TYPE_HIGHLIGHT, PDFAnnotation.TYPE_UNDERLINE,
            PDFAnnotation.TYPE_SQUIGGLY, PDFAnnotation.TYPE_STRIKE_OUT, PDFAnnotation.TYPE_STAMP,
            PDFAnnotation.TYPE_INK,
        )

        suspend fun open(file: File): PdfEngine = withContext(dispatcher) {
            val d = Document.openDocument(file.absolutePath)
            val pdf = d as? PDFDocument ?: run {
                d.destroy(); throw IOException("O arquivo não é um PDF válido.")
            }
            if (pdf.needsPassword()) {
                pdf.destroy(); throw IOException("PDF protegido por senha não é suportado.")
            }
            pdf.enableJournal()
            PdfEngine(pdf, file)
        }

        private const val KEY_STEP = "PdfgStep"
        private const val KEY_GROUP = "PdfgGroup"
        /** Seta grossa/pontuda: [ax, ay, bx, by, largura, 0 = grossa | 1 = pontuda]. */
        private const val KEY_ARROW = "PdfgArrow"
        /** Texto original da caixa de texto (sem as quebras do ajuste de largura). */
        private const val PDFG_TEXT = "PdfgText"
        /**
         * Quanto o texto desce dentro da caixa (fração do tamanho da letra). O MuPDF põe a
         * primeira linha a 0,8 da letra abaixo do topo e corta o que passa da caixa: o acento
         * das maiúsculas (É, Ã, Ô vão até ~0,94) ficava cortado. Descendo 0,16 ele cabe.
         */
        private const val TEXT_DROP = 0.16f
        /** Primeiro posicionamento do texto na aparência ("x y Td"). */
        private val TD_RE = Regex("""(-?[0-9.]+(?:e-?[0-9]+)?) (-?[0-9.]+(?:e-?[0-9]+)?) Td""")

        /** Cor clara (amarelo, branco…): o número vai escuro por cima. */
        private fun isLight(argb: Long): Boolean {
            val r = (argb shr 16) and 0xFF; val g = (argb shr 8) and 0xFF; val b = argb and 0xFF
            return 0.299 * r + 0.587 * g + 0.114 * b > 170
        }

        /** Contorno da seta grossa de [a] até [b]: haste com largura [w] e ponta mais larga. */
        fun fatArrow(a: PtF, b: PtF, w: Float): List<PtF> {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
            val ux = dx / len; val uy = dy / len
            val nx = -uy; val ny = ux
            val head = min(len * 0.5f, w * 3.2f)
            val hw = w * 1.6f
            val tail = w * 0.3f
            val sx = b.x - ux * head; val sy = b.y - uy * head
            return listOf(
                PtF(a.x + nx * tail, a.y + ny * tail),
                PtF(sx + nx * w / 2, sy + ny * w / 2),
                PtF(sx + nx * hw, sy + ny * hw),
                PtF(b.x, b.y),
                PtF(sx - nx * hw, sy - ny * hw),
                PtF(sx - nx * w / 2, sy - ny * w / 2),
                PtF(a.x - nx * tail, a.y - ny * tail),
            )
        }

        /** Seta pontuda: começa fina como uma agulha e engrossa até a ponta. */
        fun pointyArrow(a: PtF, b: PtF, w: Float): List<PtF> {
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = kotlin.math.hypot(dx, dy).coerceAtLeast(1f)
            val ux = dx / len; val uy = dy / len
            val nx = -uy; val ny = ux
            val head = min(len * 0.45f, w * 3f)
            val hw = w * 1.5f
            val sx = b.x - ux * head; val sy = b.y - uy * head
            return listOf(
                PtF(a.x, a.y),
                PtF(sx + nx * w / 2, sy + ny * w / 2),
                PtF(sx + nx * hw, sy + ny * hw),
                PtF(b.x, b.y),
                PtF(sx - nx * hw, sy - ny * hw),
                PtF(sx - nx * w / 2, sy - ny * w / 2),
            )
        }

        /**
         * Caminho da seta curva: tira os pontos muito juntos, suaviza o tremido do dedo
         * e garante um último trecho firme para a ponta apontar na direção certa.
         */
        fun simplifyPath(points: List<PtF>, minStep: Float = 4f, maxPoints: Int = 80): List<PtF> {
            if (points.size < 2) return points
            val kept = ArrayList<PtF>()
            kept.add(points.first())
            for (p in points.drop(1)) {
                val l = kept.last()
                if (kotlin.math.hypot(p.x - l.x, p.y - l.y) >= minStep) kept.add(p)
            }
            val end = points.last()
            // Tira os pontos colados no fim (a ponta ficaria torta) e fecha no ponto final.
            while (kept.size > 1 && kotlin.math.hypot(end.x - kept.last().x, end.y - kept.last().y) < minStep * 2.5f) kept.removeAt(kept.lastIndex)
            kept.add(end)
            val thin = if (kept.size > maxPoints) {
                val step = kept.size.toFloat() / maxPoints
                (0 until maxPoints - 1).map { kept[(it * step).toInt()] } + kept.last()
            } else kept
            if (thin.size < 4) return thin
            return thin.mapIndexed { k, p ->
                if (k == 0 || k == thin.lastIndex) p
                else PtF((thin[k - 1].x + p.x * 2 + thin[k + 1].x) / 4f, (thin[k - 1].y + p.y * 2 + thin[k + 1].y) / 4f)
            }
        }

        /**
         * Texto tirado do PDF para mostrar na tela: sem quebras nem caracteres de controle.
         * Um "\r" no meio do texto derruba o app em Androids antigos (bug do Android no
         * MeasuredParagraph, corrigido só no Android 15).
         */
        fun safeForUi(s: String): String =
            s.map { ch -> if (ch < ' ' || ch == '\u2028' || ch == '\u2029' || ch == '\u0085') ' ' else ch }
                .joinToString("").replace(Regex(" {2,}"), " ").trim()

        private fun rgb(argb: Long): FloatArray = floatArrayOf(
            ((argb shr 16) and 0xFF) / 255f, ((argb shr 8) and 0xFF) / 255f, (argb and 0xFF) / 255f,
        )
    }

    // Caches pequenos (LRU): PDFs enormes não podem manter todas as páginas na memória.
    @Volatile private var closed = false

    /** Roda [block] na thread do MuPDF, recusando se o documento já foi fechado. */
    private suspend fun <T> onDoc(block: suspend CoroutineScope.() -> T): T = withContext(dispatcher) {
        if (closed) throw IllegalStateException("O documento já foi fechado")
        block()
    }

    private val pages = object : LinkedHashMap<Int, PDFPage>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, PDFPage>): Boolean {
            if (size <= 12) return false
            texts.remove(eldest.key)?.let { runCatching { it.destroy() } }
            runCatching { eldest.value.destroy() }
            return true
        }
    }
    private val texts = object : LinkedHashMap<Int, StructuredText>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, StructuredText>): Boolean {
            if (size <= 4) return false
            runCatching { eldest.value.destroy() }
            return true
        }
    }

    private fun page(i: Int): PDFPage = pages.getOrPut(i) { doc.loadPage(i) as PDFPage }

    private fun text(i: Int): StructuredText = texts.getOrPut(i) { page(i).toStructuredText() }

    /** Descarta páginas em cache (após desfazer/refazer ou inserir página). */
    private fun dropCaches() {
        texts.values.forEach { runCatching { it.destroy() } }
        texts.clear()
        inkCache.clear()
        pages.values.forEach { runCatching { it.destroy() } }
        pages.clear()
    }

    /** Pouca memória no aparelho: solta páginas e textos em cache (são recarregados quando preciso). */
    suspend fun trimMemory() = onDoc { dropCaches() }

    /** Executa uma alteração como uma operação do histórico (desfazível). */
    private inline fun <T> operation(name: String, block: () -> T): T {
        doc.beginOperation(name)
        try {
            val r = block()
            doc.endOperation()
            return r
        } catch (t: Throwable) {
            runCatching { doc.abandonOperation() }
            throw t
        }
    }

    suspend fun pageGeoms(): List<PageGeom> = onDoc {
        val n = doc.countPages()
        (0 until n).map { i ->
            // Só lê o tamanho: não guarda a página em cache (rápido mesmo com milhares de páginas).
            val cached = pages[i]
            val p = cached ?: doc.loadPage(i)
            val b = p.bounds
            if (cached == null) runCatching { p.destroy() }
            PageGeom(b.x0, b.y0, max(1f, b.x1 - b.x0), max(1f, b.y1 - b.y0))
        }
    }

    suspend fun render(i: Int, widthPx: Int): Bitmap = onDoc {
        val p = page(i)
        val b = p.bounds
        val pw = max(1f, b.x1 - b.x0)
        val ph = max(1f, b.y1 - b.y0)
        val scale = widthPx / pw
        val w = max(1, widthPx)
        val h = max(1, (ph * scale).roundToInt())
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(Color.WHITE)
        val ctm = Matrix(scale, 0f, 0f, scale, -b.x0 * scale, -b.y0 * scale)
        val dev = AndroidDrawDevice(bmp, 0, 0, 0, 0, w, h)
        try {
            p.run(dev, ctm, null as Cookie?)
            dev.close()
        } finally {
            dev.destroy()
        }
        bmp
    }

    /** Quadriláteros do texto entre dois pontos (para destacar/sublinhar/tachar). */
    suspend fun textQuads(i: Int, a: PtF, b: PtF): List<QuadF> = onDoc {
        val qs: Array<Quad>? = text(i).highlight(Point(a.x, a.y), Point(b.x, b.y))
        // Linhas vazias (só espaço ou quebra de linha) não entram: virava uma bolinha solta.
        val ink = inkChars(i)
        val withText = qs.orEmpty().map { it.toQuadF() }.filter { q -> hasInk(q, ink) }
        // Uma faixa contínua por linha (sem os vãos entre as palavras do texto justificado).
        AnnotHit.mergeLineQuads(withText)
    }

    /** Centros (x, y alternados) das letras que não são espaço, por página. */
    private val inkCache = object : LinkedHashMap<Int, FloatArray>(8, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Int, FloatArray>?) = size > 6
    }

    private fun inkChars(i: Int): FloatArray = inkCache.getOrPut(i) {
        val out = ArrayList<Float>()
        for (block in text(i).blocks.orEmpty()) for (line in block.lines.orEmpty()) for (ch in line.chars.orEmpty()) {
            if (Character.isWhitespace(ch.c) || Character.isSpaceChar(ch.c)) continue
            val q = ch.quad ?: continue
            out += (q.ul_x + q.ur_x + q.ll_x + q.lr_x) / 4f
            out += (q.ul_y + q.ur_y + q.ll_y + q.lr_y) / 4f
        }
        out.toFloatArray()
    }

    /** Há alguma letra (não espaço) dentro do quadrilátero [q]? */
    private fun hasInk(q: QuadF, ink: FloatArray): Boolean {
        val l = q.left; val r = q.right; val t = q.top; val b = q.bottom
        var k = 0
        while (k + 1 < ink.size) {
            val x = ink[k]; val y = ink[k + 1]
            if (x in l..r && y in t..b) return true
            k += 2
        }
        return false
    }

    suspend fun search(i: Int, needle: String): List<List<QuadF>> = onDoc {
        val hits: Array<Array<Quad>>? = page(i).search(needle)
        hits.orEmpty().map { hit -> hit.map { it.toQuadF() } }
    }

    /** Busca com um trecho da linha de cada resultado (para a lista do painel). */
    suspend fun searchWithSnippets(i: Int, needle: String): List<Pair<List<QuadF>, String>> = onDoc {
        val p = page(i)
        val hits: Array<Array<Quad>>? = p.search(needle)
        if (hits.isNullOrEmpty()) return@onDoc emptyList()
        val b = p.bounds
        val st = text(i)
        hits.map { hit ->
            val qs = hit.map { it.toQuadF() }
            val top = qs.minOf { it.top }
            val bottom = qs.maxOf { it.bottom }
            val mid = (top + bottom) / 2f
            val line = runCatching { st.copy(Point(b.x0, mid), Point(b.x1, mid)) }.getOrNull().orEmpty()
            qs to safeForUi(line)
        }
    }

    private fun Quad.toQuadF() = QuadF(ul_x, ul_y, ur_x, ur_y, ll_x, ll_y, lr_x, lr_y)
    private fun QuadF.toQuad() = Quad(ulx, uly, urx, ury, llx, lly, lrx, lry)

    suspend fun annotations(i: Int): List<AnnotInfo> = onDoc {
        val list: Array<PDFAnnotation>? = page(i).annotations
        list.orEmpty().mapIndexedNotNull { idx, a ->
            val t = a.type
            if (t !in SELECTABLE) null
            else {
                val r = a.bounds
                AnnotInfo(idx, t, RectF(r.x0, r.y0, r.x1, r.y1))
            }
        }
    }

    suspend fun deleteAnnotation(i: Int, index: Int, members: List<Int> = emptyList()) = onDoc {
        operation("Apagar") {
            val p = page(i)
            val list: Array<PDFAnnotation> = p.annotations ?: return@operation
            if (members.size > 1) {
                // Seleção por área: todos de uma vez (um passo só no desfazer).
                members.filter { it in list.indices }.map { list[it] }.forEach { p.deleteAnnotation(it) }
            } else if (index in list.indices) {
                // Número em sequência: o círculo e o número saem juntos.
                val group = groupOf(list[index])
                if (group != null) list.filter { groupOf(it) == group }.forEach { p.deleteAnnotation(it) }
                else p.deleteAnnotation(list[index])
            }
            p.update()
        }
    }

    suspend fun addMarkup(i: Int, kind: MarkupKind, quads: List<QuadF>, color: Long) = onDoc {
        if (quads.isEmpty()) return@onDoc
        if (kind == MarkupKind.HIGHLIGHT) {
            paintHighlight(i, quads, color)
            return@onDoc
        }
        operation("Marcação") {
            val p = page(i)
            val type = when (kind) {
                MarkupKind.HIGHLIGHT -> PDFAnnotation.TYPE_HIGHLIGHT
                MarkupKind.UNDERLINE -> PDFAnnotation.TYPE_UNDERLINE
                MarkupKind.SQUIGGLY -> PDFAnnotation.TYPE_SQUIGGLY
                MarkupKind.STRIKE -> PDFAnnotation.TYPE_STRIKE_OUT
            }
            val a = p.createAnnotation(type)
            a.setQuadPoints(quads.map { it.toQuad() }.toTypedArray())
            a.setColor(rgb(color))
            a.update()
            p.update()
        }
    }

    /**
     * Marca-texto sem somar cor: passar de novo por um trecho já marcado só marca o que
     * faltava. Com a mesma cor, os pedaços da mesma linha viram uma faixa só (junta com a
     * marcação antiga); com outra cor, a antiga fica e a nova pega só o resto.
     */
    private fun paintHighlight(i: Int, quads: List<QuadF>, color: Long) {
        val p = page(i)
        val mine = rgb(color)
        val olds = p.annotations.orEmpty().filter { it.type == PDFAnnotation.TYPE_HIGHLIGHT }
        fun sameColor(a: PDFAnnotation) = argbOf(a.color) == argbOf(mine)
        fun quadsOf(a: PDFAnnotation) = a.quadPoints.orEmpty().map { it.toQuadF() }
        val others = olds.filterNot { sameColor(it) }.flatMap { quadsOf(it) }
        val fresh = AnnotHit.subtractBands(quads, others)
        if (fresh.isEmpty()) return // tudo já estava marcado
        val touching = olds.filter { sameColor(it) && quadsOf(it).any { q -> fresh.any { f -> AnnotHit.bandsTouch(q, f) } } }
        val oldQuads = touching.flatMap { quadsOf(it) }
        val merged = AnnotHit.unionBands(oldQuads + fresh)
        // Já estava tudo marcado com essa cor: nada muda (nem entra no desfazer).
        if (touching.isNotEmpty() && sameBands(merged, AnnotHit.unionBands(oldQuads))) return
        operation("Marcação") {
            touching.forEach { p.deleteAnnotation(it) }
            val a = p.createAnnotation(PDFAnnotation.TYPE_HIGHLIGHT)
            a.setQuadPoints(merged.map { it.toQuad() }.toTypedArray())
            a.setColor(mine)
            a.update()
            p.update()
        }
    }

    private fun sameBands(a: List<QuadF>, b: List<QuadF>): Boolean {
        if (a.size != b.size) return false
        fun key(q: QuadF) = listOf(q.left, q.top, q.right, q.bottom)
        val sa = a.sortedWith(compareBy({ it.top }, { it.left }))
        val sb = b.sortedWith(compareBy({ it.top }, { it.left }))
        return sa.indices.all { k -> key(sa[k]).zip(key(sb[k])).all { (x, y) -> kotlin.math.abs(x - y) < 0.5f } }
    }

    /** Traço à mão. [opacity] < 1 deixa translúcido (marca-texto livre). */
    suspend fun addInk(i: Int, stroke: List<PtF>, color: Long, width: Float, opacity: Float = 1f) = onDoc {
        if (stroke.isEmpty()) return@onDoc
        operation("Caneta") {
            val p = page(i)
            val a = p.createAnnotation(PDFAnnotation.TYPE_INK)
            val pts = if (stroke.size == 1) listOf(stroke[0], PtF(stroke[0].x + 0.1f, stroke[0].y + 0.1f)) else stroke
            a.setInkList(arrayOf(pts.map { Point(it.x, it.y) }.toTypedArray()))
            a.setColor(rgb(color))
            a.setBorderWidth(width)
            if (opacity < 1f) a.getObject().put("CA", doc.newReal(opacity))
            a.update()
            p.update()
        }
    }

    suspend fun addShape(
        i: Int, kind: ShapeKind, a: PtF, b: PtF, color: Long, width: Float,
        arrow: ArrowStyle = ArrowStyle.OPEN, style: ShapeStyle = ShapeStyle.OUTLINE,
    ) = onDoc {
        operation("Forma") {
            val p = page(i)
            when (kind) {
                ShapeKind.ARROW -> addArrow(p, a, b, arrow, color, width)
                ShapeKind.RECT, ShapeKind.CIRCLE -> {
                    val an = p.createAnnotation(
                        if (kind == ShapeKind.RECT) PDFAnnotation.TYPE_SQUARE else PDFAnnotation.TYPE_CIRCLE
                    )
                    an.setRect(Rect(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y)))
                    an.setColor(rgb(color))
                    an.setBorderWidth(width)
                    when (style) {
                        ShapeStyle.OUTLINE -> {}
                        // Preenchido translúcido: dá para ler o que fica embaixo.
                        ShapeStyle.FILLED -> { putColor(an, "IC", color); an.getObject().put("CA", doc.newReal(0.35f)) }
                        ShapeStyle.DASHED -> dashed(an, width)
                    }
                    an.update()
                }
            }
            p.update()
        }
    }

    private fun addArrow(p: PDFPage, a: PtF, b: PtF, style: ArrowStyle, color: Long, width: Float) {
        if (style == ArrowStyle.FAT || style == ArrowStyle.POINTY) {
            // Seta grossa / pontuda: um polígono preenchido (haste + ponta larga).
            val w = 6f + width * 2f
            val outline = if (style == ArrowStyle.FAT) fatArrow(a, b, w) else pointyArrow(a, b, w)
            val an = p.createAnnotation(PDFAnnotation.TYPE_POLYGON)
            an.setVertices(outline.map { Point(it.x, it.y) }.toTypedArray())
            an.setColor(rgb(color))
            putColor(an, "IC", color)
            an.setBorderWidth(1f)
            // Guarda as pontas para poder mover cada uma depois (o polígono é refeito).
            putArrowEnds(an, a, b, w, style)
            an.update()
            return
        }
        val an = p.createAnnotation(PDFAnnotation.TYPE_LINE)
        an.setLine(Point(a.x, a.y), Point(b.x, b.y))
        val none = PDFAnnotation.LINE_ENDING_NONE
        val (start, end) = when (style) {
            ArrowStyle.OPEN -> none to PDFAnnotation.LINE_ENDING_OPEN_ARROW
            ArrowStyle.FILLED, ArrowStyle.CURVED -> none to PDFAnnotation.LINE_ENDING_CLOSED_ARROW
            ArrowStyle.DOUBLE -> PDFAnnotation.LINE_ENDING_OPEN_ARROW to PDFAnnotation.LINE_ENDING_OPEN_ARROW
            ArrowStyle.DOT -> PDFAnnotation.LINE_ENDING_CIRCLE to PDFAnnotation.LINE_ENDING_CLOSED_ARROW
            else -> none to none
        }
        an.setLineEndingStyles(start, end)
        an.setColor(rgb(color))
        // Ponta cheia e bolinha são preenchidas com a mesma cor.
        if (style == ArrowStyle.FILLED || style == ArrowStyle.DOT || style == ArrowStyle.CURVED) putColor(an, "IC", color)
        an.setBorderWidth(width)
        if (style == ArrowStyle.DASHED) dashed(an, width)
        an.update()
    }

    // ---------------- Seleção precisa, mover e redimensionar ----------------

    private fun pts(arr: Array<Point>?): List<PtF> = arr.orEmpty().map { PtF(it.x, it.y) }

    private fun isMarkup(type: Int) = type == PDFAnnotation.TYPE_HIGHLIGHT || type == PDFAnnotation.TYPE_UNDERLINE ||
        type == PDFAnnotation.TYPE_SQUIGGLY || type == PDFAnnotation.TYPE_STRIKE_OUT

    private fun boundsOf(a: PDFAnnotation): RectF = a.bounds.let { RectF(it.x0, it.y0, it.x1, it.y1) }

    /** Forma real da anotação (o traço), para a seleção não pegar o retângulo em volta. */
    private fun shapeOf(a: PDFAnnotation): AnnotShape {
        val t = a.type
        return when (t) {
            PDFAnnotation.TYPE_INK -> AnnotShape.Strokes(a.inkList.orEmpty().map { pts(it) }, a.borderWidth)
            PDFAnnotation.TYPE_LINE -> AnnotShape.Strokes(listOf(pts(a.line)), a.borderWidth)
            PDFAnnotation.TYPE_POLY_LINE -> AnnotShape.Strokes(listOf(pts(a.vertices)), a.borderWidth)
            PDFAnnotation.TYPE_POLYGON -> AnnotShape.Area(pts(a.vertices))
            PDFAnnotation.TYPE_SQUARE, PDFAnnotation.TYPE_CIRCLE -> {
                val r = a.rect
                val ic = a.getObject().get("IC")
                AnnotShape.Box(
                    RectF(r.x0, r.y0, r.x1, r.y1), a.borderWidth,
                    filled = !ic.isNull && ic.size() > 0, oval = t == PDFAnnotation.TYPE_CIRCLE,
                )
            }
            else -> if (isMarkup(t)) AnnotShape.Quads(a.quadPoints.orEmpty().map { it.toQuadF() })
            else AnnotShape.Block(boundsOf(a))
        }
    }

    private fun arrowEnds(a: PDFAnnotation): FloatArray? = runCatching {
        val o = a.getObject().get(KEY_ARROW)
        if (o.isNull || o.size() < 6) null else FloatArray(6) { o.get(it).asFloat() }
    }.getOrNull()

    private fun putArrowEnds(an: PDFAnnotation, a: PtF, b: PtF, w: Float, style: ArrowStyle) {
        an.getObject().put(KEY_ARROW, realArray(a.x, a.y, b.x, b.y, w, if (style == ArrowStyle.POINTY) 1f else 0f))
    }

    /** As anotações que andam juntas com a de índice [index] (o círculo e o número). */
    private fun groupMembers(list: Array<PDFAnnotation>, index: Int): List<PDFAnnotation> {
        val g = groupOf(list[index]) ?: return listOf(list[index])
        return list.filter { groupOf(it) == g }
    }

    private fun safeShape(a: PDFAnnotation): AnnotShape =
        runCatching { shapeOf(a) }.getOrElse { AnnotShape.Block(boundsOf(a)) }

    private fun selInfo(list: Array<PDFAnnotation>, index: Int): SelInfo {
        val a = list[index]
        val members = groupMembers(list, index)
        val bounds = members.map { boundsOf(it) }.reduce { x, y -> AnnotHit.union(x, y) }
        val shapes = members.map { safeShape(it) }
        if (members.size > 1) return SelInfo(index, bounds, EditMode.MOVE, shapes = shapes)
        return selInfoOne(a, index, bounds, shapes).copy(look = runCatching { lookOf(a) }.getOrNull())
    }

    /** Cor da anotação em ARGB (cinza e CMYK convertidos). */
    private fun argbOf(c: FloatArray?): Long {
        val rgb = when (c?.size) {
            1 -> floatArrayOf(c[0], c[0], c[0])
            3 -> c
            4 -> floatArrayOf((1 - c[0]) * (1 - c[3]), (1 - c[1]) * (1 - c[3]), (1 - c[2]) * (1 - c[3]))
            else -> floatArrayOf(0f, 0f, 0f)
        }
        fun ch(v: Float) = (v.coerceIn(0f, 1f) * 255f).roundToInt().toLong()
        return 0xFF000000L or (ch(rgb[0]) shl 16) or (ch(rgb[1]) shl 8) or ch(rgb[2])
    }

    private fun isDashed(a: PDFAnnotation): Boolean {
        val d = a.getObject().get("BS").get("D")
        return !d.isNull && d.size() > 0
    }

    /** Aparência do item, para a prévia do arraste ser desenhada como na criação. */
    private fun lookOf(a: PDFAnnotation): AnnotLook {
        val color = argbOf(a.color)
        val width = a.borderWidth
        val opacity = runCatching { a.opacity }.getOrDefault(1f)
        return when (a.type) {
            PDFAnnotation.TYPE_LINE -> {
                val le = a.lineEndingStyles ?: intArrayOf(0, 0)
                val none = PDFAnnotation.LINE_ENDING_NONE
                val open = PDFAnnotation.LINE_ENDING_OPEN_ARROW
                val closed = PDFAnnotation.LINE_ENDING_CLOSED_ARROW
                val st = le.getOrElse(0) { none }
                val en = le.getOrElse(1) { none }
                val style = when {
                    st == open && en == open -> ArrowStyle.DOUBLE
                    st == PDFAnnotation.LINE_ENDING_CIRCLE -> ArrowStyle.DOT
                    en == closed -> ArrowStyle.FILLED
                    en == open -> ArrowStyle.OPEN
                    isDashed(a) -> ArrowStyle.DASHED
                    else -> ArrowStyle.LINE
                }
                AnnotLook(LookKind.LINE, color, width, opacity, arrow = style)
            }
            PDFAnnotation.TYPE_POLYGON -> {
                val e = arrowEnds(a)
                if (e != null) AnnotLook(
                    LookKind.LINE, color, width, opacity,
                    arrow = if (e[5] >= 0.5f) ArrowStyle.POINTY else ArrowStyle.FAT, fatWidth = e[4],
                ) else AnnotLook(LookKind.OTHER, color, width, opacity)
            }
            PDFAnnotation.TYPE_SQUARE, PDFAnnotation.TYPE_CIRCLE -> {
                val ic = a.getObject().get("IC")
                val style = when {
                    !ic.isNull && ic.size() > 0 -> ShapeStyle.FILLED
                    isDashed(a) -> ShapeStyle.DASHED
                    else -> ShapeStyle.OUTLINE
                }
                AnnotLook(
                    if (a.type == PDFAnnotation.TYPE_CIRCLE) LookKind.OVAL else LookKind.BOX,
                    color, width, opacity, shape = style,
                )
            }
            PDFAnnotation.TYPE_INK -> AnnotLook(LookKind.PEN, color, width, opacity)
            PDFAnnotation.TYPE_POLY_LINE -> {
                val en = a.lineEndingStyles?.getOrNull(1) ?: PDFAnnotation.LINE_ENDING_NONE
                AnnotLook(if (en != PDFAnnotation.LINE_ENDING_NONE) LookKind.PATH_ARROW else LookKind.PEN, color, width, opacity)
            }
            PDFAnnotation.TYPE_FREE_TEXT -> AnnotLook(LookKind.TEXT, color, width, opacity, textSize = textSizeOf(a))
            else -> AnnotLook(LookKind.OTHER, color, width, opacity)
        }
    }

    private fun selInfoOne(a: PDFAnnotation, index: Int, bounds: RectF, shapes: List<AnnotShape>): SelInfo {
        return when (a.type) {
            PDFAnnotation.TYPE_LINE -> {
                val l = pts(a.line)
                if (l.size >= 2) SelInfo(index, bounds, EditMode.ENDS, l[0] to l[1], shapes)
                else SelInfo(index, bounds, EditMode.MOVE, shapes = shapes)
            }
            PDFAnnotation.TYPE_POLYGON -> {
                val e = arrowEnds(a)
                if (e != null) SelInfo(index, bounds, EditMode.ENDS, PtF(e[0], e[1]) to PtF(e[2], e[3]), shapes)
                else SelInfo(index, bounds, EditMode.BOX, shapes = shapes)
            }
            PDFAnnotation.TYPE_INK, PDFAnnotation.TYPE_POLY_LINE, PDFAnnotation.TYPE_SQUARE,
            PDFAnnotation.TYPE_CIRCLE, PDFAnnotation.TYPE_FREE_TEXT -> SelInfo(index, bounds, EditMode.BOX, shapes = shapes)
            else -> SelInfo(index, bounds, if (isMarkup(a.type)) EditMode.NONE else EditMode.MOVE, shapes = shapes)
        }
    }

    /**
     * Anotação sob o ponto [p], tocando o traço de verdade (com folga [slop]).
     * Formas e textos ganham das marcações de texto; entre iguais, a de cima (mais nova).
     */
    suspend fun hitTest(i: Int, p: PtF, slop: Float): SelInfo? = onDoc {
        val list: Array<PDFAnnotation> = page(i).annotations ?: return@onDoc null
        var best = -1
        var bestMarkup = true
        for (idx in list.indices) {
            val a = list[idx]
            val t = a.type
            if (t !in SELECTABLE) continue
            // O número em si fica dentro do círculo: quem conta é o círculo.
            if (t == PDFAnnotation.TYPE_FREE_TEXT && groupOf(a) != null) continue
            if (!AnnotHit.hits(safeShape(a), p, slop)) continue
            val markup = isMarkup(t)
            if (best < 0 || (bestMarkup && !markup) || (bestMarkup == markup)) {
                best = idx
                bestMarkup = markup
            }
        }
        if (best < 0) null else selInfo(list, best)
    }

    /** Situação atual da anotação [index] (ou do grupo [members], na seleção por área). */
    suspend fun selectionInfo(i: Int, index: Int, members: List<Int> = emptyList()): SelInfo? = onDoc {
        val list: Array<PDFAnnotation> = page(i).annotations ?: return@onDoc null
        if (members.size > 1) multiInfo(list, members.filter { it in list.indices })
        else if (index !in list.indices) null else selInfo(list, index)
    }

    /**
     * Seleção por área: os itens que o retângulo [r] toca de verdade (traço, área cheia ou
     * borda). Um item só vira a seleção normal (com as bolinhas); vários andam juntos.
     */
    suspend fun selectArea(i: Int, r: RectF): SelInfo? = onDoc {
        val list: Array<PDFAnnotation> = page(i).annotations ?: return@onDoc null
        val hit = list.indices.filter { idx ->
            val a = list[idx]
            a.type in SELECTABLE && AnnotHit.touchesRect(safeShape(a), r)
        }
        // O número e o círculo dele andam juntos.
        val all = hit.flatMap { idx ->
            val g = groupOf(list[idx])
            if (g == null) listOf(idx) else list.indices.filter { groupOf(list[it]) == g }
        }.distinct().sorted()
        when {
            all.isEmpty() -> null
            all.size == 1 || all.all { groupOf(list[it]) != null && groupOf(list[it]) == groupOf(list[all[0]]) } -> {
                // Um item (ou um número com o círculo): seleção normal, pelo círculo.
                val main = all.firstOrNull { list[it].type != PDFAnnotation.TYPE_FREE_TEXT || groupOf(list[it]) == null } ?: all[0]
                selInfo(list, main)
            }
            else -> multiInfo(list, all)
        }
    }

    /** Vários itens selecionados juntos: só mover e apagar (marcações presas ao texto não andam). */
    private fun multiInfo(list: Array<PDFAnnotation>, members: List<Int>): SelInfo? {
        if (members.isEmpty()) return null
        val bounds = members.map { boundsOf(list[it]) }.reduce { x, y -> AnnotHit.union(x, y) }
        val shapes = members.map { safeShape(list[it]) }
        val movable = members.any { !isMarkup(list[it].type) }
        return SelInfo(members[0], bounds, if (movable) EditMode.MOVE else EditMode.NONE, shapes = shapes, members = members)
    }

    /** Aplica [f] a todos os pontos da anotação (e do grupo dela) e refaz a aparência. */
    private fun transform(i: Int, index: Int, name: String, textScale: Float = 1f, f: (PtF) -> PtF) {
        operation(name) {
            val p = page(i)
            val list: Array<PDFAnnotation> = p.annotations ?: return@operation
            if (index !in list.indices) return@operation
            for (a in groupMembers(list, index)) transformOne(a, textScale, f)
            p.update()
        }
    }

    /** [textScale]: a letra da caixa de texto muda de tamanho junto (redimensionar). */
    private fun transformOne(a: PDFAnnotation, textScale: Float, f: (PtF) -> PtF) {
        fun pt(q: PtF) = f(q).let { Point(it.x, it.y) }
        // A fonte em negrito/itálico some quando a aparência é refeita: guarda e reaplica.
        val font = if (a.type == PDFAnnotation.TYPE_FREE_TEXT) runCatching {
            a.getObject().get("AP").get("N").get("Resources").get("Font").get("Helv").get("BaseFont").asName()
        }.getOrNull() else null
        when (a.type) {
            PDFAnnotation.TYPE_INK -> a.setInkList(a.inkList.orEmpty().map { s -> pts(s).map { pt(it) }.toTypedArray() }.toTypedArray())
            PDFAnnotation.TYPE_LINE -> {
                val l = pts(a.line)
                if (l.size >= 2) a.setLine(pt(l[0]), pt(l[1]))
            }
            PDFAnnotation.TYPE_POLYGON -> {
                val e = arrowEnds(a)
                if (e != null) {
                    val na = f(PtF(e[0], e[1]))
                    val nb = f(PtF(e[2], e[3]))
                    rebuildArrow(a, na, nb, e[4], e[5])
                } else {
                    a.setVertices(pts(a.vertices).map { pt(it) }.toTypedArray())
                }
            }
            PDFAnnotation.TYPE_POLY_LINE -> a.setVertices(pts(a.vertices).map { pt(it) }.toTypedArray())
            else -> if (isMarkup(a.type)) {
                a.setQuadPoints(a.quadPoints.orEmpty().map { q ->
                    val ul = f(PtF(q.ul_x, q.ul_y)); val ur = f(PtF(q.ur_x, q.ur_y))
                    val ll = f(PtF(q.ll_x, q.ll_y)); val lr = f(PtF(q.lr_x, q.lr_y))
                    Quad(ul.x, ul.y, ur.x, ur.y, ll.x, ll.y, lr.x, lr.y)
                }.toTypedArray())
            } else {
                val r = a.rect
                val p0 = f(PtF(r.x0, r.y0))
                val p1 = f(PtF(r.x1, r.y1))
                a.setRect(Rect(min(p0.x, p1.x), min(p0.y, p1.y), max(p0.x, p1.x), max(p0.y, p1.y)))
                if (a.type == PDFAnnotation.TYPE_FREE_TEXT && kotlin.math.abs(textScale - 1f) > 0.001f) {
                    val da = a.defaultAppearance
                    if (da != null && da.size > 0f) {
                        a.setDefaultAppearance(da.font ?: "Helv", (da.size * textScale).coerceIn(2f, 400f), da.color ?: floatArrayOf(0f))
                    }
                }
            }
        }
        a.update()
        if (font != null) finishText(a, font)
    }

    private fun rebuildArrow(a: PDFAnnotation, na: PtF, nb: PtF, w: Float, code: Float) {
        val style = if (code >= 0.5f) ArrowStyle.POINTY else ArrowStyle.FAT
        val outline = if (style == ArrowStyle.FAT) fatArrow(na, nb, w) else pointyArrow(na, nb, w)
        a.setVertices(outline.map { Point(it.x, it.y) }.toTypedArray())
        putArrowEnds(a, na, nb, w, style)
    }

    /**
     * Arrasta a anotação (e o grupo dela) por [dx], [dy] pontos. Com [members] (seleção por
     * área), todos andam juntos num passo só do desfazer; marcações presas ao texto ficam.
     */
    suspend fun moveAnnotation(i: Int, index: Int, dx: Float, dy: Float, members: List<Int> = emptyList()) = onDoc {
        if (members.size <= 1) {
            transform(i, index, "Mover") { PtF(it.x + dx, it.y + dy) }
            return@onDoc
        }
        operation("Mover") {
            val p = page(i)
            val list: Array<PDFAnnotation> = p.annotations ?: return@operation
            members.filter { it in list.indices && !isMarkup(list[it].type) }
                .forEach { transformOne(list[it], 1f) { q -> PtF(q.x + dx, q.y + dy) } }
            p.update()
        }
    }

    /** Redimensiona: tudo que estava no retângulo [from] passa a ocupar [to]. */
    suspend fun resizeAnnotation(i: Int, index: Int, from: RectF, to: RectF) = onDoc {
        // Caixa de texto: a letra acompanha a altura (o canto da caixa redimensiona proporcional).
        val k = (to.y1 - to.y0) / max(1e-3f, from.y1 - from.y0)
        transform(i, index, "Redimensionar", textScale = k, f = AnnotHit.mapper(from, to))
    }

    /** Novas pontas de uma linha/seta reta. */
    suspend fun setLineEnds(i: Int, index: Int, a: PtF, b: PtF) = onDoc {
        operation("Mover a ponta") {
            val p = page(i)
            val list: Array<PDFAnnotation> = p.annotations ?: return@operation
            if (index !in list.indices) return@operation
            val an = list[index]
            when (an.type) {
                PDFAnnotation.TYPE_LINE -> an.setLine(Point(a.x, a.y), Point(b.x, b.y))
                PDFAnnotation.TYPE_POLYGON -> {
                    val e = arrowEnds(an) ?: return@operation
                    rebuildArrow(an, a, b, e[4], e[5])
                }
                else -> return@operation
            }
            an.update()
            p.update()
        }
    }

    /**
     * Imagens para mostrar enquanto a anotação [index] (e o grupo dela) é arrastada:
     * ela sozinha num fundo transparente e o mesmo pedaço da página sem ela,
     * para cobrir o lugar antigo. Em pontos da página, com [pxPerPoint] pixels por ponto.
     */
    suspend fun renderSelection(i: Int, index: Int, pxPerPoint: Float, members: List<Int> = emptyList()): SelImages? = onDoc {
        val p = page(i)
        val list: Array<PDFAnnotation> = p.annotations ?: return@onDoc null
        if (index !in list.indices) return@onDoc null
        val g = groupOf(list[index])
        val mine = if (members.size > 1) {
            // Vários: só os que andam (as marcações presas ao texto ficam na página).
            members.filter { it in list.indices && !isMarkup(list[it].type) }.toSet()
        } else {
            list.indices.filter { it == index || (g != null && groupOf(list[it]) == g) }.toSet()
        }
        if (mine.isEmpty()) return@onDoc null
        val u = mine.map { boundsOf(list[it]) }.reduce { x, y -> AnnotHit.union(x, y) }
        val r = RectF(u.x0 - 1f, u.y0 - 1f, u.x1 + 1f, u.y1 + 1f)
        val bw = max(1f, r.x1 - r.x0)
        val bh = max(1f, r.y1 - r.y0)
        // Limite de tamanho: é só uma prévia (e a memória é curta em aparelhos simples).
        val s = min(pxPerPoint, 1280f / max(bw, bh))
        val w = max(1, (bw * s).roundToInt())
        val h = max(1, (bh * s).roundToInt())
        val ctm = Matrix(s, 0f, 0f, s, -r.x0 * s, -r.y0 * s)

        fun draw(bmp: Bitmap, body: (AndroidDrawDevice) -> Unit) {
            // clear = false: mantém o fundo que já está no bitmap (transparente ou branco).
            val dev = AndroidDrawDevice(bmp, 0, 0, 0, 0, w, h, false)
            try {
                body(dev)
                dev.close()
            } finally {
                dev.destroy()
            }
        }

        val ghost = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        ghost.eraseColor(Color.TRANSPARENT)
        draw(ghost) { dev -> mine.forEach { list[it].run(dev, ctm, null as Cookie?) } }

        val patch = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        patch.eraseColor(Color.WHITE)
        draw(patch) { dev ->
            p.runPageContents(dev, ctm, null as Cookie?)
            list.indices.forEach { k -> if (k !in mine) list[k].run(dev, ctm, null as Cookie?) }
            p.runPageWidgets(dev, ctm, null as Cookie?)
        }
        SelImages(ghost, patch, r)
    }

    /** Seta curva: segue o caminho desenhado (PolyLine) com a ponta cheia no fim. */
    suspend fun addPathArrow(i: Int, path: List<PtF>, color: Long, width: Float) = onDoc {
        val pts = simplifyPath(path)
        if (pts.size < 2) return@onDoc
        operation("Forma") {
            val p = page(i)
            val an = p.createAnnotation(PDFAnnotation.TYPE_POLY_LINE)
            an.setVertices(pts.map { Point(it.x, it.y) }.toTypedArray())
            an.setLineEndingStyles(PDFAnnotation.LINE_ENDING_NONE, PDFAnnotation.LINE_ENDING_CLOSED_ARROW)
            an.setColor(rgb(color))
            putColor(an, "IC", color)
            an.setBorderWidth(width)
            an.update()
            p.update()
        }
    }

    /**
     * Número em sequência: círculo cheio com o número (ou letra, [label]) em negrito
     * por cima. As duas anotações andam juntas e guardam [n] para a contagem continuar.
     */
    suspend fun addNumber(i: Int, center: PtF, n: Int, label: String, color: Long, radius: Float) = onDoc {
        operation("Número") {
            val p = page(i)
            val group = "n" + System.nanoTime().toString(36)
            val cx = center.x
            val cy = center.y
            val r = radius
            val circle = p.createAnnotation(PDFAnnotation.TYPE_CIRCLE)
            circle.setRect(Rect(cx - r, cy - r, cx + r, cy + r))
            circle.setColor(rgb(color))
            putColor(circle, "IC", color)
            circle.setBorderWidth(0f)
            tagNumber(circle, n, group)
            circle.update()

            val fs = r * when (label.length) { 1 -> 1.2f; 2 -> 0.95f; else -> 0.72f }
            val text = p.createAnnotation(PDFAnnotation.TYPE_FREE_TEXT)
            // Caixa posicionada para o número ficar no centro da bolinha: o MuPDF põe a linha
            // de texto um pouco acima do meio da caixa (medido: 0,22 do tamanho da letra), e
            // o "1" tem o desenho deslocado para a esquerda dentro da própria largura.
            val ox = numberInkOffset(label) * fs
            text.setRect(Rect(cx - r * 1.5f - ox, cy - fs * 0.44f, cx + r * 1.5f - ox, cy + fs * 0.92f))
            text.setContents(label)
            text.setDefaultAppearance("Helv", fs, if (isLight(color)) rgb(0xFF131A15) else floatArrayOf(1f, 1f, 1f))
            text.getObject().put("Q", doc.newInteger(1)) // centralizado
            text.setBorderWidth(0f)
            tagNumber(text, n, group)
            text.update()
            runCatching { restyleFont(text, "Helvetica-Bold") }
            p.update()
        }
    }

    /**
     * Quanto o desenho dos algarismos fica fora do centro da largura deles, na
     * Helvetica-Bold (em frações do tamanho da letra). Letras: 0 (são simétricas o bastante).
     */
    private fun numberInkOffset(label: String): Float {
        if (label.isEmpty() || label.any { it !in '0'..'9' }) return 0f
        // Começo e fim do desenho de cada algarismo (métricas da Helvetica-Bold; largura 556).
        val ink = mapOf(
            '0' to (32 to 524), '1' to (69 to 378), '2' to (26 to 511), '3' to (27 to 516), '4' to (27 to 526),
            '5' to (27 to 516), '6' to (31 to 520), '7' to (25 to 528), '8' to (32 to 524), '9' to (30 to 522),
        )
        val total = 556f * label.length
        val left = ink.getValue(label.first()).first.toFloat()
        val right = 556f * (label.length - 1) + ink.getValue(label.last()).second
        return ((left + right) / 2f - total / 2f) / 1000f
    }

    /** Maior número em sequência já colocado na página (0 se nenhum). */
    suspend fun maxNumber(i: Int): Int = onDoc {
        page(i).annotations.orEmpty().maxOfOrNull { a ->
            runCatching { a.getObject().get(KEY_STEP).let { if (it.isNull) 0 else it.asInteger() } }.getOrDefault(0)
        } ?: 0
    }

    private fun tagNumber(a: PDFAnnotation, n: Int, group: String) {
        a.getObject().put(KEY_STEP, doc.newInteger(n))
        a.getObject().put(KEY_GROUP, doc.newString(group))
    }

    private fun groupOf(a: PDFAnnotation): String? =
        runCatching { a.getObject().get(KEY_GROUP).let { if (it.isNull) null else it.asString() } }.getOrNull()

    private fun colorArray(color: Long): PDFObject = realArray(*rgb(color))

    /**
     * Lista de números do PDF. IMPORTANTE: só com push(Float). O push(PDFObject) do
     * MuPDF (até a 1.28.x) solta uma referência que não é dele: o número fica com uma
     * referência a menos, é liberado quando o Java recolhe o objeto e a memória acaba
     * liberada duas vezes, corrompendo o heap (era o erro nativo que fechava o app).
     */
    private fun realArray(vararg values: Float): PDFObject {
        val arr = doc.newArray()
        values.forEach { arr.push(it) }
        return arr
    }

    private fun putColor(an: PDFAnnotation, key: String, color: Long) {
        an.getObject().put(key, colorArray(color))
    }

    /** Traço tracejado (o padrão acompanha a espessura). */
    private fun dashed(an: PDFAnnotation, width: Float) {
        val bs = doc.newDictionary()
        bs.put("W", doc.newReal(width))
        bs.put("S", doc.newName("D"))
        bs.put("D", realArray(max(3f, width * 3f), max(2f, width * 2f)))
        an.getObject().put("BS", bs)
    }

    /**
     * Caixa de texto (anotação FreeText). Negrito/itálico usam as fontes padrão
     * do PDF (Helvetica-Bold / -Oblique / -BoldOblique), que todo leitor tem.
     */
    suspend fun addText(
        i: Int, rect: RectF, text: String, size: Float, color: Long, bold: Boolean, italic: Boolean,
    ) = onDoc {
        // Acentos digitados ou colados como letra + sinal separado (NFD) viram a letra
        // acentuada (NFC): assim o texto usa a fonte comum (com acentos) e não um caminho
        // alternativo do MuPDF que, no Android, perde os sinais.
        val clean = nfc(text)
        operation("Texto") {
            val p = page(i)
            val a = p.createAnnotation(PDFAnnotation.TYPE_FREE_TEXT)
            a.setRect(Rect(rect.x0, rect.y0, rect.x1, rect.y1))
            a.setContents(clean)
            a.setDefaultAppearance("Helv", size, rgb(color))
            a.setBorderWidth(0f)
            a.update()
            finishText(a, baseFontFor(bold, italic))
            p.update()
        }
    }

    private fun nfc(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFC)

    private fun baseFontFor(bold: Boolean, italic: Boolean) = when {
        bold && italic -> "Helvetica-BoldOblique"
        bold -> "Helvetica-Bold"
        italic -> "Helvetica-Oblique"
        else -> "Helvetica"
    }

    /**
     * Fonte da aparência já gerada (normal, negrito ou itálico). O MuPDF usa o MESMO objeto
     * de fonte "Helv" para todas as caixas de texto do documento: mudar esse objeto deixava
     * todas as caixas em negrito ou itálico. Aqui cada caixa ganha a sua própria fonte.
     */
    private fun restyleFont(a: PDFAnnotation, baseFont: String) {
        val fonts = a.getObject().get("AP").get("N").get("Resources").get("Font")
        if (fonts.isNull || fonts.get("Helv").isNull) return
        val f = doc.newDictionary()
        f.put("Type", doc.newName("Font"))
        f.put("Subtype", doc.newName("Type1"))
        f.put("BaseFont", doc.newName(baseFont))
        // Mesma codificação que o MuPDF usa ao escrever o texto (com os acentos do português).
        f.put("Encoding", doc.newName("WinAnsiEncoding"))
        // Nunca PDFDocument.addObject: no JNI do MuPDF ele solta uma referência que não é
        // dele e devolve o próprio dicionário (memória liberada duas vezes, achado pelo
        // teste de memória). createObject + writeObject guardam as referências certas.
        val ref = doc.createObject()
        ref.writeObject(f)
        fonts.put("Helv", ref)
    }

    /**
     * Acabamento da caixa de texto depois que o MuPDF refaz a aparência: a fonte da própria
     * caixa e, fora o número dentro do círculo (que tem posição medida), o texto um pouco
     * mais para baixo, para o acento das maiúsculas não ser cortado no topo.
     */
    private fun finishText(a: PDFAnnotation, baseFont: String) {
        runCatching { restyleFont(a, baseFont) }
        if (groupOf(a) == null) runCatching { lowerText(a) }
    }

    private fun lowerText(a: PDFAnnotation) {
        val size = a.defaultAppearance?.size?.takeIf { it > 0f } ?: 12f
        val ap = a.getObject().get("AP").get("N")
        if (ap.isNull || !ap.isStream) return
        // Bytes como estão (o texto vai em WinAnsi): ISO-8859-1 ida e volta não muda nada.
        val content = String(ap.readStream(), Charsets.ISO_8859_1)
        val m = TD_RE.find(content) ?: return
        val y = m.groupValues[2].toFloatOrNull() ?: return
        val moved = content.replaceRange(m.range, m.groupValues[1] + " " + "%.3f".format(java.util.Locale.ROOT, y - TEXT_DROP * size) + " Td")
        // writeStream(String) do JNI mandaria UTF-8 e estragaria as letras acentuadas.
        val buf = Buffer()
        try {
            buf.writeBytes(moved.toByteArray(Charsets.ISO_8859_1))
            ap.writeStream(buf)
        } finally {
            buf.destroy()
        }
    }

    /** Texto original da caixa, sem as quebras de linha que o ajuste de largura pôs. */
    private fun originalText(a: PDFAnnotation): String {
        val o = a.getObject().get(PDFG_TEXT)
        return if (!o.isNull) o.asString() else a.contents.orEmpty()
    }

    /**
     * Muda a largura da caixa de texto [index] para ir de [x0] a [x1]: a letra fica do mesmo
     * tamanho, o texto quebra de novo nas linhas e a altura acompanha. A quebra é feita aqui,
     * com a largura real das letras da fonte da caixa (o negrito é mais largo que a fonte
     * que o MuPDF usaria para medir), e o texto original fica guardado para a próxima vez.
     */
    suspend fun reflowText(i: Int, index: Int, x0: Float, x1: Float) = onDoc {
        operation("Largura do texto") {
            val p = page(i)
            val a = freeTextAt(p, index) ?: return@operation
            relayoutText(a, x0, x1, textSizeOf(a))
            p.update()
        }
    }

    /**
     * Letra maior ou menor ([delta] pontos, entre [minSize] e [maxSize]) na caixa de texto
     * [index]. Texto numa linha só: a caixa acompanha a letra na largura (até a borda da
     * página). Texto que já quebra em linhas: a largura fica e o texto quebra de novo.
     */
    suspend fun stepTextSize(i: Int, index: Int, delta: Float, minSize: Float, maxSize: Float) = onDoc {
        operation("Tamanho da letra") {
            val p = page(i)
            val a = freeTextAt(p, index) ?: return@operation
            val old = textSizeOf(a)
            val size = (old + delta).coerceIn(minSize, maxSize)
            if (kotlin.math.abs(size - old) < 0.01f) return@operation
            val r = a.rect
            val w = r.x1 - r.x0
            val original = nfc(originalText(a))
            val oneLine = measureLines(a, original, w, old).size == original.split('\n').size
            val pageRight = p.bounds.x1
            val x1 = if (oneLine) min(r.x0 + w * size / old, max(r.x1, pageRight - 4f)) else r.x1
            val da = a.defaultAppearance
            a.setDefaultAppearance(da?.font ?: "Helv", size, da?.color ?: floatArrayOf(0f))
            relayoutText(a, r.x0, max(x1, r.x0 + 8f), size)
            p.update()
        }
    }

    private fun freeTextAt(p: PDFPage, index: Int): PDFAnnotation? {
        val list: Array<PDFAnnotation> = p.annotations ?: return null
        return list.getOrNull(index)?.takeIf { it.type == PDFAnnotation.TYPE_FREE_TEXT && groupOf(it) == null }
    }

    private fun textSizeOf(a: PDFAnnotation): Float = a.defaultAppearance?.size?.takeIf { it > 0f } ?: 12f

    private fun textFontOf(a: PDFAnnotation): String = runCatching {
        a.getObject().get("AP").get("N").get("Resources").get("Font").get("Helv").get("BaseFont").asName()
    }.getOrNull() ?: "Helvetica"

    /** Linhas do texto numa caixa de largura [w], com a largura real das letras da fonte da caixa. */
    private fun measureLines(a: PDFAnnotation, text: String, w: Float, size: Float): List<String> {
        val font = Font(textFontOf(a))
        return try {
            AnnotHit.wrapText(text, w * 0.97f) { str ->
                var sum = 0f
                for (ch in str) sum += font.advanceGlyph(font.encodeCharacter(ch.code), false)
                sum * size
            }
        } finally {
            font.destroy()
        }
    }

    /** Quebra o texto para a largura de [x0] a [x1] com a letra [size]; a altura acompanha. */
    private fun relayoutText(a: PDFAnnotation, x0: Float, x1: Float, size: Float) {
        val baseFont = textFontOf(a)
        val original = nfc(originalText(a))
        val lines = measureLines(a, original, x1 - x0, size)
        val r = a.rect
        val h = lines.size * 1.2f * size + 0.35f * size
        a.setRect(Rect(x0, r.y0, x1, r.y0 + h))
        a.setContents(lines.joinToString("\n"))
        a.getObject().put(PDFG_TEXT, doc.newString(original))
        a.update()
        finishText(a, baseFont)
    }

    /** Fonte usada na aparência de uma anotação de texto (para testes automáticos). */
    suspend fun freeTextFont(i: Int, index: Int): String? = onDoc {
        val a = page(i).annotations?.getOrNull(index) ?: return@onDoc null
        runCatching {
            a.getObject().get("AP").get("N").get("Resources").get("Font").get("Helv").get("BaseFont").asName()
        }.getOrNull()
    }

    suspend fun insertBlankPage(after: Int) = onDoc {
        val n = doc.countPages()
        val ref = if (n > 0) page(after.coerceIn(0, n - 1)).bounds else Rect(0f, 0f, 595f, 842f)
        val w = max(1f, ref.x1 - ref.x0)
        val h = max(1f, ref.y1 - ref.y0)
        operation("Página em branco") {
            val obj = doc.addPage(Rect(0f, 0f, w, h), 0, doc.newDictionary(), Buffer())
            doc.insertPage(after + 1, obj)
        }
        dropCaches()
    }

    suspend fun canUndo(): Boolean = onDoc { doc.canUndo() }
    suspend fun canRedo(): Boolean = onDoc { doc.canRedo() }

    suspend fun undo() = onDoc {
        if (doc.canUndo()) { dropCaches(); doc.undo() }
    }

    suspend fun redo() = onDoc {
        if (doc.canRedo()) { dropCaches(); doc.redo() }
    }

    /**
     * Grava as alterações na cópia de trabalho.
     * Preferimos o salvamento incremental (só acrescenta as mudanças no fim do
     * arquivo): é muito mais rápido em PDFs grandes. Se o arquivo não permitir,
     * gravamos a versão completa num temporário e trocamos de forma atômica.
     *
     * Depois de gravar, o documento é reaberto a partir do arquivo novo. Sem isso,
     * a gravação incremental seguinte do mesmo documento aberto escreveria por cima
     * da anterior (o MuPDF parte sempre do tamanho que o arquivo tinha ao abrir) e
     * as marcações gravadas antes se perderiam. Por isso o desfazer recomeça após salvar.
     * Retorna o arquivo atualizado.
     */
    private var fullSavesOnly = false

    suspend fun saveWork(): File = onDoc {
        val incremental = !fullSavesOnly && workFile.exists() && runCatching { doc.canBeSavedIncrementally() }.getOrDefault(false)
        if (incremental) {
            doc.save(workFile.absolutePath, "incremental")
        } else {
            val tmp = File(workFile.parentFile, workFile.name + ".tmp")
            if (tmp.exists()) tmp.delete()
            doc.save(tmp.absolutePath, "")
            // O documento aberto continua lendo o arquivo antigo (mesmo inode) normalmente.
            if (!tmp.renameTo(workFile)) throw IOException("Falha ao substituir a cópia de trabalho")
        }
        reloadFromWorkFile()
        workFile
    }

    /** Troca o documento aberto pelo que acabou de ser gravado (ver [saveWork]). */
    private fun reloadFromWorkFile() {
        val fresh = try {
            Document.openDocument(workFile.absolutePath) as? PDFDocument
        } catch (t: Throwable) {
            null
        }
        if (fresh == null || runCatching { fresh.needsPassword() }.getOrDefault(true)) {
            runCatching { fresh?.destroy() }
            // Não deu para reabrir: seguimos com o documento antigo, que tem tudo na memória,
            // mas daqui em diante só com gravações completas (nunca incrementais sobre ele).
            fullSavesOnly = true
            return
        }
        dropCaches()
        val old = doc
        fresh.enableJournal()
        doc = fresh
        fullSavesOnly = false
        runCatching { old.destroy() }
    }

    /** Fecha o documento. Depois disso, qualquer chamada falha com erro (nunca um crash nativo). */
    suspend fun close(): Unit = withContext(dispatcher) {
        if (closed) return@withContext
        closed = true
        dropCaches()
        runCatching { doc.destroy() }
    }
}
