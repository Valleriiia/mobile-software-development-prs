package app.energymonitor

import app.energymonitor.data.ReadingsRepository
import app.energymonitor.data.files.AttachmentStore
import app.energymonitor.data.files.ImportResult
import app.energymonitor.data.files.IncomingFile
import app.energymonitor.data.files.JournalLoad
import app.energymonitor.data.files.JournalStore
import app.energymonitor.data.files.RenameResult
import app.energymonitor.data.live.MeterSensors
import app.energymonitor.data.pdf.ReportFile
import app.energymonitor.data.resources.LoadGenerator
import app.energymonitor.data.resources.ResourceProbe
import app.energymonitor.data.settings.ThemePreferences
import app.energymonitor.data.pdf.ReportStore
import app.energymonitor.data.pdf.ReportWriter
import app.energymonitor.data.source.ReadingsLocalSource
import app.energymonitor.data.source.ReadingsRemoteSource
import app.energymonitor.domain.Attachment
import app.energymonitor.domain.AttachmentKind
import app.energymonitor.domain.AttachmentNames
import app.energymonitor.domain.FileFormat
import app.energymonitor.domain.JournalEntry
import app.energymonitor.domain.ParseIssue
import app.energymonitor.domain.ParseResult
import app.energymonitor.domain.ReadingRecord
import app.energymonitor.domain.ReportDocument
import app.energymonitor.domain.ResourceSnapshot
import app.energymonitor.domain.ThemeMode
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.TestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.rules.TestWatcher
import org.junit.runner.Description
import java.io.ByteArrayInputStream
import java.io.File

/**
 * Підміняє Dispatchers.Main тестовим диспетчером: viewModelScope працює на Main,
 * якого в JVM-тестах немає. Unconfined виконує корутини одразу, тож стан ViewModel
 * можна перевіряти відразу після виклику методу, а віртуальний час керується з runTest.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MainDispatcherRule(val dispatcher: TestDispatcher = UnconfinedTestDispatcher()) : TestWatcher() {
    override fun starting(description: Description) = Dispatchers.setMain(dispatcher)

    override fun finished(description: Description) = Dispatchers.resetMain()
}

class FakeMeterSensors(
    private val voltage: Flow<Double>,
    private val current: Flow<Double>,
    private val powerFactor: Flow<Double>
) : MeterSensors {
    override fun voltage() = voltage
    override fun current() = current
    override fun powerFactor() = powerFactor
}

class InMemoryJournalStore : JournalStore {
    val files = mutableMapOf<FileFormat, List<JournalEntry>>()
    val issues = mutableMapOf<FileFormat, List<ParseIssue>>()
    val saved = mutableListOf<Pair<FileFormat, List<JournalEntry>>>()
    val appended = mutableListOf<JournalEntry>()
    var loadError: String? = null
    var appendError: String? = null
    var appendGate: CompletableDeferred<Unit>? = null
    var loadCalls = 0

    override suspend fun load(format: FileFormat): JournalLoad {
        loadCalls++
        loadError?.let { return JournalLoad.Failed(it) }
        val entries = files[format] ?: return JournalLoad.Missing
        return JournalLoad.Loaded(ParseResult(entries, issues[format].orEmpty()), sizeBytes = entries.size * 100L)
    }

    override suspend fun save(format: FileFormat, entries: List<JournalEntry>): Result<Unit> {
        files[format] = entries
        issues.remove(format)
        saved += format to entries
        return Result.success(Unit)
    }

    override suspend fun append(format: FileFormat, entry: JournalEntry): Result<Int> {
        appendGate?.await()
        appendError?.let { return Result.failure(IllegalStateException(it)) }
        val updated = files[format].orEmpty() + entry
        files[format] = updated
        appended += entry
        return Result.success(updated.size)
    }

    override suspend fun delete(format: FileFormat): Result<Boolean> = Result.success(files.remove(format) != null)
}

class FakeAttachmentStore : AttachmentStore {
    val items = mutableListOf<Attachment>()
    var rejected: Set<String> = emptySet()
    private var counter = 0

    override suspend fun list(meterId: String) = items.filter { it.meterId == meterId }

    override suspend fun import(meterId: String, file: IncomingFile): ImportResult {
        val name = file.name ?: "без назви"
        if (name in rejected) return ImportResult.Rejected(name, "Непідтримуваний тип")
        counter++
        val extension = AttachmentNames.extensionOf(name).ifEmpty { "pdf" }
        val attachment = Attachment(
            id = "a$counter",
            meterId = meterId,
            displayName = AttachmentNames.baseName(name),
            extension = extension,
            kind = if (extension == "pdf") AttachmentKind.PDF else if (extension == "docx") AttachmentKind.DOCUMENT else AttachmentKind.IMAGE,
            mimeType = "x/x",
            addedAtMillis = counter * 1_000L,
            sizeBytes = 100L * counter
        )
        items += attachment
        return ImportResult.Added(attachment)
    }

    override suspend fun rename(id: String, newName: String): RenameResult {
        val target = items.firstOrNull { it.id == id } ?: return RenameResult.NotFound
        val taken = items.filter { it.meterId == target.meterId && it.id != id }.map { it.fileName }
        AttachmentNames.validate(newName, target.extension, taken)?.let { return RenameResult.Invalid(it) }
        val renamed = target.copy(displayName = newName.trim())
        items[items.indexOf(target)] = renamed
        return RenameResult.Renamed(renamed)
    }

    override suspend fun delete(id: String) = items.removeAll { it.id == id }

    override fun fileOf(attachment: Attachment) = File("fake", attachment.storedName)
}

fun incomingFile(name: String?) = IncomingFile(name, null, 10L) { ByteArrayInputStream(ByteArray(10)) }

class FakeReportStore : ReportStore {
    val reports = mutableListOf<ReportFile>()
    override suspend fun list(): List<ReportFile> = reports.toList()
    override suspend fun delete(name: String) = reports.removeAll { it.name == name }
}

/** Писар звітів без PDF: запам'ятовує документи й імітує сторінки, помилки та зависання. */
class FakeReportWriter(private val store: FakeReportStore? = null) : ReportWriter {
    val documents = mutableListOf<ReportDocument>()
    var pages = 3
    var failure: Throwable? = null
    var gate: CompletableDeferred<Unit>? = null
    var neverFinishes = false

