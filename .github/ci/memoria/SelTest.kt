package com.johankrs.pdfg.pdf

import com.artifex.mupdf.fitz.PDFAnnotation
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.math.abs

/**
 * Seleção por área e redimensionar texto (0.7.1), no motor de verdade:
 * o retângulo pega só o que toca, vários itens andam juntos (marcações ficam),
 * apagam juntos num passo só do desfazer, e a letra da caixa de texto acompanha o tamanho.
 */
fun main(): Unit = runBlocking {
    val f = File(memoriaDir, "sel.pdf"); amostra("a.pdf", 12).copyTo(f, overwrite = true)
    val e = PdfEngine.open(f)
    val g = e.pageGeoms()[0]
    val blue = 0xFF1E88E5
    val x = g.x0; val y = g.y0
    // Linha de texto marcada, uma seta, um retângulo, um número e um traço de caneta longe.
    val quads = e.textQuads(0, PtF(x + 40f, y + 60f), PtF(x + g.w - 40f, y + 140f))
    check(quads.isNotEmpty()) { "sem texto na amostra" }
    e.addMarkup(0, MarkupKind.HIGHLIGHT, quads, 0xFFFFD60A)
    e.addShape(0, ShapeKind.ARROW, PtF(x + 60f, y + 300f), PtF(x + 200f, y + 300f), blue, 3f, ArrowStyle.FILLED)
    e.addShape(0, ShapeKind.RECT, PtF(x + 220f, y + 280f), PtF(x + 320f, y + 340f), blue, 2f, style = ShapeStyle.OUTLINE)
    e.addNumber(0, PtF(x + 360f, y + 310f), 1, "1", blue, 12f)
    e.addInk(0, listOf(PtF(x + 60f, y + 600f), PtF(x + 160f, y + 640f)), blue, 2f)
    val n0 = e.annotations(0).size
    check(n0 == 6) { "n0=$n0" }

    // Um retângulo vazio dentro do retângulo desenhado (sem tocar a borda): nada.
    check(e.selectArea(0, RectF(x + 240f, y + 295f, x + 300f, y + 325f)) == null) { "pegou o vazio" }
    // Só a ponta da seta: seleção normal (um item, com pontas).
    val one = e.selectArea(0, RectF(x + 190f, y + 290f, x + 210f, y + 310f))
    check(one != null && one.members.isEmpty() && one.mode == EditMode.ENDS) { "um item: $one" }
    // Só o número: o círculo e o número juntos, seleção normal.
    val num = e.selectArea(0, RectF(x + 355f, y + 305f, x + 365f, y + 315f))
    check(num != null && num.members.isEmpty()) { "número: $num" }
    // Seta + retângulo + número + marca-texto (o traço de caneta fica de fora).
    val area = RectF(x + 20f, y + 40f, x + 400f, y + 360f)
    val multi = e.selectArea(0, area)
    check(multi != null && multi.members.size == 5 && multi.mode == EditMode.MOVE) { "multi: ${multi?.members}" }
    check(e.renderSelection(0, multi.index, 2f, multi.members) != null)

    val before = e.annotations(0).associate { it.index to it.bounds }
    e.moveAnnotation(0, multi.index, 30f, 50f, multi.members)
    val after = e.annotations(0).associate { it.index to it.bounds }
    for (idx in before.keys) {
        val t = e.annotations(0).first { it.index == idx }.type
        val dx = after[idx]!!.x0 - before[idx]!!.x0
        val dy = after[idx]!!.y0 - before[idx]!!.y0
        val moves = idx in multi.members && t != PDFAnnotation.TYPE_HIGHLIGHT
        if (moves) check(abs(dx - 30f) < 1.5f && abs(dy - 50f) < 1.5f) { "não andou: $idx tipo $t ($dx,$dy)" }
        else check(abs(dx) < 0.01f && abs(dy) < 0.01f) { "andou sem querer: $idx tipo $t" }
    }
    // Continua selecionado no lugar novo.
    val again = e.selectionInfo(0, multi.index, multi.members)
    check(again != null && again.members == multi.members)

    // Apaga os cinco de uma vez; desfazer traz todos de volta num passo.
    e.deleteAnnotation(0, multi.index, multi.members)
    check(e.annotations(0).size == 1) { "sobrou ${e.annotations(0).size}" }
    e.undo()
    check(e.annotations(0).size == 6) { "desfazer trouxe ${e.annotations(0).size}" }

    // Texto: o canto aumenta a caixa e a letra junto.
    e.addText(0, RectF(x + 60f, y + 420f, x + 260f, y + 460f), "Art. 165 CTB", 12f, blue, true, false)
    val tIdx = e.annotations(0).last().index
    val t = e.selectionInfo(0, tIdx)!!
    check(t.look?.kind == LookKind.TEXT) { "look=${t.look}" }
    val b = t.bounds
    e.resizeAnnotation(0, tIdx, b, RectF(b.x0, b.y0, b.x0 + (b.x1 - b.x0) * 2f, b.y0 + (b.y1 - b.y0) * 2f))
    val saved = e.saveWork(); e.close()
    val doc = com.artifex.mupdf.fitz.Document.openDocument(saved.absolutePath) as com.artifex.mupdf.fitz.PDFDocument
    val a = (doc.loadPage(0) as com.artifex.mupdf.fitz.PDFPage).annotations.last()
    val da = a.defaultAppearance
    check(abs(da.size - 24f) < 0.5f) { "letra ${da.size}" }
    val font = a.getObject().get("AP").get("N").get("Resources").get("Font").get("Helv").get("BaseFont").asName()
    check(font == "Helvetica-Bold") { "fonte $font" }
    doc.destroy()
    println("OK seleção por área e texto")
}
