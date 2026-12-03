package eu.kanade.tachiyomi.network.interceptor

import android.app.Activity
import android.content.Context
import android.view.View
import android.view.Window
import android.webkit.WebView
import android.widget.FrameLayout
import androidx.test.core.app.ApplicationProvider
import io.mockk.every
import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class WebViewWindowAttachmentTest {

    @Test
    fun `attachWebViewToWindow places non interactive sub quantization webview behind content root and detaches cleanly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val decorView = FrameLayout(context)
        val mainContent = View(context)
        decorView.addView(mainContent)

        val window = mockk<Window> {
            every { this@mockk.decorView } returns decorView
        }
        val activity = mockk<Activity> {
            every { this@mockk.window } returns window
        }
        val webView = WebView(context)

        CurrentActivityTracker.onActivityResumed(activity)
        try {
            val attached = attachWebViewToWindow(webView)
            assertTrue(attached)
            assertEquals(decorView, webView.parent)
            assertEquals(0, decorView.indexOfChild(webView))
            assertEquals(1, decorView.indexOfChild(mainContent))
            assertEquals(0.001f, webView.alpha, 0.0001f)
            assertFalse(webView.isClickable)
            assertFalse(webView.isFocusable)
            assertFalse(webView.isFocusableInTouchMode)

            detachWebViewFromWindow(webView)
            assertNull(webView.parent)
            assertEquals(0, decorView.indexOfChild(mainContent))
        } finally {
            CurrentActivityTracker.onActivityPaused(activity)
        }
    }
}
