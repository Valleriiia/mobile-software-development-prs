package app.energymonitor.data

import android.content.Context
import androidx.room.Room
import app.energymonitor.data.alerts.AlertCenter
import app.energymonitor.data.alerts.AlertCoordinator
import app.energymonitor.data.alerts.AlertNotifier
import app.energymonitor.data.alerts.AndroidAlertNotifier
import app.energymonitor.data.auth.AuthApiService
import app.energymonitor.data.auth.AuthInterceptor
import app.energymonitor.data.auth.AuthRepository
import app.energymonitor.data.auth.SessionManager
import app.energymonitor.data.auth.SharedPreferencesTokenStorage
import app.energymonitor.data.error.CompositeErrorLogger
import app.energymonitor.data.files.AttachmentStore
import app.energymonitor.data.files.FileAttachmentStore
import app.energymonitor.data.files.FileJournalStore
import app.energymonitor.data.files.JournalStore
import app.energymonitor.data.error.ErrorLogger
import app.energymonitor.data.error.FileErrorLogger
import app.energymonitor.data.live.SimulatedMeterSensors
import app.energymonitor.data.location.FusedLocationProvider
import app.energymonitor.data.location.LocationTracker
import app.energymonitor.data.media.ThumbnailLoader
import app.energymonitor.data.error.LogcatErrorLogger
import app.energymonitor.data.network.AndroidNetworkMonitor
import app.energymonitor.data.network.ApiExecutor
import app.energymonitor.data.pdf.AndroidPdfReportWriter
import app.energymonitor.data.pdf.FileReportStore
import app.energymonitor.data.pdf.ReportStore
import app.energymonitor.data.pdf.ReportWriter
import app.energymonitor.data.remote.MockAuth
import app.energymonitor.data.remote.MockBackend
import app.energymonitor.data.remote.MockServerInterceptor
import app.energymonitor.data.remote.ReadingsApiService
import app.energymonitor.data.remote.RetrofitClient
import app.energymonitor.data.sensors.CompositeSensorSource
import app.energymonitor.data.sensors.GridSensorSource
import app.energymonitor.data.sensors.MotionFeed
import app.energymonitor.data.sensors.PhoneVectorSource
import app.energymonitor.data.sensors.SimulatedVectorSource
import app.energymonitor.data.sensors.PhoneSensorSource
import app.energymonitor.data.sensors.SensorMonitor
import app.energymonitor.data.resources.AndroidResourceProbe
import app.energymonitor.data.resources.CpuLoadGenerator
import app.energymonitor.data.resources.LoadGenerator
import app.energymonitor.data.resources.ResourceMonitor
import app.energymonitor.data.sensors.SharedPreferencesSensorPreferences
import app.energymonitor.data.settings.SharedPreferencesThemePreferences
import app.energymonitor.data.settings.ThemeSettings
import app.energymonitor.data.source.RetrofitReadingsRemoteSource
import app.energymonitor.data.source.RoomReadingsLocalSource
import app.energymonitor.viewmodel.AppMessenger
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * Ручне впровадження залежностей: єдине місце, де збираються база, мережа та
 * репозиторії. Контейнер живе стільки, скільки процес застосунку, тому поворот
 * екрана не створює другу базу й не "скидає" мок-сервер.
 */
class AppContainer private constructor(context: Context) {

    val database: AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, "energy_monitor.db").build()

    // Журнал збоїв: Logcat для розробника і файл, який адміністратор бачить в застосунку.
    val errorLogger: ErrorLogger = CompositeErrorLogger(
        LogcatErrorLogger(),
        FileErrorLogger(File(context.filesDir, "network_errors.log"))
    )

    val messenger = AppMessenger()

    // Файловий журнал показників (CSV/JSON) у внутрішній пам'яті застосунку.
    val journalStore: JournalStore = FileJournalStore(File(context.filesDir, "journal"))

    // Фото й документи енергетичних об'єктів; кеш мініатюр спільний для всіх екранів.
    val attachmentStore: AttachmentStore = FileAttachmentStore(File(context.filesDir, "attachments"))
    val thumbnails = ThumbnailLoader()

    // Режим оформлення зберігається між запусками й спільний для всіх екранів.
    val themeSettings = ThemeSettings(SharedPreferencesThemePreferences(context))

    // Моніторинг ресурсів пристрою й генератор навантаження для перевірки шкали процесора.
    val resourceMonitor = ResourceMonitor(AndroidResourceProbe(context))
    val loadGenerator: LoadGenerator = CpuLoadGenerator()

    // PDF-звіти лежать у каталозі reports, відкритому для FileProvider.
    private val reportsDirectory = File(context.filesDir, "reports")
    val reportWriter: ReportWriter = AndroidPdfReportWriter(reportsDirectory)
    val reportStore: ReportStore = FileReportStore(reportsDirectory)

    val backend = MockBackend()
    val mockAuth = MockAuth()

    val sensors = SimulatedMeterSensors()

    val sessionManager = SessionManager(SharedPreferencesTokenStorage(context))

    private val httpClient = RetrofitClient.buildHttpClient(
        AuthInterceptor(sessionManager),
        MockServerInterceptor(backend, mockAuth)
    )
    private val api: ReadingsApiService = RetrofitClient.createService(httpClient, ReadingsApiService::class.java)
    private val authApi: AuthApiService = RetrofitClient.createService(httpClient, AuthApiService::class.java)
    private val apiExecutor = ApiExecutor(
        networkMonitor = AndroidNetworkMonitor(context),
        logger = errorLogger
    )

    val readingsRepository = ReadingsRepository(
        local = RoomReadingsLocalSource(database.readingDao(), database),
        remote = RetrofitReadingsRemoteSource(api, apiExecutor)
    )

    val metersRepository = MetersRepository(api, apiExecutor)

    // Відстеження позиції користувача через Fused Location Provider.
    val locationTracker = LocationTracker(FusedLocationProvider(context))

    val authRepository = AuthRepository(authApi, apiExecutor, sessionManager)

    // Скоуп процесу: потоки сенсорів не повинні залежати від життя окремого екрана.
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val sensorMonitor = SensorMonitor(
        source = CompositeSensorSource(PhoneSensorSource(context), GridSensorSource(SimulatedMeterSensors())),
        scope = appScope,
        preferences = SharedPreferencesSensorPreferences(context)
    )

    val motionFeed = MotionFeed(PhoneVectorSource(context), SimulatedVectorSource())

    val alertNotifier: AlertNotifier = AndroidAlertNotifier(context)
    val alertCenter = AlertCenter(appScope, alertNotifier)
    val alertCoordinator = AlertCoordinator(sensorMonitor, alertCenter, alertNotifier, appScope)

    // Маршрут, який просить відкрити сповіщення; NavHost забирає його й обнуляє.
    val pendingRoute = MutableStateFlow<String?>(null)

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun get(context: Context): AppContainer =
            instance ?: synchronized(this) {
                instance ?: AppContainer(context.applicationContext).also { instance = it }
            }
    }
}
