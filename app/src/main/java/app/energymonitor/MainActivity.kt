package app.energymonitor

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.energymonitor.data.AppContainer
import app.energymonitor.data.auth.Session
import app.energymonitor.data.auth.SessionEvent
import app.energymonitor.domain.Permissions
import app.energymonitor.ui.auth.AuthScreen
import app.energymonitor.ui.calculator.CalculatorScreen
import app.energymonitor.ui.common.AccessDeniedScreen
import app.energymonitor.ui.dashboard.DashboardScreen
import app.energymonitor.ui.errorlog.ErrorLogScreen
import app.energymonitor.ui.alerts.AlertsScreen
import app.energymonitor.ui.animated.AnimatedDashboardScreen
import app.energymonitor.ui.attachments.AttachmentsScreen
import app.energymonitor.ui.journal.FileJournalScreen
import app.energymonitor.ui.report.ReportScreen
import app.energymonitor.ui.resources.ResourceMonitorScreen
import app.energymonitor.ui.charts.ConsumptionChartScreen
import app.energymonitor.ui.components.MotionSensorsScreen
import app.energymonitor.ui.live.LiveMonitorScreen
import app.energymonitor.ui.sensors.SensorPanelScreen
import app.energymonitor.ui.menu.MainMenuScreen
import app.energymonitor.ui.meters.MetersScreen
import app.energymonitor.ui.monitor.MonitorScreen
import app.energymonitor.ui.nav.Routes
import app.energymonitor.ui.profile.ProfileScreen
import app.energymonitor.ui.reading.AddReadingScreen
import app.energymonitor.ui.reading.ReadingsListScreen
import app.energymonitor.ui.theme.EnergyMonitorTheme
import app.energymonitor.viewmodel.AuthViewModel
import app.energymonitor.viewmodel.AuthViewModelFactory
import app.energymonitor.viewmodel.LiveMonitorViewModel
import app.energymonitor.viewmodel.LiveMonitorViewModelFactory
import app.energymonitor.viewmodel.MetersViewModel
import app.energymonitor.viewmodel.MetersViewModelFactory
import app.energymonitor.viewmodel.ReadingsViewModel
import app.energymonitor.viewmodel.AlertsViewModel
import app.energymonitor.viewmodel.ConsumptionChartViewModel
import app.energymonitor.viewmodel.ConsumptionChartViewModelFactory
import app.energymonitor.viewmodel.MotionViewModel
import app.energymonitor.viewmodel.MotionViewModelFactory
import app.energymonitor.viewmodel.AlertsViewModelFactory
import app.energymonitor.viewmodel.AnimatedDashboardViewModel
import app.energymonitor.viewmodel.AnimatedDashboardViewModelFactory
import app.energymonitor.viewmodel.AttachmentsViewModel
import app.energymonitor.viewmodel.AttachmentsViewModelFactory
import app.energymonitor.viewmodel.FileJournalViewModel
import app.energymonitor.viewmodel.FileJournalViewModelFactory
import app.energymonitor.viewmodel.ReportViewModel
import app.energymonitor.viewmodel.ReportViewModelFactory
import app.energymonitor.viewmodel.ResourceMonitorViewModel
import app.energymonitor.viewmodel.ResourceMonitorViewModelFactory
import app.energymonitor.viewmodel.SensorPanelViewModel
import app.energymonitor.viewmodel.SensorPanelViewModelFactory
import app.energymonitor.viewmodel.ReadingsViewModelFactory
import kotlinx.coroutines.delay

/**
 * Єдина Activity застосунку. Лише підключає тему Material і кореневий
 * composable EnergyMonitorApp, а вся навігація та екрани живуть у Compose.
 */
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        publishRequestedRoute(intent)
        setContent {
            val themeMode by AppContainer.get(this).themeSettings.mode.collectAsState()
            EnergyMonitorTheme(darkTheme = themeMode.isDark(isSystemInDarkTheme())) {
                EnergyMonitorApp()
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        publishRequestedRoute(intent)
    }

    private fun publishRequestedRoute(intent: Intent?) {
        intent?.getStringExtra(EXTRA_ROUTE)?.let { AppContainer.get(this).pendingRoute.value = it }
    }

    companion object {
        const val EXTRA_ROUTE = "route"
    }
}

