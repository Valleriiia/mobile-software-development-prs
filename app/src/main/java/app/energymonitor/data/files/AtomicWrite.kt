package app.energymonitor.data.files

import java.io.File
import java.io.IOException

/**
 * Записує текст через тимчасовий файл у тому самому каталозі й перейменування.
 * Якщо запис обірветься посередині (збій, кінець місця), лишається попередній
 * вміст, а не наполовину записаний файл.
 */
internal fun File.writeTextAtomically(text: String) {
    val parent = parentFile ?: throw IOException("немає каталогу для $name")
    if (!parent.exists() && !parent.mkdirs()) throw IOException("не вдалося створити каталог ${parent.name}")
    val temp = File(parent, "$name.tmp")
    try {
        temp.writeText(text, Charsets.UTF_8)
    } catch (e: IOException) {
        temp.delete()
        throw e
    }
    // renameTo не перезаписує існуючий файл на частині файлових систем, тому
    // за невдачі видаляємо старий і пробуємо ще раз.
    if (!temp.renameTo(this)) {
        delete()
        if (!temp.renameTo(this)) {
            temp.delete()
            throw IOException("не вдалося замінити $name")
        }
    }
}
