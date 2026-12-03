package pt.walintel.ui.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import java.util.Locale
import kotlin.math.abs

/**
 * The article a person's name takes in a sentence: «a Mãe», «o Pai». Only the family words the
 * app knows get one; any other name goes without («Contas certas com Inês»), which is never wrong.
 */
internal enum class Article { FEMININE, MASCULINE, NONE }

private val Pt = Locale.forLanguageTag("pt-PT")

private val FeminineWords = setOf(
    "mãe", "mae", "avó", "tia", "irmã", "mana", "prima", "madrinha", "filha", "sogra", "namorada",
    "mulher", "esposa", "cunhada", "sobrinha", "neta", "amiga", "vizinha", "madrasta",
)

private val MasculineWords = setOf(
    "pai", "avô", "tio", "irmão", "mano", "primo", "padrinho", "filho", "sogro", "namorado",
    "marido", "esposo", "cunhado", "sobrinho", "neto", "amigo", "vizinho", "padrasto",
)

/** By the first word of [name] (e.g. «Avó Rosa» is feminine). */
internal fun articleOf(name: String): Article {
    val first = name.trim().substringBefore(' ').lowercase(Pt)
    return when (first) {
        in FeminineWords -> Article.FEMININE
        in MasculineWords -> Article.MASCULINE
        else -> Article.NONE
    }
}

@StringRes
private fun Article.pick(@StringRes feminine: Int, @StringRes masculine: Int, @StringRes none: Int): Int = when (this) {
    Article.FEMININE -> feminine
    Article.MASCULINE -> masculine
    Article.NONE -> none
}

/**
 * Where the user stands with [name]: «A Mãe deve-te 23,40 €» ([balanceCents] > 0), «Contas certas
 * com a Mãe» (0) or «Deves 5,00 € à Mãe» (< 0, paid too much).
 */
@Composable
fun settleText(name: String, balanceCents: Long): String {
    val article = articleOf(name)
    val amount = formatEuros(abs(balanceCents))
    return when {
        balanceCents > 0 -> stringResource(article.pick(R.string.settle_owes_f, R.string.settle_owes_m, R.string.settle_owes_n), name, amount)
        balanceCents == 0L -> stringResource(article.pick(R.string.settle_even_f, R.string.settle_even_m, R.string.settle_even_n), name)
        else -> stringResource(article.pick(R.string.settle_overpaid_f, R.string.settle_overpaid_m, R.string.settle_overpaid_n), name, amount)
    }
}

/** «De: Mãe · parte dela 30,00 €»: whose a purchase is, and their part of it. */
@Composable
fun personShareText(name: String, shareCents: Long): String = stringResource(
    articleOf(name).pick(R.string.person_share_f, R.string.person_share_m, R.string.person_share_n),
    name,
    formatEuros(shareCents),
)

/** «Parte dela», the field of [name]'s part of a purchase. */
@Composable
fun personShareLabel(name: String): String =
    stringResource(articleOf(name).pick(R.string.person_share_label_f, R.string.person_share_label_m, R.string.person_share_label_n))

/** What «Sempre» does for credits from [from]: they become [name]'s payments. */
@Composable
fun personRuleText(from: String, name: String): String = stringResource(
    articleOf(name).pick(R.string.person_rule_text_f, R.string.person_rule_text_m, R.string.person_rule_text_n),
    from,
    name,
)
