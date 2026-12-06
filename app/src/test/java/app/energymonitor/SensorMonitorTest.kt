package app.energymonitor

import app.energymonitor.data.sensors.SensorMonitor
import app.energymonitor.data.sensors.SensorPreferences
import app.energymonitor.data.sensors.SensorSource
import app.energymonitor.data.sensors.thresholdTransitions
import app.energymonitor.domain.SensorSample
import app.energymonitor.domain.SensorType
import app.energymonitor.domain.SensorUnavailableException
import app.energymonitor.domain.SensorUpdate
import app.energymonitor.domain.ThresholdRule
import app.energymonitor.domain.ThresholdState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds

private class MemoryPreferences(
    var selected: Set<SensorType>? = null,
    var rules: Map<SensorType, ThresholdRule> = emptyMap()
) : SensorPreferences {
    override fun loadSelected() = selected
    override fun saveSelected(types: Set<SensorType>) { selected = types }
    override fun loadRules() = rules
    override fun saveRules(rules: Map<SensorType, ThresholdRule>) { this.rules = rules }
}

private class ScriptedSource(private val streams: (SensorType) -> Flow<Double>) : SensorSource {
    val started = ConcurrentHashMap<SensorType, AtomicInteger>()
    override fun stream(type: SensorType): Flow<Double> = flow {
        started.getOrPut(type) { AtomicInteger() }.incrementAndGet()
        emitAll(streams(type))
    }
}

private fun ticking(value: Double): Flow<Double> = flow {
    while (true) {
        emit(value)
        delay(2)
    }
}

class SensorMonitorTest {

    private fun monitor(
        source: SensorSource,
        scope: CoroutineScope,
        prefs: SensorPreferences = MemoryPreferences()
    ) = SensorMonitor(source, scope, prefs, sampleIntervalMillis = 10, clock = { 42L })

    @Test
    fun `опитуються лише вибрані сенсори`() = runBlocking {
        val source = ScriptedSource { ticking(1.0) }
        val scope = CoroutineScope(Dispatchers.Default)
        val monitor = monitor(source, scope)
        monitor.setSelected(setOf(SensorType.GRID_VOLTAGE))

        val updates = monitor.updates.take(3).toList()
        scope.cancel()

        assertTrue(updates.all { it is SensorUpdate.Value && it.sample.type == SensorType.GRID_VOLTAGE })
        assertEquals(setOf(SensorType.GRID_VOLTAGE), source.started.keys)
    }

    @Test
    fun `зміна вибору перемикає опитувані сенсори`() = runBlocking {
        val source = ScriptedSource { type -> ticking(type.ordinal.toDouble()) }
        val scope = CoroutineScope(Dispatchers.Default)
        val monitor = monitor(source, scope)
        monitor.setSelected(setOf(SensorType.LIGHT))

        val seen = mutableListOf<SensorType>()
        withTimeout(5_000.milliseconds) {
            monitor.updates
                .map { (it as SensorUpdate.Value).sample.type }
                .first { type ->
                    seen += type
                    if (type == SensorType.LIGHT) {
                        monitor.setSelected(setOf(SensorType.ACCELERATION))
                    }
                    type == SensorType.ACCELERATION
                }
        }
        scope.cancel()

        assertEquals(SensorType.LIGHT, seen.first())
        assertEquals(SensorType.ACCELERATION, seen.last())
    }

    @Test
    fun `відсутній сенсор перетворюється на подію, а не на збій потоку`() = runBlocking {
        val source = ScriptedSource { type ->
            if (type == SensorType.LIGHT) flow { throw SensorUnavailableException(type) } else ticking(5.0)
        }
        val scope = CoroutineScope(Dispatchers.Default)
        val monitor = monitor(source, scope)
        monitor.setSelected(setOf(SensorType.LIGHT, SensorType.GRID_CURRENT))

        val updates = monitor.updates.take(4).toList()
        scope.cancel()

        assertTrue(updates.any { it == SensorUpdate.Unavailable(SensorType.LIGHT) })
        assertTrue(updates.any { it is SensorUpdate.Value && it.sample.type == SensorType.GRID_CURRENT })
    }

