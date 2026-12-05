package pt.walintel.wishlist

import android.app.Application
import android.appwidget.AppWidgetManager
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import pt.walintel.R
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
class PhoneReadWidgetTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val shadow = shadowOf(AppWidgetManager.getInstance(app))
    private val id = shadow.createWidget(PhoneReadWidgetReceiver::class.java, R.layout.widget_phone_read)

    private fun text() = shadow.getViewFor(id).findViewById<TextView>(R.id.widget_text).text.toString()

    @Test
    fun threeDueShowTheCount() {
        PhoneReadWidget.update(app, 3)
        assertEquals("3 preços por confirmar", text())
    }

    @Test
    fun oneDueUsesTheSingular() {
        PhoneReadWidget.update(app, 1)
        assertEquals("1 preço por confirmar", text())
    }

    @Test
    fun nothingDueSaysPricesAreUpToDate() {
        PhoneReadWidget.update(app, 0)
        assertEquals("Preços em dia", text())
    }

    private fun actionVisibility() = shadow.getViewFor(id).findViewById<TextView>(R.id.widget_action).visibility

    @Test
    fun theUpdateActionShowsOnlyWhileSomethingIsDue() {
        PhoneReadWidget.update(app, 3)
        assertEquals(android.view.View.VISIBLE, actionVisibility())
        assertEquals("Atualizar", shadow.getViewFor(id).findViewById<TextView>(R.id.widget_action).text.toString())
        PhoneReadWidget.update(app, 0)
        assertEquals(android.view.View.GONE, actionVisibility())
    }

    @Test
    fun theWholeWidgetOpensThePhoneRead() {
        PhoneReadWidget.update(app, 2)
        val root = shadow.getViewFor(id).findViewById<android.view.View>(R.id.widget_root)
        assertTrue(root.performClick())
        val intent = shadowOf(app).nextStartedActivity
        assertTrue(intent.getBooleanExtra(WishlistNotifier.EXTRA_PHONE_READ, false))
    }
}
