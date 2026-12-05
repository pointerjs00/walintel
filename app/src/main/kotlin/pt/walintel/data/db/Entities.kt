package pt.walintel.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation
import pt.walintel.core.analysis.RecurringState
import pt.walintel.core.rules.CategoryType
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.wishlist.DiscoveryState
import pt.walintel.core.wishlist.ListDto
import pt.walintel.core.wishlist.OfferDto
import pt.walintel.core.wishlist.OfferSource
import pt.walintel.core.wishlist.OfferState
import pt.walintel.core.wishlist.ProductDto
import pt.walintel.core.wishlist.ProductStatus
import pt.walintel.core.wishlist.ReadMode
import java.time.LocalDate

// Enums are stored by name (Room's default); LocalDate as epochDay (see Converters).

/**
 * [key] names a default category the app looks up (e.g.
 * [MEAL_ALLOWANCE_KEY][pt.walintel.core.rules.MEAL_ALLOWANCE_KEY]); null for the user's own and for
 * the defaults created before version 3.
 */
@Entity(tableName = "categories", indices = [Index(value = ["key"], unique = true)])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val icon: String,
    val colorIndex: Int,
    val type: CategoryType,
    val sortOrder: Int,
    val isBetting: Boolean = false,
    val archived: Boolean = false,
    @ColumnInfo(defaultValue = "NULL") val key: String? = null,
)

@Entity(
    tableName = "rules",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("categoryId")],
)
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val text: String,
    val field: RuleField,
    val kind: TransactionKind?,
    val categoryId: Long,
    val priority: Int,
    val origin: RuleOrigin,
    val createdAt: Long,
)

