package com.johankrs.pdfg.diag

import android.app.ActivityManager
import android.app.Application
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.os.Debug
import android.os.Process
import android.util.Log
import androidx.annotation.RequiresApi
import java.io.BufferedReader
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

/**
 * Registro de travamentos, para a gente conseguir corrigir o que der errado
 * no tablet da Gisa.
 *
 * - Erros do app (Java/Kotlin): o relatório é gravado na hora, com o erro completo.
 * - Fechamentos que o Java não vê (erro nativo no motor de PDF, falta de memória,
 *   app travado): no Android 11+, o próprio sistema conta na próxima abertura.
 * - Uma "trilha" curta dos últimos acontecimentos (PDF aberto, salvamentos,
 *   pouca memória, erros) fica gravada em arquivo, para entrar no relatório.
 *
 * Nada sai do tablet sozinho: na abertura seguinte o app pergunta se a pessoa
 * quer compartilhar o relatório (WhatsApp, e-mail…).
 */
object CrashLog {
    private const val TAG = "pedefe-diag"
    private const val MAX_TRAIL = 80
    private const val MAX_REPORTS = 6
    private const val MAX_DETAILS = 40_000
    private const val PREFS = "diagnostico"
    private const val KEY_EXIT_SEEN = "exitSeen"
    private const val KEY_PENDING = "pending"
    private const val MB = 1024L * 1024L

    @Volatile private var app: Context? = null
    private val trail = ArrayDeque<String>()
    private val lock = Any()

