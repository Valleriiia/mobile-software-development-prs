package app.energymonitor.data.files

import app.energymonitor.domain.FileFormat
import app.energymonitor.domain.JournalCsv
import app.energymonitor.domain.JournalEntry
import app.energymonitor.domain.JournalFormatException
import app.energymonitor.domain.JournalJson
import app.energymonitor.domain.ParseResult
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

/**
 * Файлове сховище у внутрішній пам'яті застосунку: інші програми його не бачать,
 * а дозволи на сховище не потрібні. Для кожного формату окремий файл
 * `energy_journal.<розширення>`.
 *
 * Усі операції виконуються на [dispatcher] під одним м'ютексом: читання не
 * побачить наполовину записаний файл, а два швидкі додавання запишуть обидва
 * записи, а не затруть один одного. Запис іде через тимчасовий файл і
 * перейменування, тому збій посеред запису лишає попередню версію цілою.
 */
class FileJournalStore(
    private val directory: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) : JournalStore {

    private val mutex = Mutex()

    fun fileFor(format: FileFormat): File = File(directory, "energy_journal.${format.extension}")

    override suspend fun load(format: FileFormat): JournalLoad =
        mutex.withLock { withContext(dispatcher) { read(format) } }

    override suspend fun save(format: FileFormat, entries: List<JournalEntry>): Result<Unit> =
        mutex.withLock {
            withContext(dispatcher) {
                try {
                    write(format, entries)
                    Result.success(Unit)
                } catch (e: IOException) {
                    Result.failure<Unit>(IOException("Не вдалося записати файл: ${e.message}", e))
                }
            }
        }

    override suspend fun append(format: FileFormat, entry: JournalEntry): Result<Int> =
        mutex.withLock {
            withContext(dispatcher) {
                val existing = when (val loaded = read(format)) {
                    is JournalLoad.Loaded -> {
                        if (loaded.result.issues.isNotEmpty()) {
                            return@withContext Result.failure<Int>(
                                IllegalStateException(
                                    "У файлі ${loaded.result.issues.size} пошкоджених рядків: " +
                                        "очистіть їх або видаліть файл, перш ніж додавати записи"
                                )
                            )
                        }
                        loaded.result.entries
                    }
                    JournalLoad.Missing -> emptyList()
                    is JournalLoad.Failed -> return@withContext Result.failure<Int>(IllegalStateException(loaded.message))
                }
                try {
                    val updated = existing + entry
                    write(format, updated)
                    Result.success(updated.size)
                } catch (e: IOException) {
                    Result.failure<Int>(IOException("Не вдалося записати файл: ${e.message}", e))
                }
            }
        }

    override suspend fun delete(format: FileFormat): Result<Boolean> =
        mutex.withLock {
            withContext(dispatcher) {
                val file = fileFor(format)
                when {
                    !file.exists() -> Result.success(false)
                    file.delete() -> Result.success(true)
                    else -> Result.failure<Boolean>(IOException("Не вдалося видалити файл ${file.name}"))
                }
            }
        }

    private fun read(format: FileFormat): JournalLoad {
        val file = fileFor(format)
        if (!file.exists()) return JournalLoad.Missing
        return try {
            val text = file.readText(Charsets.UTF_8)
            val result: ParseResult = when (format) {
                FileFormat.CSV -> JournalCsv.decode(text)
                FileFormat.JSON -> JournalJson.decode(text)
            }
            JournalLoad.Loaded(result, file.length())
        } catch (e: JournalFormatException) {
            JournalLoad.Failed(e.message ?: "Невідомий формат файлу")
        } catch (e: IOException) {
            JournalLoad.Failed("Не вдалося прочитати файл: ${e.message}")
        }
    }

    private fun write(format: FileFormat, entries: List<JournalEntry>) {
        if (!directory.exists() && !directory.mkdirs()) throw IOException("не вдалося створити каталог ${directory.name}")
        val text = when (format) {
            FileFormat.CSV -> JournalCsv.encode(entries)
            FileFormat.JSON -> JournalJson.encode(entries)
        }
        val target = fileFor(format)
        val temp = File(directory, target.name + ".tmp")
        temp.writeText(text, Charsets.UTF_8)
        // renameTo не перезаписує існуючий файл на частині файлових систем, тому
        // за невдачі видаляємо старий і пробуємо ще раз.
        if (!temp.renameTo(target)) {
            target.delete()
            if (!temp.renameTo(target)) {
                temp.delete()
                throw IOException("не вдалося замінити ${target.name}")
            }
        }
    }
}
