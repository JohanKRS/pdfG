package com.johankrs.pdfg.diag

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.johankrs.pdfg.ui.Pd
import com.johankrs.pdfg.ui.PdButton
import com.johankrs.pdfg.ui.PdButtonStyle
import com.johankrs.pdfg.ui.PdCard
import com.johankrs.pdfg.ui.PdCardHeader
import com.johankrs.pdfg.ui.PdMuted
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Na abertura: se o app fechou sozinho da última vez, oferece enviar o relatório. */
@Composable
fun CrashReportPrompt() {
    val ctx = LocalContext.current
    val c = Pd.c
    var report by remember { mutableStateOf(runCatching { CrashLog.pendingReport(ctx) }.getOrNull()) }
    val file = report ?: return
    val close = {
        CrashLog.clearPending(ctx)
        report = null
    }
    AlertDialog(
        onDismissRequest = close,
        containerColor = c.surface,
        shape = RoundedCornerShape(24.dp),
        title = { Text("O pedefe fechou sozinho", style = MaterialTheme.typography.titleLarge, color = c.text) },
        text = {
            Text(
                "Da última vez, o app fechou por causa de um erro. Enviar o relatório ajuda a encontrar e corrigir o problema. " +
                    "Ele tem só informações técnicas e os nomes dos PDFs abertos, nada do conteúdo deles.",
                style = MaterialTheme.typography.bodyLarge, color = c.text,
            )
        },
        confirmButton = {
            PdButton("Enviar relatório", onClick = {
                CrashLog.share(ctx, runCatching { file.readText() }.getOrDefault("Relatório ilegível."))
                close()
            })
        },
        dismissButton = { PdButton("Agora não", style = PdButtonStyle.RAISED, onClick = close) },
    )
}

/** Cartão dos Ajustes: reenviar o último relatório ou mandar um diagnóstico. */
@Composable
fun DiagnosticsCard() {
    val ctx = LocalContext.current
    val reports = remember { runCatching { CrashLog.reports(ctx) }.getOrDefault(emptyList()) }
    PdCard(Modifier.fillMaxWidth()) {
        PdCardHeader("Relatórios de erro")
        val last = reports.firstOrNull()
        PdMuted(
            if (last == null) "Nenhum fechamento inesperado registrado."
            else "${reports.size} registrado(s). O último foi em " +
                SimpleDateFormat("dd/MM 'às' HH:mm", Locale("pt", "BR")).format(Date(last.lastModified())) + ".",
            Modifier.padding(top = 6.dp, bottom = 14.dp),
        )
        if (last != null) {
            PdButton(
                "Enviar o último relatório", modifier = Modifier.fillMaxWidth(),
                onClick = { CrashLog.share(ctx, runCatching { last.readText() }.getOrDefault("")) },
            )
            Spacer(Modifier.height(10.dp))
        }
        PdButton(
            "Enviar diagnóstico", style = PdButtonStyle.RAISED, modifier = Modifier.fillMaxWidth(),
            onClick = { CrashLog.share(ctx, CrashLog.diagnosticText(ctx), "pedefe: diagnóstico") },
        )
        PdMuted("Útil quando algo ficou lento ou estranho, mesmo sem o app fechar.", Modifier.padding(top = 8.dp))
    }
}
