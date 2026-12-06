package app.energymonitor.domain

/**
 * Читання й запис журналу у CSV за правилами RFC 4180: поля розділені комами,
 * поле з комою, лапкою чи переведенням рядка береться в лапки, лапка всередині
 * подвоюється. Назва станції вводиться користувачем, тож без цього кома в назві
 * зсувала б усі наступні стовпці.
 *
 * Пошкоджений рядок не заважає решті файлу: він потрапляє в перелік проблем і
 * пропускається. Файл відхиляється цілком лише тоді, коли не збігається заголовок,
 * бо тоді не можна довіряти порядку стовпців.
 */
object JournalCsv {

    val HEADER = listOf("label", "timestamp", "voltage", "current", "power_factor", "station_type")

    private const val BOM = '\uFEFF'

    private class Row(val line: Int, val fields: List<String>, val closed: Boolean)

    fun encode(entries: List<JournalEntry>): String = buildString {
        append(HEADER.joinToString(","))
        append('\n')
        entries.forEach { entry ->
            val fields = listOf(
                entry.label,
                JournalTime.format(entry.timestampMillis),
                entry.voltage.toString(),
                entry.current.toString(),
                entry.powerFactor.toString(),
                entry.stationType.apiValue
            )
            append(fields.joinToString(",") { escape(it) })
            append('\n')
        }
    }

    fun decode(text: String): ParseResult {
        val rows = tokenize(text.removePrefix(BOM.toString()))
        if (rows.isEmpty()) return ParseResult(emptyList(), emptyList())

        val header = rows.first().fields.map { it.trim().lowercase() }
        if (header != HEADER) {
            throw JournalFormatException(
                "Заголовок CSV має бути «${HEADER.joinToString(",")}», а в файлі «${rows.first().fields.joinToString(",")}»"
            )
        }

        val entries = mutableListOf<JournalEntry>()
        val issues = mutableListOf<ParseIssue>()
        rows.drop(1).forEach { row ->
            if (!row.closed) {
                issues += ParseIssue(row.line, "Лапка не закрита до кінця файлу")
                return@forEach
            }
            when (val parsed = parseRow(row)) {
                is RowResult.Valid -> entries += parsed.entry
                is RowResult.Invalid -> issues += ParseIssue(row.line, parsed.reason)
            }
        }
        return ParseResult(entries, issues)
    }

    private sealed interface RowResult {
        class Valid(val entry: JournalEntry) : RowResult
        class Invalid(val reason: String) : RowResult
    }

    private fun parseRow(row: Row): RowResult {
        val fields = row.fields
        if (fields.size != HEADER.size) {
            return RowResult.Invalid("Очікувалось ${HEADER.size} полів, знайдено ${fields.size}")
        }
        val label = fields[0].trim()
        val timestamp = JournalTime.parse(fields[1])
            ?: return RowResult.Invalid("Дата «${fields[1]}» не відповідає формату рррр-мм-ддTгг:хх:сс'Z'")
        val voltage = JournalValidator.parseNumber(fields[2])
            ?: return RowResult.Invalid("Напруга «${fields[2]}» не є числом")
        val current = JournalValidator.parseNumber(fields[3])
            ?: return RowResult.Invalid("Струм «${fields[3]}» не є числом")
        val powerFactor = JournalValidator.parseNumber(fields[4])
            ?: return RowResult.Invalid("cos(fi) «${fields[4]}» не є числом")
        val type = MeterType.values().firstOrNull { it.apiValue.equals(fields[5].trim(), ignoreCase = true) }
            ?: return RowResult.Invalid("Невідомий тип станції «${fields[5]}»")

        JournalValidator.check(label, voltage, current, powerFactor)?.let { return RowResult.Invalid(it) }
        return RowResult.Valid(JournalEntry(label, timestamp, voltage, current, powerFactor, type))
    }

    private fun escape(field: String): String {
        val needsQuotes = field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) "\"" + field.replace("\"", "\"\"") + "\"" else field
    }

    /**
     * Розбиває текст на рядки й поля одним проходом. Лапки перемикають режим, у якому
     * коми й переведення рядка є частиною значення; тому розділити текст за "\n"
     * заздалегідь не можна. Номер рядка рахується за початком запису, навіть якщо
     * запис займає кілька рядків файлу.
     */
    private fun tokenize(text: String): List<Row> {
        val rows = mutableListOf<Row>()
        var fields = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var fieldWasQuoted = false
        var line = 1
        var rowLine = 1
        var i = 0

        fun endRow(closed: Boolean) {
            fields.add(field.toString())
            field.clear()
            // Порожній рядок (один порожній незаквочений вміст) не є записом.
            val blank = fields.size == 1 && fields[0].isEmpty() && !fieldWasQuoted
            if (!blank || !closed) rows += Row(rowLine, fields, closed)
            fields = mutableListOf()
            fieldWasQuoted = false
        }

        while (i < text.length) {
            val c = text[i]
            when {
                inQuotes -> when {
                    c == '"' && i + 1 < text.length && text[i + 1] == '"' -> {
                        field.append('"')
                        i++
                    }
                    c == '"' -> inQuotes = false
                    else -> {
                        if (c == '\n') line++
                        field.append(c)
                    }
                }
                c == '"' -> {
                    inQuotes = true
                    fieldWasQuoted = true
                }
                c == ',' -> {
                    fields.add(field.toString())
                    field.clear()
                }
                c == '\r' || c == '\n' -> {
                    // CRLF рахується за один перенос рядка.
                    if (c == '\r' && i + 1 < text.length && text[i + 1] == '\n') i++
                    endRow(closed = true)
                    line++
                    rowLine = line
                }
                else -> field.append(c)
            }
            i++
        }
        if (inQuotes) {
            endRow(closed = false)
        } else if (field.isNotEmpty() || fields.isNotEmpty() || fieldWasQuoted) {
            endRow(closed = true)
        }
        return rows
    }
}
