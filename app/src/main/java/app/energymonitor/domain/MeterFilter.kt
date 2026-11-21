package app.energymonitor.domain

enum class MeterSortKey(val title: String, val defaultDescending: Boolean) {
    LOAD("Навантаження", true),
    POWER("Потужність", true),
    COST("Вартість", true),
    NAME("Назва", false),
    TYPE("Тип", false),
    DISTANCE("Відстань", false)
}

/** Чи є в точки показники: "без даних" означає, що датчик ще нічого не передав. */
enum class MeterStatus(val title: String) {
    ALL("Усі"),
    WITH_DATA("З даними"),
    NO_DATA("Без даних")
}

/**
 * Усі умови відбору й сортування в одному незмінному об'єкті. Правила:
 *  - різні критерії поєднуються через "І" (тип І рівень І корпус І статус І діапазон І пошук);
 *  - усередині одного критерію вибрані значення поєднуються через "АБО";
 *  - порожня множина означає "без обмеження".
 */
data class MeterQuery(
    val text: String = "",
    val types: Set<MeterType> = emptySet(),
    val levels: Set<LoadLevel> = emptySet(),
    val buildings: Set<String> = emptySet(),
    val status: MeterStatus = MeterStatus.ALL,
    val minPowerKw: Double = 0.0,
    /** null означає "без верхньої межі". */
    val maxPowerKw: Double? = null,
    val sortKey: MeterSortKey = MeterSortKey.LOAD,
    val descending: Boolean = MeterSortKey.LOAD.defaultDescending
) {
    val powerRangeActive: Boolean get() = minPowerKw > 0.0 || maxPowerKw != null

    /** Скільки критеріїв відбору увімкнено (сортування не рахується). */
    val activeFilterCount: Int
        get() = listOf(
            text.isNotBlank(),
            types.isNotEmpty(),
            levels.isNotEmpty(),
            buildings.isNotEmpty(),
            status != MeterStatus.ALL,
            powerRangeActive
        ).count { it }

    /** Скидає відбір, але лишає вибране сортування. */
    fun withoutFilters() = MeterQuery(sortKey = sortKey, descending = descending)
}

object MeterFilter {

    fun apply(cards: List<MeterCardData>, query: MeterQuery): List<MeterCardData> =
        cards.filter { matches(it, query) }.sortedWith(comparator(query))

    fun matches(card: MeterCardData, query: MeterQuery): Boolean {
        val meter = card.meter
        val text = query.text.trim()
        if (text.isNotEmpty()) {
            val haystack = listOf(meter.name, meter.building, meter.type.title, meter.description)
            if (haystack.none { it.contains(text, ignoreCase = true) }) return false
        }
        if (query.types.isNotEmpty() && meter.type !in query.types) return false
        if (query.levels.isNotEmpty() && card.level !in query.levels) return false
        if (query.buildings.isNotEmpty() && meter.building !in query.buildings) return false
        when (query.status) {
            MeterStatus.ALL -> Unit
            MeterStatus.WITH_DATA -> if (card.powerKw == null) return false
            MeterStatus.NO_DATA -> if (card.powerKw != null) return false
        }
        if (query.powerRangeActive) {
            // Без показників потужність невідома, тож у діапазон така точка не потрапляє.
            val power = card.powerKw ?: return false
            if (power < query.minPowerKw) return false
            if (query.maxPowerKw != null && power > query.maxPowerKw) return false
        }
        return true
    }

    /** Числові ключі: точки без значення завжди в кінці, у якому б напрямку не сортували. */
    private fun numeric(
        descending: Boolean,
        selector: (MeterCardData) -> Double?
    ): Comparator<MeterCardData> = Comparator { a, b ->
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

    private fun comparator(query: MeterQuery): Comparator<MeterCardData> {
        val byName = compareBy<MeterCardData> { it.meter.name.lowercase() }
        val primary: Comparator<MeterCardData> = when (query.sortKey) {
            MeterSortKey.LOAD -> numeric(query.descending) { it.loadPercent }
            MeterSortKey.POWER -> numeric(query.descending) { it.powerKw }
            MeterSortKey.COST -> numeric(query.descending) { it.dailyCostUah }
            MeterSortKey.DISTANCE -> numeric(query.descending) { it.distanceMeters }
            MeterSortKey.NAME -> if (query.descending) byName.reversed() else byName
            MeterSortKey.TYPE -> {
                val byType = compareBy<MeterCardData> { it.meter.type.ordinal }
                if (query.descending) byType.reversed() else byType
            }
        }
        // За однакового ключа порядок стабільний: спершу за назвою.
        return primary.thenComparing(byName)
    }
}
