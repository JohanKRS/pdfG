package com.johankrs.pdfg.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.johankrs.pdfg.PdfgApp
import com.johankrs.pdfg.backup.Backup
import com.johankrs.pdfg.backup.BackupManifest
import com.johankrs.pdfg.data.AppStore
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

private sealed interface RestoreStep {
    data object Idle : RestoreStep
    data class Busy(val text: String) : RestoreStep
    data class Choose(val zip: Uri, val manifest: BackupManifest) : RestoreStep
    data class Message(val text: String) : RestoreStep
}

/**
 * Backup automático num arquivo .zip escolhido pelo seletor do Android
 * (por exemplo, numa pasta do Google Drive). O app lembra do arquivo e o
 * reescreve a cada backup.
 */
@Composable
fun BackupSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by AppStore.data.collectAsState()
    val s = data.settings
    var problem by remember { mutableStateOf<String?>(null) }
    var step by remember { mutableStateOf<RestoreStep>(RestoreStep.Idle) }
    val selected = remember { mutableStateListOf<String>() }
    var restoreSettings by remember { mutableStateOf(true) }
    var pendingZip by remember { mutableStateOf<Uri?>(null) }

    val pickTarget = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        if (uri != null) {
            problem = if (Backup.chooseFile(ctx, uri)) null
            else "O Android não deixou o app continuar gravando nesse lugar. Escolha outro."
        }
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        val zip = pendingZip
        if (tree == null || zip == null) { step = RestoreStep.Idle; return@rememberLauncherForActivityResult }
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        }
        val chosen = selected.toSet()
        val withSettings = restoreSettings
        step = RestoreStep.Busy("Restaurando…")
        // Escopo do app: a restauração continua mesmo se a tela for fechada.
        PdfgApp.appScope.launch {
            step = try {
                val n = Backup.restore(ctx.applicationContext, zip, chosen, tree, withSettings) { msg ->
                    scope.launch { step = RestoreStep.Busy(msg) }
                }
                RestoreStep.Message("$n PDF(s) restaurado(s). Eles aparecem na lista de recentes.")
            } catch (t: Throwable) {
                RestoreStep.Message("Falha na restauração: ${t.message ?: "erro desconhecido"}")
            }
        }
    }

    val pickBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        step = RestoreStep.Busy("Lendo o backup…")
        scope.launch {
            step = try {
                val m = Backup.readManifest(ctx, uri)
                selected.clear(); selected.addAll(m.items.map { it.entry })
                if (m.items.isEmpty()) RestoreStep.Message("Esse backup não tem PDFs.") else RestoreStep.Choose(uri, m)
            } catch (t: Throwable) {
                RestoreStep.Message("Não foi possível ler o backup: ${t.message ?: "erro desconhecido"}")
            }
        }
    }

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Guarda os PDFs (com as anotações), os bookmarks e as configurações num arquivo .zip. " +
                "Escolha onde ele fica, por exemplo numa pasta do Google Drive: o app lembra e grava sempre ali.",
            style = MaterialTheme.typography.bodyMedium,
        )
        if (s.backupFileUri == null) {
            Button(onClick = { pickTarget.launch(Backup.DEFAULT_NAME) }) { Text("Escolher onde salvar o backup") }
        } else {
            Text("Arquivo: ${s.backupFileName.ifBlank { Backup.DEFAULT_NAME }}", style = MaterialTheme.typography.bodyLarge)
            TextButton(onClick = { pickTarget.launch(Backup.DEFAULT_NAME) }) { Text("Trocar o lugar do backup") }
            SwitchRow("Backup automático", "Grava o backup sozinho, só quando algo mudou.", s.backupEnabled) { v ->
                AppStore.updateSettings { it.copy(backupEnabled = v) }
                Backup.schedule(ctx)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("A cada")
                listOf(1, 3, 6, 12, 24).forEach { h ->
                    FilterChip(
                        selected = s.backupHours == h, enabled = s.backupEnabled,
                        onClick = { AppStore.updateSettings { it.copy(backupHours = h) }; Backup.schedule(ctx) },
                        label = { Text("${h}h") },
                    )
                }
            }
            val last = if (s.lastBackupAt > 0)
                "Último backup: " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(s.lastBackupAt))
            else "Nenhum backup ainda."
            Text(last, style = MaterialTheme.typography.bodyMedium)
            if (s.lastBackupStatus.isNotBlank()) Text(s.lastBackupStatus, style = MaterialTheme.typography.bodySmall)
            Button(onClick = { Backup.runNow(ctx) }) { Text("Fazer backup agora") }
        }
        OutlinedButton(onClick = { pickBackup.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) }) {
            Text("Restaurar de um backup…")
        }
        if (s.backupFileUri != null) {
            TextButton(onClick = { Backup.forgetFile(ctx) }) { Text("Parar de fazer backup") }
        }
        problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }

    when (val st = step) {
        RestoreStep.Idle -> {}
        is RestoreStep.Busy -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Backup") },
            text = { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(); Text("  ${st.text}") } },
            confirmButton = {},
        )
        is RestoreStep.Message -> AlertDialog(
            onDismissRequest = { step = RestoreStep.Idle },
            title = { Text("Backup") },
            text = { Text(st.text) },
            confirmButton = { TextButton(onClick = { step = RestoreStep.Idle }) { Text("OK") } },
        )
        is RestoreStep.Choose -> AlertDialog(
            onDismissRequest = { step = RestoreStep.Idle },
            title = { Text("Restaurar backup") },
            text = {
                Column {
                    val created = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(st.manifest.createdAt))
                    Text("Backup de $created. Marque os PDFs; depois escolha a pasta do tablet onde eles vão ficar.")
                    LazyColumn(Modifier.heightIn(max = 360.dp).fillMaxWidth()) {
                        items(st.manifest.items, key = { it.entry }) { item ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (item.entry in selected) selected.remove(item.entry) else selected.add(item.entry)
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = item.entry in selected, onCheckedChange = null)
                                Column {
                                    Text(item.name)
                                    Text("${item.size / (1024 * 1024)} MB", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    Row(Modifier.clickable { restoreSettings = !restoreSettings }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = restoreSettings, onCheckedChange = null)
                        Text("Restaurar também cores e atalhos")
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = selected.isNotEmpty(), onClick = {
                    pendingZip = st.zip
                    step = RestoreStep.Busy("Escolha a pasta de destino…")
                    pickFolder.launch(null)
                }) { Text("Escolher pasta") }
            },
            dismissButton = { TextButton(onClick = { step = RestoreStep.Idle }) { Text("Cancelar") } },
        )
    }
}
