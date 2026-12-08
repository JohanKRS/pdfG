package com.johankrs.pdfg

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import android.app.Application
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.johankrs.pdfg.settings.DefaultPdfApp
import com.johankrs.pdfg.diag.CrashReportPrompt
import com.johankrs.pdfg.library.LibraryScreen
import com.johankrs.pdfg.reader.ReaderScreen
import com.johankrs.pdfg.reader.ReaderViewModel
import com.johankrs.pdfg.settings.SettingsScreen
import com.johankrs.pdfg.ui.PdfgTheme

class MainActivity : ComponentActivity() {

    /** Documento pedido por outro app (ex.: gerenciador de arquivos). */
    private var externalUri by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            PdfgTheme {
                AppRoot(externalUri) { externalUri = null }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_VIEW) return
        val uri = intent.data ?: return
        // PDF de teste de Ajustes → "Abrir PDFs com o pedefe": só avisa se deu certo.
        if (DefaultPdfApp.isSample(this, uri)) {
            DefaultPdfApp.onSampleOpened(this)
            return
        }
        runCatching {
            contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        externalUri = uri.toString()
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (KeyRouter.dispatch(event)) return true
        return super.dispatchKeyEvent(event)
    }
}

@Composable
private fun AppRoot(externalUri: String?, onExternalConsumed: () -> Unit) {
    var openUri by rememberSaveable { mutableStateOf<String?>(null) }
    var showSettings by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(externalUri) {
        if (externalUri != null) {
            openUri = externalUri
            showSettings = false
            onExternalConsumed()
        }
    }

    val current = openUri
    Box(Modifier.fillMaxSize()) {
        if (current != null) {
            key(current) { ReaderHost(current, onBack = { openUri = null }, onOpenSettings = { showSettings = true }) }
        } else {
            LibraryScreen(onOpen = { openUri = it }, onOpenSettings = { showSettings = true })
        }
        // Configurações abrem POR CIMA do leitor: o documento continua aberto por baixo.
        if (showSettings) SettingsScreen(onBack = { showSettings = false })
        // Se o app fechou sozinho da última vez, oferece enviar o relatório.
        CrashReportPrompt()
    }
}

/**
 * Cada documento aberto tem seu próprio "dono" de ViewModel: ao fechar o
 * documento, ele é liberado na hora (memória devolvida), em vez de ficar
 * acumulado enquanto o app estiver aberto.
 */
@Composable
private fun ReaderHost(uri: String, onBack: () -> Unit, onOpenSettings: () -> Unit) {
    val app = LocalContext.current.applicationContext as Application
    val owner = remember {
        object : ViewModelStoreOwner {
            override val viewModelStore = ViewModelStore()
        }
    }
    DisposableEffect(Unit) { onDispose { owner.viewModelStore.clear() } }
    val vm: ReaderViewModel = viewModel(
        viewModelStoreOwner = owner,
        factory = ViewModelProvider.AndroidViewModelFactory.getInstance(app),
    )
    LaunchedEffect(Unit) { vm.open(Uri.parse(uri)) }
    ReaderScreen(vm = vm, onBack = onBack, onOpenSettings = onOpenSettings)
}
