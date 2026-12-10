package com.johankrs.pdfg

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFPage
import com.artifex.mupdf.fitz.Rect
import com.johankrs.pdfg.pdf.ArrowStyle
import com.johankrs.pdfg.pdf.EditMode
import com.johankrs.pdfg.pdf.MarkupKind
import com.johankrs.pdfg.pdf.PdfEngine
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.pdf.RectF
import com.johankrs.pdfg.pdf.ShapeKind
import com.johankrs.pdfg.pdf.ShapeStyle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Testa o motor de PDF de verdade (MuPDF nativo num emulador):
 * todas as anotações, desfazer/refazer, página em branco, busca e
 * salvamento incremental, reabrindo o arquivo para conferir.
 */
@RunWith(AndroidJUnit4::class)
class PdfEngineTest {

    private val ctx = InstrumentationRegistry.getInstrumentation().targetContext

    /** Cria um PDF de teste com [pages] páginas de texto. */
    private fun samplePdf(name: String, pages: Int): File {
        val f = File(ctx.cacheDir, name)
        if (f.exists()) f.delete()
        val doc = PDFDocument()
        val font = doc.newDictionary()
        font.put("Type", doc.newName("Font"))
        font.put("Subtype", doc.newName("Type1"))
        font.put("BaseFont", doc.newName("Helvetica"))
        val fonts = doc.newDictionary()
        fonts.put("F1", font)
        val res = doc.newDictionary()
        res.put("Font", fonts)
        for (i in 0 until pages) {
            val content = Buffer()
            content.writeLine("BT /F1 24 Tf 72 720 Td (Hello pdfG pagina ${i + 1}) Tj ET")
            content.writeLine("BT /F1 12 Tf 72 680 Td (Lorem ipsum dolor sit amet, texto de estudo.) Tj ET")
            val page = doc.addPage(Rect(0f, 0f, 595f, 842f), 0, res, content)
            doc.insertPage(doc.countPages(), page)
        }
        doc.save(f.absolutePath, "")
        doc.destroy()
        return f
    }

    @Test
    fun fullEditingCycle(): Unit = runBlocking {
        val f = samplePdf("ciclo.pdf", 3)
        val e = PdfEngine.open(f)
        val geoms = e.pageGeoms()
        assertEquals(3, geoms.size)

        val before = e.render(0, 600)
        var nonWhite = 0
        for (y in 0 until before.height step 4) for (x in 0 until before.width step 4) if (before.getPixel(x, y) != Color.WHITE) nonWhite++
        assertTrue("a página deveria ter texto desenhado", nonWhite > 10)

        assertTrue("busca deveria achar o texto", e.search(0, "Hello").isNotEmpty())
        assertTrue(e.search(2, "pagina 3").isNotEmpty())

        // Texto da linha "Hello…" fica perto de y = 842 - 720 = 122 (espaço do MuPDF).
        val a = PtF(70f, 115f)
        val b = PtF(400f, 125f)
        assertTrue("seleção de texto deveria achar quadriláteros", e.textQuads(0, a, b).isNotEmpty())

        e.addMarkup(0, MarkupKind.HIGHLIGHT, e.textQuads(0, a, b), 0xFFFFEB3B)
        e.addMarkup(0, MarkupKind.UNDERLINE, e.textQuads(0, a, b), 0xFF1E88E5)
        e.addMarkup(0, MarkupKind.STRIKE, e.textQuads(0, a, b), 0xFFE53935)
        e.addInk(0, listOf(PtF(100f, 300f), PtF(150f, 320f), PtF(200f, 300f)), 0xFF212121, 2f)
        e.addShape(0, ShapeKind.RECT, PtF(100f, 400f), PtF(200f, 450f), 0xFFE53935, 2f)
        e.addShape(0, ShapeKind.CIRCLE, PtF(250f, 400f), PtF(350f, 450f), 0xFF43A047, 2f)
        e.addShape(0, ShapeKind.ARROW, PtF(100f, 500f), PtF(300f, 550f), 0xFF1E88E5, 2f)
        e.addText(0, RectF(100f, 600f, 400f, 640f), "Anotação em negrito", 14f, 0xFF212121, bold = true, italic = false)

        val annots = e.annotations(0)
        assertEquals(8, annots.size)
        val types = annots.map { it.type }.toSet()
        listOf(
            PDFAnnotation.TYPE_HIGHLIGHT, PDFAnnotation.TYPE_UNDERLINE, PDFAnnotation.TYPE_STRIKE_OUT,
            PDFAnnotation.TYPE_INK, PDFAnnotation.TYPE_SQUARE, PDFAnnotation.TYPE_CIRCLE,
            PDFAnnotation.TYPE_LINE, PDFAnnotation.TYPE_FREE_TEXT,
        ).forEach { assertTrue("faltou o tipo $it", it in types) }
        assertEquals("Helvetica-Bold", e.freeTextFont(0, annots.last().index))

        val after = e.render(0, 600)
        assertNotEquals("as anotações deveriam mudar a imagem", before.sameAs(after), true)

        // Desfazer / refazer
        assertTrue(e.canUndo())
        e.undo()
        assertEquals(7, e.annotations(0).size)
        assertTrue(e.canRedo())
        e.redo()
        assertEquals(8, e.annotations(0).size)

        // Apagar a seleção
        e.deleteAnnotation(0, e.annotations(0).first().index)
        assertEquals(7, e.annotations(0).size)

        // Página em branco depois da primeira
        e.insertBlankPage(0)
        assertEquals(4, e.pageGeoms().size)

        // Salvar (incremental), editar de novo e salvar outra vez
        e.saveWork()
        e.addInk(3, listOf(PtF(50f, 50f), PtF(80f, 80f)), 0xFF212121, 2f)
        e.saveWork()
        e.close()

        val again = PdfEngine.open(f)
        assertEquals(4, again.pageGeoms().size)
        assertEquals(7, again.annotations(0).size)
        assertEquals(0, again.annotations(1).size)
        assertEquals(1, again.annotations(3).size)
        assertTrue(again.search(3, "pagina 3").isNotEmpty())
        again.close()
    }

