package app.energymonitor

import app.energymonitor.domain.CpuLoad
import app.energymonitor.domain.NetworkRate
import app.energymonitor.domain.ResourceAnalyzer
import app.energymonitor.domain.ResourceBoard
import app.energymonitor.domain.ResourceLevel
import app.energymonitor.domain.ResourceReading
import app.energymonitor.domain.ResourceSnapshot
import app.energymonitor.domain.ResourceType
import app.energymonitor.domain.ThemeMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val MB = 1024L * 1024

private fun snapshot(
    at: Long = 1_000,
    cpu: Double? = 25.0,
    memoryUsed: Long = 2_000 * MB,
    memoryTotal: Long = 4_000 * MB,
    battery: Int? = 80,
    charging: Boolean = false,
    down: Double = 10_240.0,
    up: Double = 2_048.0,
    storageUsed: Long = 30_000 * MB,
    storageTotal: Long = 100_000 * MB
) = ResourceSnapshot(at, cpu, memoryUsed, memoryTotal, 64 * MB, battery, charging, down, up, storageUsed, storageTotal)

class CpuAndNetworkMathTest {

    @Test
    fun `два зайняті ядра з чотирьох дають половину`() {
        assertEquals(50.0, CpuLoad.percent(cpuMillisDelta = 2_000, wallMillisDelta = 1_000, cores = 4)!!, 1e-9)
    }

    @Test
    fun `простій і повне навантаження`() {
        assertEquals(0.0, CpuLoad.percent(0, 1_000, 8)!!, 0.0)
        assertEquals(100.0, CpuLoad.percent(8_000, 1_000, 8)!!, 1e-9)
    }

    @Test
    fun `похибка таймерів не виводить значення за шкалу`() {
        assertEquals(100.0, CpuLoad.percent(9_500, 1_000, 8)!!, 0.0)
    }

    @Test
    fun `некоректний інтервал не дає значення`() {
        assertNull(CpuLoad.percent(100, 0, 4))
        assertNull(CpuLoad.percent(100, -5, 4))
        assertNull(CpuLoad.percent(100, 1_000, 0))
        assertNull(CpuLoad.percent(-1, 1_000, 4))
    }

    @Test
    fun `швидкість мережі за різницею лічильників`() {
        assertEquals(1_024.0, NetworkRate.bytesPerSecond(0, 2_048, 2_000), 1e-9)
        assertEquals(500.0, NetworkRate.bytesPerSecond(1_000, 1_250, 500), 1e-9)
    }

    @Test
    fun `скинутий або непідтримуваний лічильник дає нуль`() {
        assertEquals(0.0, NetworkRate.bytesPerSecond(5_000, 100, 1_000), 0.0)
        assertEquals(0.0, NetworkRate.bytesPerSecond(NetworkRate.UNSUPPORTED, 100, 1_000), 0.0)
        assertEquals(0.0, NetworkRate.bytesPerSecond(100, NetworkRate.UNSUPPORTED, 1_000), 0.0)
        assertEquals(0.0, NetworkRate.bytesPerSecond(100, 200, 0), 0.0)
    }

    @Test
    fun `незмінний лічильник це нульовий трафік`() {
        assertEquals(0.0, NetworkRate.bytesPerSecond(777, 777, 1_000), 0.0)
    }
}

class ResourceAnalyzerTest {

    @Test
    fun `рівні за межами використання`() {
        assertEquals(ResourceLevel.OK, ResourceAnalyzer.usageLevel(69.99))
        assertEquals(ResourceLevel.ELEVATED, ResourceAnalyzer.usageLevel(70.0))
        assertEquals(ResourceLevel.ELEVATED, ResourceAnalyzer.usageLevel(89.99))
        assertEquals(ResourceLevel.CRITICAL, ResourceAnalyzer.usageLevel(90.0))
        assertEquals(ResourceLevel.CRITICAL, ResourceAnalyzer.usageLevel(100.0))
    }

    @Test
    fun `батарея сигналізує про низький заряд`() {
        assertEquals(ResourceLevel.OK, ResourceAnalyzer.batteryLevel(31, charging = false))
        assertEquals(ResourceLevel.ELEVATED, ResourceAnalyzer.batteryLevel(30, charging = false))
        assertEquals(ResourceLevel.ELEVATED, ResourceAnalyzer.batteryLevel(16, charging = false))
        assertEquals(ResourceLevel.CRITICAL, ResourceAnalyzer.batteryLevel(15, charging = false))
        assertEquals(ResourceLevel.CRITICAL, ResourceAnalyzer.batteryLevel(0, charging = false))
    }

    @Test
    fun `під час зарядки низький рівень не тривожить`() {
        assertEquals(ResourceLevel.OK, ResourceAnalyzer.batteryLevel(5, charging = true))
    }

    @Test
    fun `п'ять показників зі значеннями й підписами`() {
        val readings = ResourceAnalyzer.readings(snapshot())
        assertEquals(ResourceType.values().toList(), readings.map { it.type })

        assertEquals(25.0, readings.first { it.type == ResourceType.CPU }.value, 0.0)
        val memory = readings.first { it.type == ResourceType.MEMORY }
        assertEquals(50.0, memory.value, 1e-9)
        assertTrue(memory.caption, memory.caption.contains("із"))
        assertEquals(30.0, readings.first { it.type == ResourceType.STORAGE }.value, 1e-9)
        assertEquals("Живлення від батареї", readings.first { it.type == ResourceType.BATTERY }.caption)
    }

