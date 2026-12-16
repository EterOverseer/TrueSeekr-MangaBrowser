package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.browser.AdBlockEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @Test
    fun `read TrueSeekr Browser app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("TrueSeekr Browser", appName)
    }

    @Test
    fun `bundled ad hosts asset loads and blocks known ad trackers`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val engine = AdBlockEngine.fromAssets(context)
        assertTrue(engine.hostCount() > 100)
        assertTrue(
            engine.shouldBlockRequest(
                pageUrl = "https://example.com/article",
                requestUrl = "https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js",
                isForMainFrame = false,
            ),
        )
        assertFalse(
            engine.shouldBlockRequest(
                pageUrl = "https://example.com/article",
                requestUrl = "https://cdn.example.com/app.js",
                isForMainFrame = false,
            ),
        )
    }
}
