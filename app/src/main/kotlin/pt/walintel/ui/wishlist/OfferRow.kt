package pt.walintel.ui.wishlist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import pt.walintel.R
import pt.walintel.core.format.formatEuros
import pt.walintel.core.format.formatShortDay
import pt.walintel.ui.theme.tabular
import java.time.LocalDate

/**
 * One confirmed offer as a row of the stores' table. [priceCents] is the store's price,
 * [effectiveCents] that plus the shipping the store says (null while it is unknown, counted as 0):
 * the figure the table is sorted by, as in the lists and the notices.
 */
@Immutable
data class OfferRow(
    val id: Long,
    val store: String,
    val url: String,
    val priceCents: Long?,
    val shippingCents: Long?,
    val effectiveCents: Long?,
    val available: Boolean?,
    val cheapest: Boolean,
    val lastSuccessAt: Long?,
    /** The last reads failed and there has been no good one for a day. */
    val failing: Boolean = false,
    val failingSince: LocalDate? = null,
    /** The phone can read it («Atualizar»): read on the phone, typed by hand, or failing. */
    val needsPhone: Boolean = false,
) {
    /** Table order: priced and in stock first, then without price, sold out, and last those failing to be read. */
    val group: Int
        get() = when {
            failing -> 3
            available == false -> 2
            effectiveCents == null -> 1
            else -> 0
        }
}

object OfferTags {
    fun price(id: Long) = "offer-price-$id"
    fun open(id: Long) = "offer-open-$id"
    fun confirm(id: Long) = "offer-confirm-$id"
    fun reject(id: Long) = "offer-reject-$id"
    fun update(id: Long) = "offer-update-$id"
}

/**
 * A store of the table: its name, how long ago it was read (or that it cannot be), the price with
 * the shipping («portes ?» until known) or «Esgotado», and «Abrir na loja». The price is tappable
 * ([onEditPrice]) to type it by hand; «Atualizar» ([onUpdate]) shows when the phone can read it; the cheapest has a tinted background.
 */
@Composable
internal fun OfferRowItem(
    row: OfferRow,
    now: Long,
    editable: Boolean,
    onEditPrice: () -> Unit,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    onUpdate: () -> Unit = {},
) {
    val shape = RoundedCornerShape(16.dp)
    val tint = if (row.cheapest) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer
    Row(
        modifier.fillMaxWidth().clip(shape).background(tint).padding(start = 16.dp, top = 8.dp, end = 8.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                row.store,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (row.cheapest) FontWeight.SemiBold else null,
                modifier = Modifier.padding(top = 6.dp),
            )
            when {
                row.failing -> Text(
                    if (row.failingSince != null) {
                        stringResource(R.string.wishlist_read_failing, formatShortDay(row.failingSince))
                    } else {
                        stringResource(R.string.wishlist_read_failing_unknown)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
                row.lastSuccessAt != null -> Text(
                    stringResource(R.string.wishlist_ago, elapsedText(row.lastSuccessAt, now)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = onOpen, modifier = Modifier.testTag(OfferTags.open(row.id))) {
                    Text(stringResource(R.string.wishlist_open_store))
                }
                if (row.needsPhone) {
                    TextButton(onClick = onUpdate, modifier = Modifier.testTag(OfferTags.update(row.id))) {
                        Text(stringResource(R.string.wishlist_phone_update))
                    }
                }
            }
        }
        Column(
            Modifier
                .heightIn(min = 48.dp)
                .clickable(enabled = editable, role = Role.Button, onClick = onEditPrice)
                .testTag(OfferTags.price(row.id))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.End,
        ) {
            when {
                row.available == false -> Text(
                    stringResource(R.string.wishlist_sold_out),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                row.priceCents == null -> Text(
                    stringResource(R.string.wishlist_no_price),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                else -> {
                    Text(formatEuros(row.priceCents), style = MaterialTheme.typography.titleMedium.tabular())
                    Text(
                        if (row.shippingCents == null) {
                            stringResource(R.string.wishlist_shipping_unknown)
                        } else {
                            stringResource(R.string.wishlist_shipping_known, formatEuros(row.shippingCents))
                        },
                        style = MaterialTheme.typography.bodySmall.tabular(),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
