package app.energymonitor.data.resources

import app.energymonitor.domain.ResourceSnapshot
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

interface ResourceProbe {
    suspend fun sample(): ResourceSnapshot
}

/**
 * Перетворює разові виміри на потік. Потік холодний: вимірювання йдуть лише
 * поки на нього хтось підписаний, тож на закритому екрані процесор і батарея
 * не витрачаються. Вимірювання виконуються на [dispatcher], а не на головному потоці.
 */
class ResourceMonitor(
    private val probe: ResourceProbe,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) {
    fun snapshots(intervalMillis: Long): Flow<ResourceSnapshot> = flow {
        // Занадто малий інтервал перетворив би моніторинг на навантаження сам по собі.
        val interval = intervalMillis.coerceAtLeast(MIN_INTERVAL_MILLIS)
        while (true) {
            emit(probe.sample())
            delay(interval)
        }
    }.flowOn(dispatcher)

    companion object {
        const val MIN_INTERVAL_MILLIS = 100L
    }
}

/** Штучне навантаження на процесор, щоб побачити, як реагує шкала. */
interface LoadGenerator {
    /** Тримає [workers] потоків зайнятими [durationMillis] мс; скасування зупиняє їх одразу. */
    suspend fun run(workers: Int, durationMillis: Long)
}
