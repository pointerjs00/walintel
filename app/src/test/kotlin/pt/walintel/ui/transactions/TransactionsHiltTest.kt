package pt.walintel.ui.transactions

import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import dagger.hilt.android.testing.BindValue
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import dagger.hilt.android.testing.UninstallModules
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.MainActivity
import pt.walintel.data.db.WalIntelDatabase
import pt.walintel.di.ImportModule
import pt.walintel.importing.Importer
import pt.walintel.platform.IncomingFile
import pt.walintel.platform.IncomingFiles
import pt.walintel.ui.importing.importResult
import javax.inject.Inject

/**
 * The production path: MainActivity, the real Hilt graph and the real shell. «Classificar agora»
 * pushes `TransactionsRoute(uncategorizedOnly)`, and the view model that Hilt creates inside that
 * nav entry (assisted factory + per-entry ViewModelStore) must start with that filter.
 */
@OptIn(ExperimentalTestApi::class)
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class, qualifiers = "w400dp-h860dp")
@UninstallModules(ImportModule::class)
class TransactionsHiltTest {
    @get:Rule(order = 0)
    val hilt = HiltAndroidRule(this)

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Inject lateinit var incoming: IncomingFiles

    @Inject lateinit var db: WalIntelDatabase

    @BindValue
    @JvmField
    val importer: Importer = Importer { _, _ -> importResult(added = 6, duplicates = 0, categorized = 4) }

    @Before
    fun setUp() {
        hilt.inject()
        runBlocking {
            db.categoryDao().insertAll(SampleCategories)
            db.transactionDao().insertAll(sampleItems().map { it.transaction })
        }
    }

    @Test
    fun classifyNowOpensTheMovementsFilteredToTheUncategorized() {
        incoming.offer(IncomingFile("extrato.xlsx", byteArrayOf(1)))
        compose.waitUntilAtLeastOneExists(hasText("Classificar agora"), timeoutMillis = 5_000)

        compose.onNodeWithText("Classificar agora").performClick()

        compose.waitUntilAtLeastOneExists(hasText("Cafe Central"), timeoutMillis = 5_000)
        compose.onNodeWithText("Fulano de Tal").assertIsDisplayed()
        compose.onNodeWithText("Pingo Doce M").assertDoesNotExist()
        compose.onNodeWithText("Limpar filtros").assertIsDisplayed()

        compose.onNodeWithText("Limpar filtros").performClick()
        compose.waitUntilAtLeastOneExists(hasText("Pingo Doce M"), timeoutMillis = 5_000)
    }
}
