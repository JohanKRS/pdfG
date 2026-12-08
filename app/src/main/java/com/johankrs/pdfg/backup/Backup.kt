package com.johankrs.pdfg.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.johankrs.pdfg.data.AppData
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.diag.CrashLog
import com.johankrs.pdfg.data.DocFiles
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Um PDF dentro do arquivo de backup. */
@Serializable
data class BackupItem(val entry: String, val name: String, val uri: String, val size: Long)

@Serializable
data class BackupManifest(val version: Int = 1, val createdAt: Long, val items: List<BackupItem>)

/**
 * Backup num único arquivo .zip escolhido pelo seletor do Android (pode ficar
 * no Google Drive, no tablet, no cartão SD ou em outro app de nuvem). O app
 * lembra do arquivo e o reescreve a cada backup; o Google Drive guarda as
 * versões anteriores do arquivo sozinho.
 *
 * Dentro do zip: manifest.json (primeiro), os PDFs (com as anotações) e
 * pedefe-dados.json (bookmarks, recentes, cores e atalhos).
 */
object Backup {
    private const val TAG = "Backup"
    const val DEFAULT_NAME = "pedefe-backup.zip"
    const val DRIVE_AUTHORITY = "com.google.android.apps.docs.storage"
    private const val MANIFEST = "manifest.json"
    private const val DATA = "pedefe-dados.json"
    private const val PERIODIC = "pedefe-backup-periodic"
    private const val NOW = "pedefe-backup-now"
    private const val PREFS = "backup_state"
    private const val KEY_PRINT = "fingerprint"

    private val running = Mutex()

    // ---------------- Agenda ----------------

