package app.energymonitor.data.sensors

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import app.energymonitor.domain.SensorType
import app.energymonitor.domain.SensorUnavailableException
import app.energymonitor.domain.normalizeBatteryCurrentMilliamps
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.flow
import kotlin.math.sqrt

/**
 * Реальні сенсори телефону: батарея (температура, напруга, струм), датчик освітленості
 * та акселерометр. Батарея опитується періодично, а не через широкомовлення, бо
 * ACTION_BATTERY_CHANGED надходить лише при зміні заряду, а струм у ньому не передається.
 */
class PhoneSensorSource(context: Context) : SensorSource {

    private val appContext = context.applicationContext
    private val sensorManager = appContext.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val batteryManager = appContext.getSystemService(Context.BATTERY_SERVICE) as BatteryManager

    override fun stream(type: SensorType): Flow<Double> = when (type) {
        SensorType.BATTERY_TEMPERATURE -> batteryExtra(type) { intent ->
            intent.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, NO_VALUE).takeIf { it != NO_VALUE }?.let { it / 10.0 }
        }
        SensorType.BATTERY_VOLTAGE -> batteryExtra(type) { intent ->
            intent.getIntExtra(BatteryManager.EXTRA_VOLTAGE, NO_VALUE).takeIf { it > 0 }?.let { it / 1000.0 }
        }
        SensorType.BATTERY_CURRENT -> batteryCurrent(type)
        SensorType.LIGHT -> hardware(type, Sensor.TYPE_LIGHT) { it.values[0].toDouble() }
        SensorType.ACCELERATION -> hardware(type, Sensor.TYPE_ACCELEROMETER) { event ->
            val (x, y, z) = event.values
            sqrt((x * x + y * y + z * z).toDouble())
        }
        else -> throw IllegalArgumentException("${type.name} не є сенсором телефону")
    }

    private fun batteryExtra(type: SensorType, extract: (Intent) -> Double?): Flow<Double> = flow {
        while (true) {
            // registerReceiver з null-приймачем лише повертає останнє закешоване повідомлення про батарею
            val intent = appContext.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
            val value = intent?.let(extract) ?: throw SensorUnavailableException(type)
            emit(value)
            delay(BATTERY_POLL_MILLIS)
        }
    }

    private fun batteryCurrent(type: SensorType): Flow<Double> = flow {
        while (true) {
            val raw = batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            // Int.MIN_VALUE і 0 повертають пристрої без датчика струму (зокрема емулятор)
            if (raw == NO_VALUE || raw == 0) throw SensorUnavailableException(type)
            emit(normalizeBatteryCurrentMilliamps(raw))
            delay(BATTERY_POLL_MILLIS)
        }
    }

    private fun hardware(type: SensorType, sensorType: Int, value: (SensorEvent) -> Double): Flow<Double> =
        callbackFlow {
            val sensor = sensorManager.getDefaultSensor(sensorType) ?: throw SensorUnavailableException(type)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(event: SensorEvent) {
                    trySend(value(event))
                }

                override fun onAccuracyChanged(sensor: Sensor, accuracy: Int) = Unit
            }
            if (!sensorManager.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)) {
                throw SensorUnavailableException(type)
            }
            awaitClose { sensorManager.unregisterListener(listener) }
        }.conflate()

    private companion object {
        const val NO_VALUE = Int.MIN_VALUE
        const val BATTERY_POLL_MILLIS = 2_000L
    }
}
