package com.johankrs.pdfg.reader

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import android.util.LruCache
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.johankrs.pdfg.PdfgApp
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.data.DocFiles
import com.johankrs.pdfg.pdf.AnnotLook
import com.johankrs.pdfg.pdf.LookKind
import com.johankrs.pdfg.pdf.AnnotShape
import com.johankrs.pdfg.pdf.ArrowStyle
import com.johankrs.pdfg.pdf.EditMode
import com.johankrs.pdfg.pdf.MarkupKind
import com.johankrs.pdfg.pdf.PageGeom
import com.johankrs.pdfg.pdf.PdfEngine
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.pdf.QuadF
import com.johankrs.pdfg.pdf.RectF
import com.johankrs.pdfg.pdf.SelImages
import com.johankrs.pdfg.pdf.SelInfo
import com.johankrs.pdfg.pdf.ShapeKind
import com.johankrs.pdfg.pdf.ShapeStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import android.content.ComponentCallbacks2
import android.content.res.Configuration
import com.johankrs.pdfg.diag.CrashLog
import java.io.File
import java.io.FileOutputStream

enum class Tool(val label: String) {
    SELECT("Selecionar"),
    HIGHLIGHT("Marca-texto"),
    UNDERLINE("Sublinhar"),
    STRIKE("Riscar"),
    PEN("Caneta"),
    TEXT("Texto"),
    RECT("Quadrado"),
    CIRCLE("Círculo"),
    ARROW("Seta"),
    NUMBER("Números");

    val usesHighlightPalette get() = this == HIGHLIGHT
    val isDrag get() = this != SELECT && this != TEXT && this != NUMBER
    val hasWidth get() = this == PEN || this == RECT || this == CIRCLE || this == ARROW
    /** Segurar o ícone no dock abre as variações desta ferramenta. */
    val hasOptions get() = hasWidth || this == NUMBER || this == UNDERLINE || this == HIGHLIGHT
}

/** Espessuras oferecidas (pontos do PDF). */
val STROKE_WIDTHS = listOf(1f, 2f, 4.5f)

/** Marca-texto livre: largura (pontos do PDF) e opacidade. */
const val FREE_HIGHLIGHT_WIDTH = 12f
const val FREE_HIGHLIGHT_OPACITY = 0.4f
/** Limites do –/+ da letra na caixa de texto (pontos numa página A4). */
const val MIN_TEXT_PT = 6f
const val MAX_TEXT_PT = 120f

/** Raio do círculo dos números: pequeno, médio, grande (pontos do PDF). */
val NUMBER_RADII = listOf(8f, 11f, 15f)

/** 1, 2, 3… ou A, B, C… Z, AA, AB… */
fun sequenceLabel(n: Int, letters: Boolean): String {
    if (!letters || n < 1) return n.toString()
    var k = n
    val sb = StringBuilder()
    while (k > 0) {
        val r = (k - 1) % 26
        sb.append('A' + r)
        k = (k - 1) / 26
    }
    return sb.reverse().toString()
}

/**
 * Anotação selecionada. [mode] diz o que dá para fazer (arrastar, cantos, pontas),
 * [ends] são as pontas de linhas e setas retas e [shapes] o traço, para pegar o item com o dedo.
 */
data class Selection(
    val page: Int,
    val index: Int,
    val bounds: RectF,
    val mode: EditMode = EditMode.NONE,
    val ends: Pair<PtF, PtF>? = null,
    val shapes: List<AnnotShape> = emptyList(),
    val look: AnnotLook? = null,
    /** Seleção por área: os índices de todos os itens (vazio = um item só). */
    val members: List<Int> = emptyList(),
) {
    val isMulti get() = members.size > 1
    /** Caixa de texto: além dos cantos, tem as bolinhas dos lados (largura). */
    val isText get() = !isMulti && look?.kind == LookKind.TEXT
}

private fun SelInfo.toSelection(page: Int) = Selection(page, index, bounds, mode, ends, shapes, look, members)
data class SearchHit(val page: Int, val quads: List<QuadF>, val snippet: String = "")

sealed interface LoadState {
    data object Loading : LoadState
    data object Ready : LoadState
    data class Failed(val message: String) : LoadState
}

class ReaderViewModel(app: Application) : AndroidViewModel(app) {

