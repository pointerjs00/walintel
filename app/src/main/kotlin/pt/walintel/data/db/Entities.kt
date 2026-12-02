package pt.walintel.data.db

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
import pt.walintel.core.statement.TransactionKind
import java.time.LocalDate

// Enums are stored by name (Room's default); LocalDate as epochDay (see Converters).

@Entity(tableName = "categories")
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val icon: String,
    val colorIndex: Int,
    val type: CategoryType,
    val sortOrder: Int,
    val isBetting: Boolean = false,
    val archived: Boolean = false,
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
    ],
    indices = [
        Index(value = ["key"], unique = true),
        Index(value = ["bookingDate", "orderInDay"]),
        Index(value = ["categoryId"]),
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
