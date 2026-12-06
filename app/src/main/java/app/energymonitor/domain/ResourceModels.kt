package app.energymonitor.domain

/** Режим оформлення. SYSTEM іде за налаштуванням пристрою. */
enum class ThemeMode(val title: String) {
    SYSTEM("Як у системі"),
    LIGHT("Світла"),
    DARK("Темна");

    fun isDark(systemInDarkMode: Boolean): Boolean = when (this) {
        SYSTEM -> systemInDarkMode
        LIGHT -> false
        DARK -> true
    }

    companion object {
        /** Невідоме збережене значення (наприклад, від іншої версії застосунку) означає "як у системі". */
        fun fromName(name: String?): ThemeMode = values().firstOrNull { it.name == name } ?: SYSTEM
    }
}

enum class ResourceType(val title: String, val unit: String) {
    CPU("Процесор (застосунок)", "%"),
    MEMORY("Оперативна пам'ять", "%"),
    BATTERY("Батарея", "%"),
    NETWORK("Мережа (застосунок)", "КБ/с"),
    STORAGE("Сховище", "%")
}

enum class ResourceLevel(val title: String) {
    OK("Норма"),
    ELEVATED("Підвищено"),
    CRITICAL("Критично")
}

/**
 * Сирі виміри за один тик. Відсотки тут не зберігаються: вони виводяться з байтів
 * і мілісекунд, тож похибки округлення не накопичуються, а тести можуть задавати
 * "круглі" вхідні числа.
 */
data class ResourceSnapshot(
    val timestampMillis: Long,
    /** null на першому тику: для навантаження потрібні два виміри. */
    val cpuPercent: Double?,
    val memoryUsedBytes: Long,
    val memoryTotalBytes: Long,
    val appHeapBytes: Long,
    val batteryPercent: Int?,
    val charging: Boolean,
    val networkDownBytesPerSec: Double,
    val networkUpBytesPerSec: Double,
    val storageUsedBytes: Long,
    val storageTotalBytes: Long
)

/** Одне відображуване значення: число для шкали, рівень для кольору, підпис для деталей. */
data class ResourceReading(
    val type: ResourceType,
    val value: Double,
    val level: ResourceLevel,
    val caption: String
) {
    /** Частка шкали 0..1 для дуги; для мережі шкала відкрита, тому беремо верхню межу 1 МБ/с. */
    val fraction: Double
        get() = when (type) {
            ResourceType.NETWORK -> (value / NETWORK_SCALE_KB).coerceIn(0.0, 1.0)
            else -> (value / 100.0).coerceIn(0.0, 1.0)
        }

    companion object {
        const val NETWORK_SCALE_KB = 1024.0
    }
}

object CpuLoad {
    /**
     * Частка процесорного часу, яку застосунок використав за інтервал, відносно
     * ємності всіх ядер. Процес із двома зайнятими потоками на чотирьох ядрах дає 50 %.
     * Вимір не може перевищувати 100 %: похибка таймерів при коротких інтервалах
     * інколи дає трохи більше, і шкала мала б "вилізти" за край.
     *
     * @return null, якщо інтервал нульовий чи від'ємний (годинник збився)
     */
    fun percent(cpuMillisDelta: Long, wallMillisDelta: Long, cores: Int): Double? {
        if (wallMillisDelta <= 0 || cores <= 0 || cpuMillisDelta < 0) return null
        return (cpuMillisDelta.toDouble() / (wallMillisDelta * cores) * 100.0).coerceIn(0.0, 100.0)
    }
}

object NetworkRate {
    /** Значення, яким TrafficStats позначає "лічильник не підтримується". */
    const val UNSUPPORTED = -1L

    /**
     * Швидкість у байтах за секунду за двома показаннями лічильника. Скинутий
     * лічильник (після перезавантаження чи зміни мережі) дає від'ємну різницю:
     * це не "відʼємна швидкість", а привід почати відлік заново, тому повертається 0.
     */
    fun bytesPerSecond(previous: Long, current: Long, elapsedMillis: Long): Double {
        if (previous == UNSUPPORTED || current == UNSUPPORTED || elapsedMillis <= 0) return 0.0
        val delta = current - previous
        return if (delta < 0) 0.0 else delta * 1000.0 / elapsedMillis
    }
}

/** Перетворює сирі виміри на значення з рівнями й підписами. */
object ResourceAnalyzer {

    const val ELEVATED_PERCENT = 70.0
    const val CRITICAL_PERCENT = 90.0
    const val BATTERY_LOW_PERCENT = 30.0
    const val BATTERY_CRITICAL_PERCENT = 15.0

