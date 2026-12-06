package app.energymonitor.ui.nav

object Routes {
    // Головне меню: стартовий екран графа
    const val MENU = "menu"

    // Поточні показники лічильника з анімацією
    const val MONITOR = "monitor"

    // Розрахунок потужності та вартості, графік добового профілю
    const val CALCULATOR = "calculator"

    // Панель з режимами роботи та переліком споживачів
    const val DASHBOARD = "dashboard"

    // Форма додавання показників
    const val ADD_READING = "add_reading"

    // Історія збережених показників
    const val READINGS_LIST = "readings_list"

    // Точки обліку з REST API: картки навантаження й вартості
    const val METERS = "meters"

    // Живий моніторинг: об'єднані потоки датчиків (Flow + Coroutines)
    const val LIVE = "live"

    // Панель сенсорів: показання, пороги, фільтрація й журнал
    const val SENSORS = "sensors"

    // Сповіщення про порушення порогів
    const val ALERTS = "alerts"

    // Графіки споживання за період і структура за точками обліку
    const val CHARTS = "charts"

    // Індикатори акселерометра й гіроскопа, оцінка вібрації
    const val MOTION = "motion"

    // Анімований дашборд: пов'язані шкали, дуга потужності, тренди
    const val ANIMATED = "animated"

    // Журнал показників у файлі CSV/JSON
    const val JOURNAL = "journal"

    // Фото та документи енергетичних об'єктів
    const val ATTACHMENTS = "attachments"

    // PDF-звіти про енергоспоживання
    const val REPORTS = "reports"

    // Ресурси пристрою: процесор, пам'ять, батарея, мережа, сховище; тема
    const val RESOURCES = "resources"

    // Журнал мережевих помилок (лише для адміністратора)
    const val ERROR_LOG = "error_log"

    // Шаблон маршруту з аргументом, {fromScreen} замінюється значенням у profile()
    const val PROFILE_PATTERN = "profile/{fromScreen}"

    // Будує готовий маршрут для navigate(), підставляючи назву екрана
    fun profile(fromScreen: String) = "profile/$fromScreen"
}