    /** Tipos de seta, formas cheias/tracejadas, sublinhado ondulado e números em sequência. */
    @Test
    fun annotationStylesAndNumbers(): Unit = runBlocking {
        val f = samplePdf("estilos.pdf", 2)
        val e = PdfEngine.open(f)
        val blank = e.render(1, 400)

        ArrowStyle.entries.forEachIndexed { k, st ->
            val y = 120f + k * 40f
            e.addShape(1, ShapeKind.ARROW, PtF(80f, y), PtF(300f, y + 20f), 0xFF1E88E5, 2f, arrow = st)
        }
        ShapeStyle.entries.forEachIndexed { k, st ->
            val x = 80f + k * 140f
            e.addShape(1, ShapeKind.RECT, PtF(x, 450f), PtF(x + 100f, 520f), 0xFFE53935, 2f, style = st)
            e.addShape(1, ShapeKind.CIRCLE, PtF(x, 540f), PtF(x + 100f, 610f), 0xFF43A047, 2f, style = st)
        }
        val styled = e.annotations(1)
        assertEquals(ArrowStyle.entries.size + ShapeStyle.entries.size * 2, styled.size)
        assertTrue("a seta grossa é um polígono", styled.any { it.type == PDFAnnotation.TYPE_POLYGON })
        // A seta pontuda (3ª) precisa ficar onde foi desenhada: de (80, 200) a (300, 220).
        val pointy = styled.first { it.type == PDFAnnotation.TYPE_POLYGON }.bounds
        assertTrue("seta pontuda fora do lugar: $pointy", pointy.y0 > 160f && pointy.y1 < 260f && pointy.x0 > 50f && pointy.x1 < 330f)
        assertEquals("seta pontuda e seta grossa são polígonos", 2, styled.count { it.type == PDFAnnotation.TYPE_POLYGON })
        assertNotEquals("as setas deveriam aparecer na página", blank.sameAs(e.render(1, 400)), true)

        // Seta curva (segue o caminho) e marca-texto livre (traço translúcido).
        val curve = (0..40).map { k -> PtF(80f + k * 6f, 720f - 50f * kotlin.math.sin(k / 40.0 * Math.PI).toFloat()) }
        e.addPathArrow(1, curve, 0xFFE53935, 2f)
        val curved = e.annotations(1).first { it.type == PDFAnnotation.TYPE_POLY_LINE }.bounds
        assertTrue("seta curva fora do lugar: $curved", curved.y0 > 650f && curved.y1 < 740f && curved.x0 > 60f && curved.x1 < 340f)
        e.addInk(1, listOf(PtF(80f, 800f), PtF(300f, 800f)), 0xFFFFD60A, 12f, opacity = 0.4f)
        val page1 = e.annotations(1).size
        assertEquals(styled.size + 2, page1)

        e.addMarkup(0, MarkupKind.SQUIGGLY, e.textQuads(0, PtF(70f, 115f), PtF(400f, 125f)), 0xFF1E88E5)
        assertTrue(e.annotations(0).any { it.type == PDFAnnotation.TYPE_SQUIGGLY })

        // Números: cada um é um círculo + o número, que andam juntos.
        assertEquals(0, e.maxNumber(0))
        e.addNumber(0, PtF(100f, 300f), 1, "1", 0xFFE53935, 11f)
        e.addNumber(0, PtF(150f, 300f), 2, "2", 0xFFFFD60A, 11f)
        e.addNumber(0, PtF(200f, 300f), 3, "C", 0xFF1E88E5, 15f)
        assertEquals(3, e.maxNumber(0))
        val withNumbers = e.annotations(0)
        assertEquals(1 + 6, withNumbers.size)
        val bubble = withNumbers.first { it.type == PDFAnnotation.TYPE_CIRCLE }.bounds
        assertTrue("número fora do lugar: $bubble", bubble.x0 > 80f && bubble.x1 < 120f && bubble.y0 > 280f && bubble.y1 < 320f)

        // Apagar o texto do número leva o círculo junto (e vice-versa).
        e.deleteAnnotation(0, withNumbers.last { it.type == PDFAnnotation.TYPE_FREE_TEXT }.index)
        assertEquals(1 + 4, e.annotations(0).size)
        assertEquals(2, e.maxNumber(0))
        e.undo()
        assertEquals(1 + 6, e.annotations(0).size)
        assertEquals(3, e.maxNumber(0))

        // Sobrevive a salvar e reabrir.
        e.saveWork()
        e.close()
        val again = PdfEngine.open(f)
        assertEquals(3, again.maxNumber(0))
        assertEquals(1 + 6, again.annotations(0).size)
        assertEquals(page1, again.annotations(1).size)
        again.close()
    }

