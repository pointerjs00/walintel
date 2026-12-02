package pt.walintel.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import pt.walintel.data.db.ImportEntity
import pt.walintel.data.db.WalIntelDatabase
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ImportRepository @Inject constructor(db: WalIntelDatabase) {
    private val dao = db.importDao()

    /** Every import, newest first. */
    fun observeAll(): Flow<List<ImportEntity>> = dao.observeAll().distinctUntilChanged()
}
