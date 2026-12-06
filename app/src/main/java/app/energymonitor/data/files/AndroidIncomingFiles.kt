package app.energymonitor.data.files

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.FileNotFoundException

object AndroidIncomingFiles {

    fun from(context: Context, uri: Uri): IncomingFile {
        val resolver = context.contentResolver
        var name: String? = null
        var size: Long? = null
        // Не всі провайдери повертають обидва стовпці, тож відсутнє значення лишається null.
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (nameIndex >= 0 && !cursor.isNull(nameIndex)) name = cursor.getString(nameIndex)
                if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
            }
        }
        return IncomingFile(
            name = name,
            mimeType = resolver.getType(uri),
            sizeBytes = size,
            open = { resolver.openInputStream(uri) ?: throw FileNotFoundException(uri.toString()) }
        )
    }
}
