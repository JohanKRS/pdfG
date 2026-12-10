package com.johankrs.pdfg.pdf

import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.math.max
import kotlin.math.min
import kotlin.random.Random

/**
 * Uso: DriverKt <semente> <rodadas>.
 * Estresse do PdfEngine com o MuPDF compilado com AddressSanitizer: as mesmas
 * chamadas do app, na mesma thread única, com o coletor de lixo rodando os
 * finalizadores do MuPDF em paralelo (como o FinalizerDaemon do Android).
 */
fun main(args: Array<String>): Unit = runBlocking {
    val seed = args.getOrNull(0)?.toInt() ?: 1
    val rounds = args.getOrNull(1)?.toInt() ?: 20
    val rnd = Random(seed)
    val log = File(memoriaDir, "ops-$seed.log").printWriter()
    fun op(s: String) { log.println(s); log.flush() }

    val stopFlag = java.util.concurrent.atomic.AtomicBoolean(false)
    val gc = Thread {
        var junk = ArrayList<Any>()
        while (!stopFlag.get()) {
            repeat(2000) { junk.add(ByteArray(64)) }
            if (junk.size > 100_000) junk = ArrayList()
            System.gc(); System.runFinalization()
            Thread.sleep(2)
        }
    }.apply { isDaemon = true; name = "gc-pressure"; start() }

    val colors = listOf(0xFFFFD60AL, 0xFF5BE08AL, 0xFF6CB8FFL, 0xFFFF9A6BL, 0xFFFF5A1FL, 0xFF131A15L)
    for (round in 0 until rounds) {
        val src = if (rnd.nextBoolean()) amostra("a.pdf", 12) else amostra("b.pdf", 60)
        val work = File(memoriaDir, "work-$seed.pdf")
        src.copyTo(work, overwrite = true)
        op("round $round open $src")
        val e = PdfEngine.open(work)
        var geoms = e.pageGeoms()
        val steps = 40 + rnd.nextInt(80)
        for (s in 0 until steps) {
            val i = rnd.nextInt(geoms.size)
            val g = geoms[i]
            fun pt() = PtF(g.x0 + rnd.nextFloat() * g.w, g.y0 + rnd.nextFloat() * g.h)
            val c = colors[rnd.nextInt(colors.size)]
            val k = rnd.nextInt(27)
            op("  step $s page $i op $k")
            try {
                when (k) {
                    0, 1 -> e.render(i, listOf(240, 800, 1600)[rnd.nextInt(3)])
                    2 -> { val q = e.textQuads(i, pt(), pt()); if (q.isNotEmpty()) e.addMarkup(i, MarkupKind.values()[rnd.nextInt(4)], q, c) }
                    3 -> e.addInk(i, List(2 + rnd.nextInt(40)) { pt() }, c, 1f + rnd.nextInt(8), if (rnd.nextBoolean()) 1f else 0.4f)
                    4 -> e.addShape(i, ShapeKind.ARROW, pt(), pt(), c, 1f + rnd.nextInt(6), ArrowStyle.values()[rnd.nextInt(ArrowStyle.values().size)])
                    5 -> e.addShape(i, if (rnd.nextBoolean()) ShapeKind.RECT else ShapeKind.CIRCLE, pt(), pt(), c, 1f + rnd.nextInt(6), style = ShapeStyle.values()[rnd.nextInt(3)])
                    6 -> e.addPathArrow(i, List(5 + rnd.nextInt(60)) { pt() }, c, 2f + rnd.nextInt(4))
                    7 -> { val n = e.maxNumber(i) + 1; e.addNumber(i, pt(), n, if (rnd.nextBoolean()) n.toString() else "A", c, 8f + rnd.nextInt(10)) }
                    8 -> { val p = pt(); e.addText(i, RectF(p.x, p.y, p.x + 150f, p.y + 40f), "Texto de teste ${rnd.nextInt()}\nlinha 2", 10f + rnd.nextInt(14), c, rnd.nextBoolean(), rnd.nextBoolean()) }
                    9, 10 -> {
                        val sel = e.hitTest(i, pt(), 12f) ?: e.annotations(i).randomOrNull(rnd)?.let { e.selectionInfo(i, it.index) }
                        if (sel != null) {
                            e.renderSelection(i, sel.index, 2f + rnd.nextFloat() * 3f)
                            when (rnd.nextInt(3)) {
                                0 -> e.moveAnnotation(i, sel.index, rnd.nextFloat() * 60 - 30, rnd.nextFloat() * 60 - 30)
                                1 -> { val b = sel.bounds; e.resizeAnnotation(i, sel.index, b, RectF(b.x0, b.y0, b.x1 + 20f, b.y1 + 15f)) }
                                // (caixa de texto: largura nova; nos outros tipos não faz nada)
                                else -> sel.ends?.let { (a, b) -> e.setLineEnds(i, sel.index, a, PtF(b.x + 10f, b.y - 10f)) }
                            }
                            e.selectionInfo(i, sel.index)
                            if (rnd.nextInt(3) == 0) e.reflowText(i, sel.index, sel.bounds.x0, sel.bounds.x0 + 30f + rnd.nextFloat() * 300f)
                            if (rnd.nextInt(3) == 0) e.stepTextSize(i, sel.index, if (rnd.nextBoolean()) 2f else -2f, 6f, 120f)
                        }
                    }
                    11 -> e.annotations(i).randomOrNull(rnd)?.let { e.deleteAnnotation(i, it.index) }
                    12 -> e.search(i, listOf("infracao", "veiculo", "Art", "zzz")[rnd.nextInt(4)])
                    13 -> e.searchWithSnippets(i, listOf("infracao", "condutor", "transito")[rnd.nextInt(3)])
                    14, 15 -> if (e.canUndo()) { e.undo(); geoms = e.pageGeoms() }
                    16 -> if (e.canRedo()) { e.redo(); geoms = e.pageGeoms() }
                    17, 18 -> e.saveWork()
                    19 -> if (rnd.nextInt(4) == 0) { e.insertBlankPage(i); geoms = e.pageGeoms() }
                    20 -> e.trimMemory()
                    21 -> e.annotations(i).forEach { e.freeTextFont(i, it.index) }
                    22 -> geoms = e.pageGeoms()
                    23 -> { e.hitTest(i, pt(), 6f); e.hitTest(i, pt(), 16f) }
                    24 -> e.render(i, 240)
                    25 -> e.annotations(i)
                    26 -> {
                        // Seleção por área: mover juntos, desenhar a prévia ou apagar juntos.
                        val a = pt(); val b = pt()
                        val sel = e.selectArea(i, RectF(min(a.x, b.x), min(a.y, b.y), max(a.x, b.x), max(a.y, b.y)))
                        if (sel != null) {
                            e.renderSelection(i, sel.index, 2f, sel.members)
                            when (rnd.nextInt(3)) {
                                0 -> e.deleteAnnotation(i, sel.index, sel.members)
                                else -> e.moveAnnotation(i, sel.index, rnd.nextFloat() * 60 - 30, rnd.nextFloat() * 60 - 30, sel.members)
                            }
                            e.selectionInfo(i, sel.index, sel.members)
                        }
                    }
                }
            } catch (t: Throwable) {
                op("    erro: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        if (rnd.nextBoolean()) { op("  save before close"); e.saveWork() }
        op("  close")
        e.close()
    }
    stopFlag.set(true)
    gc.join()
    op("FIM")
    log.close()
    println("OK seed=$seed")
}
