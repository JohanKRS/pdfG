package com.johankrs.pdfg

import android.app.Application
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.artifex.mupdf.fitz.Buffer
import com.artifex.mupdf.fitz.PDFDocument
import com.artifex.mupdf.fitz.Rect
import com.johankrs.pdfg.backup.Backup
import com.johankrs.pdfg.data.AppStore
import com.johankrs.pdfg.pdf.PdfEngine
import com.johankrs.pdfg.pdf.PtF
import com.johankrs.pdfg.reader.LoadState
import com.johankrs.pdfg.reader.ReaderViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.util.zip.ZipFile

/**
 * Fluxo real do app: abre um PDF pelo ReaderViewModel, anota, salva no
 * arquivo ORIGINAL e confere reabrindo o original com o MuPDF.
 */
@RunWith(AndroidJUnit4::class)
class SaveFlowTest {

    private val app = ApplicationProvider.getApplicationContext<Application>()

    private fun samplePdf(f: File, pages: Int) {
        if (f.exists()) f.delete()
        val doc = PDFDocument()
        for (i in 0 until pages) {
            val content = Buffer()
            content.writeLine("0 0 1 rg 72 700 200 50 re f")
            doc.insertPage(doc.countPages(), doc.addPage(Rect(0f, 0f, 595f, 842f), 0, doc.newDictionary(), content))
        }
        doc.save(f.absolutePath, "")
        doc.destroy()
    }

    private suspend fun waitFor(what: String, cond: () -> Boolean) {
        val until = System.currentTimeMillis() + 20_000
        while (!cond()) {
            if (System.currentTimeMillis() > until) throw AssertionError("tempo esgotado esperando: $what")
            delay(50)
        }
    }

    @Test
    fun annotateSaveAndReopenOriginal(): Unit = runBlocking {
        val original = File(app.getExternalFilesDir(null) ?: app.filesDir, "original.pdf")
        samplePdf(original, 2)
        val sizeBefore = original.length()

        val vm = ReaderViewModel(app)
        vm.open(Uri.fromFile(original))
        waitFor("abrir") { vm.state != LoadState.Loading }
        assertEquals(LoadState.Ready, vm.state)
        assertEquals(2, vm.pages.size)

        vm.commitInk(1, listOf(PtF(100f, 100f), PtF(200f, 150f), PtF(300f, 100f)))
        waitFor("anotar") { vm.dirty }
        assertTrue(vm.save(auto = false))
        assertFalse(vm.dirty)
        assertTrue("o original deveria ter crescido", original.length() > sizeBefore)

        // Segunda edição + segundo salvamento (incremental de novo)
        vm.insertBlankPage(1)
        waitFor("inserir página") { vm.pages.size == 3 }
        assertTrue(vm.save(auto = false))

        val e = PdfEngine.open(original)
        assertEquals(3, e.pageGeoms().size)
        assertEquals(1, e.annotations(1).size)
        e.close()
    }

    @Test
    fun backupZipContainsEditedPdf(): Unit = runBlocking {
        val dir = app.getExternalFilesDir(null) ?: app.filesDir
        val original = File(dir, "para-backup.pdf")
        samplePdf(original, 1)
        val vm = ReaderViewModel(app)
        vm.open(Uri.fromFile(original))
        waitFor("abrir") { vm.state != LoadState.Loading }
        vm.commitInk(0, listOf(PtF(100f, 100f), PtF(200f, 150f)))
        waitFor("anotar") { vm.dirty }
        assertTrue(vm.save(auto = false))

        val zip = File(dir, "pedefe-backup-teste.zip")
        zip.delete(); zip.createNewFile()
        AppStore.updateSettings { it.copy(backupFileUri = Uri.fromFile(zip).toString()) }
        val msg = Backup.performBackup(app, force = true)
        assertTrue(msg, msg.startsWith("Backup concluído"))
        // Sem mudanças: não grava de novo
        assertTrue(Backup.performBackup(app).startsWith("Backup em dia"))

        val manifest = Backup.readManifest(app, Uri.fromFile(zip))
        val item = manifest.items.first { it.uri == Uri.fromFile(original).toString() }
        ZipFile(zip).use { z ->
            val entry = z.getEntry(item.entry)
            assertEquals(item.size, entry.size)
            val copy = File(dir, "restaurado.pdf")
            z.getInputStream(entry).use { input -> copy.outputStream().use { input.copyTo(it) } }
            val e = PdfEngine.open(copy)
            assertEquals(1, e.annotations(0).size)
            e.close()
        }
        AppStore.updateSettings { it.copy(backupFileUri = null) }
    }
}
