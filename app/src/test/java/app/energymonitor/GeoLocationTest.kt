package app.energymonitor

import app.energymonitor.data.location.LocationProvider
import app.energymonitor.data.location.LocationTracker
import app.energymonitor.data.network.RetryPolicy
import app.energymonitor.domain.GeoMath
import app.energymonitor.domain.GeoPoint
import app.energymonitor.domain.LocationState
import app.energymonitor.domain.Meter
import app.energymonitor.domain.MeterAnalytics
import app.energymonitor.domain.MeterCardData
import app.energymonitor.domain.MeterFilter
import app.energymonitor.domain.MeterQuery
import app.energymonitor.domain.MeterSortKey
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger

private class FakeProvider(private val source: () -> Flow<GeoPoint>) : LocationProvider {
    override fun updates(): Flow<GeoPoint> = source()
}

class GeoLocationTest {

    private val fast = RetryPolicy(maxAttempts = 3, initialDelayMillis = 1)
    private val a = GeoPoint(50.0, 30.0)
    private val b = GeoPoint(50.001, 30.0)

    @Test
    fun `відстань між точками обчислюється за гаверсинусом`() {
        assertEquals(0.0, GeoMath.distanceMeters(a, a), 1e-6)
        // 1 градус широти приблизно 111,2 км
        assertEquals(111_195.0, GeoMath.distanceMeters(GeoPoint(50.0, 30.0), GeoPoint(51.0, 30.0)), 200.0)
        // Київ - Львів приблизно 469 км
        val kyivLviv = GeoMath.distanceMeters(GeoPoint(50.4501, 30.5234), GeoPoint(49.8397, 24.0297))
        assertEquals(469_000.0, kyivLviv, 5_000.0)
        // симетричність
        assertEquals(GeoMath.distanceMeters(a, b), GeoMath.distanceMeters(b, a), 1e-9)
    }

    @Test
    fun `відстань форматується залежно від масштабу`() {
        assertEquals("230 м", GeoMath.formatDistance(230.4))
        assertEquals("1.4 км", GeoMath.formatDistance(1_420.0))
        assertEquals("469 км", GeoMath.formatDistance(468_700.0))
    }

    private fun card(id: String, name: String, position: GeoPoint?) = MeterCardData(
        meter = Meter(id, name, "К", 1, 6.0, position = position),
        powerKw = null, loadPercent = null, level = null, dailyEnergyKwh = null, dailyCostUah = null
    )

    @Test
    fun `відстані до карток рахуються лише за наявності позиції та координат`() {
        val cards = listOf(card("1", "Далека", GeoPoint(50.01, 30.0)), card("2", "Без координат", null))

        val withUser = MeterAnalytics.withDistances(cards, a)
        assertTrue(withUser[0].distanceMeters!! in 1_100.0..1_120.0)
        assertNull(withUser[1].distanceMeters)

        assertNull(MeterAnalytics.withDistances(cards, null)[0].distanceMeters)
    }

    @Test
    fun `сортування за відстанню ставить найближчі першими, а без відстані в кінець`() {
        val cards = MeterAnalytics.withDistances(
            listOf(
                card("far", "Далека", GeoPoint(50.01, 30.0)),
                card("none", "Без координат", null),
                card("near", "Близька", GeoPoint(50.0005, 30.0))
            ),
            a
        )
        val ids = MeterFilter.apply(cards, MeterQuery(sortKey = MeterSortKey.DISTANCE, descending = false)).map { it.meter.id }
        assertEquals(listOf("near", "far", "none"), ids)
    }

    @Test
    fun `без дозволу позиція не запитується`() = runBlocking {
        val started = AtomicInteger(0)
        val tracker = LocationTracker(FakeProvider { flow { started.incrementAndGet(); emit(a) } }, fast)

        val states = tracker.track(flowOf(false)).toList()

        assertEquals(listOf<LocationState>(LocationState.PermissionDenied), states)
        assertEquals(0, started.get())
    }

    @Test
    fun `з дозволом спершу пошук, потім позиції`() = runBlocking {
        val tracker = LocationTracker(FakeProvider { flowOf(a, b) }, fast)

        val states = tracker.track(flowOf(true)).toList()

        assertEquals(listOf(LocationState.Searching, LocationState.Fix(a), LocationState.Fix(b)), states)
    }

    @Test
    fun `тимчасовий збій сервісу повторюється й минає`() = runBlocking {
        val starts = AtomicInteger(0)
        val tracker = LocationTracker(
            FakeProvider {
                flow {
                    if (starts.incrementAndGet() < 3) throw IOException("сервіс позиції недоступний")
                    emit(a)
                }
            },
            fast
        )

        val states = tracker.track(flowOf(true)).toList()

        assertEquals(listOf(LocationState.Searching, LocationState.Fix(a)), states)
        assertEquals(3, starts.get())
    }

    @Test
    fun `постійний збій після вичерпання спроб дає Failed`() = runBlocking {
        val starts = AtomicInteger(0)
        val tracker = LocationTracker(
            FakeProvider { flow { starts.incrementAndGet(); throw IOException("немає сигналу") } },
            fast
        )

        val states = tracker.track(flowOf(true)).toList()

        assertEquals(3, starts.get())
        assertEquals(LocationState.Searching, states.first())
        assertEquals(LocationState.Failed("немає сигналу"), states.last())
    }

    @Test
    fun `відсутність дозволу в провайдері не повторюється`() = runBlocking {
        val starts = AtomicInteger(0)
        val tracker = LocationTracker(
            FakeProvider { flow { starts.incrementAndGet(); throw SecurityException("немає дозволу") } },
            fast
        )

        val states = tracker.track(flowOf(true)).toList()

        assertEquals(1, starts.get())
        assertEquals(LocationState.PermissionDenied, states.last())
    }

    @Test
    fun `надання дозволу вмикає відстеження, відкликання вимикає`() = runBlocking {
        val permitted = MutableStateFlow(false)
        val tracker = LocationTracker(
            FakeProvider { flow { emit(a); delay(10_000) } }, // позиція, далі тиша
            fast
        )
        val collected = async { tracker.track(permitted).take(4).toList() }

        delay(30)
        permitted.value = true
        delay(60)
        permitted.value = false

        assertEquals(
            listOf(
                LocationState.PermissionDenied,
                LocationState.Searching,
                LocationState.Fix(a),
                LocationState.PermissionDenied
            ),
            collected.await()
        )
    }
}