@Entity(tableName = "imports")
data class ImportEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val fileName: String,
    val importedAt: Long,
    val read: Int,
    val added: Int,
    val duplicates: Int,
    val invalid: Int,
    val fromDate: LocalDate?,
    val toDate: LocalDate?,
    @ColumnInfo(defaultValue = "CHECKING") val account: Account = Account.CHECKING,
)

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.SET_NULL,
        ),
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["personId"],
            onDelete = ForeignKey.SET_NULL,
        ),
    ],
    indices = [
        Index(value = ["key"], unique = true),
        Index(value = ["bookingDate", "orderInDay"]),
        Index(value = ["categoryId"]),
        Index(value = ["account"]),
        Index(value = ["personId"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val bookingDate: LocalDate,
    val valueDate: LocalDate,
    val description: String,
    val amountCents: Long,
    val balanceAfterCents: Long,
    val kind: TransactionKind,
    val merchant: String,
    val counterparty: String?,
    val code: String?,
    val categoryId: Long?,
    val categoryManual: Boolean,
    val note: String?,
    val ordererName: String?,
    val ordererAccount: String?,
    val beneficiaryName: String?,
    val descriptor1: String?,
    val descriptor2: String?,
    val reference: String?,
    val key: String,
    val orderInDay: Int,
    val importId: Long,
    /** normalize(description + counterparty + note); see [pt.walintel.data.searchTextFor]. */
    val searchText: String,
    @ColumnInfo(defaultValue = "CHECKING") val account: Account = Account.CHECKING,
    /** Whose this movement is: a purchase (or part of one) they owe, or a payment from them. */
    val personId: Long? = null,
    /** The part of a purchase that [personId] owes; null is the whole amount. */
    val personShareCents: Long? = null,
)

/** Someone the user settles up with. Names are unique, ignoring (ASCII) case. */
@Entity(tableName = "people", indices = [Index(value = ["name"], unique = true)])
data class PersonEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
)

/**
 * New credits whose [counterpartyKey] ([pt.walintel.core.analysis.counterpartyKey]) matches are
 * payments from [personId]; applied on import. Deleting the person deletes their rules.
 */
@Entity(
    tableName = "person_rules",
    foreignKeys = [
        ForeignKey(
            entity = PersonEntity::class,
            parentColumns = ["id"],
            childColumns = ["personId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("personId")],
)
data class PersonRuleEntity(
    @PrimaryKey val counterpartyKey: String,
    val personId: Long,
)

/** The monthly spending limit of a category; goes with the category. */
@Entity(
    tableName = "budgets",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class BudgetEntity(
    @PrimaryKey val categoryId: Long,
    val limitCents: Long,
)

/**
 * Credit [creditId] refunds debit [expenseId] (a credit refunds at most one expense; an expense
 * may have several). Deleting either movement deletes the link.
 */
@Entity(
    tableName = "refund_links",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["creditId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["expenseId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("expenseId")],
)
data class RefundLinkEntity(
    @PrimaryKey val creditId: Long,
    val expenseId: Long,
)

/** What the user said about the fixed cost [key] (see `pt.walintel.core.analysis`). */
@Entity(tableName = "recurring_states")
data class RecurringStateEntity(
    @PrimaryKey val key: String,
    val state: RecurringState,
)

/** A tip the user dismissed, by its stable [key]; [dismissedAt] in epoch millis. */
@Entity(tableName = "dismissed_tips")
data class DismissedTipEntity(
    @PrimaryKey val key: String,
    val dismissedAt: Long,
)

data class TransactionWithCategory(
    @Embedded val transaction: TransactionEntity,
    @Relation(parentColumn = "categoryId", entityColumn = "id")
    val category: CategoryEntity?,
)

data class RuleWithCategory(
    @Embedded val rule: RuleEntity,
    @Relation(parentColumn = "categoryId", entityColumn = "id")
    val category: CategoryEntity,
)

// ---------- Wishlist (a copy of what the user's server holds; see pt.walintel.core.wishlist) ----------

@Entity(tableName = "wish_lists")
data class WishListEntity(
    @PrimaryKey val id: Long,
    val name: String,
    val icon: String,
    val color: Int,
    val position: Int,
)

@Entity(tableName = "wish_products", indices = [Index("listId")])
data class WishProductEntity(
    @PrimaryKey val id: Long,
    val listId: Long,
    val name: String,
    val brand: String?,
    val ean: String?,
    val mpn: String?,
    val imageUrl: String?,
    val notes: String?,
    val priority: Int,
    val targetPriceCents: Long?,
    val status: ProductStatus,
    val statusChangedAt: Long,
    val createdAt: Long,
    val discovery: DiscoveryState,
)

@Entity(tableName = "wish_offers", indices = [Index("productId")])
data class WishOfferEntity(
    @PrimaryKey val id: Long,
    val productId: Long,
    val url: String,
    val store: String,
    val priceCents: Long?,
    val previousPriceCents: Long?,
    val shippingCents: Long?,
    val currency: String,
    val available: Boolean?,
    val variant: String?,
    val state: OfferState,
    val source: OfferSource,
    val mode: ReadMode,
    val lastReadAt: Long?,
    val lastSuccessAt: Long?,
    val lastError: String?,
    val priceChangedAt: Long? = null,
)

/**
 * The movement the user marked as the purchase of a wishlist product. Lives only on the phone
 * (financial data never goes to the server); deleting the movement deletes the link.
 */
@Entity(
    tableName = "wish_purchase_links",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transactionId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("transactionId")],
)
data class PurchaseLinkEntity(
    @PrimaryKey val productId: Long,
    val transactionId: Long,
)

fun ListDto.toEntity() = WishListEntity(id, name, icon, color, position)

fun ProductDto.toEntity() = WishProductEntity(
    id, listId, name, brand, ean, mpn, imageUrl, notes, priority, targetPriceCents, status,
    statusChangedAt, createdAt, discovery,
)

fun WishProductEntity.toDto() = ProductDto(
    id, listId, name, brand, ean, mpn, imageUrl, notes, priority, targetPriceCents, status,
    statusChangedAt, createdAt, discovery,
)

fun WishOfferEntity.toDto() = OfferDto(
    id, productId, url, store, priceCents, previousPriceCents, shippingCents, currency, available,
    variant, state, source, mode, lastReadAt, lastSuccessAt, lastError, priceChangedAt,
)

fun OfferDto.toEntity() = WishOfferEntity(
    id, productId, url, store, priceCents, previousPriceCents, shippingCents, currency, available,
    variant, state, source, mode, lastReadAt, lastSuccessAt, lastError, priceChangedAt,
)
