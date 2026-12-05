package pt.walintel.ui.wishlist.phone

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What `evaluateJavascript` hands back is the page's HTML as a JSON string (or `null`). */
class PageHostTest {
    @Test
    fun theJsonStringIsDecoded() {
        assertEquals("<html><p class=\"a\">34,99 €</p>\n</html>", decodeJsResult("\"<html><p class=\\\"a\\\">34,99 \\u20AC</p>\\n</html>\""))
    }

    @Test
    fun nothingIsNull() {
        assertNull(decodeJsResult("null"))
        assertNull(decodeJsResult(null))
        assertNull(decodeJsResult("not json"))
    }
}
