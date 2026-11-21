package app.energymonitor.data.location

import app.energymonitor.data.network.RetryPolicy
import app.energymonitor.domain.GeoPoint
import app.energymonitor.domain.LocationState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.retryWhen

/**
 * Перетворює "чи є дозвіл" і "потік позицій" на єдиний потік LocationState для UI.
 *
 *  - flatMapLatest: зміна дозволу скасовує старе відстеження й запускає нове;
 *    без дозволу GPS взагалі не вмикається;
 *  - retryWhen: тимчасовий збій сервісу позиції повторюється з експоненційною
 *    паузою (той самий RetryPolicy, що й для мережі та датчиків), а відсутність
 *    дозволу (SecurityException) не повторюється, бо від повтору не зникне;
 *  - catch: остаточний збій стає станом Failed, а не аварією застосунку.
 */
class LocationTracker(
    private val provider: LocationProvider,
    private val retryPolicy: RetryPolicy = RetryPolicy(maxAttempts = 3, initialDelayMillis = 1_000)
) {

    @OptIn(ExperimentalCoroutinesApi::class)
    fun track(permitted: Flow<Boolean>): Flow<LocationState> =
        permitted
            .distinctUntilChanged()
            .flatMapLatest { granted ->
                if (!granted) flowOf(LocationState.PermissionDenied) else fixes()
            }

    private fun fixes(): Flow<LocationState> =
        provider.updates()
            .retryWhen { cause, attempt ->
                val failedAttempt = attempt.toInt() + 1
                if (cause !is SecurityException && failedAttempt < retryPolicy.maxAttempts) {
                    delay(retryPolicy.delayAfterAttempt(failedAttempt))
                    true
                } else {
                    false
                }
            }
            .map<GeoPoint, LocationState> { LocationState.Fix(it) }
            .onStart { emit(LocationState.Searching) }
            .catch { error ->
                emit(
                    if (error is SecurityException) LocationState.PermissionDenied
                    else LocationState.Failed(error.message ?: "Не вдалося визначити позицію")
                )
            }
}