    @Test
    fun selectByStrokeMoveAndResize(): Unit = runBlocking {
        val f = samplePdf("mover.pdf", 1)
        val e = PdfEngine.open(f)

        // Traço diagonal: o canto vazio do retângulo em volta NÃO seleciona; o traço, sim.
        e.addInk(0, listOf(PtF(100f, 100f), PtF(200f, 200f), PtF(300f, 300f)), 0xFFE53935, 2f)
        assertNull("canto vazio em volta da curva não pode selecionar", e.hitTest(0, PtF(290f, 110f), 4f))
        val ink = e.hitTest(0, PtF(201f, 199f), 4f)
        assertNotNull("tocar no traço seleciona", ink)
        assertEquals(EditMode.BOX, ink!!.mode)

        // Mover (e desfazer/refazer).
        e.moveAnnotation(0, ink.index, 50f, 20f)
        val moved = e.selectionInfo(0, ink.index)!!
        assertEquals(ink.bounds.x0 + 50f, moved.bounds.x0, 1f)
        assertEquals(ink.bounds.y0 + 20f, moved.bounds.y0, 1f)
        assertNull("o lugar antigo fica vazio", e.hitTest(0, PtF(105f, 105f), 3f))
        assertNotNull("o traço está no lugar novo", e.hitTest(0, PtF(251f, 219f), 4f))
        e.undo()
        assertEquals(ink.bounds.x0, e.selectionInfo(0, ink.index)!!.bounds.x0, 1f)
        e.redo()
        assertEquals(ink.bounds.x0 + 50f, e.selectionInfo(0, ink.index)!!.bounds.x0, 1f)

        // Quadrado (contorno): o miolo não seleciona; a borda, sim. Redimensionar pelo canto.
        e.addShape(0, ShapeKind.RECT, PtF(100f, 400f), PtF(200f, 450f), 0xFF1E88E5, 2f)
        assertNull("miolo do quadrado vazado não seleciona", e.hitTest(0, PtF(150f, 425f), 4f))
        val sq = e.hitTest(0, PtF(100f, 425f), 4f)!!
        assertEquals(EditMode.BOX, sq.mode)
        e.resizeAnnotation(0, sq.index, sq.bounds, RectF(sq.bounds.x0, sq.bounds.y0, 300f, 500f))
        val big = e.selectionInfo(0, sq.index)!!.bounds
        assertEquals(300f, big.x1, 3f)
        assertEquals(500f, big.y1, 3f)

        // Linha/seta reta: mover uma ponta.
        e.addShape(0, ShapeKind.ARROW, PtF(100f, 600f), PtF(300f, 600f), 0xFF43A047, 2f, arrow = ArrowStyle.OPEN)
        val line = e.hitTest(0, PtF(200f, 601f), 4f)!!
        assertEquals(EditMode.ENDS, line.mode)
        e.setLineEnds(0, line.index, PtF(100f, 600f), PtF(300f, 700f))
        assertEquals(700f, e.selectionInfo(0, line.index)!!.ends!!.second.y, 1f)

        // Seta grossa: guarda as pontas, acompanha a ponta movida e anda inteira.
        e.addShape(0, ShapeKind.ARROW, PtF(350f, 100f), PtF(500f, 100f), 0xFF43A047, 3f, arrow = ArrowStyle.FAT)
        val fat = e.hitTest(0, PtF(450f, 100f), 2f)!!
        assertEquals(EditMode.ENDS, fat.mode)
        e.setLineEnds(0, fat.index, PtF(350f, 100f), PtF(500f, 250f))
        val fat2 = e.selectionInfo(0, fat.index)!!
        assertTrue("a seta grossa acompanhou a ponta: ${fat2.bounds}", fat2.bounds.y1 > 240f)
        e.moveAnnotation(0, fat.index, 0f, 100f)
        assertEquals(200f, e.selectionInfo(0, fat.index)!!.ends!!.first.y, 1f)

        // Texto em negrito continua em negrito depois de mover e redimensionar.
        e.addText(0, RectF(350f, 400f, 550f, 440f), "Art. 280 do CTB", 14f, 0xFF000000, bold = true, italic = false)
        val txt = e.hitTest(0, PtF(400f, 420f), 4f)!!
        e.moveAnnotation(0, txt.index, 0f, 50f)
        e.resizeAnnotation(0, txt.index, e.selectionInfo(0, txt.index)!!.bounds, RectF(350f, 450f, 580f, 520f))
        assertEquals("Helvetica-Bold", e.freeTextFont(0, txt.index))

        // Número: o círculo e o número andam juntos.
        e.addNumber(0, PtF(100f, 780f), 1, "1", 0xFFE53935, 11f)
        val num = e.hitTest(0, PtF(100f, 780f), 4f)!!
        assertEquals(EditMode.MOVE, num.mode)
        e.moveAnnotation(0, num.index, 100f, 0f)
        val after = e.annotations(0).filter { it.bounds.x0 > 150f && it.bounds.y0 > 740f }
        assertEquals("círculo e número foram juntos", 2, after.size)

        // Prévia do arraste: o item sozinho (com algo desenhado) e a página sem ele.
        val imgs = e.renderSelection(0, num.index, 2f)
        assertNotNull(imgs)
        val g = imgs!!.ghost
        var opaque = 0
        for (y in 0 until g.height step 2) for (x in 0 until g.width step 2) if (Color.alpha(g.getPixel(x, y)) > 128) opaque++
        assertTrue("a prévia do item deveria ter algo desenhado", opaque > 0)
        assertEquals(g.width, imgs.patch.width)

        // Sobrevive a salvar e reabrir.
        e.saveWork()
        e.close()
        val again = PdfEngine.open(f)
        assertEquals(300f, again.selectionInfo(0, sq.index)!!.bounds.x1, 3f)
        assertEquals(200f, again.selectionInfo(0, fat.index)!!.ends!!.first.y, 1f)
        again.close()
    }

