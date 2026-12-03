package pt.walintel.data

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import pt.walintel.core.statement.Account
import pt.walintel.core.statement.TransactionKind
import java.time.LocalDate
import java.time.YearMonth

enum class Direction { IN, OUT }

/**
 * What the movements list shows. Saved in routes, so every new field needs a default: a filter
 * saved by an older version still reads.
 *
 * [excludeKinds] and [unlinkedOnly] have no chip: they narrow Análise's «por ligar» list (see
 * [toLinkFilter][pt.walintel.analysis.toLinkFilter]) to the credits it counts.
 *
 * [account] null is both accounts. [personId] keeps one person's movements; [noPerson] keeps
 * those of nobody.
 */
@Serializable
data class TransactionFilter(
    val text: String = "",
    val categoryId: Long? = null,
    val uncategorizedOnly: Boolean = false,
    @Serializable(with = YearMonthSerializer::class) val month: YearMonth? = null,
    val direction: Direction? = null,
    val excludeKinds: Set<TransactionKind> = emptySet(),
    val unlinkedOnly: Boolean = false,
    val account: Account? = null,
    val personId: Long? = null,
    val noPerson: Boolean = false,
)

/** A [YearMonth] as its ISO text, e.g. "2026-11". */
object YearMonthSerializer : KSerializer<YearMonth> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("pt.walintel.YearMonth", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: YearMonth) = encoder.encodeString(value.toString())

    override fun deserialize(decoder: Decoder): YearMonth = YearMonth.parse(decoder.decodeString())
}

/** A [LocalDate] as its ISO text, e.g. "2026-11-10". */
object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor: SerialDescriptor =
        PrimitiveSerialDescriptor("pt.walintel.LocalDate", PrimitiveKind.STRING)

    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())

    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}
