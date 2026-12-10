package com.johankrs.pdfg.diag

import java.io.IOException

/**
 * Resumo do "tombstone" que o Android guarda quando o app fecha por um erro nativo
 * (Android 12+: ApplicationExitInfo.traceInputStream, em formato protobuf).
 *
 * Mostra só o que ajuda a achar a causa: a linha (thread) que caiu, o sinal, a mensagem
 * do sistema, a causa provável e a pilha de chamadas (em que biblioteca e função caiu).
 * Formato: system/core/debuggerd/proto/tombstone.proto (lido à mão, sem biblioteca).
 */
object Tombstone {

    private const val MAX_FRAMES = 32

    private class Frame(val relPc: Long, val function: String, val offset: Long, val file: String)

    private class Thread(val id: Long, val name: String, val frames: List<Frame>)

    fun summary(bytes: ByteArray): String {
        var tid = -1L
        var signal = ""
        var abort = ""
        val causes = mutableListOf<String>()
        val threads = mutableListOf<Thread>()
        val p = Proto(bytes)
        try {
            while (p.more()) {
                val (f, t) = p.key()
                when {
                    f == 6 && t == 0 -> tid = p.varint()
                    f == 10 && t == 2 -> signal = signal(p.sub())
                    f == 14 && t == 2 -> abort = p.string()
                    f == 15 && t == 2 -> causes += cause(p.sub())
                    f == 16 && t == 2 -> threadEntry(p.sub())?.let { threads += it }
                    else -> p.skip(t)
                }
            }
        } catch (e: IOException) {
            // Arquivo cortado: fica com o que deu para ler.
        }
        val crashed = threads.firstOrNull { it.id == tid } ?: threads.firstOrNull()
        return buildString {
            appendLine("Erro nativo, segundo o Android:")
            if (crashed != null) appendLine("  Linha: ${crashed.name} (tid ${crashed.id})")
            if (signal.isNotBlank()) appendLine("  Sinal: $signal")
            if (abort.isNotBlank()) appendLine("  Mensagem: ${abort.trim()}")
            causes.filter { it.isNotBlank() }.forEach { appendLine("  Causa: $it") }
            if (crashed != null && crashed.frames.isNotEmpty()) {
                appendLine("  Pilha:")
                crashed.frames.take(MAX_FRAMES).forEachIndexed { i, fr -> appendLine("    " + frameText(i, fr)) }
            }
        }
    }

    private fun frameText(i: Int, f: Frame): String {
        val lib = f.file.substringAfterLast('/')
        val fn = if (f.function.isNotBlank()) " (${f.function}+${f.offset})" else ""
        return "#%02d pc %x %s%s".format(i, f.relPc, lib, fn)
    }

    /** Signal { name = 2; code_name = 4; has_fault_address = 8; fault_address = 9 } */
    private fun signal(p: Proto): String {
        var name = ""
        var code = ""
        var fault: Long? = null
        while (p.more()) {
            val (f, t) = p.key()
            when {
                f == 2 && t == 2 -> name = p.string()
                f == 4 && t == 2 -> code = p.string()
                f == 9 && t == 0 -> fault = p.varint()
                else -> p.skip(t)
            }
        }
        return buildString {
            append(name)
            if (code.isNotBlank()) append(" ($code)")
            fault?.let { append(", endereço 0x%x".format(it)) }
        }
    }

    /**
     * Cause { human_readable = 1; memory_error = 2 { tool = 1; type = 2; heap = 3 {
     *   allocation_backtrace = 4; deallocation_backtrace = 6 } } }
     */
    private fun cause(p: Proto): String {
        var text = ""
        var extra = ""
        while (p.more()) {
            val (f, t) = p.key()
            when {
                f == 1 && t == 2 -> text = p.string()
                f == 2 && t == 2 -> extra = memoryError(p.sub())
                else -> p.skip(t)
            }
        }
        return if (extra.isBlank()) text else "$text\n$extra"
    }

