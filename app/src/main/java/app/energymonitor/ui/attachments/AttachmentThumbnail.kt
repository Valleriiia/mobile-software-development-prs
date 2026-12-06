package app.energymonitor.ui.attachments

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import app.energymonitor.data.media.ThumbnailLoader
import app.energymonitor.domain.Attachment
import java.io.File

/**
 * Зображення вкладення, декодоване поза головним потоком із кешем. Поки
 * картинка вантажиться, показується індикатор, а якщо файл не декодується
 * (пошкоджене фото), підпис — сітка не ламається через один поганий файл.
 * Задачі прив'язані до ідентифікатора й розміру: коли клітинка виходить з
 * екрана в LazyColumn, її завантаження скасовується разом із LaunchedEffect.
 */
@Composable
fun AttachmentThumbnail(
    attachment: Attachment,
    file: File,
    loader: ThumbnailLoader,
    targetPx: Int,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    var bitmap by remember(attachment.id, targetPx) { mutableStateOf<Bitmap?>(null) }
    var failed by remember(attachment.id, targetPx) { mutableStateOf(false) }

    LaunchedEffect(attachment.id, targetPx) {
        val loaded = loader.load(file, attachment.id, targetPx)
        bitmap = loaded
        failed = loaded == null
    }

    val current = bitmap
    when {
        current != null -> Image(
            bitmap = current.asImageBitmap(),
            contentDescription = attachment.fileName,
            contentScale = contentScale,
            modifier = modifier
        )
        failed -> Box(
            modifier = modifier.background(MaterialTheme.colorScheme.errorContainer),
            contentAlignment = Alignment.Center
        ) {
            Text("Не вдалося показати", style = MaterialTheme.typography.labelSmall)
        }
        else -> Box(
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.dp)
        }
    }
}
