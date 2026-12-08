package com.johankrs.pdfg.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap

/**
 * Arquivos locais de cada documento. O app trabalha sobre uma cópia local
 * ("cópia de trabalho") de cada PDF; ela é sempre a última versão salva e é
 * também o que vai para o backup.
 */
object DocFiles {
    private val locks = ConcurrentHashMap<String, Mutex>()

    fun key(uri: String): String {
        val md = MessageDigest.getInstance("SHA-1").digest(uri.toByteArray())
        return md.joinToString("") { "%02x".format(it) }.take(16)
    }

    fun workDir(ctx: Context) = File(ctx.filesDir, "work").apply { mkdirs() }
    fun workFile(ctx: Context, uri: String) = File(workDir(ctx), "${key(uri)}.pdf")
    fun stampFile(ctx: Context, uri: String) = File(workDir(ctx), "${key(uri)}.stamp")
    fun thumbDir(ctx: Context) = File(ctx.filesDir, "thumbs").apply { mkdirs() }
    /** Miniatura da última página lida (para o "Continuar lendo"). */
    fun thumbFile(ctx: Context, uri: String) = File(thumbDir(ctx), "${key(uri)}.jpg")

    /** Muda quando uma miniatura nova é gravada, para a biblioteca recarregar a imagem. */
    val thumbsVersion = MutableStateFlow(0L)

    /** Trava curta usada para que o backup nunca leia um arquivo no meio de uma gravação. */
    fun lock(uri: String): Mutex = locks.getOrPut(key(uri)) { Mutex() }

    /** Apaga cópias de documentos que saíram da lista de recentes (libera espaço). */
    fun cleanup(ctx: Context, keepUris: Collection<String>) {
        val keep = keepUris.map { key(it) }.toSet()
        for (dir in listOf(workDir(ctx), thumbDir(ctx))) {
            dir.listFiles()?.forEach { f ->
                val k = f.name.substringBefore('.')
                if (k !in keep) runCatching { f.delete() }
            }
        }
    }
}
