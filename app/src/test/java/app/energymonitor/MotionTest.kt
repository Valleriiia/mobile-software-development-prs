package app.energymonitor

import app.energymonitor.data.sensors.MotionFeed
import app.energymonitor.data.sensors.SimulatedVectorSource
import app.energymonitor.data.sensors.VectorSensorSource
import app.energymonitor.domain.MotionMath
import app.energymonitor.domain.MotionSample
import app.energymonitor.domain.MotionSensor
import app.energymonitor.domain.MotionSensorUnavailableException
import app.energymonitor.domain.MotionState
import app.energymonitor.domain.Vec3
import app.energymonitor.domain.VibrationLevel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MotionTest {

    private val gravity = 9.81

    @Test
    fun `модуль і дії над векторами`() {
        val v = Vec3(3.0, 4.0, 12.0)
        assertEquals(13.0, v.magnitude, 1e-9)
        assertEquals(Vec3(4.0, 6.0, 15.0), v + Vec3(1.0, 2.0, 3.0))
        assertEquals(Vec3(2.0, 2.0, 9.0), v - Vec3(1.0, 2.0, 3.0))
        assertEquals(Vec3(1.5, 2.0, 6.0), v * 0.5)
    }

    @Test
    fun `нахил визначається за напрямком сили тяжіння`() {
        val (pitchFlat, rollFlat) = MotionMath.tilt(Vec3(0.0, 0.0, gravity))
        assertEquals(0.0, pitchFlat, 1e-9)
        assertEquals(0.0, rollFlat, 1e-9)

        val (pitchSide, _) = MotionMath.tilt(Vec3(gravity, 0.0, 0.0))
        assertEquals(-90.0, pitchSide, 1e-9)

        val (_, rollUp) = MotionMath.tilt(Vec3(0.0, gravity, 0.0))
        assertEquals(90.0, rollUp, 1e-9)

        val (pitch45, _) = MotionMath.tilt(Vec3(-gravity / Math.sqrt(2.0), 0.0, gravity / Math.sqrt(2.0)))
        assertEquals(45.0, pitch45, 1e-9)
    }

    @Test
    fun `згладжування наближає значення до входу й не змінює перше`() {
        assertEquals(Vec3(5.0, 0.0, 0.0), MotionMath.lowPass(null, Vec3(5.0, 0.0, 0.0), 0.2))
        assertEquals(Vec3(2.0, 0.0, 0.0), MotionMath.lowPass(Vec3.ZERO, Vec3(10.0, 0.0, 0.0), 0.2))
        assertEquals(Vec3(10.0, 0.0, 0.0), MotionMath.lowPass(Vec3.ZERO, Vec3(10.0, 0.0, 0.0), 1.0))
        assertEquals(Vec3.ZERO, MotionMath.lowPass(Vec3.ZERO, Vec3(10.0, 0.0, 0.0), -3.0))
    }

    @Test
    fun `згладжування збігається до сталого входу`() {
        var value: Vec3? = null
        repeat(60) { value = MotionMath.lowPass(value, Vec3(4.0, -2.0, 1.0), 0.3) }
        assertEquals(4.0, value!!.x, 1e-6)
        assertEquals(-2.0, value!!.y, 1e-6)
    }

    @Test
    fun `зсув на циферблаті пропорційний вектору й обрізається по колу`() {
        assertEquals(0.5 to 0.25, MotionMath.dialOffset(Vec3(5.0, 2.5, 9.0), 10.0))
        val (x, y) = MotionMath.dialOffset(Vec3(30.0, 40.0, 0.0), 10.0)
        assertEquals(0.6, x, 1e-9)
        assertEquals(0.8, y, 1e-9)
        assertEquals(1.0, Math.hypot(x, y), 1e-9)
        assertEquals(0.0 to 0.0, MotionMath.dialOffset(Vec3(1.0, 1.0, 1.0), 0.0))
    }

    @Test
    fun `вібрація - відхилення модуля прискорення від середнього`() {
        assertEquals(0.0, MotionMath.vibrationRms(listOf(9.81, 9.81, 9.81, 9.81)), 1e-9)
        assertEquals(1.0, MotionMath.vibrationRms(listOf(9.0, 11.0, 9.0, 11.0)), 1e-9)
        assertEquals(0.0, MotionMath.vibrationRms(listOf(9.81)), 1e-9)
    }

    @Test
    fun `рівень вібрації визначається за межами`() {
        assertEquals(VibrationLevel.NORMAL, MotionMath.vibrationLevel(0.2))
        assertEquals(VibrationLevel.ELEVATED, MotionMath.vibrationLevel(0.5))
        assertEquals(VibrationLevel.ELEVATED, MotionMath.vibrationLevel(1.4))
        assertEquals(VibrationLevel.HIGH, MotionMath.vibrationLevel(1.5))
    }

    private fun sample(ax: Double, simulated: Boolean = false) =
        MotionSample(Vec3(ax, 0.0, gravity), Vec3.ZERO, simulated)

    @Test
    fun `стан згладжує вектори, але вібрацію рахує за сирими значеннями`() {
        var state = MotionState()
        assertFalse(state.hasData)
        state = state.accept(sample(0.0), smoothing = 0.5)
        state = state.accept(sample(10.0), smoothing = 0.5)

        assertTrue(state.hasData)
        assertEquals(5.0, state.acceleration.x, 1e-9) // половина шляху від 0 до 10
        assertTrue(state.vibrationRms > 0.0)
    }

    @Test
    fun `стан зберігає лише вікно останніх показань`() {
        var state = MotionState()
        repeat(MotionState.VIBRATION_WINDOW * 3) { state = state.accept(sample(0.0), 0.3) }
        assertEquals(VibrationLevel.NORMAL, state.vibration)
        assertEquals(0.0, state.vibrationRms, 1e-9)
    }

    @Test
    fun `сильна вібрація переводить рівень у високий`() {
        var state = MotionState()
        repeat(20) { i -> state = state.accept(MotionSample(Vec3(0.0, 0.0, if (i % 2 == 0) 6.0 else 14.0), Vec3.ZERO, false), 0.3) }
        assertEquals(VibrationLevel.HIGH, state.vibration)
    }

    private class FixedSource(private val streams: Map<MotionSensor, () -> Flow<Vec3>>) : VectorSensorSource {
        override fun stream(sensor: MotionSensor): Flow<Vec3> = streams.getValue(sensor)()
    }

    private val missing = { flow<Vec3> { throw MotionSensorUnavailableException(MotionSensor.GYROSCOPE) } }

    @Test
    fun `наявні сенсори не підміняються імітацією`() = runBlocking {
        val hardware = FixedSource(
            mapOf(
                MotionSensor.ACCELEROMETER to { flowOf(Vec3(1.0, 2.0, 3.0)) },
                MotionSensor.GYROSCOPE to { flowOf(Vec3(0.1, 0.2, 0.3)) }
            )
        )
        val sample = MotionFeed(hardware, SimulatedVectorSource()).samples().first()
        assertEquals(Vec3(1.0, 2.0, 3.0), sample.acceleration)
        assertEquals(Vec3(0.1, 0.2, 0.3), sample.rotation)
        assertFalse(sample.simulated)
    }

    @Test
    fun `відсутній гіроскоп замінюється імітацією з позначкою`() = runBlocking {
        val hardware = FixedSource(
            mapOf(
                MotionSensor.ACCELEROMETER to { flowOf(Vec3(1.0, 2.0, 3.0)) },
                MotionSensor.GYROSCOPE to missing
            )
        )
        val sample = MotionFeed(hardware, SimulatedVectorSource(intervalMillis = 1)).samples().first()
        assertEquals(Vec3(1.0, 2.0, 3.0), sample.acceleration) // справжній акселерометр лишився
        assertTrue(sample.simulated)
        assertTrue(sample.rotation.magnitude > 0.0)
    }

    @Test
    fun `інші збої сенсора не маскуються імітацією`() = runBlocking {
        val hardware = FixedSource(
            mapOf(
                MotionSensor.ACCELEROMETER to { flow<Vec3> { throw IllegalStateException("збій драйвера") } },
                MotionSensor.GYROSCOPE to { flowOf(Vec3.ZERO) }
            )
        )
        var error: Throwable? = null
        try {
            MotionFeed(hardware, SimulatedVectorSource(intervalMillis = 1)).samples().first()
        } catch (e: IllegalStateException) {
            error = e
        }
        assertEquals("збій драйвера", error?.message)
    }

    @Test
    fun `імітація дає правдоподібні значення`() {
        val source = SimulatedVectorSource(clock = { 0L })
        repeat(50) { i ->
            val acc = source.valueAt(MotionSensor.ACCELEROMETER, i * 0.37)
            assertTrue(acc.z in 9.5..10.2)
            assertTrue(Math.abs(acc.x) < 4.5 && Math.abs(acc.y) < 3.5)
            val gyro = source.valueAt(MotionSensor.GYROSCOPE, i * 0.37)
            assertTrue(Math.abs(gyro.x) <= 1.2 + 1e-9 && Math.abs(gyro.y) <= 0.9 + 1e-9 && Math.abs(gyro.z) <= 0.6 + 1e-9)
        }
    }
}
