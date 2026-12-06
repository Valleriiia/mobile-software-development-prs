package app.energymonitor.domain

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser

/**
 * Читання й запис журналу у JSON. Документ має вигляд
 * `{"version": 1, "entries": [ {...}, ... ]}`: обгортка з версією дає змогу
 * змінювати структуру запису, не плутаючи старі файли з новими.
 *
 * У запис крім первинних полів потрапляють потужність і статус, щоб файл можна
 * було аналізувати в сторонніх програмах без перерахунку. Під час читання вони
 * ігноруються й обчислюються заново, тож ручна правка цих двох полів не спотворить
 * дані.
 *
 * Розбір іде вручну по JsonElement, а не через автоматичне зіставлення з класом:
 * Gson створює Kotlin-класи в обхід конструктора, і відсутнє поле перетворилося б на
 * null у "ненульовому" типі, а помилка проявилася б далеко від файлу.
 */
object JournalJson {

    const val VERSION = 1

    private val gson = GsonBuilder().setPrettyPrinting().create()

    fun encode(entries: List<JournalEntry>): String {
        val array = JsonArray()
        entries.forEach { entry ->
            array.add(JsonObject().apply {
                addProperty("label", entry.label)
                addProperty("timestamp", JournalTime.format(entry.timestampMillis))
                addProperty("voltage", entry.voltage)
                addProperty("current", entry.current)
                addProperty("powerFactor", entry.powerFactor)
                addProperty("stationType", entry.stationType.apiValue)
                addProperty("powerKw", entry.powerKw)
                addProperty("status", entry.level.name)
            })
        }
        val root = JsonObject().apply {
            addProperty("version", VERSION)
            add("entries", array)
        }
        return gson.toJson(root)
    }

    fun decode(text: String): ParseResult {
        if (text.isBlank()) return ParseResult(emptyList(), emptyList())
        val root: JsonElement = try {
            JsonParser.parseString(text)
        } catch (e: JsonParseException) {
            throw JournalFormatException("JSON пошкоджено: ${e.message?.lineSequence()?.firstOrNull().orEmpty()}")
        }
        if (!root.isJsonObject) throw JournalFormatException("Корінь JSON має бути об'єктом із полем entries")
        val container = root.asJsonObject
        val version = container.get("version")
        if (version != null && version.isJsonPrimitive && version.asJsonPrimitive.isNumber && version.asInt > VERSION) {
            throw JournalFormatException("Версія файлу ${version.asInt} новіша за підтримувану ($VERSION)")
        }
        val array = container.get("entries")
        if (array == null || !array.isJsonArray) throw JournalFormatException("У JSON немає масиву entries")

        val entries = mutableListOf<JournalEntry>()
        val issues = mutableListOf<ParseIssue>()
        array.asJsonArray.forEachIndexed { index, element ->
            val position = index + 1
            when (val parsed = parseEntry(element)) {
                is Parsed.Valid -> entries += parsed.entry
                is Parsed.Invalid -> issues += ParseIssue(position, parsed.reason)
            }
        }
        return ParseResult(entries, issues)
    }

    private sealed interface Parsed {
        class Valid(val entry: JournalEntry) : Parsed
        class Invalid(val reason: String) : Parsed
    }

    private fun parseEntry(element: JsonElement): Parsed {
        if (!element.isJsonObject) return Parsed.Invalid("Запис має бути об'єктом")
        val obj = element.asJsonObject

        val label = text(obj, "label") ?: return Parsed.Invalid("Немає текстового поля label")
        val timestampText = text(obj, "timestamp") ?: return Parsed.Invalid("Немає текстового поля timestamp")
        val timestamp = JournalTime.parse(timestampText)
            ?: return Parsed.Invalid("Дата «$timestampText» не відповідає формату рррр-мм-ддTгг:хх:сс'Z'")
        val voltage = number(obj, "voltage") ?: return Parsed.Invalid("Немає числового поля voltage")
        val current = number(obj, "current") ?: return Parsed.Invalid("Немає числового поля current")
        val powerFactor = number(obj, "powerFactor") ?: return Parsed.Invalid("Немає числового поля powerFactor")
        val typeText = text(obj, "stationType") ?: return Parsed.Invalid("Немає текстового поля stationType")
        val type = MeterType.values().firstOrNull { it.apiValue.equals(typeText.trim(), ignoreCase = true) }
            ?: return Parsed.Invalid("Невідомий тип станції «$typeText»")

        JournalValidator.check(label.trim(), voltage, current, powerFactor)?.let { return Parsed.Invalid(it) }
        return Parsed.Valid(JournalEntry(label.trim(), timestamp, voltage, current, powerFactor, type))
    }

    private fun text(obj: JsonObject, key: String): String? {
        val value = obj.get(key) ?: return null
        return if (value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString else null
    }

    /** Лише справжні JSON-числа: рядок "230" не приймається, щоб типи в файлі були однозначними. */
    private fun number(obj: JsonObject, key: String): Double? {
        val value = obj.get(key) ?: return null
        if (!value.isJsonPrimitive || !value.asJsonPrimitive.isNumber) return null
        return value.asDouble.takeIf { it.isFinite() }
    }
}
