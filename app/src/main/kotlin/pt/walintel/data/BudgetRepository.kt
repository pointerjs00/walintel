package pt.walintel.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import pt.walintel.data.db.BudgetDao
import pt.walintel.data.db.BudgetEntity
import javax.inject.Inject
import javax.inject.Singleton

/** Monthly limits per category. Deleting a category deletes its budget (CASCADE). */
@Singleton
class BudgetRepository @Inject constructor(private val dao: BudgetDao) {
    /** Category id → monthly limit in cents. */
    fun observeAll(): Flow<Map<Long, Long>> =
        dao.observeAll().map { budgets -> budgets.associate { it.categoryId to it.limitCents } }

    /** Sets (or replaces) the monthly limit of [categoryId]. */
    suspend fun set(categoryId: Long, limitCents: Long) = dao.upsert(BudgetEntity(categoryId, limitCents))

    suspend fun remove(categoryId: Long) = dao.delete(categoryId)
}