    private fun memoryError(p: Proto): String {
        val alloc = mutableListOf<Frame>()
        val free = mutableListOf<Frame>()
        while (p.more()) {
            val (f, t) = p.key()
            if (f == 3 && t == 2) {
                val h = p.sub()
                while (h.more()) {
                    val (hf, ht) = h.key()
                    when {
                        hf == 4 && ht == 2 -> alloc += frame(h.sub())
                        hf == 6 && ht == 2 -> free += frame(h.sub())
                        else -> h.skip(ht)
                    }
                }
            } else {
                p.skip(t)
            }
        }
        return buildString {
            if (alloc.isNotEmpty()) {
                appendLine("    Alocado em:")
                alloc.take(MAX_FRAMES).forEachIndexed { i, fr -> appendLine("      " + frameText(i, fr)) }
            }
            if (free.isNotEmpty()) {
                appendLine("    Liberado em:")
                free.take(MAX_FRAMES).forEachIndexed { i, fr -> appendLine("      " + frameText(i, fr)) }
            }
        }.trimEnd()
    }

    /** Entrada do mapa threads: { key = 1 (tid); value = 2 (Thread) }. */
    private fun threadEntry(p: Proto): Thread? {
        var th: Thread? = null
        while (p.more()) {
            val (f, t) = p.key()
            if (f == 2 && t == 2) th = thread(p.sub()) else p.skip(t)
        }
        return th
    }

    /** Thread { id = 1; name = 2; current_backtrace = 4 } */
    private fun thread(p: Proto): Thread {
        var id = -1L
        var name = ""
        val frames = mutableListOf<Frame>()
        while (p.more()) {
            val (f, t) = p.key()
            when {
                f == 1 && t == 0 -> id = p.varint()
                f == 2 && t == 2 -> name = p.string()
                f == 4 && t == 2 -> if (frames.size < MAX_FRAMES) frames += frame(p.sub()) else p.skip(t)
                else -> p.skip(t)
            }
        }
        return Thread(id, name, frames)
    }

    /** BacktraceFrame { rel_pc = 1; function_name = 4; function_offset = 5; file_name = 6 } */
    private fun frame(p: Proto): Frame {
        var pc = 0L
        var fn = ""
        var off = 0L
        var file = ""
        while (p.more()) {
            val (f, t) = p.key()
            when {
                f == 1 && t == 0 -> pc = p.varint()
                f == 4 && t == 2 -> fn = p.string()
                f == 5 && t == 0 -> off = p.varint()
                f == 6 && t == 2 -> file = p.string()
                else -> p.skip(t)
            }
        }
        return Frame(pc, fn, off, file)
    }

    /** Leitor mínimo de protobuf (só o necessário para o tombstone). */
    private class Proto(private val b: ByteArray, start: Int = 0, private val end: Int = b.size) {
        private var pos = start

        fun more() = pos < end

        fun varint(): Long {
            var r = 0L
            var shift = 0
            while (true) {
                if (pos >= end) throw IOException("protobuf truncado")
                val x = b[pos++].toInt() and 0xff
                r = r or ((x and 0x7f).toLong() shl shift)
                if (x < 0x80) return r
                shift += 7
                if (shift > 63) throw IOException("varint inválido")
            }
        }

        /** Número do campo e tipo. */
        fun key(): Pair<Int, Int> {
            val k = varint()
            return (k ushr 3).toInt() to (k and 7).toInt()
        }

        private fun length(): Int {
            val n = varint()
            if (n < 0 || n > end - pos) throw IOException("tamanho inválido")
            return n.toInt()
        }

        fun string(): String {
            val n = length()
            val s = String(b, pos, n, Charsets.UTF_8)
            pos += n
            return s
        }

        fun sub(): Proto {
            val n = length()
            val p = Proto(b, pos, pos + n)
            pos += n
            return p
        }

        fun skip(type: Int) {
            when (type) {
                0 -> varint()
                1 -> pos += 8
                2 -> {
                    val n = length() // lê o tamanho antes de somar (pos += length() somaria ao pos antigo)
                    pos += n
                }
                5 -> pos += 4
                else -> throw IOException("tipo $type")
            }
            if (pos > end) throw IOException("protobuf truncado")
        }
    }
}
