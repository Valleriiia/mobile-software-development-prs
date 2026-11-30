package app.energymonitor.data.sensors

import app.energymonitor.data.live.MeterSensors
import app.energymonitor.domain.SensorOrigin
import app.energymonitor.domain.SensorType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.filter

/**
 * Джерело показань сенсорів. Потік холодний: вимірювання йдуть, доки його збирають.
 * Якщо сенсора на пристрої немає, потік завершується SensorUnavailableException.
 */
interface SensorSource {
    fun stream(type: SensorType): Flow<Double>
}

class CompositeSensorSource(
    private val phone: SensorSource,
    private val grid: SensorSource
) : SensorSource {
    override fun stream(type: SensorType): Flow<Double> =
        if (type.origin == SensorOrigin.PHONE) phone.stream(type) else grid.stream(type)
}

class GridSensorSource(private val meter: MeterSensors) : SensorSource {

    override fun stream(type: SensorType): Flow<Double> = when (type) {
        // Імітатор іноді видає нуль замість напруги: це збій датчика, а не просадка мережі.
        SensorType.GRID_VOLTAGE -> meter.voltage().filter { it > MIN_VALID_VOLTAGE }
        SensorType.GRID_CURRENT -> meter.current()
        else -> throw IllegalArgumentException("${type.name} не є показником мережі")
    }

    private companion object {
        const val MIN_VALID_VOLTAGE = 100.0
    }
}
