package app.energymonitor.data.resources

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.sqrt

/**
 * Завантажує процесор арифметикою на кількох потоках пулу Default. Цикл
 * перевіряє isActive кожні кілька тисяч ітерацій, тому скасування зупиняє
 * навантаження за долі секунди, а не по завершенню всього інтервалу.
 */
class CpuLoadGenerator(
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default
) : LoadGenerator {

    // Результат обчислень записується у volatile-поле: інакше компілятор міг би
    // визнати цикл марним і викинути його разом із навантаженням.
    @Volatile
    private var sink = 0.0

    override suspend fun run(workers: Int, durationMillis: Long): Unit = coroutineScope {
        val deadline = System.nanoTime() + durationMillis * 1_000_000L
        repeat(workers) {
            launch(dispatcher) {
                var accumulator = 0.0
                while (isActive && System.nanoTime() < deadline) {
                    for (i in 1..BATCH) accumulator += sqrt(i.toDouble())
                    sink = accumulator
                }
            }
        }
    }

    private companion object {
        const val BATCH = 20_000
    }
}