/**
 * Кореневий composable: вирішує, що показати, екран входу чи основний застосунок.
 * Рішення залежить від сесії (SessionManager): поки її немає, навігаційний граф
 * не створюється. Вихід, відхилення токена сервером і закінчення його терміну
 * дії лише очищують сесію, а повернення на екран входу відбувається саме собою.
 */
@Composable
fun EnergyMonitorApp() {
    // Контейнер залежностей живе стільки, скільки процес: поворот екрана не створює
    // другу базу і не "скидає" мок-сервер (див. AppContainer).
    val container = AppContainer.get(LocalContext.current)
    val session by container.sessionManager.session.collectAsState()
    val authViewModel: AuthViewModel =
        viewModel(factory = AuthViewModelFactory(container.authRepository))
    var notice by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        container.sessionManager.events.collect { event ->
            if (event is SessionEvent.Expired) notice = event.message
        }
    }

    // Токен може закінчитися, поки користувач просто дивиться на екран і нічого
    // не надсилає, тож чекаємо до моменту закінчення й завершуємо сесію самі.
    LaunchedEffect(session) {
        val current = session ?: return@LaunchedEffect
        notice = null
        val remaining = current.expiresAtMillis - System.currentTimeMillis()
        if (remaining > 0) delay(remaining)
        container.sessionManager.expire("Термін дії сесії минув. Увійдіть знову")
    }

    // Повідомлення від ViewModel показуються по черзі: showSnackbar призупиняється,
    // доки попереднє не зникне, тож collect природно утворює чергу.
    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        container.messenger.messages.collect { message ->
            val result = snackbarHostState.showSnackbar(
                message = message.text,
                actionLabel = message.actionLabel,
                duration = SnackbarDuration.Long
            )
            if (result == SnackbarResult.ActionPerformed) message.onAction?.invoke()
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Box(modifier = Modifier.fillMaxSize()) {
            val current = session
            if (current == null) {
                AuthScreen(viewModel = authViewModel, notice = notice)
            } else {
                EnergyMonitorNavGraph(container = container, session = current)
            }
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
            )
        }
    }
}

/**
 * Навігаційний граф: зіставляє кожен маршрут із Routes з екраном.
 * Налаштування notifyOnOverload підняте (hoisted) на цей рівень, щоб
 * зберігатися при переходах між екранами. Кнопка "назад" на екранах
 * викликає navController.popBackStack(): знімає поточний екран зі стеку
 * і повертає на попередній. Права з ролі сесії визначають, які дії доступні.
 */
