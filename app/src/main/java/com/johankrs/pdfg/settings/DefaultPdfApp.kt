package com.johankrs.pdfg.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.provider.Settings
import android.util.Log
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.johankrs.pdfg.ui.Pd
import com.johankrs.pdfg.ui.PdButton
import com.johankrs.pdfg.ui.PdButtonStyle
import com.johankrs.pdfg.ui.PdCard
import com.johankrs.pdfg.ui.PdCardHeader
import com.johankrs.pdfg.ui.PdMuted
import java.io.File
import java.io.FileOutputStream

/**
 * O Android não deixa um app se declarar padrão para PDFs sozinho. O caminho é:
 * 1) se outro app é o padrão, a pessoa limpa o padrão dele nos ajustes do Android;
 * 2) o pedefe abre um PDF de teste; o Android pergunta com qual app abrir e a pessoa
 *    escolhe o pedefe e "Sempre".
 */
object DefaultPdfApp {
    sealed interface Status {
        data object ThisApp : Status
        data object NoDefault : Status
        data class OtherApp(val label: String, val pkg: String) : Status
    }

    private const val TAG = "DefaultPdfApp"
    private const val DIR = "padrao"
    private const val SAMPLE = "pedefe-padrao.pdf"

    private fun authority(c: Context) = "${c.packageName}.files"

    /** O PDF de teste vem do próprio pedefe: ao recebê-lo, o app só avisa o resultado. */
    fun isSample(c: Context, uri: Uri): Boolean = uri.authority == authority(c)

    private fun sampleUri(c: Context): Uri {
        val dir = File(c.cacheDir, DIR).apply { mkdirs() }
        val f = File(dir, SAMPLE)
        if (!f.exists() || f.length() == 0L) writeSample(f)
        return FileProvider.getUriForFile(c, authority(c), f)
    }

    private fun writeSample(f: File) {
        val doc = PdfDocument()
        try {
            val page = doc.startPage(PdfDocument.PageInfo.Builder(595, 842, 1).create())
            val paint = Paint().apply {
                isAntiAlias = true
                typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
                textSize = 34f
            }
            page.canvas.drawText("pedefe", 60f, 120f, paint)
            paint.textSize = 18f
            page.canvas.drawText("PDF de teste para escolher o app padrão.", 60f, 170f, paint)
            doc.finishPage(page)
            FileOutputStream(f).use { doc.writeTo(it) }
        } finally {
            doc.close()
        }
    }

    fun status(c: Context): Status {
        val probe = Intent(Intent.ACTION_VIEW)
            .setDataAndType(Uri.parse("content://${authority(c)}/$DIR/$SAMPLE"), "application/pdf")
        val pm = c.packageManager
        val info = runCatching { pm.resolveActivity(probe, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo }.getOrNull()
            ?: return Status.NoDefault
        return when {
            info.packageName == c.packageName -> Status.ThisApp
            // Sem padrão, o Android responde com a tela "Abrir com" (ResolverActivity).
            info.packageName == "android" || info.name.contains("Resolver") || info.name.contains("Chooser") -> Status.NoDefault
            else -> Status.OtherApp(runCatching { info.applicationInfo.loadLabel(pm).toString() }.getOrDefault(info.packageName), info.packageName)
        }
    }

    /** Abre o PDF de teste sem escolher o app: o Android mostra "Abrir com" com a opção "Sempre". */
    fun askAndroid(c: Context) {
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(sampleUri(c), "application/pdf")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            c.startActivity(view)
        } catch (e: ActivityNotFoundException) {
            Log.e(TAG, "Nenhum app para PDF", e)
        }
    }

    /** Ajustes do Android do app que hoje abre os PDFs (lá fica "Abrir por padrão" / "Limpar padrões"). */
    fun openAppSettings(c: Context, pkg: String) {
        val i = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
        runCatching { c.startActivity(i) }.onFailure { Log.e(TAG, "Sem ajustes do app $pkg", it) }
    }

    /** Chamado quando o PDF de teste chega ao pedefe. */
    fun onSampleOpened(c: Context) {
        val msg = if (status(c) == Status.ThisApp) "Pronto! O pedefe agora abre os PDFs."
        else "Para ficar sempre no pedefe, escolha o pedefe e toque em \"Sempre\"."
        Toast.makeText(c, msg, Toast.LENGTH_LONG).show()
    }
}

@Composable
fun DefaultAppCard(modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val c = Pd.c
    var status by remember { mutableStateOf(DefaultPdfApp.status(ctx)) }
    // Volta dos ajustes do Android ou da escolha do app: confere de novo.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { status = DefaultPdfApp.status(ctx) }

    PdCard(modifier.fillMaxWidth()) {
        PdCardHeader("Abrir PDFs com o pedefe")
        Spacer(Modifier.height(8.dp))
        when (val s = status) {
            DefaultPdfApp.Status.ThisApp -> Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.CheckCircle, null, tint = c.success, modifier = Modifier.size(22.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    "O pedefe já é o app padrão: PDFs tocados em outros apps abrem aqui.",
                    style = MaterialTheme.typography.bodyMedium, color = c.text,
                )
            }
            DefaultPdfApp.Status.NoDefault -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PdMuted("Toque no botão. O Android vai perguntar com qual app abrir: escolha o pedefe e depois \"Sempre\".")
                PdButton("Usar o pedefe para PDFs", onClick = { DefaultPdfApp.askAndroid(ctx) }, leading = Icons.Filled.PictureAsPdf)
            }
            is DefaultPdfApp.Status.OtherApp -> Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                PdMuted(
                    "Hoje os PDFs abrem no ${s.label}. Primeiro tire o ${s.label} do padrão: nos ajustes dele, " +
                        "toque em \"Abrir por padrão\" (ou \"Definir como padrão\") e depois em \"Limpar padrões\". " +
                        "Volte aqui e o botão para escolher o pedefe aparece.",
                )
                PdButton(
                    "Abrir ajustes do ${s.label}", onClick = { DefaultPdfApp.openAppSettings(ctx, s.pkg) },
                    style = PdButtonStyle.INVERSE, leading = Icons.AutoMirrored.Filled.OpenInNew,
                )
            }
        }
    }
}
