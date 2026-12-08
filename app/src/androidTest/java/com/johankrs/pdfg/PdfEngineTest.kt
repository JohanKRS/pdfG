package com.johankrs.pdfg

import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.Rect
import com.johankrs.pdfg.pdf.MarkupKind
import com.johankrs.pdfg.pdf.PdfEngine
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.pdf.RectF
import com.johankrs.pdfg.pdf.ShapeKind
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
