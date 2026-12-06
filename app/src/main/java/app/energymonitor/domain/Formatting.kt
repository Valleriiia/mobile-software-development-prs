package app.energymonitor.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun Double.fmt(digits: Int = 2): String =
    String.format(Locale.US, "%.${digits}f", this)

fun Float.fmt(digits: Int = 2): String =
    String.format(Locale.US, "%.${digits}f", this)

fun Int.asHourLabel(): String = String.format(Locale.US, "%02d:00", this)

private val recordDateFormat = SimpleDateFormat("dd.MM HH:mm", Locale.US)

/** Мітка часу (мс) -> підпис виду "20.09 14:32". */
fun Long.asDateTimeLabel(): String = recordDateFormat.format(Date(this))

private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

fun Long.asTimeLabel(): String = timeFormat.format(Date(this))

/** Розмір у байтах -> "512 Б", "12.4 КБ", "3.1 МБ". */
fun Long.asByteSize(): String = when {
    this < 1024L -> "$this Б"
    this < 1024L * 1024 -> "${(this / 1024.0).fmt(1)} КБ"
    this < 1024L * 1024 * 1024 -> "${(this / (1024.0 * 1024)).fmt(1)} МБ"
    else -> "${(this / (1024.0 * 1024 * 1024)).fmt(1)} ГБ"
}

/** Форматер створюється щоразу, бо SimpleDateFormat не потокобезпечний. */
fun Long.asFullDateTimeLabel(): String = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).format(Date(this))
