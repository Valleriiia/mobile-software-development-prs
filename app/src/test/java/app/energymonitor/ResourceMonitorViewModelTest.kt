package app.energymonitor

import app.energymonitor.data.resources.ResourceMonitor
import app.energymonitor.data.settings.ThemeSettings
import app.energymonitor.domain.RefreshInterval
import app.energymonitor.domain.ResourceType
import app.energymonitor.domain.ThemeMode
import app.energymonitor.viewmodel.ResourceMonitorViewModel
import app.energymonitor.viewmodel.StressState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ResourceMonitorViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private class Rig(
        val vm: ResourceMonitorViewModel,
        val probe: FakeResourceProbe,
        val generator: FakeLoadGenerator,
        val prefs: InMemoryThemePreferences,
        val subscription: Job
    )

    private fun TestScope.rig(prefs: InMemoryThemePreferences = InMemoryThemePreferences(), workers: Int = 3): Rig {
        val probe = FakeResourceProbe()
        val generator = FakeLoadGenerator()
        val vm = ResourceMonitorViewModel(
            monitor = ResourceMonitor(probe, main.dispatcher),
            theme = ThemeSettings(prefs),
            loadGenerator = generator,
            workers = workers
        )
        val subscription = backgroundScope.launch(main.dispatcher) { vm.state.collect { } }
        return Rig(vm, probe, generator, prefs, subscription)
    }

    private fun TestScope.advance(millis: Long) {
        advanceTimeBy(millis)
        runCurrent()
    }

    @Test
    fun `перший вимір з'являється одразу після підписки`() = runTest {
        val rig = rig()
        val board = rig.vm.state.value.board
        assertEquals(1, board.sampleCount)
        assertNotNull(board.reading(ResourceType.MEMORY))
        assertEquals(10.0, board.reading(ResourceType.CPU)!!.value, 0.0)
    }

    @Test
    fun `виміри йдуть із заданим інтервалом`() = runTest {
        val rig = rig()
        advance(2_500)
        assertEquals(3, rig.probe.calls)
        assertEquals(3, rig.vm.state.value.board.sampleCount)
    }

    @Test
    fun `інтервал можна змінити на ходу`() = runTest {
        val rig = rig()
        rig.vm.setInterval(RefreshInterval.RARE)
        val callsAfterSwitch = rig.probe.calls

        advance(4_900)
        assertEquals(callsAfterSwitch, rig.probe.calls)
        advance(200)
        assertEquals(callsAfterSwitch + 1, rig.probe.calls)
        assertEquals(RefreshInterval.RARE, rig.vm.state.value.interval)
    }

    @Test
    fun `пауза зупиняє вимірювання, а продовження відновлює їх без втрати історії`() = runTest {
        val rig = rig()
        advance(1_000)
        val before = rig.vm.state.value.board.sampleCount

        rig.vm.togglePause()
        advance(10_000)
        assertTrue(rig.vm.state.value.paused)
        assertEquals(before, rig.probe.calls)
        assertEquals(before, rig.vm.state.value.board.sampleCount)

        rig.vm.togglePause()
        advance(1_000)
        assertFalse(rig.vm.state.value.paused)
        assertTrue(rig.vm.state.value.board.sampleCount > before)
        assertTrue(rig.vm.state.value.board.history.getValue(ResourceType.MEMORY).size > before)
    }

    @Test
    fun `без підписників вимірювання припиняються, а історія лишається`() = runTest {
        val rig = rig()
        advance(2_000)
        val callsWhileVisible = rig.probe.calls

        rig.subscription.cancel()
        advance(30_000)
        // Підписка живе ще 5 с після відходу останнього підписника, далі вимірювання зупинені.
        assertTrue(rig.probe.calls <= callsWhileVisible + 6)
        val callsAfterStop = rig.probe.calls
        advance(30_000)
        assertEquals(callsAfterStop, rig.probe.calls)

        val second = backgroundScope.launch(main.dispatcher) { rig.vm.state.collect { } }
        runCurrent()
        assertTrue(rig.vm.state.value.board.sampleCount > callsWhileVisible)
        second.cancel()
    }

    @Test
    fun `картка розгортається і згортається повторним торканням`() = runTest {
        val rig = rig()
        rig.vm.toggleExpanded(ResourceType.CPU)
        assertEquals(ResourceType.CPU, rig.vm.state.value.expanded)
        rig.vm.toggleExpanded(ResourceType.MEMORY)
        assertEquals(ResourceType.MEMORY, rig.vm.state.value.expanded)
        rig.vm.toggleExpanded(ResourceType.MEMORY)
        assertNull(rig.vm.state.value.expanded)
    }

    @Test
    fun `збій вимірювання показується, а екран не падає`() = runTest {
        val probe = FakeResourceProbe().apply { failure = SecurityException("Немає доступу до лічильників") }
        val vm = ResourceMonitorViewModel(ResourceMonitor(probe, main.dispatcher), ThemeSettings(InMemoryThemePreferences()), FakeLoadGenerator())
        backgroundScope.launch(main.dispatcher) { vm.state.collect { } }

        assertEquals("Немає доступу до лічильників", vm.state.value.error)
        assertTrue(vm.state.value.board.readings.isEmpty())
    }

    @Test
    fun `тема береться зі збережених налаштувань і зберігається при зміні`() = runTest {
        val prefs = InMemoryThemePreferences(ThemeMode.DARK)
        val rig = rig(prefs)
        assertEquals(ThemeMode.DARK, rig.vm.state.value.themeMode)

        rig.vm.setTheme(ThemeMode.LIGHT)

        assertEquals(ThemeMode.LIGHT, rig.vm.state.value.themeMode)
        assertEquals(ThemeMode.LIGHT, prefs.stored)
        assertEquals(1, prefs.saves)
    }

    @Test
    fun `тест навантаження відлічує секунди і сам завершується`() = runTest {
        val rig = rig(workers = 3)

        rig.vm.startStress()
        assertEquals(StressState.Running(ResourceMonitorViewModel.STRESS_SECONDS), rig.vm.state.value.stress)
        assertEquals(3, rig.generator.lastWorkers)

        advance(1_000)
        assertEquals(StressState.Running(ResourceMonitorViewModel.STRESS_SECONDS - 1), rig.vm.state.value.stress)

        advance(ResourceMonitorViewModel.STRESS_SECONDS * 1_000L)
        assertEquals(StressState.Idle, rig.vm.state.value.stress)
        assertFalse(rig.generator.cancelled)
    }

    @Test
    fun `повторний запуск навантаження ігнорується`() = runTest {
        val rig = rig()
        rig.vm.startStress()
        rig.vm.startStress()
        assertEquals(1, rig.generator.starts)
    }

    @Test
    fun `зупинка скасовує навантаження негайно`() = runTest {
        val rig = rig()
        rig.vm.startStress()

        rig.vm.stopStress()

        assertEquals(StressState.Idle, rig.vm.state.value.stress)
        assertTrue(rig.generator.cancelled)
    }

    @Test
    fun `після завершення навантаження його можна запустити знову`() = runTest {
        val rig = rig()
        rig.vm.startStress()
        rig.vm.stopStress()
        rig.vm.startStress()
        assertEquals(2, rig.generator.starts)
    }
}
