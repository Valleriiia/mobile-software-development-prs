package app.energymonitor.data.pdf

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class ReportFile(val name: String, val sizeBytes: Long, val modifiedMillis: Long, val file: File)

/** Список створених звітів і видалення; сам PDF створює [ReportWriter]. */
interface ReportStore {
    suspend fun list(): List<ReportFile>

    /** true, якщо файл існував і видалений. */
    suspend fun delete(name: String): Boolean
}

class FileReportStore(
    private val directory: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : ReportStore {

    override suspend fun list(): List<ReportFile> = withContext(dispatcher) {
        directory.listFiles { file -> file.isFile && file.extension.equals("pdf", ignoreCase = true) }
            .orEmpty()
            .map { ReportFile(it.name, it.length(), it.lastModified(), it) }
            .sortedByDescending { it.modifiedMillis }
    }

    override suspend fun delete(name: String): Boolean = withContext(dispatcher) {
        val file = File(directory, name)
        // Ім'я приходить з інтерфейсу, але видаляти дозволено лише файли самого каталогу звітів.
        if (file.canonicalFile.parentFile != directory.canonicalFile) return@withContext false
        file.isFile && file.delete()
    }
}
