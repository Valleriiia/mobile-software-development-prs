package app.energymonitor.domain

import java.util.Locale

enum class AttachmentKind(val title: String) {
    IMAGE("Фото"),
    PDF("PDF"),
    DOCUMENT("Документ")
}

/** Визначений за вмістом формат: тип для інтерфейсу, розширення для імені на диску та MIME для зовнішніх програм. */
enum class ContentFormat(val kind: AttachmentKind, val extension: String, val mimeType: String) {
    JPEG(AttachmentKind.IMAGE, "jpg", "image/jpeg"),
    PNG(AttachmentKind.IMAGE, "png", "image/png"),
    WEBP(AttachmentKind.IMAGE, "webp", "image/webp"),
    PDF(AttachmentKind.PDF, "pdf", "application/pdf"),
    DOCX(
        AttachmentKind.DOCUMENT,
        "docx",
        "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    )
}

/**
 * Файл, прикріплений до енергетичного об'єкта. Назва [displayName] редагується,
 * а розширення [extension] ні: воно відповідає вмісту файлу, і зміна
 * розширення вручну зробила б файл "PDF, що не відкривається".
 * На диску файл лежить під ідентифікатором, тож перейменування не торкається файлової системи.
 */
data class Attachment(
    val id: String,
    val meterId: String,
    val displayName: String,
    val extension: String,
    val kind: AttachmentKind,
    val mimeType: String,
    val addedAtMillis: Long,
    val sizeBytes: Long
) {
    val fileName: String get() = "$displayName.$extension"
    val storedName: String get() = "$id.$extension"
}

sealed interface Inspection {
    data class Accepted(val format: ContentFormat) : Inspection
    data class Rejected(val reason: String) : Inspection
}

/**
 * Тип файлу визначається за першими байтами вмісту, а не за розширенням чи
 * MIME-типом, які надає джерело: їх легко помилково чи навмисно підмінити.
 */
object AttachmentInspector {
    const val MAX_SIZE_BYTES = 20L * 1024 * 1024
    const val HEADER_SIZE = 16

    fun inspect(header: ByteArray, declaredName: String?, declaredMime: String?, sizeBytes: Long?): Inspection {
        if (sizeBytes != null && sizeBytes == 0L) return Inspection.Rejected("Файл порожній")
        if (sizeBytes != null && sizeBytes > MAX_SIZE_BYTES) {
            return Inspection.Rejected("Файл більший за ${MAX_SIZE_BYTES / 1024 / 1024} МБ")
        }
        if (header.isEmpty()) return Inspection.Rejected("Файл порожній")

        val format = detect(header, declaredName, declaredMime)
            ?: return Inspection.Rejected("Непідтримуваний тип: дозволені зображення, PDF і DOCX")

        // Вміст важливіший за розширення, але розбіжність типів (PDF із розширенням .png)
        // означає, що файл переіменовано чи пошкоджено, тож він відхиляється.
        val declaredKind = declaredName?.let { AttachmentNames.extensionOf(it) }?.let(::kindOfExtension)
        if (declaredKind != null && declaredKind != format.kind) {
            return Inspection.Rejected("Вміст (${format.extension.uppercase(Locale.ROOT)}) не збігається з розширенням файлу")
        }
        return Inspection.Accepted(format)
    }

    fun detect(header: ByteArray, declaredName: String?, declaredMime: String?): ContentFormat? {
        fun startsWith(vararg bytes: Int) =
            header.size >= bytes.size && bytes.indices.all { header[it] == bytes[it].toByte() }

        return when {
            startsWith(0xFF, 0xD8, 0xFF) -> ContentFormat.JPEG
            startsWith(0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) -> ContentFormat.PNG
            // WEBP: "RIFF", чотири байти довжини, "WEBP".
            startsWith(0x52, 0x49, 0x46, 0x46) && header.size >= 12 &&
                header[8] == 'W'.code.toByte() && header[9] == 'E'.code.toByte() &&
                header[10] == 'B'.code.toByte() && header[11] == 'P'.code.toByte() -> ContentFormat.WEBP
            startsWith('%'.code, 'P'.code, 'D'.code, 'F'.code, '-'.code) -> ContentFormat.PDF
            // DOCX є ZIP-архівом, як і тисячі інших форматів; за самим підписом його
            // не відрізнити, тому потрібна ще й заява джерела, що це саме DOCX.
            startsWith(0x50, 0x4B, 0x03, 0x04) -> {
                val byName = declaredName?.let { AttachmentNames.extensionOf(it) } == "docx"
                val byMime = declaredMime == ContentFormat.DOCX.mimeType
                if (byName || byMime) ContentFormat.DOCX else null
            }
            else -> null
        }
    }

    private fun kindOfExtension(extension: String): AttachmentKind? = when (extension) {
        "jpg", "jpeg", "png", "webp" -> AttachmentKind.IMAGE
        "pdf" -> AttachmentKind.PDF
        "docx" -> AttachmentKind.DOCUMENT
        else -> null
    }
}

object AttachmentNames {
    const val MAX_LENGTH = 80
    private val forbidden = setOf('\\', '/', ':', '*', '?', '"', '<', '>', '|')

