package pt.walintel.ui.wishlist.phone

import android.app.Application
import android.content.Intent
import android.webkit.WebView
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The in-app browser as Chrome has it: third-party cookies on (stores' checks live on other sites). */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class WebViewSetupTest {
    @Test
    fun theStoresViewAcceptsThirdPartyCookiesAndRunsScripts() {
        val view = WebView(ApplicationProvider.getApplicationContext<Application>())
        val accepted = mutableListOf<Pair<WebView, Boolean>>()
        configureStoreWebView(view) { v, accept -> accepted += v to accept }
        assertEquals(listOf(view to true), accepted)
        assertTrue(view.settings.javaScriptEnabled)
        assertTrue(view.settings.domStorageEnabled)
    }

    @Test
    fun openInChromeIsAViewOfTheAddress() {
        val intent = browserIntent("https://www.worten.pt/p/teclado-exemplo-k1")
        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("https://www.worten.pt/p/teclado-exemplo-k1", intent.dataString)
    }
}
