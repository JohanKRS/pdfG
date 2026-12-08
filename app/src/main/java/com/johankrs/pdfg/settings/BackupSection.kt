package com.johankrs.pdfg.settings

import android.app.Activity
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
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
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.johankrs.pdfg.PdfgApp
import com.johankrs.pdfg.backup.Backup
import com.johankrs.pdfg.backup.DriveAuth
import com.johankrs.pdfg.backup.DriveFile
import com.johankrs.pdfg.data.AppStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

private sealed interface RestoreStep {
    data object Idle : RestoreStep
    data class Busy(val text: String) : RestoreStep
    data class Choose(val files: List<DriveFile>) : RestoreStep
    data class Message(val text: String) : RestoreStep
}

@Composable
fun BackupSection() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val data by AppStore.data.collectAsState()
    val s = data.settings
    val connected = s.backupAccount != null
    var error by remember { mutableStateOf<String?>(null) }
    var step by remember { mutableStateOf<RestoreStep>(RestoreStep.Idle) }
    val selected = remember { mutableStateListOf<String>() }
    var restoreSettings by remember { mutableStateOf(true) }
    var chosenFiles by remember { mutableStateOf<List<DriveFile>>(emptyList()) }

    fun onAuthorized(r: AuthorizationResult) {
        val email = runCatching { r.toGoogleSignInAccount()?.email }.getOrNull().orEmpty()
        AppStore.updateSettings { it.copy(backupAccount = email, backupEnabled = true) }
        Backup.schedule(ctx)
        error = null
    }

    fun explain(t: Throwable): String = when {
        t is ApiException && t.statusCode == 10 ->
            "O Google recusou o app (código 10). Confira no Google Cloud o cliente OAuth Android: pacote com.johankrs.pdfg e o SHA-1 do README."
        t is ApiException -> "Erro do Google (código ${t.statusCode})."
        else -> t.message ?: "Erro desconhecido."
    }

    val consent = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == Activity.RESULT_OK) {
            runCatching { Identity.getAuthorizationClient(ctx).getAuthorizationResultFromIntent(res.data) }
                .onSuccess { onAuthorized(it) }
                .onFailure { error = explain(it) }
        } else error = "Conexão cancelada."
    }

    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree: Uri? ->
        if (tree == null) { step = RestoreStep.Idle; return@rememberLauncherForActivityResult }
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
        val files = chosenFiles
        val withSettings = restoreSettings
        step = RestoreStep.Busy("Restaurando…")
        // Escopo do app: a restauração continua mesmo se a tela for fechada.
        PdfgApp.appScope.launch {
            step = try {
                val n = Backup.restore(ctx.applicationContext, files, tree, withSettings) { msg ->
                    scope.launch { step = RestoreStep.Busy(msg) }
                }
                RestoreStep.Message("$n PDF(s) restaurado(s). Eles aparecem na lista de recentes.")
            } catch (t: Throwable) {
                RestoreStep.Message("Falha na restauração: ${explain(t)}")
            }
        }
    }

    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!connected) {
            Text("Conecte sua conta Google para guardar cópias dos PDFs (com as anotações), bookmarks e configurações no seu Google Drive, na pasta \"${Backup.FOLDER}\".")
            Button(onClick = {
                scope.launch {
                    try {
                        val r = DriveAuth.authorize(ctx, null)
                        val pi = r.pendingIntent
                        if (r.hasResolution() && pi != null) consent.launch(IntentSenderRequest.Builder(pi.intentSender).build())
                        else onAuthorized(r)
                    } catch (t: Throwable) {
                        error = explain(t)
                    }
                }
            }) { Text("Conectar Google Drive") }
        } else {
            Text("Conta: ${s.backupAccount?.ifBlank { "conectada" }}", style = MaterialTheme.typography.bodyLarge)
            SwitchRow("Backup automático", "Envia os PDFs alterados e os dados do app para o Drive.", s.backupEnabled) { v ->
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { Backup.runNow(ctx); AppStore.updateSettings { it.copy(lastBackupStatus = "Backup em andamento…") } }) {
                    Text("Fazer backup agora")
                }
                OutlinedButton(onClick = {
                    step = RestoreStep.Busy("Buscando backups no Drive…")
                    scope.launch {
                        step = try {
                            val list = withContext(Dispatchers.IO) { Backup.listBackups(ctx) }
                            selected.clear(); selected.addAll(list.map { it.id })
                            if (list.isEmpty()) RestoreStep.Message("Nenhum PDF encontrado no backup.") else RestoreStep.Choose(list)
                        } catch (t: Throwable) {
                            RestoreStep.Message("Não foi possível ler o backup: ${explain(t)}")
                        }
                    }
                }) { Text("Restaurar…") }
            }
            TextButton(onClick = {
                AppStore.updateSettings { it.copy(backupAccount = null, backupEnabled = false) }
                Backup.schedule(ctx)
            }) { Text("Desconectar conta") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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
            title = { Text("Restaurar do Google Drive") },
            text = {
                Column {
                    Text("Escolha os PDFs. Na próxima tela, escolha a pasta do tablet onde eles serão salvos.")
                    LazyColumn(Modifier.heightIn(max = 360.dp).fillMaxWidth()) {
                        items(st.files, key = { it.id }) { f ->
                            Row(
                                Modifier.fillMaxWidth().clickable {
                                    if (f.id in selected) selected.remove(f.id) else selected.add(f.id)
                                },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Checkbox(checked = f.id in selected, onCheckedChange = null)
                                Column {
                                    Text(f.name)
                                    Text("${f.size / (1024 * 1024)} MB · ${f.modifiedTime.take(16).replace('T', ' ')}",
                                        style = MaterialTheme.typography.bodySmall)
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
                    chosenFiles = st.files.filter { it.id in selected }
                    step = RestoreStep.Busy("Escolha a pasta de destino…")
                    folderPicker.launch(null)
                }) { Text("Escolher pasta") }
            },
            dismissButton = { TextButton(onClick = { step = RestoreStep.Idle }) { Text("Cancelar") } },
        )
    }
}
