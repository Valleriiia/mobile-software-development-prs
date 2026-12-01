package app.energymonitor.data.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import app.energymonitor.data.AppContainer

/** Обробляє кнопки сповіщення, не відкриваючи застосунок. */
class AlertActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val alertId = intent.getStringExtra(EXTRA_ALERT_ID) ?: return
        val center = AppContainer.get(context).alertCenter
        when (intent.action) {
            ACTION_ACKNOWLEDGE -> center.acknowledge(alertId)
            ACTION_SNOOZE -> center.snooze(alertId)
        }
    }

    companion object {
        const val ACTION_ACKNOWLEDGE = "app.energymonitor.action.ACKNOWLEDGE"
        const val ACTION_SNOOZE = "app.energymonitor.action.SNOOZE"
        const val EXTRA_ALERT_ID = "alert_id"
    }
}
