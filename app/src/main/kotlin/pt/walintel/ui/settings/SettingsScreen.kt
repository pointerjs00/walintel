package pt.walintel.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import pt.walintel.BuildConfig
import pt.walintel.R
import pt.walintel.ui.components.ConnectedChoice
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.components.entrance
import pt.walintel.ui.navigation.ScreenHeader
import pt.walintel.ui.navigation.sharedTitle
import pt.walintel.ui.recap.RecapSwitch
import pt.walintel.ui.theme.ThemeMode
import pt.walintel.ui.update.UpdateViewModel
import pt.walintel.ui.update.activityUpdateViewModel

/** Shared-title keys: a row here and the title of the screen it opens. */
object SharedTitles {
    const val CATEGORIES = "categories"
    const val RULES = "rules"
    const val IMPORTS = "imports"
    const val WISHLIST_SERVER = "wishlist-server"
}

@Composable
fun SettingsDestination(
    contentPadding: PaddingValues,
    onBack: () -> Unit,
    onOpenCategories: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenImports: () -> Unit,
    onOpenWishlistServer: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
    updates: UpdateViewModel = activityUpdateViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val update by updates.state.collectAsStateWithLifecycle()
    SettingsScreen(
        state = state,
        contentPadding = contentPadding,
        versionName = BuildConfig.VERSION_NAME,
        onBack = onBack,
        onThemeMode = { viewModel.setThemeMode(it) },
        onOpenCategories = onOpenCategories,
        onOpenRules = onOpenRules,
        onOpenImports = onOpenImports,
        onOpenWishlistServer = onOpenWishlistServer,
        onCheckUpdates = updates::checkNow,
        checkingUpdates = update.checking,
        tipActions = remember(viewModel) {
            TipSettingsActions(
                onSmallSpend = viewModel::setSmallSpend,
                onPaceMinAverage = viewModel::setPaceMinAverage,
                onWeekdayFactor = viewModel::setWeekdayFactor,
                onReset = viewModel::resetTips,
            )
        },
        recapSwitch = { RecapSwitch() },
        appLockSwitch = { AppLockSwitch() },
    )
}

/**
 * Definições: appearance, privacy (the [appLockSwitch]), organization (categories and rules), tips (their thresholds, the
 * [recapSwitch] and bringing the dismissed ones back), data and about.
 */
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    contentPadding: PaddingValues,
    versionName: String,
    onBack: () -> Unit,
    onThemeMode: (ThemeMode) -> Unit,
    onOpenCategories: () -> Unit,
    onOpenRules: () -> Unit,
    onOpenImports: () -> Unit,
    onCheckUpdates: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenWishlistServer: () -> Unit = {},
    checkingUpdates: Boolean = false,
    tipActions: TipSettingsActions = TipSettingsActions(),
    recapSwitch: @Composable () -> Unit = {},
    appLockSwitch: @Composable () -> Unit = {},
) {
    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(contentPadding)
            .padding(bottom = 16.dp),
    ) {
        ScreenHeader(stringResource(R.string.settings_title), onBack = onBack)
        Column(
            Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Group(stringResource(R.string.settings_appearance), index = 0) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(R.string.settings_theme), style = MaterialTheme.typography.titleMedium)
                    ConnectedChoice(
                        options = ThemeMode.entries,
                        selected = state.themeMode,
                        onSelect = onThemeMode,
                        label = { stringResource(it.label) },
                    )
                }
            }
            Group(stringResource(R.string.settings_privacy), index = 1) {
                appLockSwitch()
            }
            Group(stringResource(R.string.settings_organization), index = 2) {
                SettingsRow(
                    icon = "category",
                    title = stringResource(R.string.categories_title),
                    detail = stringResource(R.string.settings_categories_detail),
                    sharedKey = SharedTitles.CATEGORIES,
                    onClick = onOpenCategories,
                )
                RowDivider()
                SettingsRow(
                    icon = "rule",
                    title = stringResource(R.string.rules_title),
                    detail = stringResource(R.string.settings_rules_detail),
                    sharedKey = SharedTitles.RULES,
                    onClick = onOpenRules,
                )
            }
            Group(stringResource(R.string.analysis_tips), index = 3) {
                TipThresholdRows(state, tipActions)
                RowDivider()
                recapSwitch()
                RowDivider()
                ResetTipsRow(state.dismissedTips, tipActions.onReset)
            }
            Group(stringResource(R.string.settings_data), index = 4) {
                SettingsRow(
                    icon = "history",
                    title = stringResource(R.string.settings_imports),
                    detail = pluralStringResource(R.plurals.settings_imports_detail, state.importCount, state.importCount),
                    sharedKey = SharedTitles.IMPORTS,
                    onClick = onOpenImports,
                )
                RowDivider()
                SettingsRow(
                    icon = "dns",
                    title = stringResource(R.string.wishlist_server_title),
                    detail = stringResource(R.string.settings_wishlist_server_detail),
                    sharedKey = SharedTitles.WISHLIST_SERVER,
                    onClick = onOpenWishlistServer,
                )
            }
            Group(stringResource(R.string.settings_about), index = 5) {
                SettingsRow(icon = "info", title = stringResource(R.string.settings_version), detail = versionName)
                RowDivider()
                // The answer comes in the update dialog, drawn over the whole app.
                SettingsRow(
                    icon = "system_update",
                    title = stringResource(R.string.settings_check_updates),
                    detail = if (checkingUpdates) stringResource(R.string.settings_check_updates_checking) else null,
                    onClick = onCheckUpdates,
                    // It answers in a dialog; it does not open a screen.
                    chevron = false,
                )
            }
        }
    }
}

private val ThemeMode.label: Int
    get() = when (this) {
        ThemeMode.DARK -> R.string.settings_theme_dark
        ThemeMode.LIGHT -> R.string.settings_theme_light
        ThemeMode.SYSTEM -> R.string.settings_theme_system
    }

@Composable
private fun Group(title: String, index: Int, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.entrance(index)) {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 8.dp).semantics { heading() },
        )
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(content = content)
        }
    }
}

/** Between two rows of a group, starting where their texts do. */
@Composable
internal fun RowDivider() {
    HorizontalDivider(Modifier.padding(start = 56.dp), color = MaterialTheme.colorScheme.outlineVariant)
}

/**
 * A row of a group: an icon, a title, an optional detail and, when it opens something, a chevron.
 */
@Composable
internal fun SettingsRow(
    icon: String,
    title: String,
    detail: String? = null,
    sharedKey: String? = null,
    enabled: Boolean = true,
    chevron: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null && enabled) Modifier.clickable(onClick = onClick) else Modifier)
            .alpha(if (enabled) 1f else 0.5f)
            .then(if (enabled) Modifier else Modifier.semantics(mergeDescendants = true) { disabled() })
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Symbol(icon, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyLarge,
                modifier = if (sharedKey != null) Modifier.sharedTitle(sharedKey) else Modifier,
            )
            if (detail != null) {
                Spacer(Modifier.height(2.dp))
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (onClick != null && chevron) Symbol("chevron_right", tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
