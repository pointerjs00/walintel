package pt.walintel.recap

import android.app.Application
import android.content.Intent
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.isSelectable
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.MainActivity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.data.testTransaction
import java.time.LocalDate
import java.time.YearMonth
import javax.inject.Inject

/**
 * The production path of the notification: MainActivity, the real shell and the Hilt view models.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w400dp-h860dp")
class RecapIntentHiltTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createEmptyComposeRule()

    @Inject lateinit var db: WalIntelDatabase

    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val october = YearMonth.of(2026, 10)
    private val november = YearMonth.of(2026, 11)

    @Before
    fun setUp() {
        hilt.inject()
        runBlocking {
            db.transactionDao().insertAll(
                listOf(
                    testTransaction("COMPRA OUTUBRO", -2_000, LocalDate.of(2026, 10, 30)),
                    testTransaction("COMPRA NOVEMBRO", -3_000, LocalDate.of(2026, 11, 30)),
                ),
            )
        }
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text), timeoutMillis = 10_000)

    private fun waitForHome() = compose.waitUntilAtLeastOneExists(hasContentDescription("Definições"), timeoutMillis = 10_000)

    /**
     * Taps the notification of [month] with the activity already open. ActivityScenario finds its
     * activity by the intent that started it, so that one goes back once the new one was handled.
     */
    private fun ActivityScenario<MainActivity>.tapNotification(month: YearMonth) = onActivity { activity ->
        val original = activity.intent
        InstrumentationRegistry.getInstrumentation().callActivityOnNewIntent(activity, recapIntent(app, month))
        activity.intent = original
    }

    private fun close() {
        compose.onNodeWithContentDescription("Fechar").performClick()
        waitForHome()
        compose.waitForIdle()
        compose.onNodeWithText("Como correu", substring = true).assertDoesNotExist()
    }

    @Test
    fun theNotificationOpensTheRecapOnceEvenIfTheActivityIsRecreated() {
        ActivityScenario.launch<MainActivity>(recapIntent(app, november)).use { scenario ->
            waitFor("Como correu novembro")
            waitFor("30,00 €")
            close()

            scenario.recreate()

            waitForHome()
            compose.waitForIdle()
            compose.onNodeWithText("Como correu novembro").assertDoesNotExist()
        }
    }

    @Test
    fun withTheAppOpenTheNotificationOpensItsMonth() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitForHome()
            compose.onNodeWithText("Como correu novembro").assertDoesNotExist()

            for (month in listOf(october to "outubro", november to "novembro")) {
                scenario.tapNotification(month.first)
                waitFor("Como correu ${month.second}")
            }
            // The newer request replaced the older one, instead of piling up.
            close()
        }
    }

    @Test
    fun reopeningFromRecentsDoesNotOpenItAgain() {
        val intent = recapIntent(app, november).addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY)
        ActivityScenario.launch<MainActivity>(intent).use {
            waitForHome()
            compose.waitForIdle()
            compose.onNodeWithText("Como correu novembro").assertDoesNotExist()
        }
    }

    @Test
    fun aMalformedMonthIsIgnored() {
        val intent = recapIntent(app, november)
        intent.replaceExtras(null as android.os.Bundle?)
        intent.putExtra("pt.walintel.extra.RECAP_MONTH", "ontem")
        ActivityScenario.launch<MainActivity>(intent).use {
            waitForHome()
            compose.onNodeWithText("Como correu", substring = true).assertDoesNotExist()
        }
    }

    @Test
    fun seeTheAnalysisOpensItOnThatMonthEvenFromTheAnalysisTab() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            waitForHome()
            compose.onNode(hasText("Análise") and isSelectable()).performClick()
            waitFor("Novembro 2026")
            scenario.tapNotification(october)
            waitFor("Como correu outubro")
            waitFor("Seguinte")
            repeat(3) {
                compose.onNodeWithText("Seguinte").performClick()
                compose.waitForIdle()
            }

            compose.onNodeWithText("Ver a análise").performClick()

            waitFor("Outubro 2026")
            compose.onNodeWithText("Como correu outubro").assertDoesNotExist()
        }
    }
}
