package com.johankrs.pdfg

import android.content.Intent
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.Rect
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.data.RecentDoc
import com.johankrs.pdfg.pdf.MarkupKind
import com.johankrs.pdfg.pdf.PdfEngine
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.pdf.RectF
import com.johankrs.pdfg.pdf.ShapeKind
import kotlinx.coroutines.runBlocking
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Tira capturas de tela do app no emulador (tablet deitado, tablet em pé e
 * celular; tema escuro e claro), para revisar o visual sem o tablet na mão.
 * O CI publica as imagens num rascunho de release.
 *
 * Nunca reprova a bateria de testes: se algo da navegação falhar, só falta
 * aquela captura.
 */
@RunWith(AndroidJUnit4::class)
class ScreenshotTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val ctx = inst.targetContext
    private val device = UiDevice.getInstance(inst)

    private data class Screen(val name: String, val w: Int, val h: Int, val dpi: Int)

    private val screens = listOf(
        Screen("tablet-deitado", 2560, 1600, 320),
        Screen("tablet-em-pe", 1600, 2560, 320),
        Screen("celular", 1080, 2400, 420),
    )

    @Test
    fun captureScreens() {
        shell("rm -rf $OUT")
        shell("mkdir -p $OUT")
        val before = AppStore.data.value
        var pdfUri: String? = null
        try {
            val pdf = samplePdf()
            pdfUri = Uri.fromFile(pdf).toString()
            seedLibrary(pdfUri)
            device.wakeUp()
            shell("wm dismiss-keyguard")
            for (theme in listOf("dark", "light")) {
                AppStore.updateSettings { it.copy(themeMode = theme) }
                for (s in screens) {
                    runCatching { capture(s, theme, pdf) }
                        .onFailure { Log.e(TAG, "Falha nas capturas de ${s.name} ($theme)", it) }
                }
            }
        } catch (t: Throwable) {
            Log.e(TAG, "Capturas não geradas", t)
        } finally {
            runCatching { device.pressHome() }
            shell("wm size reset")
            shell("wm density reset")
            // Devolve os dados do app como estavam (os outros testes não veem as amostras).
            AppStore.update { d ->
                d.copy(
                    recents = before.recents,
                    bookmarks = if (pdfUri != null) d.bookmarks - pdfUri else d.bookmarks,
                    settings = d.settings.copy(themeMode = before.settings.themeMode),
                )
            }
        }
    }

    private fun capture(s: Screen, theme: String, pdf: File) {
        shell("wm size ${s.w}x${s.h}")
        shell("wm density ${s.dpi}")
        SystemClock.sleep(1500)
        val tag = "${s.name}-${if (theme == "dark") "escuro" else "claro"}"

        // 1) Leitor com o PDF aberto
        val view = Intent(Intent.ACTION_VIEW, Uri.fromFile(pdf))
            .setClass(ctx, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        ctx.startActivity(view)
        device.wait(Until.hasObject(By.desc("Página 1")), 20_000)
        SystemClock.sleep(2500)
        shot("$tag-1-leitor")

        // 2) Busca aberta, com resultados
        device.findObject(By.desc("Procurar"))?.click()
        SystemClock.sleep(1000)
        device.findObject(By.clazz("android.widget.EditText"))?.let { field ->
            field.click()
            field.text = "tacógrafo"
            SystemClock.sleep(300)
            device.pressEnter()
        }
        SystemClock.sleep(3000)
        // Esconde o teclado virtual, se apareceu (o "voltar" com o teclado fechado fecharia a busca).
        if (shell("dumpsys input_method").contains("mInputShown=true")) {
            device.pressBack()
            SystemClock.sleep(800)
        }
        shot("$tag-2-busca")

        // 3) Biblioteca (fecha a busca e o documento; a miniatura é gravada ao fechar)
        repeat(3) {
            if (device.findObject(By.text("Abrir PDF")) == null) {
                device.pressBack()
                SystemClock.sleep(1200)
            }
        }
        device.wait(Until.hasObject(By.text("Abrir PDF")), 10_000)
        SystemClock.sleep(3000)
        shot("$tag-3-biblioteca")

        // 4) Ajustes
        device.findObject(By.text("Ajustes"))?.click()
        SystemClock.sleep(2000)
        shot("$tag-4-ajustes")
        device.pressBack()
        SystemClock.sleep(800)
    }

    private fun shot(name: String) {
        shell("screencap -p $OUT/$name.png")
    }

    private fun shell(cmd: String): String = runCatching {
        val pfd = inst.uiAutomation.executeShellCommand(cmd)
        ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }.getOrDefault("")

    /** Biblioteca com cara de uso real: outros PDFs de estudo da PRF e marcadores. */
    private fun seedLibrary(pdfUri: String) {
        val day = 24L * 3600 * 1000
        val now = System.currentTimeMillis()
        val others = listOf(
            RecentDoc("content://exemplo/contran", "Resoluções do CONTRAN (compilado).pdf", now - day, 787, 2318),
            RecentDoc("content://exemplo/motorista", "Lei do Motorista comentada.pdf", now - 3 * day, 95, 96),
            RecentDoc("content://exemplo/cargas", "Fiscalização de cargas.pdf", now - 5 * day, 180, 312),
            RecentDoc("content://exemplo/penal", "Direito Penal para PRF.pdf", now - 7 * day, 360, 880),
            RecentDoc("content://exemplo/edital", "Edital PRF.pdf", now - 14 * day, 4, 64),
        )
        AppStore.update { d -> d.copy(recents = others) }
        listOf(1 to "Tacógrafo · art. 105", 3 to "Excesso de peso", 5 to "Transbordo da carga", 7 to "Tempo de direção", 9 to "Produtos perigosos")
            .forEach { (page, label) ->
                AppStore.toggleBookmark(pdfUri, page)
                AppStore.renameBookmark(pdfUri, page, label)
            }
    }

    /** PDF de exemplo com conteúdo de estudo da PRF e algumas anotações. */
    private fun samplePdf(): File {
        val dir = File(ctx.filesDir, "amostras").apply { mkdirs() }
        val f = File(dir, "CTB Anotado para a PRF.pdf")
        f.delete()
        val doc = PDFDocument()
        fun font(base: String) = doc.newDictionary().apply {
            put("Type", doc.newName("Font"))
            put("Subtype", doc.newName("Type1"))
            put("BaseFont", doc.newName(base))
            put("Encoding", doc.newName("WinAnsiEncoding"))
        }
        val fonts = doc.newDictionary().apply {
            put("F1", font("Times-Roman"))
            put("F2", font("Helvetica-Bold"))
        }
        val res = doc.newDictionary().apply { put("Font", fonts) }
        SECTIONS.forEachIndexed { i, (title, body) ->
            val sb = StringBuilder()
            sb.append("BT /F2 9 Tf 72 780 Td (${esc("CAPÍTULO ${9 + i / 2} · FISCALIZAÇÃO DE CARGAS")}) Tj ET\n")
            sb.append("BT /F2 22 Tf 72 748 Td (${esc(title)}) Tj ET\n")
            var y = 712
            body.forEach { para ->
                wrap(para, 86).forEach { line ->
                    sb.append("BT /F1 11.5 Tf 72 $y Td (${esc(line)}) Tj ET\n")
                    y -= 17
                }
                y -= 10
            }
            sb.append("BT /F1 9 Tf 290 40 Td (${i + 1}) Tj ET\n")
            val content = Buffer()
            content.writeBytes(sb.toString().toByteArray(Charsets.ISO_8859_1))
            val page = doc.addPage(Rect(0f, 0f, 595f, 842f), 0, res, content)
            doc.insertPage(doc.countPages(), page)
        }
        doc.save(f.absolutePath, "")
        doc.destroy()

        // Anotações de estudo, feitas pelo próprio motor do app.
        runBlocking {
            val e = PdfEngine.open(f)
            try {
                e.search(0, "tacógrafo").firstOrNull()?.let { e.addMarkup(0, MarkupKind.HIGHLIGHT, it, 0xFFFFD60A) }
                e.search(0, "jornada do condutor").firstOrNull()?.let { e.addMarkup(0, MarkupKind.UNDERLINE, it, 0xFFE53935) }
                e.search(0, "quatro mil, quinhentos e trinta e seis").firstOrNull()?.let { e.addMarkup(0, MarkupKind.HIGHLIGHT, it, 0xFF5BE08A) }
                e.search(0, "Vale para qualquer caminhão").firstOrNull()?.let { e.addMarkup(0, MarkupKind.STRIKE, it, 0xFF212121) }
                // Moldura no art. 105 (posições tiradas do próprio texto da página).
                val top = e.search(0, "Art. 105").firstOrNull()?.firstOrNull()
                val bottom = e.search(0, "velocidade e tempo.").lastOrNull()?.lastOrNull()
                if (top != null && bottom != null) {
                    e.addShape(0, ShapeKind.RECT, PtF(62f, top.uly - 8f), PtF(533f, bottom.lly + 8f), 0xFFFF5A1F, 2f)
                }
                val end = e.search(0, "regularização").lastOrNull()?.lastOrNull()
                val y = (end?.lly ?: 420f) + 34f
                e.addText(0, RectF(72f, y, 330f, y + 28f), "PBT acima de 4.536 kg = tacógrafo!", 13f, 0xFF212121, true, false)
                e.addShape(0, ShapeKind.ARROW, PtF(340f, y + 14f), PtF(430f, y - 18f), 0xFF212121, 2f)
                e.addInk(0, List(40) { k -> PtF(380f + k * 3f, y + 50f + 6f * kotlin.math.sin(k / 3f)) }, 0xFF1E88E5, 2f)
                e.saveWork()
            } finally {
                e.close()
            }
        }
        return f
    }

    private fun esc(s: String) = s.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")

    private fun wrap(text: String, width: Int): List<String> {
        val out = mutableListOf<String>()
        var line = ""
        text.split(' ').forEach { w ->
            if (line.isNotEmpty() && line.length + 1 + w.length > width) { out += line; line = w }
            else line = if (line.isEmpty()) w else "$line $w"
        }
        if (line.isNotEmpty()) out += line
        return out
    }

    companion object {
        private const val TAG = "pedefe-capturas"
        private const val OUT = "/data/local/tmp/pedefe-capturas"

        /** Texto de estudo (resumo próprio, no estilo de material para a PRF). */
        private val SECTIONS: List<Pair<String, List<String>>> = List(12) { i ->
            when (i % 6) {
                0 -> "Tacógrafo na abordagem" to listOf(
                    "O tacógrafo, chamado no CTB de registrador instantâneo inalterável de velocidade e tempo, é a principal " +
                        "prova para conferir a velocidade e a jornada do condutor de veículo de carga.",
                    "Art. 105. São equipamentos obrigatórios dos veículos, entre outros a serem estabelecidos pelo CONTRAN: " +
                        "(...) II - para os veículos de transporte e de condução escolar, os de transporte de passageiros com mais " +
                        "de dez lugares e os de carga com peso bruto total superior a quatro mil, quinhentos e trinta e seis " +
                        "quilogramas, equipamento registrador instantâneo inalterável de velocidade e tempo.",
                    "Vale para qualquer caminhão. Na abordagem, o policial verifica se o equipamento está presente, funcionando " +
                        "e com a verificação do Inmetro em dia, e analisa o registro das últimas 24 horas para checar excesso de " +
                        "velocidade e o respeito ao tempo de direção do art. 67-C.",
                    "Se o equipamento obrigatório estiver ausente, ineficiente ou inoperante, a conduta se enquadra no art. 230, " +
                        "IX, com retenção do veículo para regularização.",
                )
                1 -> "Excesso de peso" to listOf(
                    "A pesagem confere o peso bruto total e o peso por eixo. A tolerância é definida pelo CONTRAN e o excesso " +
                        "gera multa proporcional ao peso excedente, além da retenção até o transbordo.",
                    "O policial confere a nota fiscal e o manifesto da carga, e compara com a capacidade indicada no CRLV.",
                )
                2 -> "Transbordo da carga" to listOf(
                    "Quando o excesso de peso passa da tolerância, o veículo só segue viagem depois do remanejamento ou " +
                        "transbordo da carga excedente, por conta do transportador.",
                    "A liberação fica registrada no auto de infração e o veículo é pesado de novo.",
                )
                3 -> "Tempo de direção" to listOf(
                    "O motorista profissional não pode dirigir por mais de cinco horas e meia ininterruptas. Deve descansar " +
                        "30 minutos a cada seis horas na condução de veículo de carga.",
                    "O descanso pode ser fracionado, e o tempo de direção é conferido no tacógrafo e no diário de bordo.",
                )
                4 -> "Produtos perigosos" to listOf(
                    "O transporte de produtos perigosos exige rótulos de risco, painéis de segurança, ficha de emergência e " +
                        "condutor com curso específico (MOPP).",
                    "Na abordagem, a guarnição mantém distância segura e confere a documentação antes de qualquer outra ação.",
                )
                else -> "Questões comentadas" to listOf(
                    "Questão 12: o tacógrafo é obrigatório para veículo de carga com PBT acima de 4.536 kg. Certo.",
                    "Questão 13: a ausência de tacógrafo gera apenas advertência por escrito. Errado: é infração grave com retenção.",
                )
            }
        }
    }
}
