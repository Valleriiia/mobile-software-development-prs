package app.energymonitor

import app.energymonitor.domain.ConsumptionSimulator
import app.energymonitor.domain.DateRange
import app.energymonitor.domain.JournalAnalytics
import app.energymonitor.domain.JournalCsv
import app.energymonitor.domain.JournalDemo
import app.energymonitor.domain.JournalFormatException
import app.energymonitor.domain.JournalQuery
import app.energymonitor.domain.JournalRangeParser
import app.energymonitor.domain.JournalSort
import app.energymonitor.domain.JournalTime
import app.energymonitor.domain.JournalValidator
import app.energymonitor.domain.MeterType
import app.energymonitor.domain.PeriodPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

private val UTC: TimeZone = TimeZone.getTimeZone("UTC")

class JournalCsvTest {

    @Test
    fun `запис і читання повертають ті самі дані`() {
        val source = listOf(
            journalEntry(),
            journalEntry(label = "Щит №1", time = "2026-12-02T08:30:15Z", current = 14.5, type = MeterType.SWITCHBOARD)
        )
        val result = JournalCsv.decode(JournalCsv.encode(source))
        assertEquals(source, result.entries)
        assertTrue(result.issues.isEmpty())
    }

    @Test
    fun `кома лапка і переведення рядка в назві не ламають стовпці`() {
        val tricky = journalEntry(label = "Щит \"А\", поверх 2\nкрило Б")
        val text = JournalCsv.encode(listOf(tricky, journalEntry(time = "2026-12-03T00:00:00Z")))
        val result = JournalCsv.decode(text)
        assertEquals(2, result.entries.size)
        assertEquals(tricky.label, result.entries[0].label)
        assertTrue(result.issues.isEmpty())
    }

    @Test
    fun `заголовок порівнюється без урахування регістру й пробілів`() {
        val text = "Label, Timestamp ,VOLTAGE,current,power_factor,Station_Type\n" +
            "Серверна,2026-12-01T10:00:00Z,230,10,0.9,server_room\n"
        assertEquals(1, JournalCsv.decode(text).entries.size)
    }

    @Test
    fun `чужий заголовок відхиляє файл цілком`() {
        try {
            JournalCsv.decode("name,value\nA,1\n")
            org.junit.Assert.fail("Очікувався JournalFormatException")
        } catch (e: JournalFormatException) {
            assertTrue(e.message!!.contains("Заголовок"))
        }
    }

    @Test
    fun `BOM і CRLF з Excel приймаються`() {
        val text = "\uFEFF" + JournalCsv.HEADER.joinToString(",") + "\r\n" +
            "Серверна,2026-12-01T10:00:00Z,230,10,0.9,server_room\r\n"
        val result = JournalCsv.decode(text)
        assertEquals(1, result.entries.size)
        assertEquals("Серверна", result.entries[0].label)
    }

    @Test
    fun `порожній файл і файл лише із заголовком не є помилкою`() {
        assertTrue(JournalCsv.decode("").entries.isEmpty())
        assertTrue(JournalCsv.decode("\n\n").issues.isEmpty())
        val headerOnly = JournalCsv.decode(JournalCsv.HEADER.joinToString(",") + "\n")
        assertTrue(headerOnly.entries.isEmpty())
        assertTrue(headerOnly.issues.isEmpty())
    }

    @Test
    fun `порожні рядки між записами ігноруються`() {
        val text = JournalCsv.HEADER.joinToString(",") + "\n\n" +
            "Серверна,2026-12-01T10:00:00Z,230,10,0.9,server_room\n\n\n"
        val result = JournalCsv.decode(text)
        assertEquals(1, result.entries.size)
        assertTrue(result.issues.isEmpty())
    }

    @Test
    fun `пошкоджені рядки пропускаються з номером рядка а решта читається`() {
        val text = listOf(
            JournalCsv.HEADER.joinToString(","),
            "Добрий,2026-12-01T10:00:00Z,230,10,0.9,server_room",
            "Мало полів,2026-12-01T10:00:00Z,230",
            "Дата,вчора,230,10,0.9,server_room",
            "Напруга,2026-12-01T10:00:00Z,abc,10,0.9,server_room",
            "Тип,2026-12-01T10:00:00Z,230,10,0.9,reactor",
            "Діапазон,2026-12-01T10:00:00Z,999,10,0.9,server_room",
            "Ще добрий,2026-12-02T10:00:00Z,231,11,0.95,lighting"
        ).joinToString("\n")
        val result = JournalCsv.decode(text)
        assertEquals(listOf("Добрий", "Ще добрий"), result.entries.map { it.label })
        assertEquals(listOf(3, 4, 5, 6, 7), result.issues.map { it.position })
    }

