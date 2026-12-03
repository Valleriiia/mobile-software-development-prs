package app.energymonitor.data.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import app.energymonitor.domain.MotionSensor
import app.energymonitor.domain.MotionSensorUnavailableException
import app.energymonitor.domain.Vec3
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate

/** Акселерометр і гіроскоп телефону: значення в м/с² та рад/с у системі координат пристрою. */
class PhoneVectorSource(context: Context) : VectorSensorSource {

    private val sensorManager = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager

    override fun stream(sensor: MotionSensor): Flow<Vec3> = callbackFlow {
        val hardwareType = when (sensor) {
            MotionSensor.ACCELEROMETER -> Sensor.TYPE_ACCELEROMETER
            MotionSensor.GYROSCOPE -> Sensor.TYPE_GYROSCOPE
        }
        val device = sensorManager.getDefaultSensor(hardwareType) ?: throw MotionSensorUnavailableException(sensor)
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                trySend(Vec3(event.values[0].toDouble(), event.values[1].toDouble(), event.values[2].toDouble()))
            }

            override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
        }
        if (!sensorManager.registerListener(listener, device, SensorManager.SENSOR_DELAY_GAME)) {
            throw MotionSensorUnavailableException(sensor)
        }
        awaitClose { sensorManager.unregisterListener(listener) }
    }.conflate()
}