    /** 0.7.1: puxar um retângulo seleciona vários; andam juntos (marcações ficam) e saem juntos. */
    @Test
    fun selectAreaMovesAndDeletesTogether(): Unit = runBlocking {
        val f = samplePdf("area.pdf", 1)
        val e = PdfEngine.open(f)
        val blue = 0xFF1E88E5
        val quads = e.textQuads(0, PtF(60f, 100f), PtF(540f, 170f))
        assertTrue("texto da amostra", quads.isNotEmpty())
        e.addMarkup(0, MarkupKind.HIGHLIGHT, quads, 0xFFFFD60A)
        e.addShape(0, ShapeKind.ARROW, PtF(80f, 300f), PtF(220f, 300f), blue, 3f, arrow = ArrowStyle.FILLED)
        e.addShape(0, ShapeKind.RECT, PtF(240f, 280f), PtF(340f, 340f), blue, 2f)
        e.addNumber(0, PtF(380f, 310f), 1, "1", blue, 12f)
        e.addInk(0, listOf(PtF(80f, 700f), PtF(180f, 740f)), blue, 2f)
        assertEquals(6, e.annotations(0).size)

        assertNull("retângulo dentro do quadrado vazado, sem tocar a borda", e.selectArea(0, RectF(260f, 295f, 320f, 325f)))
        val one = e.selectArea(0, RectF(210f, 290f, 230f, 310f))
        assertNotNull(one)
        assertTrue("um item só vira a seleção normal", one!!.members.isEmpty())
        assertEquals(EditMode.ENDS, one.mode)

        val multi = e.selectArea(0, RectF(40f, 90f, 420f, 360f))
        assertNotNull(multi)
        assertEquals("marca-texto, seta, quadrado, círculo e número", 5, multi!!.members.size)
        assertEquals(EditMode.MOVE, multi.mode)
        assertNotNull(e.renderSelection(0, multi.index, 2f, multi.members))

        val before = e.annotations(0).associateBy { it.index }
        e.moveAnnotation(0, multi.index, 30f, 50f, multi.members)
        for (a in e.annotations(0)) {
            val b = before.getValue(a.index)
            val moves = a.index in multi.members && a.type != PDFAnnotation.TYPE_HIGHLIGHT
            assertEquals("x de ${a.type}", b.bounds.x0 + if (moves) 30f else 0f, a.bounds.x0, 1.5f)
            assertEquals("y de ${a.type}", b.bounds.y0 + if (moves) 50f else 0f, a.bounds.y0, 1.5f)
        }
        e.deleteAnnotation(0, multi.index, multi.members)
        assertEquals("sobra só o traço de caneta", 1, e.annotations(0).size)
        e.undo()
        assertEquals("desfazer traz os cinco de uma vez", 6, e.annotations(0).size)
        e.close()
    }

