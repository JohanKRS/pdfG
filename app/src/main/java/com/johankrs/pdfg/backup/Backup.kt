package com.johankrs.pdfg.backup

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.johankrs.pdfg.data.AppData
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.data.DocFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import java.util.concurrent.TimeUnit

object Backup {
    private const val TAG = "Backup"
    const val FOLDER = "pedefe Backups"
    const val DATA_NAME = "pedefe-dados.json"
    private const val PROP_KEY = "pdfgKey"
    private const val PROP_URI = "pdfgUri"
    private const val DATA_KEY = "pdfg-data"
    private const val PERIODIC = "pdfg-backup-periodic"
    private const val NOW = "pdfg-backup-now"

    private val networkOk = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Agenda (ou cancela) o backup periódico conforme as configurações. */
    fun schedule(ctx: Context) {
        val s = AppStore.settings
        val wm = WorkManager.getInstance(ctx)
        if (s.backupEnabled && s.backupAccount != null) {
            val req = PeriodicWorkRequestBuilder<BackupWorker>(s.backupHours.coerceIn(1, 168).toLong(), TimeUnit.HOURS)
                .setConstraints(networkOk)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm.cancelUniqueWork(PERIODIC)
        }
    }

    fun runNow(ctx: Context) {
        val req = OneTimeWorkRequestBuilder<BackupWorker>().setConstraints(networkOk).build()
        WorkManager.getInstance(ctx).enqueueUniqueWork(NOW, ExistingWorkPolicy.KEEP, req)
    }

    private fun setStatus(msg: String, success: Boolean) = AppStore.updateSettings {
        if (success) it.copy(lastBackupAt = System.currentTimeMillis(), lastBackupStatus = msg)
        else it.copy(lastBackupStatus = msg)
    }

    private suspend fun client(ctx: Context): DriveClient {
        val token = DriveAuth.tokenSilently(ctx, AppStore.settings.backupAccount)
            ?: throw ReconnectNeeded()
        return DriveClient(token)
    }

    /**
     * Envia ao Drive cada documento que mudou desde o último backup, mais os
     * dados do app (bookmarks, recentes e configurações). Cada documento é um
     * arquivo único no Drive, atualizado no lugar: o Drive guarda as versões
     * anteriores no histórico de versões do arquivo.
     */
    suspend fun performBackup(ctx: Context): String = withContext(Dispatchers.IO) {
        val drive = client(ctx)
        val folder = drive.findOrCreateFolder(FOLDER)
        val existing = drive.listIn(folder)
        val prefs = ctx.getSharedPreferences("backup_state", Context.MODE_PRIVATE)
        var sent = 0
        for (r in AppStore.data.value.recents) {
            val f = DocFiles.workFile(ctx, r.uri)
            if (!f.exists()) continue
            val key = DocFiles.key(r.uri)
            // Abre o arquivo e mede o tamanho com a trava: nunca no meio de uma gravação.
            val (stream, length) = DocFiles.lock(r.uri).withLock {
                if (!f.exists()) return@withLock null
                FileInputStream(f) to f.length()
            } ?: continue
            stream.use { input ->
                val sig = "$length|${f.lastModified()}"
                if (prefs.getString(key, null) == sig && existing.any { it.props[PROP_KEY] == key }) return@use
                val id = existing.firstOrNull { it.props[PROP_KEY] == key }?.id
                drive.uploadFile(folder, r.name, "application/pdf", mapOf(PROP_KEY to key, PROP_URI to r.uri), length, input, id)
                prefs.edit().putString(key, sig).apply()
                sent++
            }
        }
        val json = AppStore.exportJson().toByteArray()
        val dataId = existing.firstOrNull { it.props[PROP_KEY] == DATA_KEY }?.id
        drive.uploadFile(folder, DATA_NAME, "application/json", mapOf(PROP_KEY to DATA_KEY), json.size.toLong(),
            ByteArrayInputStream(json), dataId)
        if (sent == 0) "Backup concluído (nada mudou nos PDFs)." else "Backup concluído: $sent PDF(s) enviados."
    }

    suspend fun listBackups(ctx: Context): List<DriveFile> = withContext(Dispatchers.IO) {
        val drive = client(ctx)
        val folder = drive.findOrCreateFolder(FOLDER)
        drive.listIn(folder).filter { it.props[PROP_KEY] != null && it.props[PROP_KEY] != DATA_KEY }
    }

    /**
     * Baixa os PDFs escolhidos para a pasta [treeUri] e recoloca os bookmarks
     * de cada um. Opcionalmente restaura também as configurações.
     */
    suspend fun restore(
        ctx: Context, files: List<DriveFile>, treeUri: Uri, restoreSettings: Boolean,
        progress: (String) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        val drive = client(ctx)
        val folder = drive.findOrCreateFolder(FOLDER)
        val all = drive.listIn(folder)
        val backupData: AppData? = all.firstOrNull { it.props[PROP_KEY] == DATA_KEY }?.let { d ->
            runCatching {
                val buf = ByteArrayOutputStream()
                drive.download(d.id, buf)
                AppStore.json.decodeFromString(AppData.serializer(), buf.toString("UTF-8"))
            }.getOrNull()
        }
        val cr = ctx.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        var done = 0
        for ((i, f) in files.withIndex()) {
            progress("Baixando ${i + 1} de ${files.size}: ${f.name}")
            val newUri = DocumentsContract.createDocument(cr, parent, "application/pdf", f.name)
                ?: throw java.io.IOException("Não foi possível criar ${f.name} na pasta escolhida")
            cr.openOutputStream(newUri, "w").use { out ->
                requireNotNull(out) { "Sem acesso de escrita na pasta escolhida" }
                drive.download(f.id, out)
            }
            val oldUri = f.props[PROP_URI]
            val marks = oldUri?.let { backupData?.bookmarks?.get(it) }.orEmpty()
            AppStore.touchRecent(newUri.toString(), f.name)
            if (marks.isNotEmpty()) AppStore.update { d -> d.copy(bookmarks = d.bookmarks + (newUri.toString() to marks)) }
            done++
        }
        if (restoreSettings && backupData != null) {
            AppStore.updateSettings { cur ->
                backupData.settings.copy(
                    // a conta e o estado do backup continuam os deste aparelho
                    backupEnabled = cur.backupEnabled, backupHours = cur.backupHours,
                    backupAccount = cur.backupAccount, lastBackupAt = cur.lastBackupAt,
                    lastBackupStatus = cur.lastBackupStatus,
                )
            }
        }
        Log.i(TAG, "Restaurados $done arquivos")
        done
    }

    class ReconnectNeeded : Exception("Conta Google desconectada. Abra Configurações > Backup e conecte de novo.")

    internal suspend fun runFromWorker(ctx: Context, attempt: Int): Boolean {
        return try {
            setStatus(performBackup(ctx), success = true)
            true
        } catch (e: ReconnectNeeded) {
            setStatus(e.message ?: "Reconecte a conta Google.", success = false)
            true // não adianta tentar de novo sozinho
        } catch (t: Throwable) {
            Log.e(TAG, "Falha no backup", t)
            setStatus("Falha no backup: ${t.message ?: "erro"}" + if (attempt < 3) " (vai tentar de novo)" else "", success = false)
            attempt >= 3
        }
    }
}

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result =
        if (Backup.runFromWorker(applicationContext, runAttemptCount)) Result.success() else Result.retry()
}
