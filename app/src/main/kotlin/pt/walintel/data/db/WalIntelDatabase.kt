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
    ],
    version = 2,
    exportSchema = true,
    // 1 → 2 only adds tables (budgets, refund_links, recurring_states, dismissed_tips): nothing in
    // the version 1 tables changes. Tested from the exported 1.json in MigrationTest.
    autoMigrations = [AutoMigration(from = 1, to = 2)],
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
