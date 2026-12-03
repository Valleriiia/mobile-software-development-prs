package app.energymonitor.domain

import kotlin.math.atan2
import kotlin.math.sqrt

data class Vec3(val x: Double, val y: Double, val z: Double) {
    val magnitude: Double get() = sqrt(x * x + y * y + z * z)

    operator fun plus(other: Vec3) = Vec3(x + other.x, y + other.y, z + other.z)
    operator fun minus(other: Vec3) = Vec3(x - other.x, y - other.y, z - other.z)
    operator fun times(k: Double) = Vec3(x * k, y * k, z * k)

    companion object {
        val ZERO = Vec3(0.0, 0.0, 0.0)
    }
}

enum class MotionSensor(val title: String) {
    ACCELEROMETER("Акселерометр"),
    GYROSCOPE("Гіроскоп")
}

class MotionSensorUnavailableException(val sensor: MotionSensor) :
    RuntimeException("Сенсор недоступний: ${sensor.title}")

data class MotionSample(
    val acceleration: Vec3,
    val rotation: Vec3,
    val simulated: Boolean
)

enum class DialPalette(val title: String, val argb: Long) {
    BLUE("Синій", 0xFF0D47A1),
    TEAL("Бірюзовий", 0xFF00695C),
    AMBER("Бурштиновий", 0xFFF9A825),
    RED("Червоний", 0xFFC62828),
    PURPLE("Фіолетовий", 0xFF6A1B9A)
}

data class DialConfig(
    val accelerationColor: DialPalette = DialPalette.BLUE,
    val rotationColor: DialPalette = DialPalette.TEAL,
    val accelerationScale: Double = 12.0,
    val rotationScale: Double = 3.0,
    val smoothing: Double = 0.35,
    val showGrid: Boolean = true
)

enum class VibrationLevel(val title: String) {
    NORMAL("Норма"),
    ELEVATED("Підвищена"),
    HIGH("Висока")
}

object MotionMath {
    /** Кути нахилу за напрямком сили тяжіння: pitch навколо осі Y, roll навколо осі X (градуси). */
    fun tilt(gravity: Vec3): Pair<Double, Double> {
        val pitch = Math.toDegrees(atan2(-gravity.x, sqrt(gravity.y * gravity.y + gravity.z * gravity.z)))
        val roll = Math.toDegrees(atan2(gravity.y, gravity.z))
        return pitch to roll
    }

    /** Експоненційне згладжування: alpha = 1 повторює вхід, мале alpha гасить різкі стрибки. */
    fun lowPass(previous: Vec3?, next: Vec3, alpha: Double): Vec3 {
        if (previous == null) return next
        val a = alpha.coerceIn(0.0, 1.0)
        return previous + (next - previous) * a
    }

    /**
     * Зсув вектора на циферблаті в частках радіуса: вихід за межу шкали обрізається
     * по колу, щоб стрілка не виходила за циферблат, а напрямок зберігався.
     */
    fun dialOffset(vector: Vec3, scale: Double): Pair<Double, Double> {
        if (scale <= 0.0) return 0.0 to 0.0
        val x = vector.x / scale
        val y = vector.y / scale
        val length = sqrt(x * x + y * y)
        return if (length > 1.0) (x / length) to (y / length) else x to y
    }

    /** Середньоквадратичне відхилення модуля прискорення від його середнього: міра вібрації. */
    fun vibrationRms(magnitudes: List<Double>): Double {
        if (magnitudes.size < 2) return 0.0
        val mean = magnitudes.average()
        return sqrt(magnitudes.sumOf { (it - mean) * (it - mean) } / magnitudes.size)
    }

    fun vibrationLevel(rms: Double): VibrationLevel = when {
        rms < ELEVATED_RMS -> VibrationLevel.NORMAL
        rms < HIGH_RMS -> VibrationLevel.ELEVATED
        else -> VibrationLevel.HIGH
    }

    // Межі умовні: для реального обладнання їх беруть з паспорта чи стандарту вібродіагностики.
    private const val ELEVATED_RMS = 0.5
    private const val HIGH_RMS = 1.5
}

data class MotionState(
    val acceleration: Vec3 = Vec3.ZERO,
    val rotation: Vec3 = Vec3.ZERO,
    val simulated: Boolean = false,
    val vibrationRms: Double = 0.0,
    val vibration: VibrationLevel = VibrationLevel.NORMAL,
    val hasData: Boolean = false,
    internal val window: List<Double> = emptyList()
) {
    fun accept(sample: MotionSample, smoothing: Double): MotionState {
        val acc = MotionMath.lowPass(if (hasData) acceleration else null, sample.acceleration, smoothing)
        val rot = MotionMath.lowPass(if (hasData) rotation else null, sample.rotation, smoothing)
        // Вібрація оцінюється за сирими значеннями: згладжування прибрало б саме те, що вимірюється.
        val newWindow = (window + sample.acceleration.magnitude).takeLast(VIBRATION_WINDOW)
        val rms = MotionMath.vibrationRms(newWindow)
        return MotionState(
            acceleration = acc,
            rotation = rot,
            simulated = sample.simulated,
            vibrationRms = rms,
            vibration = MotionMath.vibrationLevel(rms),
            hasData = true,
            window = newWindow
        )
    }

    companion object {
        const val VIBRATION_WINDOW = 40
    }
}