    /** 0.7.1: o canto da caixa de texto muda a letra junto (antes só a caixa mudava). */
    @Test
    fun resizingTextScalesTheFont(): Unit = runBlocking {
        val f = samplePdf("texto.pdf", 1)
        val e = PdfEngine.open(f)
        e.addText(0, RectF(60f, 420f, 260f, 460f), "Art. 165 CTB", 12f, 0xFF1E88E5, bold = true, italic = false)
        val idx = e.annotations(0).last().index
        val b = e.selectionInfo(0, idx)!!.bounds
        e.resizeAnnotation(0, idx, b, RectF(b.x0, b.y0, b.x0 + (b.x1 - b.x0) * 2f, b.y0 + (b.y1 - b.y0) * 2f))
        assertEquals("Helvetica-Bold", e.freeTextFont(0, idx))
        val saved = e.saveWork()
        e.close()
        val doc = Document.openDocument(saved.absolutePath)
        val a = (doc.loadPage(0) as PDFPage).annotations.orEmpty().last()
        assertEquals("a letra dobrou com a caixa", 24f, a.defaultAppearance.size, 0.5f)
        doc.destroy()
    }

    /**
     * Linhas (em pixels) de [bmp] com tinta escura entre as alturas [y0] e [y1] da página
     * (em pontos, [scale] pixels por ponto): primeira e última linha com tinta.
     */
    private fun inkRows(bmp: android.graphics.Bitmap, scale: Float, y0: Float, y1: Float): Pair<Int, Int>? {
        var first = -1
        var last = -1
        for (y in (y0 * scale).toInt().coerceAtLeast(0) until (y1 * scale).toInt().coerceAtMost(bmp.height)) {
            var dark = false
            for (x in 0 until bmp.width) {
                val c = bmp.getPixel(x, y)
                if (Color.red(c) + Color.green(c) + Color.blue(c) < 300) { dark = true; break }
            }
            if (dark) { if (first < 0) first = y; last = y }
        }
        return if (first < 0) null else first to last
    }

