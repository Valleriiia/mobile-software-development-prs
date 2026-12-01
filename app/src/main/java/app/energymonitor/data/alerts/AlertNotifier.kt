package app.energymonitor.data.alerts

import app.energymonitor.domain.NotificationPlan

interface AlertNotifier {
    fun show(plan: NotificationPlan)
    fun cancel(key: String)

    /** Згорнуте сповіщення групи; при менш ніж двох активних сповіщеннях його прибирають. */
    fun updateSummary(activeCount: Int)
}