    @Test
    fun `NaN і нескінченність не є числами`() {
        val text = JournalCsv.HEADER.joinToString(",") + "\n" +
            "A,2026-12-01T10:00:00Z,NaN,10,0.9,server_room\n" +
            "B,2026-12-01T10:00:00Z,230,Infinity,0.9,server_room\n"
        val result = JournalCsv.decode(text)
        assertTrue(result.entries.isEmpty())
        assertEquals(2, result.issues.size)
    }

    @Test
    fun `номер рядка після багаторядкового поля лишається точним`() {
        val text = JournalCsv.HEADER.joinToString(",") + "\n" +
            "\"Назва\nу два рядки\",2026-12-01T10:00:00Z,230,10,0.9,server_room\n" +
            "Зламаний,2026-12-01T10:00:00Z,230\n"
        val result = JournalCsv.decode(text)
        assertEquals(1, result.entries.size)
        assertEquals(listOf(4), result.issues.map { it.position })
    }

    @Test
    fun `незакрита лапка в кінці файлу повідомляється`() {
        val text = JournalCsv.HEADER.joinToString(",") + "\n" +
            "Добрий,2026-12-01T10:00:00Z,230,10,0.9,server_room\n" +
            "\"Без кінця,2026-12-01T10:00:00Z,230,10,0.9,server_room\n"
        val result = JournalCsv.decode(text)
        assertEquals(1, result.entries.size)
        assertEquals(1, result.issues.size)
        assertEquals(3, result.issues[0].position)
    }

    @Test
    fun `кома як десятковий роздільник у числах не приймається без лапок`() {
        // 230,5 у незаквоченому полі розбилося б на два стовпці й дало б зайве поле.
        val text = JournalCsv.HEADER.joinToString(",") + "\n" +
            "A,2026-12-01T10:00:00Z,230,5,10,0.9,server_room\n"
        val result = JournalCsv.decode(text)
        assertTrue(result.entries.isEmpty())
        assertEquals(1, result.issues.size)
    }
}

class JournalTimeAndRangeTest {

    @Test
    fun `час записується в UTC до секунди`() {
        assertEquals("1970-01-01T00:00:00Z", JournalTime.format(0))
        assertEquals("2026-12-04T10:15:30Z", JournalTime.format(JournalTime.parse("2026-12-04T10:15:30Z")!!))
        assertEquals(1_000L, JournalTime.truncateToSecond(1_999L))
    }

    @Test
    fun `некоректні дати відхиляються`() {
        assertNull(JournalTime.parse(""))
        assertNull(JournalTime.parse("2026-12-04"))
        assertNull(JournalTime.parse("2026-13-04T10:00:00Z"))
        assertNull(JournalTime.parse("2026-02-30T10:00:00Z"))
        assertNull(JournalTime.parse("2026-12-04T10:00:00Zабв"))
        assertNotNull(JournalTime.parse("  2026-12-04T10:00:00Z "))
    }

    @Test
    fun `період включає обидві дати повністю`() {
        val parsed = JournalRangeParser.parse("01.12.2026", "02.12.2026", UTC)
        assertNull(parsed.error)
        assertEquals(JournalTime.parse("2026-12-01T00:00:00Z"), parsed.range.fromMillis)
        assertEquals(JournalTime.parse("2026-12-02T23:59:59Z")!! + 999, parsed.range.toMillis)
    }

    @Test
    fun `порожні межі знімають обмеження`() {
        assertEquals(DateRange.ALL, JournalRangeParser.parse("", "  ", UTC).range)
        val onlyFrom = JournalRangeParser.parse("05.12.2026", "", UTC).range
        assertNotNull(onlyFrom.fromMillis)
        assertNull(onlyFrom.toMillis)
    }

    @Test
    fun `помилки введення періоду пояснюються`() {
        assertNotNull(JournalRangeParser.parse("2026-12-01", "", UTC).error)
        assertNotNull(JournalRangeParser.parse("", "31.02.2026", UTC).error)
        assertNotNull(JournalRangeParser.parse("10.12.2026", "01.12.2026", UTC).error)
        assertNotNull(JournalRangeParser.parse("01.12.2026abc", "", UTC).error)
    }

    @Test
    fun `межі діапазону включні`() {
        val range = DateRange(100, 200)
        assertTrue(100L in range)
        assertTrue(200L in range)
        assertFalse(99L in range)
        assertFalse(201L in range)
        assertTrue(Long.MAX_VALUE in DateRange.ALL)
    }

