package com.johankrs.pdfg

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.Rect
import com.johankrs.pdfg.pdf.ArrowStyle
import com.johankrs.pdfg.pdf.MarkupKind
import com.johankrs.pdfg.pdf.PdfEngine
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.pdf.RectF
import com.johankrs.pdfg.pdf.ShapeKind
import com.johankrs.pdfg.pdf.ShapeStyle
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
