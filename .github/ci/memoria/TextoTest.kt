package com.johankrs.pdfg.pdf

import com.artifex.mupdf.fitz.PDFAnnotation
import kotlinx.coroutines.runBlocking
import java.io.File

/**
 * Caixa de texto (0.7.3): cada caixa tem a sua fonte (negrito de uma não passa para as
 * outras), acentos "separados" viram a letra acentuada e puxar o lado muda a largura
 * com o texto quebrando de novo, sem mudar o tamanho da letra.
 */
fun main(): Unit = runBlocking {
    val f = File(memoriaDir, "texto.pdf"); amostra("a.pdf", 2).copyTo(f, overwrite = true)
    val e = PdfEngine.open(f)
    val blue = 0xFF1E88E5
    val frase = "Infração gravíssima: condução de veículo sem habilitação"
    e.addText(0, RectF(40f, 40f, 520f, 70f), frase, 14f, blue, bold = false, italic = false)
    e.addText(0, RectF(40f, 90f, 520f, 120f), "Infração é grave", 14f, blue, bold = true, italic = false)
    e.addText(0, RectF(40f, 140f, 520f, 170f), frase, 14f, blue, bold = false, italic = true)
    val texts = e.annotations(0).filter { it.type == PDFAnnotation.TYPE_FREE_TEXT }.map { it.index }
    check(texts.size == 3)
    val fonts = texts.map { e.freeTextFont(0, it) }
    check(fonts == listOf("Helvetica", "Helvetica-Bold", "Helvetica-Oblique")) { "fontes misturadas: $fonts" }

    // Mover a negrito não muda as outras.
    e.moveAnnotation(0, texts[1], 0f, 10f)
    check(texts.map { e.freeTextFont(0, it) } == fonts) { "mover trocou fontes: ${texts.map { e.freeTextFont(0, it) }}" }

    // Largura: estreita quebra em linhas (letra igual, caixa mais alta); larga volta a uma linha.
    val b0 = e.selectionInfo(0, texts[0])!!.bounds
    e.reflowText(0, texts[0], b0.x0, b0.x0 + 150f)
    val b1 = e.selectionInfo(0, texts[0])!!.bounds
    check(b1.x1 - b1.x0 in 145f..155f) { "largura $b1" }
    check(b1.y1 - b1.y0 > (b0.y1 - b0.y0) * 1.8f) { "não ficou mais alta: $b0 -> $b1" }
    e.reflowText(0, texts[0], b1.x0, b1.x0 + 480f)
    val b2 = e.selectionInfo(0, texts[0])!!.bounds
    check(b2.y1 - b2.y0 < (b1.y1 - b1.y0) / 1.8f) { "não voltou a uma linha: $b2" }
    // Negrito também quebra com a largura certa e continua negrito.
    val bb = e.selectionInfo(0, texts[1])!!.bounds
    e.reflowText(0, texts[1], bb.x0, bb.x0 + 60f)
    check(e.freeTextFont(0, texts[1]) == "Helvetica-Bold")

    val saved = e.saveWork(); e.close()
    val doc = com.artifex.mupdf.fitz.Document.openDocument(saved.absolutePath)
    val annots = (doc.loadPage(0) as com.artifex.mupdf.fitz.PDFPage).annotations.orEmpty()
        .filter { it.type == PDFAnnotation.TYPE_FREE_TEXT }
    check(annots[1].contents.replace("\n", " ") == "Infração é grave") { "NFC: '${annots[1].contents}'" }
    check(annots[0].contents == frase) { "texto da largura larga: '${annots[0].contents}'" }
    check(annots[0].getObject().get("PdfgText").asString() == frase)
    check(annots[1].contents.contains('\n')) { "negrito estreito sem quebra: '${annots[1].contents}'" }
    check(annots[0].defaultAppearance.size == 14f) { "a letra mudou: ${annots[0].defaultAppearance.size}" }
    println("OK caixa de texto: fontes $fonts, quebra '${annots[1].contents.replace("\n", "|")}'")
    doc.destroy()
}
