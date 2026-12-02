package pt.walintel.di

import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

class ApplicationScopeTest {
    @Test
    fun failingChildIsReportedAndDoesNotKillTheScope() = runTest {
        val errors = mutableListOf<Throwable>()
        val scope = createApplicationScope(StandardTestDispatcher(testScheduler)) { errors += it }

        scope.launch { error("seeding failed") }.join()

        assertEquals(1, errors.size)
        assertIs<IllegalStateException>(errors.single())
        assertTrue(scope.isActive)
        var ranAfter = false
        scope.launch { ranAfter = true }.join()
        assertTrue(ranAfter)
    }
}
