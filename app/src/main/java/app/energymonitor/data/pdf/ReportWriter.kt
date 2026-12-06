package app.energymonitor.data.pdf

import app.energymonitor.domain.ReportDocument
import java.io.File

interface ReportWriter {
    /**
     * Створює файл [fileName] і повертає його. [onProgress] викликається після
     * кожної сторінки (зроблено, усього) з фонового потоку. Корутина, яку скасовано
     * посеред роботи, не лишає після себе недописаного файлу.
     */
    suspend fun write(document: ReportDocument, fileName: String, onProgress: (done: Int, total: Int) -> Unit): File
}