    @Test
    fun `готові періоди рахуються від поточного моменту`() {
        val now = 10_000_000_000L
        assertEquals(DateRange(now - 24 * 3_600_000L, now), PeriodPreset.DAY.rangeAt(now))
        assertEquals(DateRange(now - 30 * 24 * 3_600_000L, now), PeriodPreset.MONTH.rangeAt(now))
        assertEquals(DateRange.ALL, PeriodPreset.ALL.rangeAt(now))
    }
}

class JournalValidatorTest {

    @Test
    fun `межі напруги струму й cos fi`() {
        val ok = { u: Double, i: Double, pf: Double -> JournalValidator.check("A", u, i, pf) }
        assertNull(ok(100.0, 10.0, 0.9))
        assertNull(ok(400.0, 200.0, 0.0))
        assertNull(ok(230.0, 0.1, 1.0))
        assertNotNull(ok(99.9, 10.0, 0.9))
        assertNotNull(ok(400.1, 10.0, 0.9))
        assertNotNull(ok(230.0, 0.0, 0.9))
        assertNotNull(ok(230.0, 200.1, 0.9))
        assertNotNull(ok(230.0, 10.0, -0.01))
        assertNotNull(ok(230.0, 10.0, 1.01))
        assertNotNull(ok(Double.NaN, 10.0, 0.9))
        assertNotNull(ok(230.0, Double.POSITIVE_INFINITY, 0.9))
    }

    @Test
    fun `довжина назви`() {
        assertNull(JournalValidator.check("а".repeat(60), 230.0, 10.0, 0.9))
        assertNotNull(JournalValidator.check("а".repeat(61), 230.0, 10.0, 0.9))
        assertNotNull(JournalValidator.check("   ", 230.0, 10.0, 0.9))
    }

    @Test
    fun `число з поля введення`() {
        assertEquals(230.5, JournalValidator.parseNumber("230,5")!!, 0.0)
        assertEquals(12.0, JournalValidator.parseNumber(" 12 ")!!, 0.0)
        assertNull(JournalValidator.parseNumber("abc"))
        assertNull(JournalValidator.parseNumber("NaN"))
        assertNull(JournalValidator.parseNumber("Infinity"))
        assertNull(JournalValidator.parseNumber(""))
    }
}

class JournalAnalyticsTest {

    // Потужності: 2.07 (серверна), 1.035 (освітлення), 3.105 (вентиляція), 4.14 (щит).
    private val entries = listOf(
        journalEntry(label = "Серверна", time = "2026-12-01T10:00:00Z", current = 10.0, type = MeterType.SERVER_ROOM),
        journalEntry(label = "Освітлення", time = "2026-12-01T20:00:00Z", current = 5.0, type = MeterType.LIGHTING),
        journalEntry(label = "Вентиляція", time = "2026-12-02T09:00:00Z", current = 15.0, type = MeterType.HVAC),
        journalEntry(label = "Щит", time = "2026-12-03T12:00:00Z", current = 20.0, type = MeterType.SWITCHBOARD)
    )

    private fun labels(query: JournalQuery) = JournalAnalytics.apply(entries, query).map { it.label }

    @Test
    fun `фільтр за періодом`() {
        val range = JournalRangeParser.parse("02.12.2026", "02.12.2026", UTC).range
        assertEquals(listOf("Вентиляція"), labels(JournalQuery(range = range)))
    }

    @Test
    fun `фільтр за типом станції`() {
        val query = JournalQuery(types = setOf(MeterType.LIGHTING, MeterType.HVAC))
        assertEquals(listOf("Вентиляція", "Освітлення"), labels(query))
    }

    @Test
    fun `період і тип діють разом`() {
        val range = JournalRangeParser.parse("01.12.2026", "01.12.2026", UTC).range
        val query = JournalQuery(range = range, types = setOf(MeterType.LIGHTING))
        assertEquals(listOf("Освітлення"), labels(query))
    }

    @Test
    fun `сортування за потужністю в обидва боки`() {
        assertEquals(
            listOf("Щит", "Вентиляція", "Серверна", "Освітлення"),
            labels(JournalQuery(sort = JournalSort.POWER, descending = true))
        )
        assertEquals(
            listOf("Освітлення", "Серверна", "Вентиляція", "Щит"),
            labels(JournalQuery(sort = JournalSort.POWER, descending = false))
        )
    }

