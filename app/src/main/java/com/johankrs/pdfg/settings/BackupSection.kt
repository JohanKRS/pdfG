package com.johankrs.pdfg.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.johankrs.pdfg.PdfgApp
import com.johankrs.pdfg.backup.Backup
import com.johankrs.pdfg.backup.BackupManifest
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.library.humanSize
import com.johankrs.pdfg.ui.Pd
import com.johankrs.pdfg.ui.PdButton
import com.johankrs.pdfg.ui.PdButtonStyle
import com.johankrs.pdfg.ui.PdCardHeader
import com.johankrs.pdfg.ui.PdChip
import com.johankrs.pdfg.ui.PdMuted
import com.johankrs.pdfg.ui.PdSwitch
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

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
@OptIn(ExperimentalLayoutApi::class)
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

    val c = Pd.c
    val hasFile = s.backupFileUri != null
    Column(Modifier.fillMaxWidth()) {
        PdCardHeader("Backup") {
            PdSwitch(hasFile && s.backupEnabled) { v ->
                if (v && !hasFile) {
                    pickTarget.launch(Backup.DEFAULT_NAME)
                } else {
                    AppStore.updateSettings { it.copy(backupEnabled = v) }
                    Backup.schedule(ctx)
                }
            }
        }
        PdMuted(
            "Guarda PDFs, anotações, marcadores e ajustes num arquivo .zip. Escolha onde ele fica " +
                "(por exemplo, numa pasta do Google Drive): o app lembra e grava sempre ali, só quando algo mudou.",
            Modifier.padding(top = 6.dp, bottom = 14.dp),
        )

        if (!hasFile) {
            PdButton(
                "Escolher onde salvar", leading = Icons.Filled.FolderOpen,
                onClick = { pickTarget.launch(Backup.DEFAULT_NAME) }, modifier = Modifier.fillMaxWidth(),
            )
        } else {
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(c.raised).padding(10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(c.primary),
                    contentAlignment = Alignment.Center,
                ) { Icon(Icons.Filled.Inventory2, null, tint = c.onPrimary, modifier = Modifier.size(18.dp)) }
                Spacer(Modifier.width(10.dp))
                Text(
                    s.backupFileName.ifBlank { Backup.DEFAULT_NAME },
                    style = MaterialTheme.typography.titleSmall, color = c.text,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
                Text(
                    "Trocar", style = MaterialTheme.typography.labelMedium, color = c.primaryText,
                    modifier = Modifier.clip(RoundedCornerShape(8.dp))
                        .clickable { pickTarget.launch(Backup.DEFAULT_NAME) }
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                )
            }

            Text(
                "Fazer backup a cada", style = MaterialTheme.typography.labelMedium, color = c.text,
                modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 3, 6, 12, 24).forEach { h ->
                    PdChip(
                        "${h}h", selected = s.backupHours == h, enabled = s.backupEnabled,
                        onClick = { AppStore.updateSettings { it.copy(backupHours = h) }; Backup.schedule(ctx) },
                    )
                }
            }

            Row(Modifier.padding(top = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                if (s.lastBackupAt > 0) {
                    Icon(Icons.Filled.Check, null, tint = c.success, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Último: ${whenText(s.lastBackupAt)}", style = MaterialTheme.typography.labelMedium, color = c.success)
                } else {
                    Text("Nenhum backup ainda.", style = MaterialTheme.typography.labelMedium, color = c.muted)
                }
            }
            if (s.lastBackupStatus.isNotBlank()) PdMuted(s.lastBackupStatus, Modifier.padding(top = 4.dp))
        }

        Spacer(Modifier.height(18.dp))
        if (hasFile) {
            PdButton("Fazer backup agora", onClick = { Backup.runNow(ctx) }, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
        }
        PdButton(
            "Restaurar backup", style = PdButtonStyle.INVERSE, leading = Icons.Filled.Restore,
            onClick = { pickBackup.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
            modifier = Modifier.fillMaxWidth(),
        )
        if (hasFile) {
            Text(
                "Parar de fazer backup", style = MaterialTheme.typography.labelMedium, color = c.danger,
                modifier = Modifier.padding(top = 10.dp).align(Alignment.CenterHorizontally)
                    .clip(RoundedCornerShape(8.dp)).clickable { Backup.forgetFile(ctx) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        problem?.let { Text(it, color = c.danger, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp)) }
    }

    val boxColors = CheckboxDefaults.colors(checkedColor = c.primary, checkmarkColor = c.onPrimary, uncheckedColor = c.muted)
    when (val st = step) {
        RestoreStep.Idle -> {}
        is RestoreStep.Busy -> AlertDialog(
            onDismissRequest = {},
            containerColor = c.surface, shape = RoundedCornerShape(24.dp),
            title = { Text("Backup", style = MaterialTheme.typography.titleLarge, color = c.text) },
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(color = c.primary, trackColor = c.track)
                    Spacer(Modifier.width(14.dp))
                    Text(st.text, style = MaterialTheme.typography.bodyLarge, color = c.text)
                }
            },
            confirmButton = {},
        )
        is RestoreStep.Message -> AlertDialog(
            onDismissRequest = { step = RestoreStep.Idle },
            containerColor = c.surface, shape = RoundedCornerShape(24.dp),
            title = { Text("Backup", style = MaterialTheme.typography.titleLarge, color = c.text) },
            text = { Text(st.text, style = MaterialTheme.typography.bodyLarge, color = c.text) },
            confirmButton = { PdButton("OK", onClick = { step = RestoreStep.Idle }) },
        )
        is RestoreStep.Choose -> AlertDialog(
            onDismissRequest = { step = RestoreStep.Idle },
            containerColor = c.surface, shape = RoundedCornerShape(24.dp),
            title = { Text("Restaurar backup", style = MaterialTheme.typography.titleLarge, color = c.text) },
            text = {
                Column {
                    val created = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(st.manifest.createdAt))
                    PdMuted("Backup de $created. Marque os PDFs; depois escolha a pasta do tablet onde eles vão ficar.")
                    LazyColumn(Modifier.heightIn(max = 360.dp).fillMaxWidth()) {
                        items(st.manifest.items, key = { it.entry }) { item ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (item.entry in selected) selected.remove(item.entry) else selected.add(item.entry)
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = item.entry in selected, onCheckedChange = null, colors = boxColors)
                                Column(Modifier.padding(vertical = 6.dp)) {
                                    Text(item.name, style = MaterialTheme.typography.titleSmall, color = c.text)
                                    Text(humanSize(item.size), style = MaterialTheme.typography.bodySmall, color = c.muted)
                                }
                            }
                        }
                    }
                    Row(Modifier.clickable { restoreSettings = !restoreSettings }, verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = restoreSettings, onCheckedChange = null, colors = boxColors)
                        Text("Restaurar também cores e atalhos", style = MaterialTheme.typography.bodyMedium, color = c.text)
                    }
                }
            },
            confirmButton = {
                PdButton("Escolher pasta", enabled = selected.isNotEmpty(), onClick = {
                    pendingZip = st.zip
                    step = RestoreStep.Busy("Escolha a pasta de destino…")
                    pickFolder.launch(null)
                })
            },
            dismissButton = { PdButton("Cancelar", style = PdButtonStyle.RAISED, onClick = { step = RestoreStep.Idle }) },
        )
    }
}

/** "hoje às 08:12", "ontem às 21:40" ou "05/12 às 10:00". */
private fun whenText(t: Long): String {
    val cal = Calendar.getInstance()
    val today = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    cal.add(Calendar.DAY_OF_YEAR, -1)
    val yesterday = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    cal.timeInMillis = t
    val day = cal.get(Calendar.YEAR) * 1000 + cal.get(Calendar.DAY_OF_YEAR)
    val hour = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))
    return when (day) {
        today -> "hoje às $hour"
        yesterday -> "ontem às $hour"
        else -> SimpleDateFormat("dd/MM", Locale.getDefault()).format(Date(t)) + " às $hour"
    }
}
