package app.energymonitor.data.alerts

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import app.energymonitor.MainActivity
import app.energymonitor.R
import app.energymonitor.domain.NotificationAction
import app.energymonitor.domain.NotificationChannelId
import app.energymonitor.domain.NotificationPlan
import app.energymonitor.domain.NotificationPlanner
import app.energymonitor.ui.nav.Routes

class AndroidAlertNotifier(private val context: Context) : AlertNotifier {

    private val manager = NotificationManagerCompat.from(context)

    init {
        manager.createNotificationChannelsCompat(
            listOf(
                channel(NotificationChannelId.CRITICAL, NotificationManagerCompat.IMPORTANCE_HIGH, "Критичні порушення", vibrate = true),
                channel(NotificationChannelId.WARNING, NotificationManagerCompat.IMPORTANCE_DEFAULT, "Попередження"),
                channel(NotificationChannelId.SERVER, NotificationManagerCompat.IMPORTANCE_DEFAULT, "Повідомлення сервера"),
                channel(NotificationChannelId.LIVE, NotificationManagerCompat.IMPORTANCE_LOW, "Поточні показники")
            )
        )
    }

    @SuppressLint("MissingPermission")
    override fun show(plan: NotificationPlan) {
        if (!manager.areNotificationsEnabled()) return
        manager.notify(notificationId(plan.key), build(plan))
    }

    override fun cancel(key: String) {
        manager.cancel(notificationId(key))
    }

    @SuppressLint("MissingPermission")
    override fun updateSummary(activeCount: Int) {
        val id = notificationId(NotificationPlanner.SUMMARY_KEY)
        if (activeCount < 2 || !manager.areNotificationsEnabled()) {
            manager.cancel(id)
            return
        }
        val summary = NotificationCompat.Builder(context, NotificationChannelId.WARNING.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(context.getString(R.string.app_name))
            .setContentText(NotificationPlanner.summaryText(activeCount))
            .setGroup(NotificationPlanner.ALERT_GROUP)
            .setGroupSummary(true)
            .setAutoCancel(true)
            .setContentIntent(openIntent(requestKey = NotificationPlanner.SUMMARY_KEY))
            .build()
        manager.notify(id, summary)
    }

    private fun build(plan: NotificationPlan): android.app.Notification {
        val builder = NotificationCompat.Builder(context, plan.channel.id)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(plan.title)
            .setContentText(plan.text.lineSequence().first())
            .setStyle(NotificationCompat.BigTextStyle().bigText(plan.text))
            .setPriority(priority(plan.channel))
            .setCategory(if (plan.ongoing) NotificationCompat.CATEGORY_STATUS else NotificationCompat.CATEGORY_ALARM)
            .setOngoing(plan.ongoing)
            .setOnlyAlertOnce(plan.ongoing)
            .setAutoCancel(!plan.ongoing)
            .setContentIntent(openIntent(requestKey = plan.key))
        plan.group?.let(builder::setGroup)

        plan.actions.forEach { action ->
            when (action) {
                NotificationAction.ACKNOWLEDGE -> builder.addAction(
                    0, "Підтвердити", actionIntent(AlertActionReceiver.ACTION_ACKNOWLEDGE, plan)
                )
                NotificationAction.SNOOZE -> builder.addAction(
                    0, "Відкласти на ${AlertCenter.DEFAULT_SNOOZE_MILLIS / 60_000} хв",
                    actionIntent(AlertActionReceiver.ACTION_SNOOZE, plan)
                )
                NotificationAction.OPEN -> builder.addAction(0, "Переглянути", openIntent(requestKey = "open-${plan.key}"))
            }
        }
        return builder.build()
    }

    private fun actionIntent(action: String, plan: NotificationPlan): PendingIntent {
        val intent = Intent(context, AlertActionReceiver::class.java)
            .setAction(action)
            .putExtra(AlertActionReceiver.EXTRA_ALERT_ID, plan.alertId)
        return PendingIntent.getBroadcast(
            context, "$action-${plan.key}".hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun openIntent(requestKey: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(MainActivity.EXTRA_ROUTE, Routes.ALERTS)
        return PendingIntent.getActivity(
            context, requestKey.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun channel(id: NotificationChannelId, importance: Int, name: String, vibrate: Boolean = false) =
        NotificationChannelCompat.Builder(id.id, importance)
            .setName(name)
            .setVibrationEnabled(vibrate)
            .build()

    private fun priority(channel: NotificationChannelId) = when (channel) {
        NotificationChannelId.CRITICAL -> NotificationCompat.PRIORITY_HIGH
        NotificationChannelId.LIVE -> NotificationCompat.PRIORITY_LOW
        else -> NotificationCompat.PRIORITY_DEFAULT
    }

    private fun notificationId(key: String) = key.hashCode()
}
