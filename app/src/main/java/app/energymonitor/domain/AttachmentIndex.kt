package app.energymonitor.domain

import com.google.gson.GsonBuilder
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
=
data class IndexResult(val items: List<Attachment>, val skipped: Int, val corrupted: Boolean)

/**
 * Індекс прикріплених файлів у JSON. Розбір ручний, як і в журналі: Gson створює
 * Kotlin-класи в обхід конструктора, тож відсутнє поле стало б null у "ненульовому"
 * типі. Пошкоджений запис пропускається, а не ламає весь індекс, інакше один
 * зіпсований рядок "губив" би всі файли об'єкта.
 */
object AttachmentIndex {

    private val gson = GsonBuilder().setPrettyPrinting().create()

    fun encode(items: List<Attachment>): String {
        val array = JsonArray()
        items.forEach { item ->
            array.add(JsonObject().apply {
                addProperty("id", item.id)
                addProperty("meterId", item.meterId)
                addProperty("displayName", item.displayName)
                addProperty("extension", item.extension)
                addProperty("kind", item.kind.name)
                addProperty("mimeType", item.mimeType)
                addProperty("addedAt", item.addedAtMillis)
                addProperty("sizeBytes", item.sizeBytes)
            })
        }
        return gson.toJson(JsonObject().apply { add("attachments", array) })
    }

    fun decode(text: String): IndexResult {
        if (text.isBlank()) return IndexResult(emptyList(), 0, corrupted = false)
        val root: JsonElement = try {
            JsonParser.parseString(text)
        } catch (e: JsonParseException) {
            return IndexResult(emptyList(), 0, corrupted = true)
        }
        val array = if (root.isJsonObject) root.asJsonObject.get("attachments") else null
        if (array == null || !array.isJsonArray) return IndexResult(emptyList(), 0, corrupted = true)

        val items = mutableListOf<Attachment>()
        var skipped = 0
        array.asJsonArray.forEach { element ->
            val parsed = if (element.isJsonObject) parse(element.asJsonObject) else null
            if (parsed == null) skipped++ else items += parsed
        }
        return IndexResult(items, skipped, corrupted = false)
    }

    private fun parse(obj: JsonObject): Attachment? {
        val kind = text(obj, "kind")?.let { name -> AttachmentKind.values().firstOrNull { it.name == name } }
        return Attachment(
            id = text(obj, "id")?.takeIf { it.isNotBlank() } ?: return null,
            meterId = text(obj, "meterId") ?: return null,
            displayName = text(obj, "displayName")?.takeIf { it.isNotBlank() } ?: return null,
            extension = text(obj, "extension")?.takeIf { it.isNotBlank() } ?: return null,
            kind = kind ?: return null,
            mimeType = text(obj, "mimeType") ?: return null,
            addedAtMillis = long(obj, "addedAt") ?: return null,
            sizeBytes = long(obj, "sizeBytes") ?: return null
        )
    }

    private fun text(obj: JsonObject, key: String): String? {
        val value = obj.get(key) ?: return null
        return if (value.isJsonPrimitive && value.asJsonPrimitive.isString) value.asString else null
    }

    private fun long(obj: JsonObject, key: String): Long? {
        val value = obj.get(key) ?: return null
        return if (value.isJsonPrimitive && value.asJsonPrimitive.isNumber) value.asLong else null
    }
}
