package pt.walintel.ui.tips

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatFactor
import pt.walintel.core.format.formatMonthName
import pt.walintel.core.format.formatWeekday
import pt.walintel.core.format.titleCase
import pt.walintel.core.tips.BudgetLevel
import pt.walintel.core.tips.PaceBasis
import pt.walintel.core.tips.Tip
import pt.walintel.core.tips.budgetPercent
import pt.walintel.data.db.CategoryEntity
import java.time.DayOfWeek
import java.time.YearMonth

/** The sentence for [tip], with category names from [categories] (archived ones included). */
@Composable
fun tipText(tip: Tip, categories: Map<Long, CategoryEntity>): String {
    fun name(id: Long) = categories[id]?.name.orEmpty()
    return when (tip) {
        is Tip.Pace -> paceText(tip, name(tip.categoryId))
        is Tip.BudgetWarning -> when (tip.level) {
            BudgetLevel.WARN_80 -> stringResource(
                R.string.tip_budget_warning,
                budgetPercent(tip.spentCents, tip.limitCents) ?: 0,
                name(tip.categoryId),
                inlineEuros(tip.spentCents),
                inlineEuros(tip.limitCents),
            )
            BudgetLevel.AT_LIMIT -> stringResource(
                R.string.tip_budget_at_limit,
                name(tip.categoryId),
                inlineEuros(tip.limitCents),
            )
            BudgetLevel.OVER_100 -> stringResource(
                R.string.tip_budget_over,
                name(tip.categoryId),
                inlineEuros(tip.spentCents),
                inlineEuros(tip.limitCents),
            )
        }
        is Tip.RecurringRise -> stringResource(
            R.string.tip_recurring_rise,
            counterpartName(tip.recurringKey),
            inlineEuros(tip.previousCents),
            inlineEuros(tip.lastCents),
            tip.percent,
        )
        is Tip.RecurringSummary ->
            pluralStringResource(R.plurals.tip_recurring_summary, tip.count, tip.count, inlineEuros(tip.annualCents))
        is Tip.Weekday -> stringResource(
            // Sábado and domingo are masculine («Ao sábado»); the -feira days are feminine («À segunda-feira»).
            if (tip.day == DayOfWeek.SATURDAY || tip.day == DayOfWeek.SUNDAY) {
                R.string.tip_weekday_masculine
            } else {
                R.string.tip_weekday_feminine
            },
            formatWeekday(tip.day),
            formatFactor(tip.ratio),
        )
        is Tip.SmallSpendsTip ->
            stringResource(R.string.tip_small_spends, inlineEuros(tip.totalCents), inlineEuros(tip.annualProjectionCents))
        is Tip.Betting -> stringResource(
            R.string.tip_betting,
            inlineEuros(tip.monthNetCents, signed = true),
            inlineEuros(tip.allTimeNetCents, signed = true),
        )
    }
}

@Composable
private fun paceText(tip: Tip.Pace, category: String): String {
    val spent = inlineEuros(tip.spentCents)
    val compare = inlineEuros(tip.compareCents)
    val days = tip.daysLeft
    return when (tip.basis) {
        PaceBasis.PREVIOUS_MONTH -> {
            val previous = formatMonthName(tip.month.minusMonths(1))
            if (days > 0) {
                pluralStringResource(R.plurals.tip_pace_previous, days, category, spent, previous, compare, days)
            } else {
                stringResource(R.string.tip_pace_previous_last_day, category, spent, previous, compare)
            }
        }
        PaceBasis.AVERAGE -> if (days > 0) {
            pluralStringResource(R.plurals.tip_pace_average, days, category, spent, compare, days)
        } else {
            stringResource(R.string.tip_pace_average_last_day, category, spent, compare)
        }
    }
}

/**
 * [formatEuros] for an amount inside a sentence: the space before «€» does not break, so the
 * line never ends between the number and its currency.
 */
fun inlineEuros(cents: Long, signed: Boolean = false): String = formatEuros(cents, signed).replace(' ', '\u00A0')

/** A merchant's or fixed cost's name: its key without the `M:`/`C:` prefix, title-cased. */
fun counterpartName(key: String): String = titleCase(key.removePrefix("M:").removePrefix("C:"))

/** The Material Symbol for [tip]. */
fun tipIcon(tip: Tip): String = when (tip) {
    is Tip.Pace -> "speed"
    is Tip.BudgetWarning -> "savings"
    is Tip.RecurringRise -> "trending_up"
    is Tip.RecurringSummary -> "event_repeat"
    is Tip.Weekday -> "calendar_month"
    is Tip.SmallSpendsTip -> "local_cafe"
    is Tip.Betting -> "casino"
}

/**
 * Where «Ver» takes [tip] when it is about one category: that category's detail for the tip's
 * month. Null for the others, which open Análise.
 */
fun Tip.categoryTarget(): Pair<Long, YearMonth>? = when (this) {
    is Tip.Pace -> categoryId to month
    is Tip.BudgetWarning -> categoryId to month
    else -> null
}

/** The small label over [tip] on a highlight card: what the tip is about. */
@Composable
fun tipEyebrow(tip: Tip): String = stringResource(
    when (tip) {
        is Tip.Pace -> R.string.home_tip_kind_pace
        is Tip.BudgetWarning -> R.string.home_tip_kind_budget
        is Tip.RecurringRise, is Tip.RecurringSummary -> R.string.home_tip_kind_fixed
        is Tip.Weekday -> R.string.home_tip_kind_weekday
        is Tip.SmallSpendsTip -> R.string.home_tip_kind_small
        is Tip.Betting -> R.string.home_tip_kind_betting
    },
)