    companion object {
        /** Fechamento (com gravação final) ainda em andamento do documento anterior. */
        @Volatile private var pendingClose: Job? = null
    }

    private val tag = "Reader"
    private var engine: PdfEngine? = null
    lateinit var uri: Uri
        private set
    var title by mutableStateOf("")
        private set
    var state by mutableStateOf<LoadState>(LoadState.Loading)
        private set
    val pages = mutableStateListOf<PageGeom>()

    /** Versão por página: muda quando a página precisa ser redesenhada. */
    val pageVersion = mutableStateMapOf<Int, Int>()
    var globalVersion by mutableIntStateOf(0)
        private set

    // Ferramentas
    var tool by mutableStateOf<Tool?>(null)
    var highlightColor by mutableStateOf(AppStore.settings.highlightColors.firstOrNull() ?: 0xFFFFEB3B)
    var penColor by mutableStateOf(AppStore.settings.penColors.firstOrNull() ?: 0xFF212121)
    /** Espessura de cada ferramenta (escolhida segurando o ícone). */
    private val widths = mutableStateMapOf<Tool, Float>().apply {
        AppStore.settings.toolWidths.forEach { (k, v) -> runCatching { put(Tool.valueOf(k), v) } }
    }
    fun widthOf(t: Tool): Float = widths[t] ?: 2f
    fun setWidth(t: Tool, w: Float) {
        widths[t] = w
        AppStore.updateSettings { s -> s.copy(toolWidths = s.toolWidths + (t.name to w)) }
    }
    /** Espessura da ferramenta atual (para a pré-visualização). */
    val strokeWidth: Float get() = widthOf(tool ?: Tool.PEN)

    var arrowStyle by mutableStateOf(enumOr(AppStore.settings.arrowStyle, ArrowStyle.OPEN))
        private set
    fun chooseArrowStyle(v: ArrowStyle) { arrowStyle = v; AppStore.updateSettings { it.copy(arrowStyle = v.name) } }
    var shapeStyle by mutableStateOf(enumOr(AppStore.settings.shapeStyle, ShapeStyle.OUTLINE))
        private set
    fun chooseShapeStyle(v: ShapeStyle) { shapeStyle = v; AppStore.updateSettings { it.copy(shapeStyle = v.name) } }
    var underlineWavy by mutableStateOf(AppStore.settings.underlineWavy)
        private set
    fun chooseUnderlineWavy(v: Boolean) { underlineWavy = v; AppStore.updateSettings { it.copy(underlineWavy = v) } }
    var highlightFree by mutableStateOf(AppStore.settings.highlightFree)
        private set
    fun chooseHighlightFree(v: Boolean) { highlightFree = v; AppStore.updateSettings { it.copy(highlightFree = v) } }

    // Números em sequência
    var numberSize by mutableIntStateOf(AppStore.settings.numberSize.coerceIn(0, NUMBER_RADII.lastIndex))
        private set
    fun chooseNumberSize(v: Int) { numberSize = v; AppStore.updateSettings { it.copy(numberSize = v) } }
    var numberLetters by mutableStateOf(AppStore.settings.numberLetters)
        private set
    fun chooseNumberLetters(v: Boolean) { numberLetters = v; AppStore.updateSettings { it.copy(numberLetters = v) } }
    /** Próximo número a colocar (continua a contagem da página ao escolher a ferramenta). */
    var nextNumber by mutableIntStateOf(1)
    private var lastNumberPage = -1
    /** Negrito/itálico da próxima caixa de texto (o último escolhido na caixa de texto). */
    var textBold by mutableStateOf(false)
    var textItalic by mutableStateOf(false)
    var selection by mutableStateOf<Selection?>(null)
        private set

    // Histórico
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set

    // Salvamento
    var dirty by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var lastSavedAt by mutableStateOf(0L)
        private set
    var needsSaveAs by mutableStateOf(false)
        private set
    private val saveMutex = Mutex()

    // Busca
    var searchQuery by mutableStateOf("")
    val searchHits = mutableStateListOf<SearchHit>()
    var searchIndex by mutableIntStateOf(-1)
    var searching by mutableStateOf(false)
        private set
    private var searchJob: Job? = null

    // Pré-visualização de marcação de texto durante o arraste
    var previewPage by mutableIntStateOf(-1)
        private set
    val previewQuads = mutableStateListOf<QuadF>()
    private var previewJob: Job? = null