    /**
     * 0.7.3: o texto final mostra os acentos (também quando vêm como letra + sinal separado),
     * cada caixa guarda a sua fonte (o número em negrito deixava todas em negrito) e puxar o
     * lado muda a largura: o texto quebra de novo, a letra fica igual e a altura acompanha.
     */
    @Test
    fun textKeepsAccentsFontAndReflows(): Unit = runBlocking {
        val f = samplePdf("acentos.pdf", 1)
        val e = PdfEngine.open(f)
        val black = 0xFF000000
        val accented = "ÃÉÎÕÜÇ"
        val nfd = java.text.Normalizer.normalize(accented, java.text.Normalizer.Form.NFD)
        assertNotEquals("a amostra precisa vir com os sinais separados", accented, nfd)
        e.addText(0, RectF(60f, 260f, 500f, 320f), "AEIOUC", 40f, black, bold = false, italic = false)
        e.addText(0, RectF(60f, 360f, 500f, 420f), accented, 40f, black, bold = false, italic = false)
        e.addText(0, RectF(60f, 460f, 500f, 520f), nfd, 40f, black, bold = true, italic = false)
        e.addNumber(0, PtF(540f, 700f), 1, "1", 0xFF1E88E5, 12f)
        val texts = e.annotations(0).filter { it.type == PDFAnnotation.TYPE_FREE_TEXT }.map { it.index }
        assertEquals(
            "cada caixa com a sua fonte, mesmo depois do número em negrito",
            listOf("Helvetica", "Helvetica", "Helvetica-Bold"), texts.take(3).map { e.freeTextFont(0, it) },
        )

        val scale = 2f
        val bmp = e.render(0, (595 * scale).toInt())
        val plain = inkRows(bmp, scale, 240f, 340f)
        val acc = inkRows(bmp, scale, 340f, 440f)
        val sep = inkRows(bmp, scale, 440f, 540f)
        assertNotNull("texto sem acento desenhado", plain)
        assertNotNull("texto com acento desenhado", acc)
        assertNotNull("texto com sinais separados desenhado", sep)
        val hPlain = plain!!.second - plain.first
        val hAcc = acc!!.second - acc.first
        val hSep = sep!!.second - sep.first
        // Os acentos sobem acima das maiúsculas e a cedilha desce: o desenho fica bem mais alto.
        assertTrue("acentos sumiram: altura $hAcc px contra $hPlain px sem acento", hAcc > hPlain + 10 * scale)
        assertTrue("sinais separados sumiram: altura $hSep px contra $hPlain px sem acento", hSep > hPlain + 10 * scale)

        // Largura: mais estreita quebra em linhas e a caixa cresce para baixo; larga volta a uma linha.
        e.addText(0, RectF(60f, 600f, 540f, 630f), "Infração gravíssima: condução sem habilitação", 14f, black, bold = true, italic = false)
        val t = e.annotations(0).last().index
        val b0 = e.selectionInfo(0, t)!!.bounds
        e.reflowText(0, t, b0.x0, b0.x0 + 140f)
        val b1 = e.selectionInfo(0, t)!!.bounds
        assertEquals("largura nova", 140f, b1.x1 - b1.x0, 6f)
        assertTrue("não ficou mais alta: $b0 -> $b1", b1.y1 - b1.y0 > (b0.y1 - b0.y0) * 1.8f)
        assertEquals("Helvetica-Bold", e.freeTextFont(0, t))
        e.reflowText(0, t, b1.x0, b1.x0 + 480f)
        val b2 = e.selectionInfo(0, t)!!.bounds
        assertTrue("não voltou a uma linha: $b2", b2.y1 - b2.y0 < (b1.y1 - b1.y0) / 1.8f)
        // –/+ da letra: numa linha só, a caixa alarga junto e a letra muda.
        e.stepTextSize(0, t, 2f, 6f, 120f)
        val b3 = e.selectionInfo(0, t)!!
        assertEquals("letra maior", 16f, b3.look!!.textSize, 0.01f)
        assertTrue("a caixa alargou com a letra: $b2 -> ${b3.bounds}", b3.bounds.x1 - b3.bounds.x0 > (b2.x1 - b2.x0) * 1.05f)
        e.stepTextSize(0, t, -2f, 6f, 120f)

        val saved = e.saveWork()
        e.close()
        val doc = Document.openDocument(saved.absolutePath)
        val annots = (doc.loadPage(0) as PDFPage).annotations.orEmpty().filter { it.type == PDFAnnotation.TYPE_FREE_TEXT }
        assertEquals("letra + sinal vira a letra acentuada", accented, annots[2].contents)
        assertEquals("Infração gravíssima: condução sem habilitação", annots.last().contents)
        assertEquals("a letra não muda com a largura", 14f, annots.last().defaultAppearance.size, 0.01f)
        doc.destroy()
    }

