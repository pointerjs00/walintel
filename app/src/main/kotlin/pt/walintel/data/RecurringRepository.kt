package pt.walintel.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import pt.walintel.core.analysis.RecurringState
import pt.walintel.data.db.RecurringStateDao
import pt.walintel.data.db.RecurringStateEntity
import javax.inject.Inject
import javax.inject.Singleton

/** What the user said about each fixed cost, by its key; a key without a state is a candidate. */
@Singleton
class RecurringRepository @Inject constructor(private val dao: RecurringStateDao) {
    fun observeStates(): Flow<Map<String, RecurringState>> =
        dao.observeAll().map { states -> states.associate { it.key to it.state } }

    suspend fun setState(key: String, state: RecurringState) = dao.upsert(RecurringStateEntity(key, state))
}
