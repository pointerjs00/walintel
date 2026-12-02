package pt.walintel.ui.update

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.navigation3.runtime.rememberNavBackStack
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import pt.walintel.ui.home.sampleHomeState
import pt.walintel.ui.navigation.HomeRoute
import pt.walintel.ui.navigation.SettingsRoute
import pt.walintel.ui.navigation.WalIntelRoot
import pt.walintel.ui.settings.staticSettingsScreens
import pt.walintel.ui.theme.WalIntelTheme
import kotlin.test.assertEquals

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w400dp-h860dp")
class UpdateUiTest {
    @get:Rule
    val compose = createComposeRule()

    @Test
    fun theSettingsRowChecksForUpdates() {
        var checks = 0
        compose.setContent {
            WalIntelRoot(
                backStack = rememberNavBackStack(HomeRoute, SettingsRoute),
                settingsScreens = staticSettingsScreens(onCheckUpdates = { checks++ }),
            )
        }
        compose.onNodeWithText("Procurar atualizações").assertHasClickAction().performScrollTo().performClick()
        assertEquals(1, checks)
    }

    @Test
    fun theBannerUpdatesOrGoesAway() {
        var updates = 0
        var version by mutableStateOf<String?>("0.1.1")
        compose.setContent {
            WalIntelRoot(home = homeWithBanner(sampleHomeState(), version, onUpdate = { updates++ }, onDismiss = { version = null }))
        }
        compose.onNodeWithText("Há uma versão nova: 0.1.1").assertExists()
        compose.onNodeWithText("Atualizar").performClick()
        assertEquals(1, updates)

        compose.onNodeWithContentDescription("Dispensar").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Há uma versão nova: 0.1.1").assertDoesNotExist()
    }

    @Test
    fun theDialogButtonsCallBack() {
        var state by mutableStateOf<UpdateDialogState?>(UpdateDialogState.Available("0.1.1", "Notas sintéticas."))
        val calls = mutableListOf<String>()
        compose.setContent {
            WalIntelTheme {
                UpdateDialog(
                    state = state,
                    onUpdate = { calls += "update" },
                    onCancel = { calls += "cancel" },
                    onGrant = { calls += "grant" },
                    onDismiss = { calls += "dismiss" },
                )
            }
        }
        compose.onNodeWithText("Há uma versão nova: 0.1.1.").assertExists()
        compose.onNodeWithText("O que muda").assertExists()
        compose.onNodeWithText("Atualizar").performClick()
        compose.onNodeWithText("Agora não").performClick()

        state = UpdateDialogState.Downloading("0.1.1", 3_400_000, 8_200_000)
        compose.onNodeWithText("3,4 de 8,2 MB").assertExists()
        // The progress says what it is to accessibility services.
        compose.onNodeWithContentDescription("A descarregar a versão 0.1.1")
            .assert(SemanticsMatcher.keyIsDefined(SemanticsProperties.ProgressBarRangeInfo))
        compose.onNodeWithText("Cancelar").performClick()

        state = UpdateDialogState.NeedsPermission
        compose.onNodeWithText("Para atualizar, dá autorização à WalIntel para instalar apps.").assertExists()
        compose.onNodeWithText("Dar autorização").performClick()

        state = UpdateDialogState.UpToDate("0.1.0")
        compose.onNodeWithText("Estás na versão mais recente (0.1.0).").assertExists()

        state = UpdateDialogState.DownloadFailed(DownloadFailure.NETWORK)
        compose.onNodeWithText("O download falhou: a ligação falhou").assertExists()

        state = UpdateDialogState.CheckFailed
        compose.onNodeWithText("Não foi possível ver se há versão nova. Tenta mais tarde.").assertExists()

        state = UpdateDialogState.AvailableWithoutApk("0.1.1")
        compose.onNodeWithText("Há uma versão nova (0.1.1), mas ainda sem APK para instalar.").assertExists()

        // Installing may never hear back: it can be closed.
        state = UpdateDialogState.Installing("0.1.1")
        compose.onNodeWithText("Fechar").performClick()

        assertEquals(listOf("update", "dismiss", "cancel", "grant", "dismiss"), calls)
    }
}
