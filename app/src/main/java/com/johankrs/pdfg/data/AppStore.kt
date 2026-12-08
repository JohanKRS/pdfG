package com.johankrs.pdfg.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import java.io.File

/**
 * Guarda recentes, bookmarks e configurações num arquivo JSON.
 * A escrita é atômica (AtomicFile), então uma queda no meio da gravação
 * nunca deixa o arquivo corrompido.
 */
object AppStore {
    private const val TAG = "AppStore"
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private lateinit var file: AtomicFile
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val writeLock = Mutex()

    private val _data = MutableStateFlow(AppData())
    val data: StateFlow<AppData> = _data.asStateFlow()
    val settings: Settings get() = _data.value.settings

    fun init(context: Context) {
        file = AtomicFile(File(context.filesDir, "appdata.json"))
        _data.value = load()
    }

    private fun load(): AppData = try {
        if (file.baseFile.exists()) json.decodeFromString(AppData.serializer(), String(file.readFully()))
        else AppData()
    } catch (t: Throwable) {
        Log.e(TAG, "Falha ao ler dados; usando padrão", t)
        AppData()
    }

    fun update(transform: (AppData) -> AppData) {
        _data.update(transform)
        scope.launch { persist() }
    }

    fun updateSettings(transform: (Settings) -> Settings) = update { it.copy(settings = transform(it.settings)) }

    /** Substitui todos os dados (usado na restauração de backup). */
    fun replaceAll(newData: AppData) = update { newData }

    fun exportJson(): String = json.encodeToString(AppData.serializer(), _data.value)

    private suspend fun persist() = writeLock.withLock {
        val text = json.encodeToString(AppData.serializer(), _data.value)
        val out = try { file.startWrite() } catch (t: Throwable) { Log.e(TAG, "startWrite", t); return@withLock }
        try {
            out.write(text.toByteArray())
            file.finishWrite(out)
        } catch (t: Throwable) {
            file.failWrite(out)
            Log.e(TAG, "Falha ao gravar dados", t)
        }
    }

    // ---- Recentes ----
    fun touchRecent(uri: String, name: String) = update { d ->
        val old = d.recents.firstOrNull { it.uri == uri }
        val entry = RecentDoc(uri, name, System.currentTimeMillis(), old?.lastPage ?: 0, old?.pageCount ?: 0)
        d.copy(recents = (listOf(entry) + d.recents.filter { it.uri != uri }).take(50))
    }

    fun setLastPage(uri: String, page: Int) = update { d ->
        d.copy(recents = d.recents.map { if (it.uri == uri) it.copy(lastPage = page) else it })
    }

    fun setPageCount(uri: String, count: Int) = update { d ->
        d.copy(recents = d.recents.map { if (it.uri == uri) it.copy(pageCount = count) else it })
    }

    fun removeRecent(uri: String) = update { d -> d.copy(recents = d.recents.filter { it.uri != uri }) }

    // ---- Bookmarks ----
    fun bookmarks(uri: String): List<Bookmark> = _data.value.bookmarks[uri].orEmpty()

    fun toggleBookmark(uri: String, page: Int) = update { d ->
        val list = d.bookmarks[uri].orEmpty()
        val newList = if (list.any { it.page == page }) list.filter { it.page != page }
        else (list + Bookmark(page)).sortedBy { it.page }
        d.copy(bookmarks = d.bookmarks + (uri to newList))
    }

    fun renameBookmark(uri: String, page: Int, label: String) = update { d ->
        val list = d.bookmarks[uri].orEmpty().map { if (it.page == page) it.copy(label = label) else it }
        d.copy(bookmarks = d.bookmarks + (uri to list))
    }

    /** Ao inserir uma página na posição [at], as páginas seguintes andam uma casa. */
    fun shiftBookmarks(uri: String, at: Int) = update { d ->
        val list = d.bookmarks[uri].orEmpty().map { if (it.page >= at) it.copy(page = it.page + 1) else it }
        d.copy(bookmarks = d.bookmarks + (uri to list))
    }
}