    @Test
    fun `частота показань обмежується інтервалом вибірки`() = runBlocking {
        val source = ScriptedSource { flow { while (true) { emit(1.0); delay(1) } } }
        val scope = CoroutineScope(Dispatchers.Default)
        val monitor = SensorMonitor(source, scope, MemoryPreferences(), sampleIntervalMillis = 50, clock = System::currentTimeMillis)
        monitor.setSelected(setOf(SensorType.ACCELERATION))

        val updates = monitor.updates.take(4).toList()
        scope.cancel()

        val times = updates.map { (it as SensorUpdate.Value).sample.timestampMillis }
        val gaps = times.zipWithNext { a, b -> b - a }
        assertTrue("інтервали $gaps", gaps.all { it >= 35 })
    }

    @Test
    fun `вибір і власні пороги зберігаються, а скидання повертає типові`() {
        val prefs = MemoryPreferences()
        val monitor = SensorMonitor(ScriptedSource { flowOf() }, CoroutineScope(Dispatchers.Default), prefs)

        monitor.setSelected(setOf(SensorType.LIGHT))
        monitor.setRule(SensorType.GRID_VOLTAGE, ThresholdRule(210.0, 250.0))

        assertEquals(setOf(SensorType.LIGHT), prefs.selected)
        assertEquals(ThresholdRule(210.0, 250.0), prefs.rules[SensorType.GRID_VOLTAGE])
        assertEquals(ThresholdRule(210.0, 250.0), monitor.ruleFor(SensorType.GRID_VOLTAGE))

        monitor.resetRule(SensorType.GRID_VOLTAGE)
        assertEquals(SensorType.GRID_VOLTAGE.defaultRule, monitor.ruleFor(SensorType.GRID_VOLTAGE))
        assertTrue(prefs.rules.isEmpty())
    }

    @Test
    fun `при старті відновлюються збережені вибір і пороги`() {
        val prefs = MemoryPreferences(
            selected = setOf(SensorType.GRID_CURRENT),
            rules = mapOf(SensorType.GRID_CURRENT to ThresholdRule(max = 10.0))
        )
        val monitor = SensorMonitor(ScriptedSource { flowOf() }, CoroutineScope(Dispatchers.Default), prefs)
        assertEquals(setOf(SensorType.GRID_CURRENT), monitor.selected.value)
        assertEquals(10.0, monitor.ruleFor(SensorType.GRID_CURRENT).max!!, 1e-9)
    }

    @Test
    fun `переходи порогів видаються лише при зміні стану`() = runBlocking {
        val values = listOf(230.0, 231.0, 260.0, 262.0, 255.0, 248.0, 247.0, 200.0)
        val updates = flow {
            values.forEachIndexed { i, v ->
                emit(SensorUpdate.Value(SensorSample(SensorType.GRID_VOLTAGE, v, i.toLong())))
            }
        }

        val transitions = updates.thresholdTransitions { mapOf(SensorType.GRID_VOLTAGE to SensorType.GRID_VOLTAGE.defaultRule) }
            .toList()

        assertEquals(
            listOf(ThresholdState.ABOVE, ThresholdState.NORMAL, ThresholdState.BELOW),
            transitions.map { it.to }
        )
        assertEquals(listOf(260.0, 247.0, 200.0), transitions.map { it.value })
        assertEquals(ThresholdState.ABOVE, transitions[1].from)
    }

    @Test
    fun `переходи не залежать між підписниками`() = runBlocking {
        val updates = flow {
            emit(SensorUpdate.Value(SensorSample(SensorType.GRID_CURRENT, 30.0, 1)))
        }
        val transitions = updates.thresholdTransitions { emptyMap() }
        assertEquals(1, transitions.toList().size)
        assertEquals(1, transitions.toList().size)
        assertEquals(SensorType.GRID_CURRENT, transitions.first().type)
    }
}
