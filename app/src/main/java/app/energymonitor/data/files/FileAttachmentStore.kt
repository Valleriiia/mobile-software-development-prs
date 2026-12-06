package app.energymonitor.data.files

import app.energymonitor.domain.Attachment
import app.energymonitor.domain.AttachmentIndex
import app.energymonitor.domain.AttachmentInspector
import app.energymonitor.domain.AttachmentNames
import app.energymonitor.domain.Inspection
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/**
 * Файли лежать у внутрішній пам'яті: `<root>/<об'єкт>/<id>.<розширення>`, а назви,
 * дати й типи ведуться в `<root>/index.json`. Ім'я на диску не залежить від назви,
 * яку бачить і редагує користувач, тому перейменування лише міняє запис індексу,
 * а два файли з однаковою назвою не конфліктують на диску.
 *
 * Імпорт перевіряє тип за вмістом, копіює файл із лімітом розміру (заявлений
 * розмір джерела може бути невідомим чи неправдивим) і лише потім заносить у
 * індекс; недокопійований файл ніколи не потрапляє до списку.
 */
class FileAttachmentStore(
    private val root: File,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Long = System::currentTimeMillis,
    private val newId: () -> String = { UUID.randomUUID().toString() }
) : AttachmentStore {

    private val mutex = Mutex()
    private val indexFile get() = File(root, "index.json")

    override fun fileOf(attachment: Attachment): File =
        File(File(root, directoryName(attachment.meterId)), attachment.storedName)

    override suspend fun list(meterId: String): List<Attachment> =
        mutex.withLock {
            withContext(dispatcher) {
                val all = readIndex()
                // Файл, який зник із диску (очищення кешу, ручне видалення), не має висіти в списку.
                val alive = all.filter { fileOf(it).isFile }
                if (alive.size != all.size) tryWriteIndex(alive)
                alive.filter { it.meterId == meterId }
            }
        }

    override suspend fun import(meterId: String, file: IncomingFile): ImportResult =
        mutex.withLock { withContext(dispatcher) { importLocked(meterId, file) } }

    override suspend fun rename(id: String, newName: String): RenameResult =
        mutex.withLock {
            withContext(dispatcher) {
                val all = readIndex()
                val target = all.firstOrNull { it.id == id } ?: return@withContext RenameResult.NotFound
                val taken = all.filter { it.meterId == target.meterId && it.id != id }.map { it.fileName }
                AttachmentNames.validate(newName, target.extension, taken)?.let {
                    return@withContext RenameResult.Invalid(it)
                }
                val renamed = target.copy(displayName = newName.trim())
                if (!tryWriteIndex(all.map { if (it.id == id) renamed else it })) {
                    return@withContext RenameResult.Invalid("Не вдалося зберегти зміни")
                }
                RenameResult.Renamed(renamed)
            }
        }

    override suspend fun delete(id: String): Boolean =
        mutex.withLock {
            withContext(dispatcher) {
                val all = readIndex()
                val target = all.firstOrNull { it.id == id } ?: return@withContext false
                // Спершу індекс: якщо файл не вдасться видалити, лишиться безпечний "сирота" на диску,
                // а не запис індексу, що веде в нікуди.
                if (!tryWriteIndex(all.filter { it.id != id })) return@withContext false
                fileOf(target).delete()
                true
            }
        }

    private fun importLocked(meterId: String, file: IncomingFile): ImportResult {
        val shownName = file.name ?: "без назви"
        val header = try {
            file.open().use { readHeader(it) }
        } catch (e: IOException) {
            return ImportResult.Rejected(shownName, "Не вдалося відкрити файл")
        } catch (e: SecurityException) {
            return ImportResult.Rejected(shownName, "Немає доступу до файлу")
        }

        val format = when (val inspection = AttachmentInspector.inspect(header, file.name, file.mimeType, file.sizeBytes)) {
            is Inspection.Rejected -> return ImportResult.Rejected(shownName, inspection.reason)
            is Inspection.Accepted -> inspection.format
        }

        val id = newId()
        val directory = File(root, directoryName(meterId))
        if (!directory.exists() && !directory.mkdirs()) {
            return ImportResult.Rejected(shownName, "Не вдалося створити каталог для файлів")
        }
        val target = File(directory, "$id.${format.extension}")
        val copied: Long? = try {
            copyLimited(file, target)
        } catch (e: IOException) {
            target.delete()
            return ImportResult.Rejected(shownName, "Не вдалося скопіювати файл: ${e.message}")
        }
        if (copied == null) {
            target.delete()
            return ImportResult.Rejected(shownName, "Файл більший за ${AttachmentInspector.MAX_SIZE_BYTES / 1024 / 1024} МБ")
        }
        if (copied == 0L) {
            target.delete()
            return ImportResult.Rejected(shownName, "Файл порожній")
        }

        val all = readIndex()
        val siblings = all.filter { it.meterId == meterId }.map { it.fileName }
        val base = AttachmentNames.sanitize(AttachmentNames.baseName(file.name ?: "файл"))
        val attachment = Attachment(
            id = id,
            meterId = meterId,
            displayName = AttachmentNames.unique(base, format.extension, siblings),
            extension = format.extension,
            kind = format.kind,
            mimeType = format.mimeType,
            addedAtMillis = clock(),
            sizeBytes = copied
        )
        if (!tryWriteIndex(all + attachment)) {
            target.delete()
            return ImportResult.Rejected(shownName, "Не вдалося зберегти запис про файл")
        }
        return ImportResult.Added(attachment)
    }

    /** Копіює вміст і повертає кількість байтів, або null, якщо перевищено ліміт розміру. */
    private fun copyLimited(file: IncomingFile, target: File): Long? {
        var total = 0L
        file.open().use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > AttachmentInspector.MAX_SIZE_BYTES) return null
                    output.write(buffer, 0, read)
                }
            }
        }
        return total
    }

    private fun readHeader(input: InputStream): ByteArray {
        val buffer = ByteArray(AttachmentInspector.HEADER_SIZE)
        var filled = 0
        while (filled < buffer.size) {
            val read = input.read(buffer, filled, buffer.size - filled)
            if (read < 0) break
            filled += read
        }
        return buffer.copyOf(filled)
    }

    private fun readIndex(): List<Attachment> {
        val file = indexFile
        if (!file.exists()) return emptyList()
        return try {
            val result = AttachmentIndex.decode(file.readText(Charsets.UTF_8))
            // Нечитабельний індекс не затирається мовчки: копія лишається для ручного відновлення.
            if (result.corrupted) file.renameTo(File(root, "index.corrupted.json"))
            result.items
        } catch (e: IOException) {
            emptyList()
        }
    }

    private fun tryWriteIndex(items: List<Attachment>): Boolean =
        try {
            indexFile.writeTextAtomically(AttachmentIndex.encode(items))
            true
        } catch (e: IOException) {
            false
        }

    /** Ідентифікатор об'єкта приходить із сервера, тож у назві каталогу лишаються лише безпечні символи. */
    private fun directoryName(meterId: String): String =
        meterId.map { if (it.isLetterOrDigit() || it == '-' || it == '_') it else '_' }
            .joinToString("")
            .take(64)
            .ifEmpty { "_" }

    private companion object {
        const val BUFFER_SIZE = 16 * 1024
    }
}