    /** Agenda (ou cancela) o backup periódico conforme as configurações. */
    fun schedule(ctx: Context) {
        val s = AppStore.settings
        val wm = WorkManager.getInstance(ctx)
        if (s.backupEnabled && s.backupFileUri != null) {
            val req = PeriodicWorkRequestBuilder<BackupWorker>(s.backupHours.coerceIn(1, 168).toLong(), TimeUnit.HOURS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork(PERIODIC, ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm.cancelUniqueWork(PERIODIC)
        }
    }

    fun runNow(ctx: Context) {
        AppStore.updateSettings { it.copy(lastBackupStatus = "Backup em andamento…") }
        WorkManager.getInstance(ctx).enqueueUniqueWork(
            NOW, ExistingWorkPolicy.KEEP, OneTimeWorkRequestBuilder<BackupWorker>().build(),
        )
    }

    // ---------------- Lugar do backup ----------------

    /** Guarda o arquivo criado pelo seletor como destino dos backups. Falso se o Android não deixar gravar depois. */
    fun chooseFile(ctx: Context, uri: Uri): Boolean {
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val ok = runCatching { ctx.contentResolver.takePersistableUriPermission(uri, flags) }.isSuccess
        if (!ok) return false
        val old = AppStore.settings.backupFileUri
        if (old != null && old != uri.toString()) {
            runCatching { ctx.contentResolver.releasePersistableUriPermission(Uri.parse(old), flags) }
        }
        AppStore.updateSettings {
            it.copy(backupFileUri = uri.toString(), backupFileName = describe(ctx, uri), backupEnabled = true)
        }
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(KEY_PRINT).apply()
        schedule(ctx)
        return true
    }

    fun forgetFile(ctx: Context) {
        AppStore.settings.backupFileUri?.let { old ->
            runCatching {
                ctx.contentResolver.releasePersistableUriPermission(
                    Uri.parse(old), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        AppStore.updateSettings { it.copy(backupFileUri = null, backupFileName = "", backupEnabled = false) }
        schedule(ctx)
    }

    /** "pedefe-backup.zip (Google Drive)". */
    fun describe(ctx: Context, uri: Uri): String {
        val name = displayName(ctx, uri) ?: DEFAULT_NAME
        val where = when (uri.authority) {
            DRIVE_AUTHORITY -> "Google Drive"
            "com.android.externalstorage.documents" -> "no tablet"
            "com.android.providers.downloads.documents" -> "Downloads"
            else -> null
        }
        return if (where != null) "$name ($where)" else name
    }

    private fun displayName(ctx: Context, uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    // ---------------- Fazer o backup ----------------

    private class Snapshot(val item: BackupItem, val file: File, val length: Long)

    /**
     * Monta o zip num arquivo temporário do app e só então copia para o destino:
     * se algo falhar no meio, o backup anterior continua inteiro.
     * Retorna a mensagem de status.
     */
    suspend fun performBackup(ctx: Context, force: Boolean = false): String = running.withLock {
        withContext(Dispatchers.IO) {
            val target = AppStore.settings.backupFileUri?.let(Uri::parse)
                ?: return@withContext "Escolha onde salvar o backup."

            // O que entra: cada documento da lista de recentes que tem cópia local.
            val docs = AppStore.data.value.recents.mapNotNull { r ->
                val f = DocFiles.workFile(ctx, r.uri)
                if (!f.exists()) null
                else {
                    val len = DocFiles.lock(r.uri).withLock { f.length() }
                    Snapshot(BackupItem("pdfs/${DocFiles.key(r.uri)}.pdf", r.name, r.uri, len), f, len)
                }
            }
            val dataJson = AppStore.exportJson()
            val print = fingerprint(docs, dataJson)
            val prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (!force && prefs.getString(KEY_PRINT, null) == print) {
                return@withContext "Backup em dia: nada mudou desde o último."
            }

            val tmp = File(ctx.cacheDir, "backup-tmp.zip")
            try {
                FileOutputStream(tmp).use { out -> writeZip(out, docs, dataJson) }
                val cr = ctx.contentResolver
                val dest = cr.openOutputStream(target, "wt") ?: throw FileNotFoundException("destino")
                dest.use { o -> FileInputStream(tmp).use { it.copyTo(o, 1 shl 20) } }
            } finally {
                tmp.delete()
            }
            prefs.edit().putString(KEY_PRINT, print).apply()
            val mb = docs.sumOf { it.length } / (1024 * 1024)
            "Backup concluído: ${docs.size} PDF(s), $mb MB."
        }
    }

    private fun fingerprint(docs: List<Snapshot>, dataJson: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        docs.forEach { md.update("${it.item.uri}|${it.length}|${it.file.lastModified()}\n".toByteArray()) }
        md.update(dataJson.toByteArray())
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private suspend fun writeZip(out: OutputStream, docs: List<Snapshot>, dataJson: String) {
        // Nada de trocar o nível de compressão entre as entradas (setLevel): no Android isso
        // gerava dados corrompidos ("invalid block type") e o backup não podia ser restaurado.
        ZipOutputStream(out.buffered(1 shl 20)).use { zip ->
            val manifest = BackupManifest(createdAt = System.currentTimeMillis(), items = docs.map { it.item })
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(AppStore.json.encodeToString(BackupManifest.serializer(), manifest).toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(DATA))
            zip.write(dataJson.toByteArray())
            zip.closeEntry()
            // PDFs já são comprimidos: vão guardados sem compressão (STORED), o que é bem mais rápido.
            for (d in docs) {
                // Abre com a trava (nunca no meio de uma gravação) e lê exatamente o tamanho medido:
                // as gravações seguintes só acrescentam no fim do arquivo ou trocam o arquivo inteiro
                // (e este que está aberto continua o mesmo).
                val input = DocFiles.lock(d.item.uri).withLock { FileInputStream(d.file) }
                input.use {
                    // O ZIP sem compressão precisa do CRC antes dos dados: uma passada para calcular...
                    val sum = CRC32()
                    readExactly(it, d.length) { buf, n -> sum.update(buf, 0, n) }
                    it.channel.position(0)
                    zip.putNextEntry(
                        ZipEntry(d.item.entry).apply {
                            method = ZipEntry.STORED
                            size = d.length
                            compressedSize = d.length
                            crc = sum.value
                        },
                    )
                    // ...e outra para copiar (o ZipOutputStream confere o CRC e o tamanho no fim).
                    readExactly(it, d.length) { buf, n -> zip.write(buf, 0, n) }
                    zip.closeEntry()
                }
            }
        }
    }

    private inline fun readExactly(input: InputStream, length: Long, sink: (ByteArray, Int) -> Unit) {
        val buf = ByteArray(1 shl 20)
        var left = length
        while (left > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
            if (n < 0) throw IOException("Arquivo terminou antes do esperado")
            sink(buf, n)
            left -= n
        }
    }

    // ---------------- Restaurar ----------------

    /** Lê a lista de PDFs de um arquivo de backup. */
    suspend fun readManifest(ctx: Context, zipUri: Uri): BackupManifest = withContext(Dispatchers.IO) {
        val input = ctx.contentResolver.openInputStream(zipUri) ?: throw FileNotFoundException("backup")
        ZipInputStream(input.buffered(1 shl 16)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                if (e.name == MANIFEST) {
                    return@withContext AppStore.json.decodeFromString(
                        BackupManifest.serializer(), zip.readBytes().toString(Charsets.UTF_8),
                    )
                }
            }
        }
        throw IOException("Este arquivo não é um backup do pedefe.")
    }

    /**
     * Extrai os PDFs escolhidos para a pasta [treeUri], recoloca os bookmarks de
     * cada um e, se pedido, as cores e atalhos. Retorna quantos PDFs voltaram.
     */
    suspend fun restore(
        ctx: Context, zipUri: Uri, chosen: Set<String>, treeUri: Uri, restoreSettings: Boolean,
        progress: (String) -> Unit,
    ): Int = withContext(Dispatchers.IO) {
        val cr = ctx.contentResolver
        val parent = DocumentsContract.buildDocumentUriUsingTree(treeUri, DocumentsContract.getTreeDocumentId(treeUri))
        var manifest: BackupManifest? = null
        var data: AppData? = null
        val restored = mutableMapOf<String, Pair<Uri, String>>() // uri antigo -> (uri novo, nome)
        val input = cr.openInputStream(zipUri) ?: throw FileNotFoundException("backup")
        ZipInputStream(input.buffered(1 shl 16)).use { zip ->
            while (true) {
                val e = zip.nextEntry ?: break
                when {
                    e.name == MANIFEST -> manifest = AppStore.json.decodeFromString(
                        BackupManifest.serializer(), zip.readBytes().toString(Charsets.UTF_8),
                    )
                    e.name == DATA -> data = runCatching {
                        AppStore.json.decodeFromString(AppData.serializer(), zip.readBytes().toString(Charsets.UTF_8))
                    }.getOrNull()
                    e.name in chosen -> {
                        val item = manifest?.items?.firstOrNull { it.entry == e.name } ?: continue
                        progress("Restaurando ${restored.size + 1} de ${chosen.size}: ${item.name}")
                        val newUri = DocumentsContract.createDocument(cr, parent, "application/pdf", item.name)
                            ?: throw IOException("Não foi possível criar ${item.name} na pasta escolhida")
                        try {
                            (cr.openOutputStream(newUri, "w") ?: throw FileNotFoundException(item.name)).use { zip.copyTo(it, 1 shl 20) }
                        } catch (t: Throwable) {
                            runCatching { DocumentsContract.deleteDocument(cr, newUri) }
                            throw t
                        }
                        restored[item.uri] = newUri to item.name
                    }
                }
            }
        }
        for ((oldUri, pair) in restored) {
            val (newUri, name) = pair
            AppStore.touchRecent(newUri.toString(), name)
            val marks = data?.bookmarks?.get(oldUri).orEmpty()
            if (marks.isNotEmpty()) AppStore.update { d -> d.copy(bookmarks = d.bookmarks + (newUri.toString() to marks)) }
        }
        val backupSettings = data?.settings
        if (restoreSettings && backupSettings != null) {
            AppStore.updateSettings { cur ->
                backupSettings.copy(
                    // o destino e o estado do backup continuam os deste aparelho
                    backupEnabled = cur.backupEnabled, backupHours = cur.backupHours,
                    backupFileUri = cur.backupFileUri, backupFileName = cur.backupFileName,
                    lastBackupAt = cur.lastBackupAt, lastBackupStatus = cur.lastBackupStatus,
                )
            }
        }
        Log.i(TAG, "Restaurados ${restored.size} arquivos")
        restored.size
    }

    // ---------------- Worker ----------------

    internal suspend fun runFromWorker(ctx: Context, attempt: Int): Boolean {
        return try {
            val msg = performBackup(ctx)
            AppStore.updateSettings { it.copy(lastBackupAt = System.currentTimeMillis(), lastBackupStatus = msg) }
            CrashLog.note("Backup: $msg")
            true
        } catch (t: Throwable) {
            Log.e(TAG, "Falha no backup", t)
            CrashLog.noteError("fazer o backup", t)
            val why = when (t) {
                is SecurityException, is FileNotFoundException ->
                    "O app perdeu o acesso ao arquivo de backup. Escolha o arquivo de novo."
                else -> "Falha no backup: ${t.message ?: "erro"}"
            }
            val retry = attempt < 3 && t !is SecurityException && t !is FileNotFoundException
            AppStore.updateSettings { it.copy(lastBackupStatus = why + if (retry) " (vai tentar de novo)" else "") }
            !retry
        }
    }
}

class BackupWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result =
        if (Backup.runFromWorker(applicationContext, runAttemptCount)) Result.success() else Result.retry()
}
