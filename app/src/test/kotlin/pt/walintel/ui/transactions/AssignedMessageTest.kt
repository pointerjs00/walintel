package pt.walintel.ui.transactions

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What the «É de…» snackbar says, in pt-PT plurals. */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class AssignedMessageTest {
    private val resources = ApplicationProvider.getApplicationContext<Application>().resources

    @Test
    fun countsWhatWasLeftOut() {
        assertEquals("1 compra marcada", assignedMessage(resources, 1, 0, 0))
        assertEquals("2 compras marcadas. 1 entrada ficou de fora.", assignedMessage(resources, 2, 1, 0))
        assertEquals("2 compras marcadas. 1 compra com reembolso ficou de fora.", assignedMessage(resources, 2, 0, 1))
        assertEquals(
            "2 compras marcadas. 1 entrada e 1 compra com reembolso ficaram de fora.",
            assignedMessage(resources, 2, 1, 1),
        )
        assertEquals("2 entradas e 3 compras com reembolso ficaram de fora.", assignedMessage(resources, 0, 2, 3))
        assertEquals("2 entradas ficaram de fora.", assignedMessage(resources, 0, 2, 0))
        assertNull(assignedMessage(resources, 0, 0, 0))
    }
}
