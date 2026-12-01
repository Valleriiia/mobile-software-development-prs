package app.energymonitor.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import app.energymonitor.data.alerts.AlertCenter
import app.energymonitor.data.alerts.AlertCoordinator
import app.energymonitor.domain.Alert
import app.energymonitor.domain.AlertStatus
import app.energymonitor.domain.PushPayload
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class AlertsUiState(
    val alerts: List<Alert> = emptyList(),
    val totalCount: Int = 0,
    val statusFilter: AlertStatus? = null,
    val monitoring: Boolean = false,
    val liveNotification: Boolean = false
)

class AlertsViewModel(
    private val center: AlertCenter,
    private val coordinator: AlertCoordinator
) : ViewModel() {

    private val statusFilter = MutableStateFlow<AlertStatus?>(null)
    private var pushCounter = 0

    val state: StateFlow<AlertsUiState> = combine(
        center.alerts, statusFilter, coordinator.monitoring, coordinator.liveNotification
    ) { alerts, filter, monitoring, live ->
        AlertsUiState(
            alerts = alerts.filter { filter == null || it.status == filter },
            totalCount = alerts.size,
            statusFilter = filter,
            monitoring = monitoring,
            liveNotification = live
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AlertsUiState())

    fun setStatusFilter(status: AlertStatus?) {
        statusFilter.value = status
    }

    fun setMonitoring(enabled: Boolean) = coordinator.setMonitoring(enabled)

    fun setLiveNotification(enabled: Boolean) = coordinator.setLiveNotification(enabled)

    fun acknowledge(id: String) = center.acknowledge(id)

    fun snooze(id: String) = center.snooze(id)

    fun dismiss(id: String) = center.dismiss(id)

    fun clearResolved() = center.clearResolved()

    /** Підставляє дані так, як їх доставив би push-канал, і пропускає через той самий розбір. */
    fun simulatePush() {
        pushCounter += 1
        val payload = mapOf(
            PushPayload.KEY_TITLE to "Планове відключення №$pushCounter",
            PushPayload.KEY_BODY to "Енергопостачання корпусу 18 буде обмежене з 14:00 до 16:00",
            PushPayload.KEY_SEVERITY to if (pushCounter % 2 == 0) "critical" else "warning"
        )
        PushPayload.parse(payload)?.let(center::onServerMessage)
    }
}

class AlertsViewModelFactory(
    private val center: AlertCenter,
    private val coordinator: AlertCoordinator
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = AlertsViewModel(center, coordinator) as T
}
