package app.energymonitor.domain

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Збирає зміст звіту з даних і вибору користувача. Тут лише текст, таблиці й
 * числа для графіків, без прив'язки до PDF чи Android, тому вміст перевіряється
 * звичайними юніт-тестами, а той самий документ можна було б вивести й в інший формат.
 */
object ReportBuilder {

    /** Таблиця показників обмежена, щоб звіт за великою базою не виріс у сотні сторінок. */
    const val MAX_TABLE_ROWS = 150

    fun build(
        request: ReportRequest,
        readings: List<ReadingRecord>,
        series: ChartSeries,
        generatedAtMillis: Long,
        zone: TimeZone = TimeZone.getDefault()
    ): ReportDocument {
        val scoped = request.objectLabel?.let { label -> readings.filter { it.label == label } } ?: readings
        val title = request.title.trim().ifEmpty { "Звіт про енергоспоживання" }
        val generated = dateTime(generatedAtMillis, zone)

        val blocks = mutableListOf<ReportBlock>()
        blocks += ReportBlock.Heading("Загальні відомості")
        blocks += ReportBlock.KeyValues(
            listOfNotNull(
                "Об'єкт" to (request.objectLabel ?: "Усі точки обліку"),
                "Період графіка" to request.range.title,
                request.author.trim().takeIf { it.isNotEmpty() }?.let { "Автор" to it },
                "Сформовано" to generated,
                "Договірна потужність" to "${EnergyCalculator.CONTRACT_POWER_KW.fmt(1)} кВт"
            )
        )

        // Порядок розділів у звіті не залежить від порядку, в якому користувач їх позначав.
        ReportSection.values().filter { it in request.sections }.forEach { section ->
            when (section) {
                ReportSection.SUMMARY -> blocks += summary(scoped)
                ReportSection.READINGS -> blocks += readingsTable(scoped, zone)
                ReportSection.CHART -> blocks += chart(series)
                ReportSection.SHARES -> blocks += shares(readings)
                ReportSection.NOTES -> blocks += notes(request.notes)
            }
        }
        blocks += methodology()

        val subtitle = listOfNotNull(
            request.objectLabel ?: "Усі точки обліку",
            request.author.trim().takeIf { it.isNotEmpty() },
            generated
        ).joinToString(" · ")
        return ReportDocument(title, subtitle, blocks)
    }