    val messages = Channel<String>(Channel.BUFFERED)
    val messageFlow = messages.receiveAsFlow()
    /** Pedido para rolar até uma página (consumido pela tela). */
    val scrollRequests = Channel<Int>(Channel.CONFLATED)

    private val bitmapCache = object : LruCache<String, Bitmap>(
        (Runtime.getRuntime().maxMemory() / 4).coerceAtMost(256L * 1024 * 1024).toInt()
    ) {
        override fun sizeOf(key: String, value: Bitmap) = value.byteCount
    }

    private var opened = false
    private var autosaveJob: Job? = null

    /**
     * Quando o Android avisa que a memória está acabando, o app solta o que
     * dá para refazer depois (imagens das páginas e páginas em cache), em vez
     * de correr o risco de ser fechado no meio do estudo.
     */
    private val memoryCallbacks = object : ComponentCallbacks2 {
        @Suppress("DEPRECATION")
        override fun onTrimMemory(level: Int) {
            when {
                level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND ||
                    level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL -> {
                    bitmapCache.evictAll()
                    val e = engine ?: return
                    viewModelScope.launch { runCatching { e.trimMemory() } }
                }
                level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ->
                    bitmapCache.trimToSize(bitmapCache.maxSize() / 2)
            }
        }
        override fun onConfigurationChanged(newConfig: Configuration) {}
        @Deprecated("Deprecated in Java")
        override fun onLowMemory() {
            bitmapCache.evictAll()
        }
    }

    init {
        app.registerComponentCallbacks(memoryCallbacks)
    }

    fun open(target: Uri) {
        if (opened) return
        opened = true
        uri = target
        viewModelScope.launch {
            try {
                // Se o documento anterior ainda está gravando, espera terminar.
                pendingClose?.join()
                val ctx = getApplication<Application>()
                title = displayName(target)
                CrashLog.note("Abrindo \"$title\"")
                val t0 = System.currentTimeMillis()
                val work = withContext(Dispatchers.IO) { copyToWorkFile(target) }
                val e = PdfEngine.open(work)
                engine = e
                pages.clear(); pages.addAll(e.pageGeoms())
                AppStore.touchRecent(target.toString(), title)
                AppStore.setPageCount(target.toString(), pages.size)
                state = LoadState.Ready
                val last = AppStore.data.value.recents.firstOrNull { it.uri == target.toString() }?.lastPage ?: 0
                if (last in pages.indices && last > 0) scrollRequests.trySend(last)
                startAutosave()
                Log.i(tag, "Aberto: ${pages.size} páginas (${ctx.packageName})")
                CrashLog.note("Aberto: ${pages.size} págs, ${work.length() / (1024 * 1024)} MB, em ${System.currentTimeMillis() - t0} ms")
            } catch (t: Throwable) {
                Log.e(tag, "Falha ao abrir", t)
                CrashLog.noteError("abrir o PDF", t)
                state = LoadState.Failed(t.message ?: "Não foi possível abrir o PDF.")
            }
        }
    }

