package com.johankrs.pdfg.pdf

import com.artifex.mupdf.fitz.Document
import com.artifex.mupdf.fitz.PDFPage
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Regressão do erro nativo do 0.6.0 (listas de números com uma referência a menos no MuPDF):
 * formas com cor de preenchimento, tracejado e seta grossa, desfazer e editar de novo,
 * com o coletor de lixo rodando entre os passos. Com o erro, o AddressSanitizer acusa.
 */
fun main(): Unit = runBlocking {
    val f = File(memoriaDir, "reg.pdf"); amostra("a.pdf", 12).copyTo(f, overwrite = true)
    val e = PdfEngine.open(f)
    fun gc() = repeat(3) { Runtime.getRuntime().gc(); System.runFinalization() }
    val blue = 0xFF1E88E5
    for (r in 0 until 5) {
        val y = 60f + r * 120f
        e.addShape(0, ShapeKind.RECT, PtF(50f, y), PtF(150f, y + 40f), blue, 2f, style = ShapeStyle.DASHED)
        e.addShape(0, ShapeKind.CIRCLE, PtF(170f, y), PtF(230f, y + 40f), blue, 2f, style = ShapeStyle.FILLED)
        e.addShape(0, ShapeKind.ARROW, PtF(250f, y + 20f), PtF(380f, y + 20f), blue, 3f, arrow = ArrowStyle.FAT)
        e.addNumber(0, PtF(420f, y + 20f), r + 1, "${r + 1}", blue, 12f)
        gc(); e.undo(); gc()
        e.addInk(0, listOf(PtF(450f, y), PtF(520f, y + 40f)), blue, 2f)
        gc()
    }
    val saved = e.saveWork(); e.close(); gc()
    val doc = Document.openDocument(saved.absolutePath)
    val page = doc.loadPage(0) as PDFPage
    val annots = page.annotations.orEmpty()
    check(annots.size == 20) { "annots=${annots.size}" }
    val c = floatArrayOf(0x1E / 255f, 0x88 / 255f, 0xE5 / 255f)
    var nIc = 0; var nD = 0; var nE = 0
    for (a in annots) {
        val o = a.getObject()
        val ic = o.get("IC")
        if (!ic.isNull) { nIc++; for (k in 0 until 3) check(kotlin.math.abs(c[k] - ic.get(k).asFloat()) < 0.01f) }
        val dash = o.get("BS").get("D")
        if (!dash.isNull) { nD++; check(kotlin.math.abs(dash.get(0).asFloat() - 6f) < 0.01f && kotlin.math.abs(dash.get(1).asFloat() - 4f) < 0.01f) }
        val ends = o.get("PdfgArrow")
        if (!ends.isNull) { nE++; check(kotlin.math.abs(ends.get(2).asFloat() - 380f) < 0.5f) }
    }
    println("OK annots=${annots.size} ic=$nIc dash=$nD ends=$nE")
    doc.destroy()
}
