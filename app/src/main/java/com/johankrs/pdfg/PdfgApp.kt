package com.johankrs.pdfg

import android.app.Application
import android.content.ComponentCallbacks2
import com.johankrs.pdfg.backup.Backup
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.data.DocFiles
import com.johankrs.pdfg.diag.CrashLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class PdfgApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Primeiro de tudo: assim até um erro na inicialização fica registrado.
        CrashLog.install(this)
        AppStore.init(this)
        // Libera espaço: apaga cópias locais de documentos que saíram dos recentes.
        // Feito antes de qualquer tela abrir, para nunca apagar um documento em uso.
        runCatching { DocFiles.cleanup(this, AppStore.data.value.recents.map { it.uri }) }
        // (Re)agenda o backup automático no Google Drive, se ativado.
        runCatching { Backup.schedule(this) }
        // Cria a pasta do app no armazenamento (Android/data/com.johankrs.pdfg/files).
        // O teste de uso no emulador copia os PDFs de exemplo para lá.
        appScope.launch(Dispatchers.IO) { runCatching { getExternalFilesDir(null) } }
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW || level == ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL) {
            CrashLog.note("Pouca memória no aparelho (nível $level)")
        }
    }

    companion object {
        /** Escopo que sobrevive às telas: usado para terminar gravações ao fechar um documento. */
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
