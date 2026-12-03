package pt.walintel.ui.components

import androidx.annotation.StringRes
import pt.walintel.R
import pt.walintel.core.statement.Account

/** The account's name: «Conta à ordem» or «Cartão refeição». */
@get:StringRes
internal val Account.label: Int
    get() = when (this) {
        Account.CHECKING -> R.string.account_checking
        Account.MEAL_CARD -> R.string.account_meal_card
    }

/** The symbol that marks the meal card's movements. */
internal const val MEAL_CARD_SYMBOL = "credit_card"

/** The account's symbol, e.g. in the account filter. */
internal val Account.symbol: String
    get() = when (this) {
        Account.CHECKING -> "account_balance"
        Account.MEAL_CARD -> MEAL_CARD_SYMBOL
    }