@Composable
private fun EnergyMonitorNavGraph(container: AppContainer, session: Session) {
    var notifyOnOverload by remember { mutableStateOf(true) }
    val readingsViewModel: ReadingsViewModel =
        viewModel(factory = ReadingsViewModelFactory(container.readingsRepository, container.messenger))
    val metersViewModel: MetersViewModel =
        viewModel(
            factory = MetersViewModelFactory(
                container.metersRepository,
                container.readingsRepository,
                container.locationTracker,
                container.messenger
            )
        )
    val navController = rememberNavController()
    val canEdit = Permissions.canEditReadings(session.role)
    val canViewErrorLog = Permissions.canViewErrorLog(session.role)

    val pendingRoute by container.pendingRoute.collectAsState()
    LaunchedEffect(pendingRoute) {
        pendingRoute?.let { route ->
            navController.navigate(route) { launchSingleTop = true }
            container.pendingRoute.value = null
        }
    }

    NavHost(navController = navController, startDestination = Routes.MENU) {
        // Головне меню: стартовий екран, "назад" на ньому не потрібна
        composable(Routes.MENU) {
            MainMenuScreen(
                onNavigate = { route -> navController.navigate(route) },
                canAddReadings = canEdit,
                canViewErrorLog = canViewErrorLog
            )
        }
        // Екрани-призначення: у кожного є onBack для повернення в меню
        composable(Routes.MONITOR) { MonitorScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.CALCULATOR) { CalculatorScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.DASHBOARD) { DashboardScreen(onBack = { navController.popBackStack() }) }
        composable(Routes.MOTION) {
            val motionViewModel: MotionViewModel = viewModel(factory = MotionViewModelFactory(container.motionFeed))
            MotionSensorsScreen(viewModel = motionViewModel, onBack = { navController.popBackStack() })
        }
        composable(Routes.ANIMATED) {
            val dashboardViewModel: AnimatedDashboardViewModel = viewModel(
                factory = AnimatedDashboardViewModelFactory(container.sensors)
            )
            AnimatedDashboardScreen(viewModel = dashboardViewModel, onBack = { navController.popBackStack() })
        }
        composable(Routes.JOURNAL) {
            val journalViewModel: FileJournalViewModel = viewModel(
                factory = FileJournalViewModelFactory(container.journalStore)
            )
            FileJournalScreen(viewModel = journalViewModel, onBack = { navController.popBackStack() })
        }
        composable(Routes.ATTACHMENTS) {
            val attachmentsViewModel: AttachmentsViewModel = viewModel(
                factory = AttachmentsViewModelFactory(container.attachmentStore, container.metersRepository)
            )
            AttachmentsScreen(
                viewModel = attachmentsViewModel,
                loader = container.thumbnails,
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.REPORTS) {
            val reportViewModel: ReportViewModel = viewModel(
                factory = ReportViewModelFactory(container.readingsRepository, container.reportWriter, container.reportStore)
            )
            ReportScreen(viewModel = reportViewModel, onBack = { navController.popBackStack() })
        }
        composable(Routes.RESOURCES) {
            val resourceViewModel: ResourceMonitorViewModel = viewModel(
                factory = ResourceMonitorViewModelFactory(container.resourceMonitor, container.themeSettings, container.loadGenerator)
            )
            ResourceMonitorScreen(viewModel = resourceViewModel, onBack = { navController.popBackStack() })
        }
        composable(Routes.CHARTS) {
            val chartViewModel: ConsumptionChartViewModel = viewModel(
                factory = ConsumptionChartViewModelFactory(container.readingsRepository)
            )
            ConsumptionChartScreen(viewModel = chartViewModel, onBack = { navController.popBackStack() })
        }
        composable(Routes.ALERTS) {
            val alertsViewModel: AlertsViewModel = viewModel(
                factory = AlertsViewModelFactory(container.alertCenter, container.alertCoordinator)
            )
            AlertsScreen(
                viewModel = alertsViewModel,
                canUseDevTools = Permissions.canUseDevTools(session.role),
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.SENSORS) {
            val sensorViewModel: SensorPanelViewModel = viewModel(
                factory = SensorPanelViewModelFactory(container.sensorMonitor)
            )
            SensorPanelScreen(viewModel = sensorViewModel, onBack = { navController.popBackStack() })
        }
        composable(Routes.LIVE) {
            // ViewModel створюється всередині destination, тож живе лише поки екран у стеку:
            // після виходу її scope скасовується, і датчики зупиняються.
            val liveViewModel: LiveMonitorViewModel = viewModel(
                factory = LiveMonitorViewModelFactory(
                    container.sensors,
                    container.readingsRepository,
                    container.messenger
                )
            )
            LiveMonitorScreen(
                viewModel = liveViewModel,
                canSimulateFaults = Permissions.canUseDevTools(session.role),
                onBack = { navController.popBackStack() }
            )
        }
        composable(Routes.ADD_READING) {
            if (canEdit) {
                AddReadingScreen(viewModel = readingsViewModel, onBack = { navController.popBackStack() })
            } else {
                AccessDeniedScreen(onBack = { navController.popBackStack() })
            }
        }
        composable(Routes.READINGS_LIST) {
            ReadingsListScreen(
                viewModel = readingsViewModel,
                onBack = { navController.popBackStack() },
                canEdit = canEdit
            )
        }
        composable(Routes.METERS) { MetersScreen(viewModel = metersViewModel, onBack = { navController.popBackStack() }) }
        composable(Routes.ERROR_LOG) {
            if (canViewErrorLog) {
                ErrorLogScreen(logger = container.errorLogger, onBack = { navController.popBackStack() })
            } else {
                AccessDeniedScreen(onBack = { navController.popBackStack() })
            }
        }
        // Маршрут з аргументом: {fromScreen} підставляється під час navigate()
        // і зчитується з backStackEntry.arguments
        composable(
            route = Routes.PROFILE_PATTERN,
            arguments = listOf(navArgument("fromScreen") { type = NavType.StringType })
        ) { backStackEntry ->
            ProfileScreen(
                fromScreen = backStackEntry.arguments?.getString("fromScreen") ?: Routes.MENU,
                notifyOnOverload = notifyOnOverload,
                onToggleNotify = { notifyOnOverload = it },
                session = session,
                backend = container.backend,
                mockAuth = container.mockAuth,
                onLogout = { container.authRepository.logout() },
                onBack = { navController.popBackStack() }
            )
        }
    }
}
