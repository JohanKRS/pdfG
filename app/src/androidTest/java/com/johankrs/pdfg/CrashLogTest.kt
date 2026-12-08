package com.johankrs.pdfg

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.johankrs.pdfg.diag.CrashLog
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** O relatório de travamento é gravado com o erro completo e a trilha dos últimos acontecimentos. */
@RunWith(AndroidJUnit4::class)
class CrashLogTest {

    @Test
    fun crashReportHasErrorAndTrail() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        CrashLog.note("teste: abrindo um PDF de exemplo")
        CrashLog.recordCrash(Thread.currentThread(), IllegalStateException("erro de teste"))

        val report = CrashLog.pendingReport(app)
        assertNotNull("o relatório deveria estar pendente", report)
        val text = report!!.readText()
        assertTrue(text, text.contains("erro de teste"))
        assertTrue(text, text.contains("CrashLogTest"))
        assertTrue(text, text.contains("teste: abrindo um PDF de exemplo"))
        assertTrue(text, text.contains("Aparelho:"))
        assertTrue(CrashLog.reports(app).isNotEmpty())

        CrashLog.clearPending(app)
        assertNull(CrashLog.pendingReport(app))
    }
}
