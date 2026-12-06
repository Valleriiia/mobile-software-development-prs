package app.energymonitor.data.files

import app.energymonitor.domain.Attachment
import java.io.File
import java.io.InputStream

/**
 * Файл, який користувач вибрав у системному вибирачі. Вміст відкривається
 * замість зберігання InputStream: джерело читають двічі (спершу заголовок для
 * перевірки типу, потім увесь вміст для копіювання), а потік можна прочитати лише раз.
 */
class IncomingFile(
    val name: String?,
    val mimeType: String?,
    val sizeBytes: Long?,
    val open: () -> InputStream
)

sealed interface ImportResult {
    data class Added(val attachment: Attachment) : ImportResult
    data class Rejected(val fileName: String, val reason: String) : ImportResult
}

sealed interface RenameResult {
    data class Renamed(val attachment: Attachment) : RenameResult
    data class Invalid(val reason: String) : RenameResult
    data object NotFound : RenameResult
}

/** Сховище файлів, прикріплених до енергетичних об'єктів. Усі методи безпечно викликати з головного потоку. */
interface AttachmentStore {
    suspend fun list(meterId: String): List<Attachment>

    suspend fun import(meterId: String, file: IncomingFile): ImportResult

    suspend fun rename(id: String, newName: String): RenameResult

    /** true, якщо запис існував. */
    suspend fun delete(id: String): Boolean

    fun fileOf(attachment: Attachment): File
}
