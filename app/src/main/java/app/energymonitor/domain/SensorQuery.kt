package app.energymonitor.domain

enum class SensorSort(val title: String, val defaultDescending: Boolean) {
    NAME("Назва", false),
    VALUE("Значення", true),
    STATE("Стан", true),
    TIME("Час", true)
}

data class SensorCard(
    val type: SensorType,
    val value: Double?,
    val history: List<Double>,
    val state: ThresholdState,
    val rule: ThresholdRule,
    val updatedAtMillis: Long?,
    val available: Boolean
)

data class SensorLogRow(
    val type: SensorType,
    val value: Double,
    val timestampMillis: Long,
    val state: ThresholdState
)

/**
 * Умови відбору для карток і журналу. Діапазон значень діє лише тоді, коли вибрано
 * рівно один тип величини: значення різних величин (градуси, вольти, люкси) порівнювати немає сенсу.
 */
data class SensorQuery(
    val kinds: Set<SensorKind> = emptySet(),
    val onlyViolations: Boolean = false,
    val minValue: Double? = null,
    val maxValue: Double? = null,
    val sort: SensorSort = SensorSort.NAME,
    val descending: Boolean = SensorSort.NAME.defaultDescending
) {
    val rangeApplicable: Boolean get() = kinds.size == 1

    val activeFilterCount: Int
        get() = listOf(
            kinds.isNotEmpty(),
            onlyViolations,
            rangeApplicable && (minValue != null || maxValue != null)
        ).count { it }

    fun withoutFilters() = SensorQuery(sort = sort, descending = descending)

    internal fun accepts(type: SensorType, value: Double?, state: ThresholdState): Boolean {
        if (kinds.isNotEmpty() && type.kind !in kinds) return false
        if (onlyViolations && state == ThresholdState.NORMAL) return false
        if (rangeApplicable && (minValue != null || maxValue != null)) {
            val current = value ?: return false
            if (minValue != null && current < minValue) return false
            if (maxValue != null && current > maxValue) return false
        }
        return true
    }
}

object SensorQueries {

    fun cards(cards: List<SensorCard>, query: SensorQuery): List<SensorCard> {
        val byName = compareBy<SensorCard> { it.type.title }
        val primary: Comparator<SensorCard> = when (query.sort) {
            SensorSort.NAME -> byName.directed(query.descending)
            SensorSort.VALUE -> numeric(query.descending) { it.value }
            SensorSort.STATE -> compareBy<SensorCard> { it.state }.directed(query.descending)
            SensorSort.TIME -> numeric(query.descending) { it.updatedAtMillis }
        }
        return cards.filter { query.accepts(it.type, it.value, it.state) }
            .sortedWith(primary.thenComparing(byName))
    }

    fun log(rows: List<SensorLogRow>, query: SensorQuery): List<SensorLogRow> {
        val primary: Comparator<SensorLogRow> = when (query.sort) {
            SensorSort.NAME -> compareBy<SensorLogRow> { it.type.title }
            SensorSort.VALUE -> compareBy { it.value }
            SensorSort.STATE -> compareBy { it.state }
            SensorSort.TIME -> compareBy { it.timestampMillis }
        }.directed(query.descending)
        return rows.filter { query.accepts(it.type, it.value, it.state) }
            .sortedWith(primary.thenByDescending { it.timestampMillis })
    }

    private fun <T> Comparator<T>.directed(descending: Boolean): Comparator<T> =
        if (descending) reversed() else this

    /** Картки без значення завжди в кінці списку, у якому б напрямку не сортували. */
    private fun <V : Comparable<V>> numeric(descending: Boolean, selector: (SensorCard) -> V?): Comparator<SensorCard> =
        Comparator { a, b ->
            val x = selector(a)
            val y = selector(b)
            when {
                x == null && y == null -> 0
                x == null -> 1
                y == null -> -1
                descending -> y.compareTo(x)
                else -> x.compareTo(y)
            }
        }
}
