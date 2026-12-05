package pt.walintel.data.db

import androidx.room.Room
import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

@Database(
    entities = [
        CategoryEntity::class,
        RuleEntity::class,
        ImportEntity::class,
        TransactionEntity::class,
        BudgetEntity::class,
        RefundLinkEntity::class,
        RecurringStateEntity::class,
        DismissedTipEntity::class,
        PersonEntity::class,
        PersonRuleEntity::class,
        WishListEntity::class,
        WishProductEntity::class,
        WishOfferEntity::class,
        PurchaseLinkEntity::class,
    ],
    version = 4,
    exportSchema = true,
    // 1 → 2 only adds tables (budgets, refund_links, recurring_states, dismissed_tips): nothing in
    // the version 1 tables changes. Tested from the exported 1.json in MigrationTest.
    // 2 → 3 adds people and person_rules, and columns with defaults: every movement and import
    // becomes CHECKING, with no person; categories get a null key. The new foreign key makes Room
    // rebuild `transactions` (rows and ids copied). Tested from the exported 2.json in MigrationTest.
    // 3 → 4 only adds tables (wish_lists, wish_products, wish_offers, wish_purchase_links).
    autoMigrations = [AutoMigration(from = 1, to = 2), AutoMigration(from = 2, to = 3), AutoMigration(from = 3, to = 4)],
)
@TypeConverters(Converters::class)
abstract class WalIntelDatabase : RoomDatabase() {
    abstract fun transactionDao(): TransactionDao
    abstract fun categoryDao(): CategoryDao
    abstract fun ruleDao(): RuleDao
    abstract fun importDao(): ImportDao
    abstract fun budgetDao(): BudgetDao
    abstract fun refundLinkDao(): RefundLinkDao
    abstract fun recurringStateDao(): RecurringStateDao
    abstract fun dismissedTipDao(): DismissedTipDao
    abstract fun personDao(): PersonDao
    abstract fun personRuleDao(): PersonRuleDao
    abstract fun wishlistDao(): WishlistDao

    companion object {
        const val NAME = "walintel.db"

        /**
         * The app's database file [name], built as the app builds it (migrations included), so
         * the migration test opens a version 1 file exactly as the phone does.
         */
        fun open(context: Context, name: String = NAME): WalIntelDatabase =
            Room.databaseBuilder(context, WalIntelDatabase::class.java, name).build()
    }
}
