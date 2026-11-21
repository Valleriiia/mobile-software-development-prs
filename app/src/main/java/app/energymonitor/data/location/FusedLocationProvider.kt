package app.energymonitor.data.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Looper
import androidx.core.content.ContextCompat
import app.energymonitor.domain.GeoPoint
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Реалізація на Fused Location Provider. callbackFlow перетворює колбек-API
 * на Flow: awaitClose гарантує, що оновлення зупиняться, щойно потік
 * перестане збиратися (вихід з екрана, пауза), тож GPS не працює даремно.
 */
class FusedLocationProvider(context: Context) : LocationProvider {

    private val appContext = context.applicationContext
    private val client = LocationServices.getFusedLocationProviderClient(appContext)

    private fun hasPermission(): Boolean =
        listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION).any {
            ContextCompat.checkSelfPermission(appContext, it) == PackageManager.PERMISSION_GRANTED
        }

    @SuppressLint("MissingPermission") // дозвіл перевіряється в hasPermission() безпосередньо вище
    override fun updates(): Flow<GeoPoint> = callbackFlow {
        if (!hasPermission()) throw SecurityException("Немає дозволу на геолокацію")

        // Оновлення раз на 5 с або після зсуву на 5 м; збалансована точність економить батарею.
        val request = LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 5_000L)
            .setMinUpdateDistanceMeters(5f)
            .build()

        val callback = object : LocationCallback() {
            override fun onLocationResult(result: LocationResult) {
                result.lastLocation?.let { trySend(GeoPoint(it.latitude, it.longitude)) }
            }
        }

        // Остання відома позиція дає миттєву відповідь, поки перше визначення ще триває.
        client.lastLocation.addOnSuccessListener { location ->
            location?.let { trySend(GeoPoint(it.latitude, it.longitude)) }
        }
        client.requestLocationUpdates(request, callback, Looper.getMainLooper())
            .addOnFailureListener { close(it) }

        awaitClose { client.removeLocationUpdates(callback) }
    }
}
