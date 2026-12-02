package pt.walintel.data

import kotlinx.coroutines.flow.Flow
import pt.walintel.core.rules.RuleField
import pt.walintel.core.rules.RuleOrigin
import pt.walintel.core.rules.RuleSpec
import pt.walintel.core.statement.TransactionKind
import pt.walintel.core.text.normalize
import pt.walintel.data.db.RuleEntity
import pt.walintel.data.db.RuleWithCategory
import pt.walintel.data.db.WalIntelDatabase
import java.time.Clock
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class RuleRepository @Inject constructor(db: WalIntelDatabase, private val clock: Clock) {
    private val dao = db.ruleDao()

    /** In matching order: priority asc, longer text first, then id. */
    fun observeAll(): Flow<List<RuleWithCategory>> = dao.observeAll()

    /** Stores [text] normalized (the rule engine compares normalized text). Returns the id. */
    suspend fun create(
        text: String,
        field: RuleField,
        kind: TransactionKind?,
        categoryId: Long,
        priority: Int,
        origin: RuleOrigin,
    ): Long = dao.insert(
        RuleEntity(
            text = normalize(text),
            field = field,
            kind = kind,
            categoryId = categoryId,
            priority = priority,
            origin = origin,
            createdAt = clock.millis(),
        ),
    )

    suspend fun update(rule: RuleEntity) = dao.update(rule.copy(text = normalize(rule.text)))

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun specs(): List<RuleSpec> = dao.getAll().map { it.toSpec() }
}

/** What the rule engine needs from a stored rule. */
fun RuleEntity.toSpec() = RuleSpec(
    id = id,
    text = text,
    field = field,
    kind = kind,
    categoryId = categoryId,
    priority = priority,
)