    private fun displayName(u: Uri): String {
        val cr = getApplication<Application>().contentResolver
        runCatching {
            cr.query(u, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0) ?: "documento.pdf"
            }
        }
        return u.lastPathSegment?.substringAfterLast('/') ?: "documento.pdf"
    }

    private fun docKey(): String = DocFiles.key(uri.toString())

    /** Tamanho + data de modificação do original, para saber se a cópia de trabalho ainda vale. */
    private fun originalStamp(u: Uri): String? = runCatching {
        val cr = getApplication<Application>().contentResolver
        cr.query(u, null, null, null, null)?.use { c ->
            if (!c.moveToFirst()) return@use null
            val si = c.getColumnIndex(OpenableColumns.SIZE)
            val mi = c.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
            val size = if (si >= 0 && !c.isNull(si)) c.getLong(si) else -1L
            val mod = if (mi >= 0 && !c.isNull(mi)) c.getLong(mi) else -1L
            if (size < 0 || mod <= 0) null else "$size|$mod"
        }
    }.getOrNull()

    private fun workDir() = DocFiles.workDir(getApplication())
    private fun workFile() = DocFiles.workFile(getApplication(), uri.toString())
    private fun stampFile() = DocFiles.stampFile(getApplication(), uri.toString())

    /**
     * O MuPDF trabalha sobre uma cópia local do arquivo. Assim, gravar no
     * original nunca interfere no documento aberto. Para PDFs grandes, a cópia
     * é reaproveitada quando o original não mudou desde a última vez.
     */
    private fun copyToWorkFile(u: Uri): File {
        val ctx = getApplication<Application>()
        val f = workFile()
        val stamp = originalStamp(u)
        val stampF = stampFile()
        if (stamp != null && f.exists() && stampF.exists() && runCatching { stampF.readText() }.getOrNull() == stamp) {
            return f
        }
        val tmp = File(workDir(), "${docKey()}.copy")
        ctx.contentResolver.openInputStream(u).use { input ->
            requireNotNull(input) { "Não foi possível ler o arquivo." }
            FileOutputStream(tmp).use { input.copyTo(it, 1 shl 20) }
        }
        if (f.exists()) f.delete()
        if (!tmp.renameTo(f)) throw java.io.IOException("Falha ao preparar o arquivo.")
        if (stamp != null) stampF.writeText(stamp) else stampF.delete()
        return f
    }

    // ---------------- Renderização ----------------

    fun cachedBitmap(page: Int, width: Int, version: Int): Bitmap? = bitmapCache.get("$page/$width/$version")

    suspend fun render(page: Int, width: Int, version: Int): Bitmap? {
        val key = "$page/$width/$version"
        bitmapCache.get(key)?.let { return it }
        val e = engine ?: return null
        return try {
            e.render(page, width).also { bitmapCache.put(key, it) }
        } catch (t: Throwable) {
            Log.e(tag, "Falha ao renderizar página $page", t)
            CrashLog.noteError("mostrar a pág. ${page + 1}", t)
            null
        }
    }

    fun versionOf(page: Int): Int = globalVersion * 100000 + (pageVersion[page] ?: 0)

    private fun invalidatePage(page: Int) {
        pageVersion[page] = (pageVersion[page] ?: 0) + 1
    }

    private suspend fun afterStructuralChange() {
        val e = engine ?: return
        bitmapCache.evictAll()
        val geoms = e.pageGeoms()
        pages.clear(); pages.addAll(geoms)
        globalVersion++
        if (searchQuery.isNotBlank() && searchHits.isNotEmpty()) runSearch(searchQuery, keepIndex = true)
    }

    // ---------------- Edição ----------------

    private fun edit(page: Int?, what: String, block: suspend (PdfEngine) -> Unit) {
        val e = engine ?: return
        viewModelScope.launch {
            try {
                block(e)
                dirty = true
                if (page != null) invalidatePage(page)
            } catch (t: Throwable) {
                Log.e(tag, "Falha: $what", t)
                CrashLog.noteError(what + (page?.let { " (pág. ${it + 1})" } ?: ""), t)
                messages.trySend("Não foi possível $what.")
            }
            refreshHistory()
        }
    }

    private suspend fun refreshHistory() {
        val e = engine ?: return
        canUndo = runCatching { e.canUndo() }.getOrDefault(false)
        canRedo = runCatching { e.canRedo() }.getOrDefault(false)
    }

    fun currentColor(): Long = if (tool?.usesHighlightPalette == true) highlightColor else penColor

    fun selectTool(t: Tool?) {
        tool = if (tool == t) null else t
        if (tool != Tool.SELECT) selection = null
        if (tool == Tool.NUMBER) continueNumbering(lastVisiblePage)
    }

    /** Toque no botão do dock. Na primeira vez numa ferramenta com variações, ensina a segurar. */
    fun tapTool(t: Tool) {
        selectTool(t)
        if (tool == t && t.hasOptions && !AppStore.settings.toolOptionsHintShown) {
            AppStore.updateSettings { it.copy(toolOptionsHintShown = true) }
            messages.trySend("Dica: segure o botão para ver as variações (tipo de seta, espessura…).")
        }
    }

    /** Escolhe a ferramenta (sem alternar), usado ao segurar o ícone para ver as variações. */
    fun pickTool(t: Tool) {
        if (tool != t) selectTool(t)
    }

    /** O próximo número continua do maior já colocado na página. */
    private fun continueNumbering(page: Int) {
        val e = engine ?: return
        viewModelScope.launch {
            val max = runCatching { e.maxNumber(page) }.getOrDefault(0)
            nextNumber = max + 1
        }
    }

    fun restartNumbering() { nextNumber = 1 }

    fun cycleColor() {
        val s = AppStore.settings
        if (tool?.usesHighlightPalette == true) {
            val list = s.highlightColors.ifEmpty { return }
            highlightColor = list[(list.indexOf(highlightColor) + 1).mod(list.size)]
        } else {
            val list = s.penColors.ifEmpty { return }
            penColor = list[(list.indexOf(penColor) + 1).mod(list.size)]
        }
    }

    fun previewMarkup(page: Int, a: PtF, b: PtF) {
        val e = engine ?: return
        previewJob?.cancel()
        previewJob = viewModelScope.launch {
            val q = runCatching { e.textQuads(page, a, b) }.getOrDefault(emptyList())
            previewPage = page
            previewQuads.clear(); previewQuads.addAll(q)
        }
    }

    fun clearPreview() {
        previewJob?.cancel()
        previewPage = -1
        previewQuads.clear()
    }

    fun commitMarkup(page: Int, markup: MarkupKind, a: PtF, b: PtF) {
        val kind = if (markup == MarkupKind.UNDERLINE && underlineWavy) MarkupKind.SQUIGGLY else markup
        val color = if (kind == MarkupKind.HIGHLIGHT) highlightColor else penColor
        previewJob?.cancel()
        edit(page, "marcar o texto") { e ->
            var quads = e.textQuads(page, a, b)
            if (quads.isEmpty()) {
                // Página sem texto (ex.: escaneada): usa o retângulo arrastado.
                val x0 = minOf(a.x, b.x); val x1 = maxOf(a.x, b.x)
                val y0 = minOf(a.y, b.y); val y1 = maxOf(a.y, b.y)
                if (x1 - x0 > 2f && y1 - y0 > 2f) quads = listOf(QuadF.fromRect(x0, y0, x1, y1))
            }
            e.addMarkup(page, kind, quads, color)
        }
        // A prévia some quando a página redesenhada chega (a tela cuida disso): sem piscar.
    }

    fun commitInk(page: Int, stroke: List<PtF>) {
        val color = penColor; val w = widthOf(Tool.PEN)
        edit(page, "desenhar") { it.addInk(page, stroke, color, w) }
    }

    fun commitShape(page: Int, kind: ShapeKind, a: PtF, b: PtF) {
        if (kotlin.math.abs(a.x - b.x) < 3f && kotlin.math.abs(a.y - b.y) < 3f) return
        val color = penColor
        val w = widthOf(when (kind) { ShapeKind.RECT -> Tool.RECT; ShapeKind.CIRCLE -> Tool.CIRCLE; ShapeKind.ARROW -> Tool.ARROW })
        val arrow = arrowStyle; val style = shapeStyle
        edit(page, "inserir a forma") { it.addShape(page, kind, a, b, color, w, arrow, style) }
    }

    /** Seta curva: segue o caminho desenhado. */
    fun commitPathArrow(page: Int, path: List<PtF>) {
        if (path.size < 2) return
        val first = path.first(); val last = path.last()
        if (path.size < 4 && kotlin.math.abs(first.x - last.x) < 3f && kotlin.math.abs(first.y - last.y) < 3f) return
        val color = penColor; val w = widthOf(Tool.ARROW)
        edit(page, "inserir a seta") { it.addPathArrow(page, path, color, w) }
    }

    /** Marca-texto livre: traço largo e translúcido, para páginas escaneadas ou figuras. */
    fun commitFreeHighlight(page: Int, stroke: List<PtF>) {
        val color = highlightColor
        edit(page, "marcar") { it.addInk(page, stroke, color, FREE_HIGHLIGHT_WIDTH, opacity = FREE_HIGHLIGHT_OPACITY) }
    }

    fun commitNumber(page: Int, center: PtF) {
        val n = nextNumber.coerceAtLeast(1)
        val label = sequenceLabel(n, numberLetters)
        val color = penColor
        val r = NUMBER_RADII[numberSize.coerceIn(0, NUMBER_RADII.lastIndex)]
        nextNumber = n + 1
        lastNumberPage = page
        edit(page, "inserir o número") { it.addNumber(page, center, n, label, color, r) }
    }

    fun addText(page: Int, rect: RectF, text: String, size: Float, color: Long, bold: Boolean, italic: Boolean) {
        if (text.isBlank()) return
        edit(page, "inserir o texto") { it.addText(page, rect, text, size, color, bold, italic) }
    }

    /**
     * Seleciona o que está sob o dedo: precisa tocar o traço de verdade (com a folga [slop],
     * em pontos da página), não o retângulo em volta de uma curva.
     */
    fun selectAt(page: Int, p: PtF, slop: Float) {
        val e = engine ?: return
        viewModelScope.launch {
            val hit = runCatching { e.hitTest(page, p, slop) }.getOrNull()
            selection = hit?.toSelection(page)
            if (hit != null && hit.mode != EditMode.NONE && !AppStore.settings.moveHintShown) {
                AppStore.updateSettings { it.copy(moveHintShown = true) }
                messages.trySend("Dica: arraste o item para mover. As bolinhas mudam o tamanho ou as pontas.")
            }
        }
    }

    /**
     * Seleção por área: tudo que o retângulo [r] (pontos da página) toca. Um item só vira a
     * seleção normal; vários andam juntos ou saem juntos.
     */
    fun selectArea(page: Int, r: RectF) {
        val e = engine ?: return
        viewModelScope.launch {
            val hit = runCatching { e.selectArea(page, r) }.getOrNull()
            selection = hit?.toSelection(page)
            val n = hit?.members?.size ?: 0
            when {
                hit == null -> messages.trySend("Nenhuma anotação nessa área.")
                n > 1 && hit.mode == EditMode.NONE ->
                    messages.trySend("$n marcações selecionadas. Marcações presas ao texto só podem ser apagadas.")
                n > 1 -> messages.trySend("$n itens selecionados: arraste para mover juntos ou toque em Apagar.")
            }
        }
    }

    /** Arrasta a seleção por [dx], [dy] pontos da página. */
    fun moveSelection(dx: Float, dy: Float) =
        editSelection("mover") { e, s -> e.moveAnnotation(s.page, s.index, dx, dy, s.members) }

    /** Redimensiona a seleção para ocupar [to]. */
    fun resizeSelection(to: RectF) =
        editSelection("mudar o tamanho") { e, s -> e.resizeAnnotation(s.page, s.index, s.bounds, to) }

    /** Caixa de texto selecionada com nova largura: o texto quebra de novo, a letra fica igual. */
    fun reflowSelection(x0: Float, x1: Float) =
        editSelection("mudar a largura do texto") { e, s -> e.reflowText(s.page, s.index, x0, x1) }

    /**
     * Letra da caixa de texto selecionada um pouco maior ([up]) ou menor: 2 pontos de cada
     * vez numa página A4 (proporcional em páginas maiores, como os tamanhos P/M/G/GG).
     */
    fun stepSelectionTextSize(up: Boolean) {
        val s = selection?.takeIf { it.isText } ?: return
        val k = textScaleFor(pages.getOrNull(s.page)?.w ?: 595f)
        editSelection("mudar o tamanho da letra") { e, sel ->
            e.stepTextSize(sel.page, sel.index, if (up) 2f * k else -2f * k, MIN_TEXT_PT * k, MAX_TEXT_PT * k)
        }
    }

    /** Novas pontas da linha/seta selecionada. */
    fun setSelectionEnds(a: PtF, b: PtF) =
        editSelection("mover a ponta") { e, s -> e.setLineEnds(s.page, s.index, a, b) }

    private fun editSelection(what: String, block: suspend (PdfEngine, Selection) -> Unit) {
        val s = selection ?: return
        val e = engine ?: return
        viewModelScope.launch {
            try {
                block(e, s)
                dirty = true
                invalidatePage(s.page)
                // Continua selecionado, no lugar novo.
                val now = e.selectionInfo(s.page, s.index, s.members)?.toSelection(s.page)
                if (selection?.let { it.page == s.page && it.index == s.index } == true) selection = now
            } catch (t: Throwable) {
                Log.e(tag, "Falha: $what", t)
                CrashLog.noteError("$what (pág. ${s.page + 1})", t)
                messages.trySend("Não foi possível $what.")
                selection = null
            }
            refreshHistory()
        }
    }

    /** Imagens para a prévia do arraste (o item e o pedaço da página sem ele). */
    suspend fun selectionImages(s: Selection, pxPerPoint: Float): SelImages? {
        val e = engine ?: return null
        return try {
            e.renderSelection(s.page, s.index, pxPerPoint, s.members)
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (t: Throwable) {
            Log.e(tag, "selectionImages", t)
            null
        }
    }

    fun clearSelection() { selection = null }

    fun deleteSelection() {
        val s = selection ?: return
        selection = null
        edit(s.page, "apagar") { it.deleteAnnotation(s.page, s.index, s.members) }
        if (s.isMulti) messages.trySend("${s.members.size} itens apagados.")
    }

    fun insertBlankPage(after: Int) {
        val e = engine ?: return
        viewModelScope.launch {
            try {
                e.insertBlankPage(after)
                AppStore.shiftBookmarks(uri.toString(), after + 1)
                dirty = true
                afterStructuralChange()
                scrollRequests.trySend(after + 1)
                AppStore.setPageCount(uri.toString(), pages.size)
                messages.trySend("Página em branco inserida.")
            } catch (t: Throwable) {
                Log.e(tag, "insertBlankPage", t)
                messages.trySend("Não foi possível inserir a página.")
            }
            refreshHistory()
        }
    }

    fun undo() = history(true)
    fun redo() = history(false)

    private fun history(isUndo: Boolean) {
        val e = engine ?: return
        selection = null
        viewModelScope.launch {
            try {
                if (isUndo) e.undo() else e.redo()
                dirty = true
                afterStructuralChange()
                // Desfez um número: a contagem volta junto.
                if (tool == Tool.NUMBER && lastNumberPage >= 0) {
                    nextNumber = runCatching { e.maxNumber(lastNumberPage) }.getOrDefault(0) + 1
                }
            } catch (t: Throwable) {
                Log.e(tag, "undo/redo", t)
                messages.trySend("Não foi possível ${if (isUndo) "desfazer" else "refazer"}.")
            }
            refreshHistory()
        }
    }

    // ---------------- Busca ----------------

    fun runSearch(query: String, keepIndex: Boolean = false) {
        val e = engine ?: return
        searchQuery = query
        searchJob?.cancel()
        val oldIndex = searchIndex
        searchHits.clear(); searchIndex = -1
        if (query.isBlank()) return
        searchJob = viewModelScope.launch {
            searching = true
            try {
                for (p in pages.indices) {
                    if (!isActive) break
                    val hits = runCatching { e.searchWithSnippets(p, query) }.getOrDefault(emptyList())
                    hits.forEach { (quads, snippet) -> searchHits.add(SearchHit(p, quads, snippet)) }
                    if (searchIndex == -1 && searchHits.isNotEmpty() && !keepIndex) {
                        searchIndex = 0
                        scrollRequests.trySend(searchHits[0].page)
                    }
                }
                if (keepIndex && searchHits.isNotEmpty()) searchIndex = oldIndex.coerceIn(0, searchHits.lastIndex)
                if (searchHits.isEmpty()) messages.trySend("Nenhum resultado para \"$query\".")
            } finally {
                searching = false
            }
        }
    }

    fun nextHit(forward: Boolean) {
        if (searchHits.isEmpty()) return
        searchIndex = (searchIndex + if (forward) 1 else -1).mod(searchHits.size)
        scrollRequests.trySend(searchHits[searchIndex].page)
    }

    fun clearSearch() {
        searchJob?.cancel()
        searchQuery = ""
        searchHits.clear(); searchIndex = -1
    }

    // ---------------- Salvamento ----------------

    private fun startAutosave() {
        autosaveJob?.cancel()
        autosaveJob = viewModelScope.launch {
            while (isActive) {
                val minutes = AppStore.settings.autosaveMinutes.coerceIn(1, 60)
                delay(minutes * 60_000L)
                if (AppStore.settings.autosaveEnabled && dirty) save(auto = true)
            }
        }
    }

    fun saveNow() { viewModelScope.launch { save(auto = false) } }

    fun saveIfDirty() { if (dirty) PdfgApp.appScope.launch { save(auto = true) } }

    /**
     * 1) grava as alterações na cópia local (incremental = rápido em PDFs grandes);
     * 2) só depois copia essa versão completa para o arquivo original.
     * Se algo falhar, a cópia local continua íntegra e nada se perde.
     */
    suspend fun save(auto: Boolean, target: Uri? = null): Boolean = withContext(NonCancellable) {
        val e = engine ?: return@withContext false
        saveMutex.withLock {
            if (target == null && !dirty && auto) return@withLock true
            saving = true
            val t0 = System.currentTimeMillis()
            try {
                // A trava impede o backup de ler o arquivo no meio desta gravação.
                val work = DocFiles.lock(uri.toString()).withLock { e.saveWork() }
                val dest = target ?: uri
                withContext(Dispatchers.IO) { writeTo(dest, work) }
                if (target != null) {
                    uri = target
                    title = displayName(target)
                    AppStore.touchRecent(target.toString(), title)
                }
                withContext(Dispatchers.IO) {
                    // A marca só vale se a cópia de trabalho deste documento é a que foi gravada.
                    val st = originalStamp(dest)
                    if (st != null && work.absolutePath == workFile().absolutePath) stampFile().writeText(st)
                    else stampFile().delete()
                }
                dirty = false
                needsSaveAs = false
                // O documento é reaberto depois de gravar: o histórico de desfazer recomeça.
                refreshHistory()
                lastSavedAt = System.currentTimeMillis()
                CrashLog.note("Salvo (${if (auto) "automático" else "manual"}) em ${lastSavedAt - t0} ms")
                if (!auto) messages.trySend("Salvo.")
                true
            } catch (t: Throwable) {
                Log.e(tag, "Falha ao salvar", t)
                CrashLog.noteError("salvar", t)
                if (t is SecurityException || t is java.io.FileNotFoundException) {
                    needsSaveAs = true
                    messages.trySend("Este arquivo não pode ser alterado aqui. Use \"Salvar como\".")
                } else {
                    messages.trySend("Falha ao salvar: ${t.message ?: "erro desconhecido"}")
                }
                false
            } finally {
                saving = false
            }
        }
    }

    private fun writeTo(target: Uri, src: File) {
        val cr = getApplication<Application>().contentResolver
        val pfd = runCatching { cr.openFileDescriptor(target, "rwt") }.getOrNull()
            ?: cr.openFileDescriptor(target, "wt")
            ?: throw java.io.FileNotFoundException("Sem acesso de escrita")
        pfd.use { d ->
            FileOutputStream(d.fileDescriptor).use { out ->
                src.inputStream().use { it.copyTo(out, 1 shl 20) }
                out.flush()
                runCatching { out.fd.sync() }
            }
        }
    }

    fun saveAs(target: Uri) { viewModelScope.launch { save(auto = false, target = target) } }

    @Volatile private var lastVisiblePage = 0

    fun rememberPage(page: Int) {
        lastVisiblePage = page
        if (opened && state == LoadState.Ready) AppStore.setLastPage(uri.toString(), page)
    }

    /** Guarda uma miniatura da página atual (usada no "Continuar lendo" da biblioteca). */
    fun saveThumbnail() {
        val e = engine ?: return
        viewModelScope.launch { writeThumbnail(e, lastVisiblePage) }
    }

    private suspend fun writeThumbnail(e: PdfEngine, page: Int) {
        if (state != LoadState.Ready || page !in pages.indices) return
        runCatching {
            val bmp = e.render(page, 240)
            withContext(Dispatchers.IO) {
                val f = DocFiles.thumbFile(getApplication(), uri.toString())
                val tmp = File(f.parentFile, f.name + ".tmp")
                FileOutputStream(tmp).use { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }
                tmp.renameTo(f)
            }
            DocFiles.thumbsVersion.value = System.currentTimeMillis()
        }.onFailure { Log.w(tag, "Miniatura", it) }
    }

    override fun onCleared() {
        runCatching { getApplication<Application>().unregisterComponentCallbacks(memoryCallbacks) }
        CrashLog.note("Fechando o documento")
        val e = engine
        engine = null
        autosaveJob?.cancel()
        if (e != null) {
            val wasDirty = dirty
            val thumbPage = lastVisiblePage
            pendingClose = PdfgApp.appScope.launch {
                try {
                    if (wasDirty) {
                        // Última garantia: grava ao fechar o documento.
                        engine = e
                        runCatching { save(auto = true) }
                        engine = null
                    }
                    writeThumbnail(e, thumbPage)
                } finally {
                    e.close()
                }
            }
        }
        bitmapCache.evictAll()
        super.onCleared()
    }
}

private inline fun <reified E : Enum<E>> enumOr(name: String, default: E): E =
    runCatching { enumValueOf<E>(name) }.getOrDefault(default)