    /** Ім'я файлу: очищена назва та мітка часу, щоб повторні звіти не затирали один одного. */
    fun fileName(title: String, generatedAtMillis: Long, zone: TimeZone = TimeZone.getDefault()): String {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).apply { timeZone = zone }.format(Date(generatedAtMillis))
        val base = AttachmentNames.sanitize(title.trim().ifEmpty { "Звіт" }.take(40)).replace(' ', '_')
        return "${base}_$stamp.pdf"
    }

    private fun summary(readings: List<ReadingRecord>): List<ReportBlock> {
        val blocks = mutableListOf<ReportBlock>(ReportBlock.Heading(ReportSection.SUMMARY.title))
        if (readings.isEmpty()) {
            blocks += ReportBlock.Paragraph("Для вибраного об'єкта показників ще немає, тому підсумок не обчислюється.")
            return blocks
        }
        val stats = ReadingAnalytics.aggregate(readings)
        val averagePf = readings.map { it.powerFactor }.average()
        blocks += ReportBlock.KeyValues(
            listOf(
                "Кількість показників" to stats.count.toString(),
                "Середня потужність" to "${stats.averagePowerKw.fmt(2)} кВт",
                "Пікова потужність" to "${stats.peakPowerKw.fmt(2)} кВт (${stats.peakLabel})",
                "Середній cos φ" to averagePf.fmt(2),
                "Підвищене навантаження" to "${stats.warningCount} показників",
                "Перевантаження" to "${stats.overloadCount} показників"
            )
        )
        val peakPercent = stats.peakPowerKw / EnergyCalculator.CONTRACT_POWER_KW * 100
        blocks += ReportBlock.Paragraph(
            "Пікова потужність становить ${peakPercent.fmt(0)} % від договірної. " + when {
                stats.overloadCount > 0 ->
                    "Договірну потужність перевищено в ${stats.overloadCount} з ${stats.count} показників, " +
                        "тому варто перевірити розподіл навантаження."
                stats.warningCount > 0 ->
                    "Перевищень договірної потужності немає, але ${stats.warningCount} показників наближаються до межі."
                else -> "Усі показники в межах норми."
            }
        )
        return blocks
    }

    private fun readingsTable(readings: List<ReadingRecord>, zone: TimeZone): List<ReportBlock> {
        val blocks = mutableListOf<ReportBlock>(ReportBlock.Heading(ReportSection.READINGS.title))
        if (readings.isEmpty()) {
            blocks += ReportBlock.Paragraph("Показників немає.")
            return blocks
        }
        val newestFirst = readings.sortedByDescending { it.timestampMillis }
        val rows = newestFirst.take(MAX_TABLE_ROWS).map { record ->
            listOf(
                dateTime(record.timestampMillis, zone),
                record.label,
                record.voltage.fmt(0),
                record.current.fmt(1),
                record.powerFactor.fmt(2),
                record.activePowerKw.fmt(2),
                ReadingAnalytics.levelOf(record).title
            )
        }
        blocks += ReportBlock.Table(
            headers = listOf("Час", "Точка", "U, В", "I, А", "cos φ", "P, кВт", "Стан"),
            rows = rows,
            weights = listOf(1.7f, 2.2f, 0.9f, 0.9f, 0.9f, 1.1f, 1.6f),
            rightAligned = setOf(2, 3, 4, 5)
        )
        if (readings.size > MAX_TABLE_ROWS) {
            blocks += ReportBlock.Paragraph("Показано $MAX_TABLE_ROWS найновіших записів із ${readings.size}.")
        }
        return blocks
    }

    private fun chart(series: ChartSeries): List<ReportBlock> {
        val blocks = mutableListOf<ReportBlock>(ReportBlock.Heading(ReportSection.CHART.title))
        val stats = series.stats
        if (stats == null || series.buckets.isEmpty()) {
            blocks += ReportBlock.Paragraph("Даних про споживання за цей період немає.")
            return blocks
        }
        blocks += ReportBlock.BarChart(
            title = "Енергія за інтервалами, кВт·год (${series.range.title})",
            labels = series.labels,
            values = series.buckets.map { it.energyKwh }
        )
        blocks += ReportBlock.Paragraph(
            "Разом за період ${stats.totalKwh.fmt(1)} кВт·год, у середньому ${stats.averageKwh.fmt(1)} кВт·год " +
                "за інтервал. Максимум ${stats.peakKwh.fmt(1)} кВт·год припадає на ${series.labels[stats.peakIndex]}."
        )
        return blocks
    }

    private fun shares(readings: List<ReadingRecord>): List<ReportBlock> {
        val blocks = mutableListOf<ReportBlock>(ReportBlock.Heading(ReportSection.SHARES.title))
        val shares = EnergyHistory.shareByMeter(readings)
        if (shares.isEmpty()) {
            blocks += ReportBlock.Paragraph("Розподіл не обчислюється: немає показників із ненульовою потужністю.")
            return blocks
        }
        blocks += ReportBlock.Paragraph("Частка кожної точки обліку в сумарній потужності за її останнім показником.")
        blocks += ReportBlock.Table(
            headers = listOf("Точка", "Потужність, кВт", "Частка, %"),
            rows = shares.map { listOf(it.label, it.powerKw.fmt(2), it.percent.fmt(1)) },
            weights = listOf(3f, 1.5f, 1.2f),
            rightAligned = setOf(1, 2)
        )
        blocks += ReportBlock.BarChart(
            title = "Потужність за точками, кВт",
            labels = shares.map { it.label },
            values = shares.map { it.powerKw }
        )
        return blocks
    }

    private fun notes(text: String): List<ReportBlock> {
        val blocks = mutableListOf<ReportBlock>(ReportBlock.Heading(ReportSection.NOTES.title))
        val paragraphs = text.split(Regex("\\n\\s*\\n")).map { it.trim() }.filter { it.isNotEmpty() }
        if (paragraphs.isEmpty()) {
            blocks += ReportBlock.Paragraph("Висновки автором не додано.")
        } else {
            paragraphs.forEach { blocks += ReportBlock.Paragraph(it) }
        }
        return blocks
    }

    private fun methodology(): List<ReportBlock> = listOf(
        ReportBlock.Heading("Методика розрахунку", level = 2),
        ReportBlock.Paragraph(
            "Активна потужність обчислюється за формулою P = U · I · cos φ, де U — напруга в вольтах, " +
                "I — струм в амперах, cos φ — коефіцієнт потужності. Стан показника визначається за часткою " +
                "від договірної потужності ${EnergyCalculator.CONTRACT_POWER_KW.fmt(1)} кВт: «Норма» — менше 75 %, " +
                "«Підвищене» — від 75 % і до межі, «Перевантаження» — від 100 %."
        )
    )

    private fun dateTime(millis: Long, zone: TimeZone): String =
        SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.US).apply { timeZone = zone }.format(Date(millis))
}
