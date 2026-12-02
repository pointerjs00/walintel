package pt.walintel.data

import androidx.room.withTransaction
import kotlinx.coroutines.flow.Flow
import pt.walintel.core.rules.CategoryType
import pt.walintel.data.db.CategoryEntity
import pt.walintel.data.db.WalIntelDatabase
import javax.inject.Inject
import javax.inject.Singleton

data class CategoryUsage(val transactions: Int, val rules: Int)

@Singleton
class CategoryRepository @Inject constructor(private val db: WalIntelDatabase) {
    private val dao = db.categoryDao()

    /** Ordered by sortOrder, then id. */
    fun observeAll(includeArchived: Boolean = false): Flow<List<CategoryEntity>> =
        dao.observeAll(includeArchived)

    /** Creates a category at the end of the list and returns its id. */
    suspend fun create(
        name: String,
        icon: String,
        colorIndex: Int,
        type: CategoryType,
        isBetting: Boolean = false,
    ): Long = db.withTransaction {
        dao.insert(
            CategoryEntity(
                name = name,
                icon = icon,
                colorIndex = colorIndex,
                type = type,
                sortOrder = dao.maxSortOrder() + 1,
                isBetting = isBetting,
            ),
        )
    }

    suspend fun update(category: CategoryEntity) = dao.update(category)

    /** Gives each id its index in [ids] as sortOrder. */
    suspend fun reorder(ids: List<Long>) = db.withTransaction {
        ids.forEachIndexed { index, id -> dao.setSortOrder(id, index) }
    }

    /**
     * Deletes the category. Its transactions lose the manual flag and (by SET NULL) the category;
     * its rules go by cascade. A credit linked to one of them stays with its expense.
     */
    suspend fun delete(id: Long) = db.withTransaction {
        db.transactionDao().clearManualFor(id)
        dao.delete(id)
        db.transactionDao().syncLinkedCredits()
    }

    suspend fun usage(id: Long): CategoryUsage = db.withTransaction {
        CategoryUsage(
            transactions = db.transactionDao().countFor(id),
            rules = db.ruleDao().countFor(id),
        )
    }
}