    /**
     * Erro nativo do 0.6.0: as listas de números (cor de preenchimento, tracejado, pontas
     * da seta grossa) ficavam com uma referência a menos no MuPDF. Depois que o coletor
     * de lixo rodava, desfazer + uma nova edição (ou salvar) liberava a mesma memória duas
     * vezes. Aqui o coletor roda entre cada passo e as listas gravadas são conferidas.
     */
    @Test
    fun styledShapesSurviveUndoAndGarbageCollection(): Unit = runBlocking {
        val f = samplePdf("desfazer.pdf", 1)
        val e = PdfEngine.open(f)
        fun gc() = repeat(3) { Runtime.getRuntime().gc(); System.runFinalization() }
        val blue = 0xFF1E88E5
        for (r in 0 until 5) {
            val y = 60f + r * 120f
            e.addShape(0, ShapeKind.RECT, PtF(50f, y), PtF(150f, y + 40f), blue, 2f, style = ShapeStyle.DASHED)
            e.addShape(0, ShapeKind.CIRCLE, PtF(170f, y), PtF(230f, y + 40f), blue, 2f, style = ShapeStyle.FILLED)
            e.addShape(0, ShapeKind.ARROW, PtF(250f, y + 20f), PtF(380f, y + 20f), blue, 3f, arrow = ArrowStyle.FAT)
            e.addNumber(0, PtF(420f, y + 20f), r + 1, "${r + 1}", blue, 12f)
            gc()
            e.undo() // tira o número
            gc()
            e.addInk(0, listOf(PtF(450f, y), PtF(520f, y + 40f)), blue, 2f)
            gc()
        }
        val saved = e.saveWork()
        e.close()
        gc()

        val doc = Document.openDocument(saved.absolutePath)
        val page = doc.loadPage(0) as PDFPage
        val annots = page.annotations.orEmpty()
        assertEquals("quadrado, círculo, seta e traço em cada uma das 5 rodadas", 20, annots.size)
        val c = floatArrayOf(0x1E / 255f, 0x88 / 255f, 0xE5 / 255f)
        for (a in annots) {
            val o = a.getObject()
            val ic = o.get("IC")
            if (!ic.isNull) for (k in 0 until 3) assertEquals("cor de preenchimento", c[k], ic.get(k).asFloat(), 0.01f)
            val dash = o.get("BS").get("D")
            if (!dash.isNull) {
                assertEquals(6f, dash.get(0).asFloat(), 0.01f)
                assertEquals(4f, dash.get(1).asFloat(), 0.01f)
            }
            val ends = o.get("PdfgArrow")
            if (!ends.isNull) assertEquals("pontas da seta grossa", 380f, ends.get(2).asFloat(), 0.5f)
        }
        doc.destroy()
    }

    @Test
    fun largeDocumentOpensAndSearchesQuickly(): Unit = runBlocking {
        val f = samplePdf("grande.pdf", 600)
        val t0 = System.currentTimeMillis()
        val e = PdfEngine.open(f)
        val n = e.pageGeoms().size
        val openMs = System.currentTimeMillis() - t0
        assertEquals(600, n)
        assertTrue("abrir 600 páginas levou $openMs ms", openMs < 15_000)
        // renderiza várias páginas espalhadas (exercita o cache LRU)
        for (p in listOf(0, 1, 100, 299, 599, 0, 450, 12, 13, 14, 15, 16, 17, 18, 19, 20)) {
            val bmp = e.render(p, 800)
            assertTrue(bmp.width == 800)
        }
        var hits = 0
        for (p in 0 until n) hits += e.search(p, "Lorem").size
        assertEquals(600, hits)
        e.addMarkup(599, MarkupKind.HIGHLIGHT, e.textQuads(599, PtF(70f, 115f), PtF(400f, 125f)), 0xFFFFEB3B)
        e.saveWork()
        e.close()
        val again = PdfEngine.open(f)
        assertEquals(1, again.annotations(599).size)
        again.close()
    }
}
