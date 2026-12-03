package app.energymonitor.data.sensors

import app.energymonitor.domain.MotionSample
import app.energymonitor.domain.MotionSensor
import app.energymonitor.domain.MotionSensorUnavailableException
import app.energymonitor.domain.Vec3
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Потік тривісьових показань; якщо сенсора на пристрої немає, завершується MotionSensorUnavailableException. */
interface VectorSensorSource {
    fun stream(sensor: MotionSensor): Flow<Vec3>
}

/**
 * Поєднує акселерометр і гіроскоп в один потік. Для сенсора, якого на пристрої немає
 * (часто на емуляторі), підставляється імітація, а в показання додається позначка про це.
 */
class MotionFeed(
    private val hardware: VectorSensorSource,
    private val simulation: VectorSensorSource
) {
    private data class Tagged(val vector: Vec3, val simulated: Boolean)

    fun samples(): Flow<MotionSample> = combine(
        vector(MotionSensor.ACCELEROMETER),
        vector(MotionSensor.GYROSCOPE)
    ) { acceleration, rotation ->
        MotionSample(acceleration.vector, rotation.vector, acceleration.simulated || rotation.simulated)
    }

    private fun vector(sensor: MotionSensor): Flow<Tagged> =
        hardware.stream(sensor)
            .map { Tagged(it, simulated = false) }
            .catch { error ->
                if (error is MotionSensorUnavailableException) {
                    emitAll(simulation.stream(sensor).map { Tagged(it, simulated = true) })
                } else {
                    throw error
                }
            }
}

/**
 * Імітація руху: телефон повільно хитається біля горизонтального положення з легкою вібрацією.
 * Час береться з [clock], тож потік відтворюваний, а значення залежать лише від моменту виміру.
 */
class SimulatedVectorSource(
    private val intervalMillis: Long = 50L,
    private val clock: () -> Long = System::currentTimeMillis,
    private val random: Random = Random.Default
) : VectorSensorSource {

    override fun stream(sensor: MotionSensor): Flow<Vec3> = flow {
        while (true) {
            emit(valueAt(sensor, clock() / 1000.0))
            delay(intervalMillis)
        }
    }

    fun valueAt(sensor: MotionSensor, seconds: Double): Vec3 {
        val jitter = random.nextDouble(-0.15, 0.15)
        return when (sensor) {
            MotionSensor.ACCELEROMETER -> Vec3(
                x = 4.0 * sin(2 * PI * seconds / 6.0) + jitter,
                y = 3.0 * cos(2 * PI * seconds / 8.0) + jitter,
                z = 9.81 + jitter
            )
            MotionSensor.GYROSCOPE -> Vec3(
                x = 1.2 * cos(2 * PI * seconds / 6.0),
                y = 0.9 * sin(2 * PI * seconds / 8.0),
                z = 0.6 * sin(2 * PI * seconds / 10.0)
            )
        }
    }
}
