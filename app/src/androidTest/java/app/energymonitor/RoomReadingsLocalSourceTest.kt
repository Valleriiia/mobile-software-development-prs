package app.energymonitor

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import app.energymonitor.data.AppDatabase
import app.energymonitor.data.source.RoomReadingsLocalSource
import app.energymonitor.domain.ReadingRecord
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Перевіряє справжню Room-базу в пам'яті: запити DAO й транзакцію replaceAll, які unit-тести з підробками не бачать. */
@RunWith(AndroidJUnit4::class)
class RoomReadingsLocalSourceTest {

    private lateinit var database: AppDatabase
    private lateinit var source: RoomReadingsLocalSource

    @Before
    fun open() {
        database = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        source = RoomReadingsLocalSource(database.readingDao(), database)
    }

    @After
    fun close() = database.close()

    private fun record(id: Long, label: String = "Щит") = ReadingRecord(id, label, 1_000L * id, 230.0, 10.0, 0.9)

    @Test
    fun emptyDatabaseHasNoReadings() = runBlocking {
        assertEquals(0, source.count())
        assertTrue(source.observeAll().first().isEmpty())
    }

    @Test
    fun insertedReadingIsObserved() = runBlocking {
        source.upsert(record(1))
        source.upsert(record(2, "Серверна"))

        val all = source.observeAll().first()
        assertEquals(2, all.size)
        assertEquals(2, source.count())
        assertEquals(setOf("Щит", "Серверна"), all.map { it.label }.toSet())
    }

    @Test
    fun upsertWithSameIdReplacesTheRow() = runBlocking {
        source.upsert(record(1, "Старий"))
        source.upsert(record(1, "Новий"))
        assertEquals(listOf("Новий"), source.observeAll().first().map { it.label })
    }

    @Test
    fun deleteRemovesOnlyThatRow() = runBlocking {
        source.upsert(record(1))
        source.upsert(record(2))
        source.delete(1)
        assertEquals(listOf(2L), source.observeAll().first().map { it.id })
    }

    @Test
    fun replaceAllSwapsTheWholeContent() = runBlocking {
        source.upsert(record(1))
        source.replaceAll(listOf(record(10), record(11), record(12)))
        assertEquals(setOf(10L, 11L, 12L), source.observeAll().first().map { it.id }.toSet())
    }

    @Test
    fun replaceAllWithEmptyListClearsTheTable() = runBlocking {
        source.upsert(record(1))
        source.replaceAll(emptyList())
        assertEquals(0, source.count())
    }
}