    fun readings(snapshot: ResourceSnapshot): List<ResourceReading> = listOfNotNull(
        snapshot.cpuPercent?.let { cpu ->
            ResourceReading(ResourceType.CPU, cpu, usageLevel(cpu), "Навантаження застосунку на всі ядра")
        },
        percentReading(
            ResourceType.MEMORY,
            snapshot.memoryUsedBytes,
            snapshot.memoryTotalBytes,
            "${snapshot.memoryUsedBytes.asByteSize()} із ${snapshot.memoryTotalBytes.asByteSize()}, купа застосунку ${snapshot.appHeapBytes.asByteSize()}"
        ),
        snapshot.batteryPercent?.let { battery ->
            ResourceReading(
                ResourceType.BATTERY,
                battery.toDouble(),
                batteryLevel(battery, snapshot.charging),
                if (snapshot.charging) "Заряджається" else "Живлення від батареї"
            )
        },
        networkReading(snapshot),
        percentReading(
            ResourceType.STORAGE,
            snapshot.storageUsedBytes,
            snapshot.storageTotalBytes,
            "${snapshot.storageUsedBytes.asByteSize()} із ${snapshot.storageTotalBytes.asByteSize()} у внутрішній пам'яті"
        )
    )

    /** Чим більше, тим гірше: 70 % і вище — "підвищено", 90 % і вище — "критично". */
    fun usageLevel(percent: Double): ResourceLevel = when {
        percent >= CRITICAL_PERCENT -> ResourceLevel.CRITICAL
        percent >= ELEVATED_PERCENT -> ResourceLevel.ELEVATED
        else -> ResourceLevel.OK
    }

    /** Для батареї навпаки: чим менше заряду, тим гірше. Під час зарядки низький рівень не тривожить. */
    fun batteryLevel(percent: Int, charging: Boolean): ResourceLevel = when {
        charging -> ResourceLevel.OK
        percent <= BATTERY_CRITICAL_PERCENT -> ResourceLevel.CRITICAL
        percent <= BATTERY_LOW_PERCENT -> ResourceLevel.ELEVATED
        else -> ResourceLevel.OK
    }

    private fun percentReading(type: ResourceType, used: Long, total: Long, caption: String): ResourceReading? {
        if (total <= 0) return null
        val percent = used.toDouble() / total * 100.0
        return ResourceReading(type, percent, usageLevel(percent), caption)
    }

    private fun networkReading(snapshot: ResourceSnapshot): ResourceReading {
        val down = snapshot.networkDownBytesPerSec / 1024.0
        val up = snapshot.networkUpBytesPerSec / 1024.0
        // Мережа не має "поганого" рівня: високий трафік сам по собі не є несправністю.
        return ResourceReading(
            ResourceType.NETWORK,
            down + up,
            ResourceLevel.OK,
            "↓ ${down.fmt(1)} КБ/с · ↑ ${up.fmt(1)} КБ/с"
        )
    }
}

/**
 * Накопичені виміри для графіків: останні показання кожного ресурсу й обмежена
 * історія значень. Незмінний, тож перевіряється без Android і корутин.
 */
data class ResourceBoard(
    val readings: List<ResourceReading> = emptyList(),
    val history: Map<ResourceType, List<Double>> = emptyMap(),
    val sampleCount: Int = 0,
    val lastTimestampMillis: Long? = null
) {
    fun with(snapshot: ResourceSnapshot): ResourceBoard {
        val fresh = ResourceAnalyzer.readings(snapshot)
        val updated = history.toMutableMap()
        fresh.forEach { reading ->
            updated[reading.type] = (updated[reading.type].orEmpty() + reading.value).takeLast(HISTORY_SIZE)
        }
        // Ресурс, якого в цьому тику немає (CPU на першому), лишає попереднє показання на екрані.
        val merged = ResourceType.values().mapNotNull { type ->
            fresh.firstOrNull { it.type == type } ?: readings.firstOrNull { it.type == type }
        }
        return ResourceBoard(merged, updated, sampleCount + 1, snapshot.timestampMillis)
    }

    fun reading(type: ResourceType): ResourceReading? = readings.firstOrNull { it.type == type }

    fun stats(type: ResourceType): IndicatorStats? {
        val values = history[type].orEmpty()
        if (values.isEmpty()) return null
        return IndicatorStats(values.min(), values.average(), values.max())
    }

    companion object {
        const val HISTORY_SIZE = 60
    }
}

enum class RefreshInterval(val title: String, val millis: Long) {
    FAST("0,5 с", 500),
    NORMAL("1 с", 1_000),
    SLOW("2 с", 2_000),
    RARE("5 с", 5_000)
}
