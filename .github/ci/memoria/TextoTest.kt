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
    acentosEtamanho()
}

/** Altura (pixels) do desenho entre as alturas [y0] e [y1] da página, a [s] pixels por ponto. */
private fun alturaDaTinta(pix: com.artifex.mupdf.fitz.Pixmap, s: Float, y0: Float, y1: Float): Int {
    val w = pix.width; val n = pix.numberOfComponents; val px = pix.samples
    var first = -1; var last = -1
    for (y in (y0 * s).toInt() until minOf((y1 * s).toInt(), pix.height)) {
        var dark = false
        for (x in 0 until w) {
            val o = (y * w + x) * n
            if ((px[o].toInt() and 255) + (px[o + 1].toInt() and 255) + (px[o + 2].toInt() and 255) < 300) { dark = true; break }
        }
        if (dark) { if (first < 0) first = y; last = y }
    }
    return if (first < 0) 0 else last - first
}

/**
 * Acento das maiúsculas não pode ser cortado no topo da caixa (o MuPDF põe a 1ª linha a
 * 0,8 da letra abaixo do topo e corta o resto) e o –/+ muda a letra: numa linha só a caixa
 * acompanha; texto quebrado mantém a largura e quebra de novo.
 */
private fun acentosEtamanho(): Unit = runBlocking {
    val f = File(memoriaDir, "acentos.pdf"); amostra("b.pdf", 1).copyTo(f, overwrite = true)
    val e = PdfEngine.open(f)
    // Página em branco: só o texto de teste tem tinta.
    e.insertBlankPage(0)
    val P = 1
    val black = 0xFF000000
    e.addText(P, RectF(60f, 260f, 500f, 320f), "AEIOUC", 40f, black, bold = false, italic = false)
    e.addText(P, RectF(60f, 360f, 500f, 420f), "ÃÉÎÕÜÇ", 40f, black, bold = true, italic = false)
    e.addText(P, RectF(60f, 460f, 500f, 520f), "ação", 40f, black, bold = false, italic = true)
    e.addText(P, RectF(60f, 560f, 500f, 620f), "acao", 40f, black, bold = false, italic = true)
    val saved = e.saveWork()
    val doc = com.artifex.mupdf.fitz.Document.openDocument(saved.absolutePath)
    val s = 2f
    val pix = doc.loadPage(P).toPixmap(com.artifex.mupdf.fitz.Matrix(s), com.artifex.mupdf.fitz.ColorSpace.DeviceRGB, false, true)
    val hPlain = alturaDaTinta(pix, s, 240f, 340f)
    val hAcc = alturaDaTinta(pix, s, 340f, 440f)
    val hLow = alturaDaTinta(pix, s, 440f, 540f)
    val hLowPlain = alturaDaTinta(pix, s, 540f, 640f)
    pix.destroy(); doc.destroy()
    // Inteiro: ~0,93 acima da linha + cedilha ~0,22 abaixo = ~1,15 da letra (92 px); cortado dava 80.
    check(hAcc >= 86) { "acento de maiúscula cortado: $hAcc px (sem acento $hPlain px)" }
    check(hLow > hLowPlain + 20) { "acento de minúscula sumiu: $hLow px contra $hLowPlain px" }

    val idx = e.annotations(P).filter { it.type == PDFAnnotation.TYPE_FREE_TEXT }.map { it.index }
    // Uma linha: a letra cresce e a caixa alarga junto, continua numa linha.
    val b0 = e.selectionInfo(P, idx[0])!!.bounds
    e.stepTextSize(P, idx[0], 4f, 6f, 120f)
    val b1 = e.selectionInfo(P, idx[0])!!.bounds
    check(b1.x1 - b1.x0 > (b0.x1 - b0.x0) * 1.05f) { "a caixa não alargou: $b0 -> $b1" }
    check(e.selectionInfo(P, idx[0])!!.look!!.textSize == 44f) { "letra: ${e.selectionInfo(P, idx[0])!!.look!!.textSize}" }
    // Texto quebrado: a largura fica e a letra maior quebra em mais linhas.
    e.addText(P, RectF(40f, 680f, 520f, 700f), "Infração gravíssima: condução de veículo sem habilitação", 12f, black, bold = false, italic = false)
    val t = e.annotations(P).last().index
    val tb = e.selectionInfo(P, t)!!.bounds
    e.reflowText(P, t, tb.x0, tb.x0 + 160f)
    val n0 = e.selectionInfo(P, t)!!.bounds
    e.stepTextSize(P, t, 4f, 6f, 120f)
    val n1 = e.selectionInfo(P, t)!!.bounds
    check(kotlin.math.abs((n1.x1 - n1.x0) - (n0.x1 - n0.x0)) < 1f) { "a largura mudou: $n0 -> $n1" }
    check(n1.y1 - n1.y0 > (n0.y1 - n0.y0) * 1.2f) { "não quebrou em mais linhas: $n0 -> $n1" }
    e.stepTextSize(P, t, -100f, 6f, 120f)
    check(e.selectionInfo(P, t)!!.look!!.textSize == 6f) { "limite mínimo" }
    e.undo()
    check(e.selectionInfo(P, t)!!.look!!.textSize == 16f) { "desfazer o tamanho" }
    e.close()
    println("OK acentos (maiúscula $hAcc px, sem acento $hPlain px; minúscula $hLow px, sem $hLowPlain px) e –/+ da letra")
}