    @Test
    fun `сортування за датою назвою і типом`() {
        assertEquals(
            listOf("Щит", "Вентиляція", "Освітлення", "Серверна"),
            labels(JournalQuery(sort = JournalSort.DATE, descending = true))
        )
        assertEquals(
            listOf("Вентиляція", "Освітлення", "Серверна", "Щит"),
            labels(JournalQuery(sort = JournalSort.LABEL, descending = false))
        )
        // Порядок типів береться з оголошення MeterType: щит, серверна, освітлення, вентиляція.
        assertEquals(
            listOf("Щит", "Серверна", "Освітлення", "Вентиляція"),
            labels(JournalQuery(sort = JournalSort.STATION_TYPE, descending = false))
        )
    }

    @Test
    fun `однакові ключі сортування дають стабільний порядок`() {
        val twins = listOf(
            journalEntry(label = "Б", time = "2026-12-01T10:00:00Z"),
            journalEntry(label = "А", time = "2026-12-01T10:00:00Z")
        )
        val query = JournalQuery(sort = JournalSort.DATE, descending = false)
        assertEquals(listOf("А", "Б"), JournalAnalytics.apply(twins, query).map { it.label })
        assertEquals(listOf("А", "Б"), JournalAnalytics.apply(twins.reversed(), query).map { it.label })
    }

    @Test
    fun `підсумок за вибіркою`() {
        val summary = JournalAnalytics.summary(entries)!!
        assertEquals(4, summary.count)
        assertEquals(4.14, summary.peakKw, 1e-9)
        assertEquals("Щит", summary.peakLabel)
        assertEquals(1.035, summary.minKw, 1e-9)
        assertEquals((2.07 + 1.035 + 3.105 + 4.14) / 4, summary.averageKw, 1e-9)
        assertNull(JournalAnalytics.summary(emptyList()))
    }

    @Test
    fun `середні за добами від давніх до нових`() {
        val days = JournalAnalytics.dailyPoints(entries.reversed(), UTC)
        assertEquals(3, days.size)
        assertEquals(JournalTime.parse("2026-12-01T00:00:00Z"), days[0].dayStartMillis)
        assertEquals(2, days[0].count)
        assertEquals((2.07 + 1.035) / 2, days[0].averageKw, 1e-9)
        assertEquals(2.07, days[0].peakKw, 1e-9)
        assertEquals(4.14, days[2].averageKw, 1e-9)
    }

    @Test
    fun `доба визначається за часовим поясом`() {
        val late = listOf(journalEntry(time = "2026-12-01T23:30:00Z"))
        val kyiv = TimeZone.getTimeZone("Europe/Kiev")
        // У Києві (UTC+2) 23:30 UTC уже наступна доба.
        assertEquals(JournalTime.parse("2026-12-01T22:00:00Z"), JournalAnalytics.dailyPoints(late, kyiv)[0].dayStartMillis)
        assertEquals(JournalTime.parse("2026-12-01T00:00:00Z"), JournalAnalytics.dailyPoints(late, UTC)[0].dayStartMillis)
    }

    @Test
    fun `середня потужність за типами від найбільшої`() {
        val stats = JournalAnalytics.byType(entries)
        assertEquals(MeterType.SWITCHBOARD, stats.first().type)
        assertEquals(MeterType.LIGHTING, stats.last().type)
        assertEquals(4, stats.size)
    }

    @Test
    fun `порожня вибірка не ламає підсумки`() {
        assertTrue(JournalAnalytics.dailyPoints(emptyList(), UTC).isEmpty())
        assertTrue(JournalAnalytics.byType(emptyList()).isEmpty())
        assertTrue(JournalAnalytics.apply(emptyList(), JournalQuery()).isEmpty())
    }
}

class JournalDemoTest {

    private val now = JournalTime.parse("2026-12-04T13:20:00Z")!!

    @Test
    fun `демо-набір повторюється і не містить майбутнього`() {
        val first = JournalDemo.entries(now, UTC)
        assertEquals(first, JournalDemo.entries(now, UTC))
        assertTrue(first.all { it.timestampMillis <= now })
        assertTrue(first.size > 200)
    }

    @Test
    fun `усі демо-записи проходять перевірку і охоплюють усі станції`() {
        val demo = JournalDemo.entries(now, UTC)
        assertTrue(demo.all { JournalValidator.check(it.label, it.voltage, it.current, it.powerFactor) == null })
        assertEquals(4, demo.map { it.stationType }.toSet().size)
        assertTrue(ConsumptionSimulator.shapeAt(3) < ConsumptionSimulator.shapeAt(20))
    }

    @Test
    fun `демо-набір проходить через CSV без втрат`() {
        val demo = JournalDemo.entries(now, UTC)
        val back = JournalCsv.decode(JournalCsv.encode(demo))
        assertEquals(demo.size, back.entries.size)
        assertTrue(back.issues.isEmpty())
    }
}
