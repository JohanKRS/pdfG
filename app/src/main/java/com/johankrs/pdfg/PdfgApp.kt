package com.johankrs.pdfg

import android.app.Application
import com.johankrs.pdfg.backup.Backup
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.data.DocFiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class PdfgApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppStore.init(this)
        // Libera espaço: apaga cópias locais de documentos que saíram dos recentes.
        // Feito antes de qualquer tela abrir, para nunca apagar um documento em uso.
        runCatching { DocFiles.cleanup(this, AppStore.data.value.recents.map { it.uri }) }
        // (Re)agenda o backup automático no Google Drive, se ativado.
        runCatching { Backup.schedule(this) }
    }

    companion object {
        /** Escopo que sobrevive às telas: usado para terminar gravações ao fechar um documento. */
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
