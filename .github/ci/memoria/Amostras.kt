package com.johankrs.pdfg.pdf

import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.Rect
import java.io.File

/** Pasta de trabalho do teste de memória. */
val memoriaDir: File = File(System.getenv("MEMORIA_DIR") ?: "/tmp/memoria").apply { mkdirs() }

/** PDF de estudo com [pages] páginas de texto (linhas com espaçamento de texto justificado). */
fun amostra(name: String, pages: Int): File {
    val f = File(memoriaDir, name)
    if (f.exists()) return f
    val doc = PDFDocument()
    val font = doc.newDictionary()
    font.put("Type", doc.newName("Font"))
    font.put("Subtype", doc.newName("Type1"))
    font.put("BaseFont", doc.newName("Helvetica"))
    val fonts = doc.newDictionary()
    fonts.put("F1", font)
    val res = doc.newDictionary()
    res.put("Font", fonts)
    val linha = "Art. 280. Ocorrendo infracao prevista na legislacao de transito, lavrar-se-a auto de infracao do veiculo e do condutor"
    for (i in 0 until pages) {
        val c = Buffer()
        c.writeLine("BT /F1 16 Tf 60 790 Td (Capitulo ${i + 1} - Fiscalizacao de cargas) Tj ET")
        for (k in 0 until 48) {
            val tw = (k % 5) * 0.8f
            c.writeLine("BT /F1 9 Tf $tw Tw 60 ${760 - k * 14} Td ($linha) Tj ET")
        }
        val page = doc.addPage(Rect(0f, 0f, 595f, 842f), 0, res, c)
        doc.insertPage(doc.countPages(), page)
    }
    doc.save(f.absolutePath, "")
    doc.destroy()
    return f
}
