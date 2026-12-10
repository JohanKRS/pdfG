package com.johankrs.pdfg.pdf

import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.PDFAnnotation
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.PDFPage
import com.artifex.mupdf.fitz.Rect
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Marca-texto (0.7.2): passar de novo não soma a cor e linhas vazias não ganham bolinha.
 * Página: "Linha um", uma linha só com espaço, "Linha tres ..." e uma linha comprida.
 */
fun main(): Unit = runBlocking {
    val f = File(memoriaDir, "marca.pdf")
    run {
        val doc = PDFDocument()
        val font = doc.newDictionary()
        font.put("Type", doc.newName("Font")); font.put("Subtype", doc.newName("Type1")); font.put("BaseFont", doc.newName("Helvetica"))
        val fonts = doc.newDictionary(); fonts.put("F1", font)
        val res = doc.newDictionary(); res.put("Font", fonts)
        val c = Buffer()
        c.writeLine("BT /F1 12 Tf 60 760 Td (Linha um do relatorio) Tj ET")
        c.writeLine("BT /F1 12 Tf 60 744 Td ( ) Tj ET")
        c.writeLine("BT /F1 12 Tf 60 728 Td (Linha tres do relatorio) Tj ET")
        c.writeLine("BT /F1 12 Tf 60 700 Td (Resultado gerencial apos juros e outras saidas de caixa) Tj ET")
        doc.insertPage(0, doc.addPage(Rect(0f, 0f, 595f, 842f), 0, res, c))
        doc.save(f.absolutePath, "")
        doc.destroy()
    }
    val e = PdfEngine.open(f)
    val yellow = 0xFFFFD60A
    val green = 0xFF5BE08A
    fun hl() = runBlocking { e.annotations(0).filter { it.type == PDFAnnotation.TYPE_HIGHLIGHT } }

    // Linha vazia no meio da seleção: só as duas linhas com texto.
    val three = e.textQuads(0, PtF(60f, 76f), PtF(200f, 118f))
    check(three.size == 2) { "linha vazia virou faixa: ${three.size} faixas $three" }

    // Linha comprida (y ~ 142): marca "Resultado gerencial", depois a linha toda, depois de novo.
    val y = 842f - 700f - 4f
    val part = e.textQuads(0, PtF(61f, y), PtF(170f, y))
    e.addMarkup(0, MarkupKind.HIGHLIGHT, part, yellow)
    val whole = e.textQuads(0, PtF(61f, y), PtF(400f, y))
    e.addMarkup(0, MarkupKind.HIGHLIGHT, whole, yellow)
    check(hl().size == 1) { "a mesma cor empilhou: ${hl().size} marcações" }
    val canUndoBefore = e.canUndo()
    e.addMarkup(0, MarkupKind.HIGHLIGHT, whole, yellow)
    check(hl().size == 1) { "marcar de novo empilhou" }
    check(canUndoBefore == e.canUndo())

    // Outra cor por cima: a amarela fica, a verde não cobre nada dela.
    val y1 = 842f - 760f - 4f
    e.addMarkup(0, MarkupKind.HIGHLIGHT, e.textQuads(0, PtF(61f, y1), PtF(110f, y1)), yellow)
    e.addMarkup(0, MarkupKind.HIGHLIGHT, e.textQuads(0, PtF(61f, y1), PtF(220f, y1)), green)
    val saved = e.saveWork(); e.close()
    val doc = com.artifex.mupdf.fitz.Document.openDocument(saved.absolutePath)
    val annots = (doc.loadPage(0) as PDFPage).annotations.orEmpty().filter { it.type == PDFAnnotation.TYPE_HIGHLIGHT }
    check(annots.size == 3) { "esperava 3 marcações, veio ${annots.size}" }
    val ys = annots.filter { a -> a.quadPoints.any { kotlin.math.abs(it.ul_y - annots[0].quadPoints[0].ul_y) > 50f } }
    val line1 = annots.filter { a -> a.quadPoints.all { it.ul_y < 100f } }
    check(line1.size == 2) { "linha 1: ${line1.size}" }
    val (a, b) = line1.sortedBy { it.quadPoints.minOf { q -> q.ul_x } }
    val aRight = a.quadPoints.maxOf { it.ur_x }
    val bLeft = b.quadPoints.minOf { it.ul_x }
    check(bLeft > aRight) { "a verde cobriu a amarela: $aRight >= $bLeft" }
    println("OK marca-texto sem somar (${ys.size}), faixas da linha 1: até $aRight e de $bLeft")
    doc.destroy()
}
