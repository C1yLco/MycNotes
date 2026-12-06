package com.philkes.notallyx.utils

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, sdk = [35])
class DiagnosticSourceLinkTest {
    @Test
    fun openingProjectSourceDoesNotSendDiagnosticsToGithub() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val chooser = context.createReportBugIntent("password=private", "private title", "private body")
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val target = checkNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_VIEW, target.action)
        assertEquals("https://github.com/C1yLco/MycNotes", target.dataString)
        assertNull(target.data?.query)
        assertNull(target.extras)
    }
}
