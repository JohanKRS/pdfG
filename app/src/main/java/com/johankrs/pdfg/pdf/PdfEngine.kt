package com.johankrs.pdfg.pdf

import android.graphics.Bitmap
import android.graphics.Color
import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.Cookie
import com.artifex.mupdf.fitz.Document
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
        qs.orEmpty().map { it.toQuadF() }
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

    suspend fun deleteAnnotation(i: Int, index: Int) = onDoc {
        operation("Apagar") {
            val p = page(i)
            val list: Array<PDFAnnotation> = p.annotations ?: return@operation
            if (index in list.indices) {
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
            text.setRect(Rect(cx - r * 1.5f, cy - fs * 0.66f, cx + r * 1.5f, cy + fs * 0.7f))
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

    private fun colorArray(color: Long): PDFObject {
        val arr = doc.newArray()
        rgb(color).forEach { arr.push(doc.newReal(it)) }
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
        val dash = doc.newArray()
        dash.push(doc.newReal(max(3f, width * 3f)))
        dash.push(doc.newReal(max(2f, width * 2f)))
        bs.put("D", dash)
        an.getObject().put("BS", bs)
    }

    /**
     * Caixa de texto (anotação FreeText). Negrito/itálico usam as fontes padrão
     * do PDF (Helvetica-Bold / -Oblique / -BoldOblique), que todo leitor tem.
     */
    suspend fun addText(
        i: Int, rect: RectF, text: String, size: Float, color: Long, bold: Boolean, italic: Boolean,
    ) = onDoc {
        operation("Texto") {
            val p = page(i)
            val a = p.createAnnotation(PDFAnnotation.TYPE_FREE_TEXT)
            a.setRect(Rect(rect.x0, rect.y0, rect.x1, rect.y1))
            a.setContents(text)
            a.setDefaultAppearance("Helv", size, rgb(color))
            a.setBorderWidth(0f)
            a.update()
            if (bold || italic) {
                val base = when {
                    bold && italic -> "Helvetica-BoldOblique"
                    bold -> "Helvetica-Bold"
                    else -> "Helvetica-Oblique"
                }
                runCatching { restyleFont(a, base) }
            }
            p.update()
        }
    }

    /** Troca a fonte usada na aparência já gerada pela variante negrito/itálico. */
    private fun restyleFont(a: PDFAnnotation, baseFont: String) {
        val fonts = a.getObject().get("AP").get("N").get("Resources").get("Font")
        if (fonts.isNull) return
        val f = fonts.get("Helv")
        if (f.isNull) return
        f.put("BaseFont", doc.newName(baseFont))
        // Sem /Widths, o leitor usa a largura real de cada letra da fonte em negrito.
        f.delete("Widths")
        f.delete("FirstChar")
        f.delete("LastChar")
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
