package app.energymonitor

import app.energymonitor.data.ReadingsRepository
import app.energymonitor.data.files.JournalLoad
import app.energymonitor.data.files.JournalStore
import app.energymonitor.data.pdf.ReportFile
import app.energymonitor.data.pdf.ReportStore
import app.energymonitor.data.pdf.ReportWriter
import app.energymonitor.data.resources.LoadGenerator
import app.energymonitor.data.resources.ResourceProbe
import app.energymonitor.data.settings.ThemePreferences
import app.energymonitor.data.source.ReadingsLocalSource
import app.energymonitor.data.source.ReadingsRemoteSource
import app.energymonitor.domain.FileFormat
import app.energymonitor.domain.JournalEntry
import app.energymonitor.domain.ParseResult
import app.energymonitor.domain.ReadingRecord
import app.energymonitor.domain.ReportDocument
import app.energymonitor.domain.ResourceSnapshot
import app.energymonitor.domain.ThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.io.IOException


class MemoryJournalStore : JournalStore {
    private val files = mutableMapOf<FileFormat, List<JournalEntry>>()

    override suspend fun load(format: FileFormat): JournalLoad {
        val entries = files[format] ?: return JournalLoad.Missing
        return JournalLoad.Loaded(ParseResult(entries, emptyList()), entries.size * 100L)
    }

    override suspend fun save(format: FileFormat, entries: List<JournalEntry>): Result<Unit> {
        files[format] = entries
        return Result.success(Unit)
    }

    override suspend fun append(format: FileFormat, entry: JournalEntry): Result<Int> {
        val updated = files[format].orEmpty() + entry
        files[format] = updated
        return Result.success(updated.size)
    }

    override suspend fun delete(format: FileFormat): Result<Boolean> = Result.success(files.remove(format) != null)
}

class MemoryReportStore : ReportStore {
    val reports = mutableListOf<ReportFile>()
    override suspend fun list(): List<ReportFile> = reports.toList()
    override suspend fun delete(name: String) = reports.removeAll { it.name == name }
}

/** Повільний писар: дає екрану час показати прогрес і дозволяє натиснути "Скасувати". */
class SlowReportWriter(
    private val store: MemoryReportStore,
    private val pages: Int = 3,
    private val pageDelayMillis: Long = 150
) : ReportWriter {
    override suspend fun write(document: ReportDocument, fileName: String, onProgress: (Int, Int) -> Unit): File {
        repeat(pages) {
            delay(pageDelayMillis)
            onProgress(it + 1, pages)
        }
        store.reports += ReportFile(fileName, 2_048L, System.currentTimeMillis(), File(fileName))
        return File(fileName)
    }
}

private class MemoryReadingsLocal(records: List<ReadingRecord>) : ReadingsLocalSource {
    private val items = MutableStateFlow(records)
    override fun observeAll(): Flow<List<ReadingRecord>> = items
    override suspend fun count() = items.value.size
    override suspend fun upsert(record: ReadingRecord) {
        items.value = items.value.filter { it.id != record.id } + record
    }
    override suspend fun update(record: ReadingRecord) = upsert(record)
    override suspend fun delete(id: Long) {
        items.value = items.value.filter { it.id != id }
    }
    override suspend fun replaceAll(records: List<ReadingRecord>) {
        items.value = records
    }
}

private class OfflineRemote : ReadingsRemoteSource {
    override suspend fun fetchAll(): List<ReadingRecord> = throw IOException("offline")
    override suspend fun add(record: ReadingRecord): ReadingRecord = throw IOException("offline")
    override suspend fun update(record: ReadingRecord): ReadingRecord = throw IOException("offline")
    override suspend fun delete(id: Long) = throw IOException("offline")
}

fun repositoryOf(vararg records: ReadingRecord) = ReadingsRepository(MemoryReadingsLocal(records.toList()), OfflineRemote())

/** Незмінні виміри пристрою: екран перевіряється на передбачуваних числах, а не на справжньому телефоні. */
class ConstantResourceProbe : ResourceProbe {
    override suspend fun sample() = ResourceSnapshot(
        timestampMillis = System.currentTimeMillis(),
        cpuPercent = 35.0,
        memoryUsedBytes = 2_000L * 1024 * 1024,
        memoryTotalBytes = 4_000L * 1024 * 1024,
        appHeapBytes = 64L * 1024 * 1024,
        batteryPercent = 80,
        charging = false,
        networkDownBytesPerSec = 2_048.0,
        networkUpBytesPerSec = 1_024.0,
        storageUsedBytes = 30_000L * 1024 * 1024,
        storageTotalBytes = 100_000L * 1024 * 1024
    )
}

class IdleLoadGenerator : LoadGenerator {
    override suspend fun run(workers: Int, durationMillis: Long) = delay(durationMillis)
}

class MemoryThemePreferences(var stored: ThemeMode = ThemeMode.SYSTEM) : ThemePreferences {
    override fun load() = stored
    override fun save(mode: ThemeMode) {
        stored = mode
    }
}
