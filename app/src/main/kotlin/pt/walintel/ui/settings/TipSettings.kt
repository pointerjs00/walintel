package pt.walintel.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SliderState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.ui.components.EuroSheet
import pt.walintel.ui.components.Symbol
import pt.walintel.ui.theme.tabular
import kotlin.math.roundToInt

/** What the rows of the «Dicas» group do. The weekday factor is in tenths (18 is 1,8×). */
@Immutable
class TipSettingsActions(
    val onSmallSpend: (cents: Long) -> Unit = {},
    val onPaceMinAverage: (cents: Long) -> Unit = {},
    val onWeekdayFactor: (tenths: Int) -> Unit = {},
    val onReset: () -> Unit = {},
)

private enum class EuroThreshold { SMALL_SPEND, PACE }

/**
 * From which values the tips speak: the two amounts (each opens an [EuroSheet]) and the weekday
 * factor.
 */
@Composable
internal fun TipThresholdRows(state: SettingsUiState, actions: TipSettingsActions) {
    var editing by rememberSaveable { mutableStateOf<EuroThreshold?>(null) }
    SettingsRow(
        icon = "local_cafe",
        title = stringResource(R.string.settings_small_spend),
        detail = formatEuros(state.thresholds.smallSpendCents),
        onClick = { editing = EuroThreshold.SMALL_SPEND },
        chevron = false,
    )
    RowDivider()
    SettingsRow(
        icon = "speed",
        title = stringResource(R.string.settings_pace),
        detail = formatEuros(state.thresholds.paceMinAverageCents),
        onClick = { editing = EuroThreshold.PACE },
        chevron = false,
    )
    RowDivider()
    WeekdayFactorRow(state.thresholds.weekdayFactor, actions.onWeekdayFactor)

    when (editing) {
        EuroThreshold.SMALL_SPEND -> ThresholdSheet(
            title = stringResource(R.string.settings_small_spend),
            explanation = stringResource(R.string.settings_small_spend_explanation),
            currentCents = state.thresholds.smallSpendCents,
            onSave = actions.onSmallSpend,
            onDismiss = { editing = null },
        )
        EuroThreshold.PACE -> ThresholdSheet(
            title = stringResource(R.string.settings_pace),
            explanation = stringResource(R.string.settings_pace_explanation),
            currentCents = state.thresholds.paceMinAverageCents,
            onSave = actions.onPaceMinAverage,
            onDismiss = { editing = null },
        )
        null -> Unit
    }
}

/** «Voltar a mostrar as dicas dispensadas», off when there are none. */
@Composable
internal fun ResetTipsRow(dismissedTips: Int, onReset: () -> Unit) {
    SettingsRow(
        icon = "restart_alt",
        title = stringResource(R.string.settings_reset_tips),
        detail = if (dismissedTips == 0) {
            stringResource(R.string.settings_reset_tips_none)
        } else {
            pluralStringResource(R.plurals.settings_reset_tips_detail, dismissedTips, dismissedTips)
        },
        enabled = dismissedTips > 0,
        onClick = onReset,
        chevron = false,
    )
}

@Composable
private fun ThresholdSheet(
    title: String,
    explanation: String,
    currentCents: Long,
    onSave: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    EuroSheet(
        label = stringResource(R.string.settings_threshold_amount),
        currentCents = currentCents,
        onSave = onSave,
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            Text(explanation, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private const val MIN_FACTOR_TENTHS = 12
private const val MAX_FACTOR_TENTHS = 30

/**
 * «Dia caro a partir de»: 1,2× to 3,0× in steps of 0,1. The slider counts tenths, so every stop is
 * a whole number and nothing drifts. It moves on its own while dragged and [onChange] only gets
 * the value it is left at.
 */
@Composable
private fun WeekdayFactorRow(factor: Double, onChange: (tenths: Int) -> Unit) {
    val stored = (factor * 10).roundToInt().coerceIn(MIN_FACTOR_TENTHS, MAX_FACTOR_TENTHS)
    val slider = remember(stored) {
        SliderState(
            value = stored.toFloat(),
            steps = MAX_FACTOR_TENTHS - MIN_FACTOR_TENTHS - 1,
            trackRange = MIN_FACTOR_TENTHS.toFloat()..MAX_FACTOR_TENTHS.toFloat(),
        )
    }
    val tenths = slider.value.roundToInt()
    val value = "${tenths / 10},${tenths % 10}"
    val title = stringResource(R.string.settings_weekday)
    val spoken = stringResource(R.string.settings_weekday_spoken, value)
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Symbol("calendar_month", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                // The slider says the title and the value.
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f).clearAndSetSemantics {},
                )
                Text(
                    stringResource(R.string.settings_weekday_value, value),
                    style = MaterialTheme.typography.titleMedium.tabular(),
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            Text(
                stringResource(R.string.settings_weekday_detail),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Slider(
                state = slider,
                onValueChange = { slider.value = it },
                onValueChangeFinished = { onChange(slider.value.roundToInt()) },
                colors = SliderDefaults.colors(
                    activeTickColor = MaterialTheme.colorScheme.onPrimary,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    inactiveTickColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier.semantics {
                    contentDescription = title
                    stateDescription = spoken
                },
            )
        }
    }
}