    override suspend fun write(document: ReportDocument, fileName: String, onProgress: (Int, Int) -> Unit): File {
        documents += document
        failure?.let { throw it }
        repeat(pages) { onProgress(it + 1, pages) }
        gate?.await()
        if (neverFinishes) awaitCancellation()
        store?.reports?.add(ReportFile(fileName, 1_024L, documents.size * 1_000L, File(fileName)))
        return File(fileName)
    }
}

class InMemoryReadingsLocal(initial: List<ReadingRecord> = emptyList()) : ReadingsLocalSource {
    val items = MutableStateFlow(initial)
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

class OfflineRemote : ReadingsRemoteSource {
    override suspend fun fetchAll(): List<ReadingRecord> = throw java.io.IOException("Немає зв'язку")
    override suspend fun add(record: ReadingRecord): ReadingRecord = throw java.io.IOException("Немає зв'язку")
    override suspend fun update(record: ReadingRecord): ReadingRecord = throw java.io.IOException("Немає зв'язку")
    override suspend fun delete(id: Long) = throw java.io.IOException("Немає зв'язку")
}

fun readingsRepositoryOf(vararg records: ReadingRecord) =
    ReadingsRepository(InMemoryReadingsLocal(records.toList()), OfflineRemote())

/** Вимірювач із лічильником викликів: за ним видно, коли моніторинг справді працює. */
class FakeResourceProbe : ResourceProbe {
    var calls = 0
    var failure: Throwable? = null

    override suspend fun sample(): ResourceSnapshot {
        calls++
        failure?.let { throw it }
        return resourceSnapshot(at = calls * 1_000L, cpu = calls * 10.0)
    }
}

fun resourceSnapshot(at: Long = 1_000L, cpu: Double? = 20.0) = ResourceSnapshot(
    timestampMillis = at,
    cpuPercent = cpu,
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

/** Генератор навантаження, що просто "працює" вказаний час у віртуальному часі тесту. */
class FakeLoadGenerator : LoadGenerator {
    var starts = 0
    var lastWorkers = 0
    var cancelled = false

    override suspend fun run(workers: Int, durationMillis: Long) {
        starts++
        lastWorkers = workers
        try {
            kotlinx.coroutines.delay(durationMillis)
        } catch (e: kotlinx.coroutines.CancellationException) {
            cancelled = true
            throw e
        }
    }
}

class InMemoryThemePreferences(var stored: ThemeMode = ThemeMode.SYSTEM) : ThemePreferences {
    var saves = 0
    override fun load() = stored
    override fun save(mode: ThemeMode) {
        saves++
        stored = mode
    }
}
