package app.energymonitor.data.files

import app.energymonitor.domain.FileFormat
import app.energymonitor.domain.JournalEntry
import app.energymonitor.domain.ParseResult

sealed interface JournalLoad {
    /** Файл прочитано; [result] може містити пропущені рядки, [sizeBytes] — розмір файлу. */
    data class Loaded(val result: ParseResult, val sizeBytes: Long) : JournalLoad

    /** Файлу ще немає: це нормальний початковий стан, а не помилка. */
    data object Missing : JournalLoad

    /** Файл існує, але його неможливо прочитати чи розібрати. */
    data class Failed(val message: String) : JournalLoad
}

/** Сховище журналу в одному з двох форматів. Усі методи безпечно викликати з головного потоку. */
interface JournalStore {
    suspend fun load(format: FileFormat): JournalLoad

    /** Повністю замінює вміст файлу. */
    suspend fun save(format: FileFormat, entries: List<JournalEntry>): Result<Unit>

    /**
     * Додає запис у кінець файлу й повертає нову кількість записів. Файл, у якому
     * є пошкоджені рядки чи який не вдалося прочитати, не змінюється: перезапис
     * мовчки втратив би те, що не вдалося розібрати.
     */
    suspend fun append(format: FileFormat, entry: JournalEntry): Result<Int>

    suspend fun delete(format: FileFormat): Result<Boolean>
}
