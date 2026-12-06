package app.energymonitor

import app.energymonitor.domain.DashboardParams
import app.energymonitor.domain.Indicator
import app.energymonitor.viewmodel.AnimatedDashboardViewModel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AnimatedDashboardViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    /** Три потоки з буфером в одне значення: підписник одразу бачить останнє показання. */
    private class LiveSensors {
        val voltage = MutableSharedFlow<Double>(replay = 1)
        val current = MutableSharedFlow<Double>(replay = 1)
        val powerFactor = MutableSharedFlow<Double>(replay = 1)
        val sensors = FakeMeterSensors(voltage, current, powerFactor)

        fun prime(u: Double = 230.0, i: Double = 10.0, pf: Double = 0.9) {
            voltage.tryEmit(u)
            current.tryEmit(i)
            powerFactor.tryEmit(pf)
        }
    }

    @Test
    fun `на старті живий режим вимкнений і показники типові`() = runTest {
        val vm = AnimatedDashboardViewModel(LiveSensors().sensors)
        assertFalse(vm.state.value.live)
        assertEquals(DashboardParams(), vm.state.value.params)
    }

    @Test
    fun `живий режим застосовує показання датчиків`() = runTest {
        val live = LiveSensors().apply { prime(240.0, 10.0, 0.9) }
        val vm = AnimatedDashboardViewModel(live.sensors)

        vm.setLive(true)

        assertTrue(vm.state.value.live)
        assertEquals(DashboardParams(240.0, 10.0, 0.9), vm.state.value.params)
        live.current.emit(20.0)
        assertEquals(20.0, vm.state.value.params.current, 0.0)
        assertEquals(3, vm.state.value.history.getValue(Indicator.CURRENT).size)
    }

    @Test
    fun `хибний нуль напруги відсівається`() = runTest {
        val live = LiveSensors().apply { prime(u = 0.0, i = 12.0) }
        val vm = AnimatedDashboardViewModel(live.sensors)

        vm.setLive(true)
        // Поки напруга лише нульова, комбінація не складається й параметри лишаються типовими.
        assertEquals(DashboardParams(), vm.state.value.params)

        live.voltage.emit(235.0)
        assertEquals(235.0, vm.state.value.params.voltage, 0.0)
        assertTrue(vm.state.value.history.getValue(Indicator.VOLTAGE).none { it == 0.0 })
    }

    @Test
    fun `збій датчика вимикає живий режим і показує причину`() = runTest {
        val broken = FakeMeterSensors(
            voltage = flow { throw IllegalStateException("Датчик відключено") },
            current = flowOf(10.0),
            powerFactor = flowOf(0.9)
        )
        val vm = AnimatedDashboardViewModel(broken)

        vm.setLive(true)

        assertFalse(vm.state.value.live)
        assertEquals("Датчик відключено", vm.state.value.error)
    }

    @Test
    fun `повторне ввімкнення не створює другої підписки`() = runTest {
        val live = LiveSensors().apply { prime() }
        val vm = AnimatedDashboardViewModel(live.sensors)

        vm.setLive(true)
        vm.setLive(true)

        assertEquals(1, live.voltage.subscriptionCount.value)
    }

    @Test
    fun `вимкнення відписується від датчиків`() = runTest {
        val live = LiveSensors().apply { prime() }
        val vm = AnimatedDashboardViewModel(live.sensors)

        vm.setLive(true)
        vm.setLive(false)

        assertEquals(0, live.voltage.subscriptionCount.value)
        live.voltage.emit(250.0)
        assertEquals(230.0, vm.state.value.params.voltage, 0.0)
    }

    @Test
    fun `ручна зміна шкали зупиняє живий потік`() = runTest {
        val live = LiveSensors().apply { prime() }
        val vm = AnimatedDashboardViewModel(live.sensors)
        vm.setLive(true)

        vm.setByFraction(Indicator.VOLTAGE, 0.5)

        assertFalse(vm.state.value.live)
        live.voltage.emit(255.0)
        assertEquals(230.0, vm.state.value.params.voltage, 0.0)
    }

    @Test
    fun `частка шкали перетворюється на округлене значення`() = runTest {
        val vm = AnimatedDashboardViewModel(LiveSensors().sensors)
        vm.setByFraction(Indicator.CURRENT, 0.5)
        assertEquals(20.0, vm.state.value.params.current, 0.0)
        vm.setByFraction(Indicator.CURRENT, 5.0)
        assertEquals(Indicator.CURRENT.max, vm.state.value.params.current, 0.0)
    }

    @Test
    fun `скидання повертає типові значення, але зберігає вибір`() = runTest {
        val vm = AnimatedDashboardViewModel(LiveSensors().sensors)
        vm.select(Indicator.POWER)
        vm.setByFraction(Indicator.VOLTAGE, 0.9)

        vm.reset()

        assertEquals(DashboardParams(), vm.state.value.params)
        assertEquals(1, vm.state.value.history.getValue(Indicator.VOLTAGE).size)
        assertEquals(Indicator.POWER, vm.state.value.selected)
        assertFalse(vm.state.value.live)
    }

    @Test
    fun `повторний вибір знімає виділення`() = runTest {
        val vm = AnimatedDashboardViewModel(LiveSensors().sensors)
        vm.select(Indicator.CURRENT)
        assertNotNull(vm.state.value.selected)
        vm.select(Indicator.CURRENT)
        assertNull(vm.state.value.selected)
    }

    @Test
    fun `датчик, що не відповідає, не блокує вимкнення`() = runTest {
        val silent = FakeMeterSensors(
            voltage = flow { awaitCancellation() },
            current = flow { awaitCancellation() },
            powerFactor = flow { awaitCancellation() }
        )
        val vm = AnimatedDashboardViewModel(silent)
        vm.setLive(true)
        assertTrue(vm.state.value.live)
        vm.setLive(false)
        assertFalse(vm.state.value.live)
    }
}