    @Test
    fun `мережа складає вхідний і вихідний трафік у КБ за секунду`() {
        val network = ResourceAnalyzer.readings(snapshot(down = 10_240.0, up = 2_048.0)).first { it.type == ResourceType.NETWORK }
        assertEquals(12.0, network.value, 1e-9)
        assertEquals("↓ 10.0 КБ/с · ↑ 2.0 КБ/с", network.caption)
        assertEquals(ResourceLevel.OK, network.level)
    }

    @Test
    fun `на першому тику немає процесора, а на пристрої без батареї немає батареї`() {
        val types = ResourceAnalyzer.readings(snapshot(cpu = null, battery = null)).map { it.type }
        assertFalse(types.contains(ResourceType.CPU))
        assertFalse(types.contains(ResourceType.BATTERY))
        assertEquals(3, types.size)
    }

    @Test
    fun `нульовий загальний обсяг не ділиться на нуль`() {
        val types = ResourceAnalyzer.readings(snapshot(memoryTotal = 0, storageTotal = 0)).map { it.type }
        assertFalse(types.contains(ResourceType.MEMORY))
        assertFalse(types.contains(ResourceType.STORAGE))
    }

    @Test
    fun `заповнена пам'ять стає критичною`() {
        val memory = ResourceAnalyzer.readings(snapshot(memoryUsed = 3_800 * MB)).first { it.type == ResourceType.MEMORY }
        assertEquals(ResourceLevel.CRITICAL, memory.level)
    }

    @Test
    fun `частка шкали обмежена, а мережа міряється від 1 МБ за секунду`() {
        assertEquals(0.5, ResourceReading(ResourceType.CPU, 50.0, ResourceLevel.OK, "").fraction, 1e-9)
        assertEquals(1.0, ResourceReading(ResourceType.CPU, 150.0, ResourceLevel.OK, "").fraction, 0.0)
        assertEquals(0.5, ResourceReading(ResourceType.NETWORK, 512.0, ResourceLevel.OK, "").fraction, 1e-9)
        assertEquals(1.0, ResourceReading(ResourceType.NETWORK, 5_000.0, ResourceLevel.OK, "").fraction, 0.0)
    }
}

class ResourceBoardTest {

    @Test
    fun `порожня дошка не має показань`() {
        val board = ResourceBoard()
        assertTrue(board.readings.isEmpty())
        assertNull(board.stats(ResourceType.CPU))
        assertNull(board.reading(ResourceType.CPU))
    }

    @Test
    fun `кожен тик додає точку в історію усіх ресурсів`() {
        val board = ResourceBoard().with(snapshot(cpu = 10.0)).with(snapshot(cpu = 20.0, at = 2_000))
        assertEquals(listOf(10.0, 20.0), board.history.getValue(ResourceType.CPU))
        assertEquals(2, board.history.getValue(ResourceType.MEMORY).size)
        assertEquals(2, board.sampleCount)
        assertEquals(2_000L, board.lastTimestampMillis)
    }

    @Test
    fun `історія обмежена вікном`() {
        var board = ResourceBoard()
        repeat(100) { board = board.with(snapshot(at = it * 1_000L, cpu = it.toDouble().coerceAtMost(100.0))) }
        assertEquals(ResourceBoard.HISTORY_SIZE, board.history.getValue(ResourceType.CPU).size)
        assertEquals(99.0, board.history.getValue(ResourceType.CPU).last(), 0.0)
    }

    @Test
    fun `відсутній у тику ресурс лишається з попереднім показанням`() {
        val board = ResourceBoard().with(snapshot(cpu = 40.0)).with(snapshot(cpu = null, at = 2_000))
        assertEquals(40.0, board.reading(ResourceType.CPU)!!.value, 0.0)
        // Але нової точки в історії для нього немає.
        assertEquals(1, board.history.getValue(ResourceType.CPU).size)
        assertEquals(2, board.history.getValue(ResourceType.MEMORY).size)
    }

    @Test
    fun `показання розташовані в порядку ресурсів`() {
        val board = ResourceBoard().with(snapshot())
        assertEquals(ResourceType.values().toList(), board.readings.map { it.type })
    }

    @Test
    fun `статистика за вікном`() {
        var board = ResourceBoard()
        listOf(10.0, 30.0, 20.0).forEachIndexed { i, cpu -> board = board.with(snapshot(cpu = cpu, at = i * 1_000L)) }
        val stats = board.stats(ResourceType.CPU)!!
        assertEquals(10.0, stats.min, 0.0)
        assertEquals(20.0, stats.average, 1e-9)
        assertEquals(30.0, stats.max, 0.0)
        assertNotNull(board.reading(ResourceType.NETWORK))
    }
}

class ThemeModeTest {

    @Test
    fun `режим системи іде за пристроєм`() {
        assertTrue(ThemeMode.SYSTEM.isDark(systemInDarkMode = true))
        assertFalse(ThemeMode.SYSTEM.isDark(systemInDarkMode = false))
    }

    @Test
    fun `явний вибір не залежить від системи`() {
        assertFalse(ThemeMode.LIGHT.isDark(systemInDarkMode = true))
        assertTrue(ThemeMode.DARK.isDark(systemInDarkMode = false))
    }

    @Test
    fun `збережена назва відновлюється, а невідома дає системний режим`() {
        ThemeMode.values().forEach { assertEquals(it, ThemeMode.fromName(it.name)) }
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromName(null))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromName("SEPIA"))
        assertEquals(ThemeMode.SYSTEM, ThemeMode.fromName(""))
    }
}
