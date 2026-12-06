package app.energymonitor.domain

enum class ReportSection(val title: String) {
    SUMMARY("Ключові показники"),
    READINGS("Таблиця показників"),
    CHART("Споживання за період"),
    SHARES("Розподіл за точками"),
    NOTES("Висновки")
}

/** Вибір користувача перед формуванням звіту. [objectLabel] null означає "усі точки". */
data class ReportRequest(
    val title: String,
    val author: String,
    val objectLabel: String?,
    val range: ChartRange,
    val sections: Set<ReportSection>,
    val notes: String
)

/** Блоки, з яких складається звіт. Вони не знають ні про сторінки, ні про PDF: це робота розкладки. */
sealed interface ReportBlock {
    /** [level] 1 — розділ із лінією під заголовком, 2 — підрозділ. */
    data class Heading(val text: String, val level: Int = 1) : ReportBlock

    data class Paragraph(val text: String) : ReportBlock

    data class KeyValues(val rows: List<Pair<String, String>>) : ReportBlock

    /** [weights] задають відносну ширину стовпців, [rightAligned] — номери числових стовпців. */
    data class Table(
        val headers: List<String>,
        val rows: List<List<String>>,
        val weights: List<Float>,
        val rightAligned: Set<Int> = emptySet()
    ) : ReportBlock

    data class BarChart(val title: String, val labels: List<String>, val values: List<Double>) : ReportBlock

    data object PageBreak : ReportBlock
}

data class ReportDocument(val title: String, val subtitle: String, val blocks: List<ReportBlock>)
