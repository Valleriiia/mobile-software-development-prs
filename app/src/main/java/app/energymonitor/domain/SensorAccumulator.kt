package app.energymonitor.domain

/**
 * Накопичені показання за сеанс: останні значення й історія для кожного сенсора,
 * стан порогів та загальний журнал. Незмінний, тому вписується у scan.
 */
data class SensorAccumulator(
    val cards: Map<SensorType, SensorCard> = emptyMap(),
    val log: List<SensorLogRow> = emptyList()
) {

    fun accept(update: SensorUpdate, rule: (SensorType) -> ThresholdRule): SensorAccumulator = when (update) {
        is SensorUpdate.Unavailable -> {
            val current = cards[update.type]
            copy(
                cards = cards + (update.type to (current ?: emptyCard(update.type, rule(update.type))).copy(
                    available = false
                ))
            )
        }
        is SensorUpdate.Value -> {
            val sample = update.sample
            val limits = rule(sample.type)
            val previous = cards[sample.type]
            val state = limits.next(previous?.state ?: ThresholdState.NORMAL, sample.value)
            val card = SensorCard(
                type = sample.type,
                value = sample.value,
                history = ((previous?.history ?: emptyList()) + sample.value).takeLast(HISTORY_SIZE),
                state = state,
                rule = limits,
                updatedAtMillis = sample.timestampMillis,
                available = true
            )
            copy(
                cards = cards + (sample.type to card),
                log = (log + SensorLogRow(sample.type, sample.value, sample.timestampMillis, state)).takeLast(LOG_SIZE)
            )
        }
    }

    /** Нові пороги застосовуються до вже накопичених значень без очікування наступного показання. */
    fun reclassify(rule: (SensorType) -> ThresholdRule): SensorAccumulator = copy(
        cards = cards.mapValues { (type, card) ->
            val limits = rule(type)
            card.copy(
                rule = limits,
                state = card.value?.let { limits.next(card.state, it) } ?: ThresholdState.NORMAL
            )
        }
    )

    private fun emptyCard(type: SensorType, rule: ThresholdRule) = SensorCard(
        type = type, value = null, history = emptyList(), state = ThresholdState.NORMAL,
        rule = rule, updatedAtMillis = null, available = true
    )

    companion object {
        const val HISTORY_SIZE = 60
        const val LOG_SIZE = 200
    }
}
