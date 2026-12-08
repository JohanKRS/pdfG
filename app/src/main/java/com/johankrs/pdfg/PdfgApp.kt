package com.johankrs.pdfg

import android.app.Application
import com.johankrs.pdfg.data.AppStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class PdfgApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppStore.init(this)
    }

    companion object {
        /** Escopo que sobrevive às telas: usado para terminar gravações ao fechar um documento. */
        val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    }
}
