package pt.walintel.ui.navigation

import androidx.navigation3.runtime.NavKey
import kotlinx.serialization.Serializable
import pt.walintel.data.LocalDateSerializer
import pt.walintel.data.TransactionFilter
import pt.walintel.data.YearMonthSerializer
import java.time.LocalDate
import java.time.YearMonth

@Serializable
data object HomeRoute : NavKey

/**
 * The movements list, opened with [filter] already applied (e.g. only the uncategorized). With a
 * [focusDay] it opens scrolled to that day (a day of Análise's calendar), once.
 */
@Serializable
data class TransactionsRoute(
    val filter: TransactionFilter = TransactionFilter(),
    @Serializable(with = LocalDateSerializer::class) val focusDay: LocalDate? = null,
) : NavKey

/** The month's analysis; the month is the one shared with Início (see WalIntelRoot). */
@Serializable
data object AnalysisRoute : NavKey

/** One category's detail for [month], pushed from Início (its bars and tips). */
@Serializable
data class CategoryDetailRoute(
    val categoryId: Long,
    @Serializable(with = YearMonthSerializer::class) val month: YearMonth,
) : NavKey

/** The animated recap of [month], pushed from its notification. */
@Serializable
data class RecapRoute(
    @Serializable(with = YearMonthSerializer::class) val month: YearMonth,
) : NavKey

@Serializable
data object SettingsRoute : NavKey

/** Pushed from Definições. */
@Serializable
data object CategoriesRoute : NavKey

/** Pushed from Definições. */
@Serializable
data object RulesRoute : NavKey

/** The import history, pushed from Definições. */
@Serializable
data object ImportsRoute : NavKey