    /** Ім'я без останнього розширення; назва, що починається з крапки, розширення не має. */
    fun baseName(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot <= 0) fileName else fileName.substring(0, dot)
    }

    fun extensionOf(fileName: String): String {
        val dot = fileName.lastIndexOf('.')
        return if (dot <= 0 || dot == fileName.length - 1) "" else fileName.substring(dot + 1).lowercase(Locale.ROOT)
    }

    /** Робить із довільного імені допустиме: замінює заборонені символи, прибирає зайві пробіли й крапки по краях. */
    fun sanitize(raw: String): String {
        val cleaned = raw
            .map { if (it in forbidden || it.isISOControl()) '_' else it }
            .joinToString("")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .take(MAX_LENGTH)
            .trim()
        return cleaned.ifEmpty { "файл" }
    }

    /**
     * Пояснює, чому нову назву неможливо прийняти, або повертає null. Порівняння
     * без урахування регістру: "Акт.pdf" і "акт.pdf" в одному об'єкті плутали б користувача.
     */
    fun validate(newName: String, extension: String, takenFileNames: Collection<String>): String? {
        val name = newName.trim()
        return when {
            name.isEmpty() -> "Назва не може бути порожньою"
            name.length > MAX_LENGTH -> "Назва довша за $MAX_LENGTH символів"
            name.any { it in forbidden || it.isISOControl() } -> "Назва не може містити \\ / : * ? \" < > |"
            name.trim('.').isEmpty() -> "Назва не може складатися лише з крапок"
            "$name.$extension".lowercase(Locale.ROOT) in takenFileNames.map { it.lowercase(Locale.ROOT) } ->
                "Файл із такою назвою вже є в цього об'єкта"
            else -> null
        }
    }

    /** Повертає [base] або "[base] (2)", "[base] (3)"… — першу назву, якої ще немає серед зайнятих. */
    fun unique(base: String, extension: String, takenFileNames: Collection<String>): String {
        val taken = takenFileNames.map { it.lowercase(Locale.ROOT) }.toSet()
        if ("$base.$extension".lowercase(Locale.ROOT) !in taken) return base
        var counter = 2
        while (true) {
            // Лічильник збільшує довжину, тому основу скорочуємо, щоб лишитися в ліміті.
            val suffix = " ($counter)"
            val candidate = base.take(MAX_LENGTH - suffix.length) + suffix
            if ("$candidate.$extension".lowercase(Locale.ROOT) !in taken) return candidate
            counter++
        }
    }
}

enum class AttachmentSort(val title: String) {
    ADDED("Дата додавання"),
    TYPE("Тип"),
    NAME("Назва"),
    SIZE("Розмір")
}

data class AttachmentQuery(
    val kind: AttachmentKind? = null,
    val sort: AttachmentSort = AttachmentSort.ADDED,
    val descending: Boolean = true
)

data class AttachmentSummary(val count: Int, val imageCount: Int, val documentCount: Int, val totalBytes: Long)

object AttachmentGallery {

    fun apply(items: List<Attachment>, query: AttachmentQuery): List<Attachment> {
        val filtered = if (query.kind == null) items else items.filter { it.kind == query.kind }
        val byName = compareBy<Attachment> { it.displayName.lowercase(Locale.ROOT) }.thenBy { it.addedAtMillis }
        val comparator: Comparator<Attachment> = when (query.sort) {
            AttachmentSort.ADDED -> compareBy<Attachment> { it.addedAtMillis }.thenBy { it.displayName.lowercase(Locale.ROOT) }
            AttachmentSort.TYPE -> compareBy<Attachment> { it.kind.ordinal }.then(byName)
            AttachmentSort.NAME -> byName
            AttachmentSort.SIZE -> compareBy<Attachment> { it.sizeBytes }.then(byName)
        }
        return filtered.sortedWith(if (query.descending) comparator.reversed() else comparator)
    }

    fun summary(items: List<Attachment>) = AttachmentSummary(
        count = items.size,
        imageCount = items.count { it.kind == AttachmentKind.IMAGE },
        documentCount = items.count { it.kind != AttachmentKind.IMAGE },
        totalBytes = items.sumOf { it.sizeBytes }
    )
}

object ImageSampling {
    /**
     * Найбільший степінь двійки, за якого зображення, зменшене в стільки разів,
     * усе ще не менше за [targetPx] по обох сторонах. BitmapFactory округлює
     * inSampleSize до степеня двійки, тож інші значення не мали б сенсу; завдяки цьому
     * знімок 4000×3000 для мініатюри 256 px декодується у 500×375 замість 48 МБ.
     */
    fun sampleSize(width: Int, height: Int, targetPx: Int): Int {
        if (width <= 0 || height <= 0 || targetPx <= 0) return 1
        var sample = 1
        while (width / (sample * 2) >= targetPx && height / (sample * 2) >= targetPx) sample *= 2
        return sample
    }
}
