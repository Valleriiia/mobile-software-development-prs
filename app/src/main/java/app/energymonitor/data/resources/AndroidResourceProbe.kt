package app.energymonitor.data.resources

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import android.net.TrafficStats
import app.energymonitor.domain.CpuLoad
import app.energymonitor.domain.NetworkRate
import app.energymonitor.domain.ResourceSnapshot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineDispatcher

/**
 * Читає стан пристрою через системні API. Без дозволів і без /proc: починаючи з
 * Android 8 застосунок не бачить загального завантаження процесора, тому
 * показується частка, яку використовує сам застосунок. Для цього час процесора
 * процесу порівнюється з реальним часом між двома вимірами.
 *
 * Незалежні виміри (пам'ять, сховище, батарея) виконуються паралельно: сховище
 * звертається до файлової системи, і його затримка не гальмує решту. Лічильники
 * CPU й мережі залежать від попереднього виміру, тож лишаються в тілі послідовними.
 */
class AndroidResourceProbe(
    private val context: Context,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val compute: CoroutineDispatcher = Dispatchers.Default
) : ResourceProbe {

    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    private val uid = Process.myUid()
    private val cores = Runtime.getRuntime().availableProcessors()

    // Попередні показання лічильників; sample() викликається з одного потоку послідовно.
    private var lastWallMillis = -1L
    private var lastCpuMillis = -1L
    private var lastDownBytes = NetworkRate.UNSUPPORTED
    private var lastUpBytes = NetworkRate.UNSUPPORTED

    override suspend fun sample(): ResourceSnapshot = coroutineScope {
        val memory = async(compute) { readMemory() }
        val battery = async(compute) { readBattery() }
        val storage = async(io) { readStorage() }

        val wall = SystemClock.elapsedRealtime()
        val cpuTime = Process.getElapsedCpuTime()
        val down = TrafficStats.getUidRxBytes(uid)
        val up = TrafficStats.getUidTxBytes(uid)

        val elapsed = wall - lastWallMillis
        val cpu = if (lastWallMillis < 0) null else CpuLoad.percent(cpuTime - lastCpuMillis, elapsed, cores)
        val downRate = if (lastWallMillis < 0) 0.0 else NetworkRate.bytesPerSecond(lastDownBytes, down, elapsed)
        val upRate = if (lastWallMillis < 0) 0.0 else NetworkRate.bytesPerSecond(lastUpBytes, up, elapsed)
        lastWallMillis = wall
        lastCpuMillis = cpuTime
        lastDownBytes = down
        lastUpBytes = up

        val (used, total) = memory.await()
        val (percent, charging) = battery.await()
        val (storageUsed, storageTotal) = storage.await()
        val runtime = Runtime.getRuntime()

        ResourceSnapshot(
            timestampMillis = System.currentTimeMillis(),
            cpuPercent = cpu,
            memoryUsedBytes = used,
            memoryTotalBytes = total,
            appHeapBytes = runtime.totalMemory() - runtime.freeMemory(),
            batteryPercent = percent,
            charging = charging,
            networkDownBytesPerSec = downRate,
            networkUpBytesPerSec = upRate,
            storageUsedBytes = storageUsed,
            storageTotalBytes = storageTotal
        )
    }

    private fun readMemory(): Pair<Long, Long> {
        val info = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(info)
        return (info.totalMem - info.availMem) to info.totalMem
    }

    /** Повертає (відсоток або null, якщо батареї немає; чи йде зарядка). */
    private fun readBattery(): Pair<Int?, Boolean> {
        // Sticky-розсилка віддається одразу без реєстрації отримувача.
        val intent = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val percent = if (level >= 0 && scale > 0) level * 100 / scale else null
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return percent to charging
    }

    private fun readStorage(): Pair<Long, Long> {
        val stat = StatFs(context.filesDir.absolutePath)
        val total = stat.totalBytes
        return (total - stat.availableBytes) to total
    }
}
