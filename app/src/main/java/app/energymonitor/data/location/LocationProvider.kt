package app.energymonitor.data.location

import app.energymonitor.domain.GeoPoint
import kotlinx.coroutines.flow.Flow

/**
 * Джерело позиції користувача. Інтерфейс не знає про Google Play Services,
 * тому в unit-тестах його підміняє простий потік у пам'яті.
 */
interface LocationProvider {
    fun updates(): Flow<GeoPoint>
}