    fun install(application: Application) {
        app = application
        // A trilha da sessão anterior entra no relatório de um fechamento nativo.
        synchronized(lock) {
            runCatching {
                trailFile(application).takeIf { it.exists() }?.readLines()?.takeLast(MAX_TRAIL)?.let { trail.addAll(it) }
            }
        }
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { recordCrash(thread, error) }
            if (previous != null) {
                previous.uncaughtException(thread, error)
            } else {
                Process.killProcess(Process.myPid())
                exitProcess(10)
            }
        }
        if (Build.VERSION.SDK_INT >= 30) runCatching { checkExitReasons(application) }
        note("App aberto (${versionText(application)})")
    }

    /** Anota um acontecimento na trilha (curto; não usar para coisas muito frequentes). */
    fun note(event: String) {
        val c = app ?: return
        synchronized(lock) {
            trail.addLast("${shortTime(System.currentTimeMillis())} ${event.take(300)}")
            while (trail.size > MAX_TRAIL) trail.removeFirst()
            runCatching { trailFile(c).writeText(trail.joinToString("\n")) }
        }
    }

    /** Anota um erro que o app tratou (não fechou), com o tipo e a mensagem. */
    fun noteError(what: String, t: Throwable) {
        note("ERRO ao $what: ${t.javaClass.simpleName}: ${t.message ?: ""}")
    }

    fun recordCrash(thread: Thread, error: Throwable) {
        val c = app ?: return
        val sw = StringWriter()
        error.printStackTrace(PrintWriter(sw))
        writeReport(c, "Erro no app", "Thread: ${thread.name}\n\n$sw", memoryNow = true)
    }

    /** Relatório que ainda não foi mostrado à pessoa (o mais recente), se houver. */
    fun pendingReport(c: Context): File? =
        prefs(c).getString(KEY_PENDING, null)?.let { File(dir(c), it) }?.takeIf { it.exists() }

    fun clearPending(c: Context) {
        prefs(c).edit().remove(KEY_PENDING).apply()
    }

    fun reports(c: Context): List<File> =
        dir(c).listFiles { f -> f.name.startsWith("erro-") }?.sortedByDescending { it.name }.orEmpty()

    /** Diagnóstico do momento (sem erro): aparelho, memória e a trilha. Útil para "ficou lento". */
    fun diagnosticText(c: Context): String = buildString {
        appendLine("pedefe: diagnóstico")
        appendLine("Quando: ${longTime(System.currentTimeMillis())}")
        appendHeader(c, memoryNow = true)
        appendLine()
        appendLine("Relatórios de erro guardados: ${reports(c).size}")
    }

    /** Abre o "Compartilhar" do Android com o texto (WhatsApp, e-mail…). */
    fun share(c: Context, text: String, subject: String = "pedefe: relatório de erro") {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, subject)
            putExtra(Intent.EXTRA_TEXT, text.take(60_000))
        }
        val chooser = Intent.createChooser(send, "Enviar relatório")
        if (c !is android.app.Activity) chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { c.startActivity(chooser) }.onFailure { Log.e(TAG, "Não foi possível compartilhar", it) }
    }

    // ---------------- Relatórios ----------------

    internal fun writeReport(c: Context, kind: String, details: String, at: Long = System.currentTimeMillis(), memoryNow: Boolean = false): File {
        val text = buildString {
            appendLine("pedefe: relatório de erro")
            appendLine("Quando: ${longTime(at)}")
            appendLine("Tipo: $kind")
            appendHeader(c, memoryNow)
            appendLine()
            appendLine("Detalhes:")
            append(details.take(MAX_DETAILS))
        }
        val f = File(dir(c), "erro-${fileTime(at)}.txt")
        f.writeText(text)
        // commit (e não apply): no travamento o processo morre logo em seguida.
        prefs(c).edit().putString(KEY_PENDING, f.name).commit()
        prune(c)
        return f
    }

    private fun StringBuilder.appendHeader(c: Context, memoryNow: Boolean) {
        appendLine("App: ${versionText(c)}")
        appendLine("Aparelho: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        if (memoryNow) appendLine("Memória: ${runCatching { memoryText(c) }.getOrDefault("?")}")
        appendLine()
        appendLine("Últimos acontecimentos:")
        synchronized(lock) { trail.forEach { appendLine("  $it") } }
    }

    private fun prune(c: Context) {
        reports(c).drop(MAX_REPORTS).forEach { it.delete() }
    }

    @RequiresApi(30)
    private fun checkExitReasons(c: Context) {
        val am = c.getSystemService(ActivityManager::class.java) ?: return
        val prefs = prefs(c)
        val seen = prefs.getLong(KEY_EXIT_SEEN, -1L)
        val infos = am.getHistoricalProcessExitReasons(c.packageName, 0, 10)
        val newest = infos.maxOfOrNull { it.timestamp } ?: 0L
        // Na primeira vez, só marca: não reporta o histórico antigo.
        if (seen >= 0) {
            infos.filter { it.timestamp > seen }.sortedBy { it.timestamp }.forEach { info -> reportExit(c, info) }
        }
        prefs.edit().putLong(KEY_EXIT_SEEN, maxOf(newest, seen, 0L)).apply()
    }

    @RequiresApi(30)
    private fun reportExit(c: Context, info: ApplicationExitInfo) {
        val visible = info.importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE
        val kind = when (info.reason) {
            ApplicationExitInfo.REASON_CRASH_NATIVE -> "Erro nativo (motor de PDF ou sistema)"
            ApplicationExitInfo.REASON_ANR -> "O app travou e o Android fechou (ANR)"
            ApplicationExitInfo.REASON_LOW_MEMORY -> if (visible) "O Android fechou o app por falta de memória" else null
            ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "O Android fechou o app por uso excessivo de recursos"
            ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "Falha ao iniciar o app"
            // REASON_CRASH (erro do Java/Kotlin) já tem relatório próprio, com o erro completo.
            else -> null
        } ?: return
        val details = buildString {
            appendLine("Motivo informado pelo Android: ${info.reason}, status ${info.status}")
            info.description?.takeIf { it.isNotBlank() }?.let { appendLine("Descrição: $it") }
            appendLine("Memória do app ao fechar: ${info.pss / 1024} MB (PSS), ${info.rss / 1024} MB (RSS)")
            appendLine("App estava na tela: ${if (visible) "sim" else "não"}")
            // Android 12+: o "tombstone" diz em que biblioteca e função o erro nativo aconteceu.
            if (info.reason == ApplicationExitInfo.REASON_CRASH_NATIVE && Build.VERSION.SDK_INT >= 31) {
                runCatching {
                    info.traceInputStream?.use { input ->
                        val bytes = input.readNBytesCompat(8 * 1024 * 1024)
                        appendLine()
                        append(Tombstone.summary(bytes))
                    }
                }.onFailure { appendLine("(não deu para ler os detalhes do erro nativo: ${it.javaClass.simpleName})") }
            }
            if (info.reason == ApplicationExitInfo.REASON_ANR) {
                runCatching {
                    info.traceInputStream?.bufferedReader()?.use { r ->
                        appendLine()
                        appendLine("Linha principal no momento do travamento:")
                        append(mainThreadTrace(r))
                    }
                }
            }
        }
        writeReport(c, kind, details, at = info.timestamp)
    }

    /** Lê até [max] bytes (o tombstone pode trazer mapas de memória grandes). */
    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(64 * 1024)
        while (out.size() < max) {
            val n = read(buf, 0, minOf(buf.size, max - out.size()))
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    /** Do trace de um ANR, só a pilha da linha principal ("main"). */
    private fun mainThreadTrace(r: BufferedReader): String {
        val lines = r.readLines()
        val start = lines.indexOfFirst { it.startsWith("\"main\"") }
        if (start < 0) return lines.take(120).joinToString("\n")
        val out = mutableListOf<String>()
        for (i in start until lines.size) {
            if (i > start && lines[i].isBlank()) break
            out += lines[i]
            if (out.size >= 200) break
        }
        return out.joinToString("\n")
    }

    // ---------------- Auxiliares ----------------

    private fun dir(c: Context) = File(c.filesDir, "diagnostico").apply { mkdirs() }
    private fun trailFile(c: Context) = File(dir(c), "trilha.txt")
    private fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun versionText(c: Context): String = runCatching {
        val p = c.packageManager.getPackageInfo(c.packageName, 0)
        val code = if (Build.VERSION.SDK_INT >= 28) p.longVersionCode else @Suppress("DEPRECATION") p.versionCode.toLong()
        "${p.versionName} ($code)"
    }.getOrDefault("?")

    private fun memoryText(c: Context): String {
        val rt = Runtime.getRuntime()
        val used = (rt.totalMemory() - rt.freeMemory()) / MB
        val max = rt.maxMemory() / MB
        val native = Debug.getNativeHeapAllocatedSize() / MB
        val mi = ActivityManager.MemoryInfo()
        c.getSystemService(ActivityManager::class.java)?.getMemoryInfo(mi)
        return "app ${used} de ${max} MB (Java) + ${native} MB (nativa); aparelho ${mi.availMem / MB} MB livres de ${mi.totalMem / MB} MB" +
            if (mi.lowMemory) " (pouca memória)" else ""
    }

    private fun shortTime(t: Long) = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date(t))
    private fun longTime(t: Long) = SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(Date(t))
    private fun fileTime(t: Long) = SimpleDateFormat("yyyyMMdd-HHmmss-SSS", Locale.US).format(Date(t))
}
