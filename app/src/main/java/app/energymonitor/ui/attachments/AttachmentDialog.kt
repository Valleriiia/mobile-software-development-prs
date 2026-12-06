package app.energymonitor.ui.attachments

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.energymonitor.data.media.ThumbnailLoader
import app.energymonitor.domain.Attachment
import app.energymonitor.domain.AttachmentKind
import app.energymonitor.domain.asByteSize
import app.energymonitor.domain.asFullDateTimeLabel
import kotlinx.coroutines.launch
import java.io.File

private const val PREVIEW_PX = 1600

/**
 * Перегляд одного вкладення: велике зображення або картка документа, відомості
 * про файл і дії. Перейменування відбувається тут же: помилка перевірки
 * (порожня чи зайнята назва) показується під полем, а діалог лишається відкритим,
 * тож введений текст не втрачається.
 */
@Composable
fun AttachmentDialog(
    attachment: Attachment,
    file: File,
    loader: ThumbnailLoader,
    onRename: suspend (String) -> String?,
    onDelete: () -> Unit,
    onOpenExternally: () -> Unit,
    onDismiss: () -> Unit
) {
    var editing by remember(attachment.id) { mutableStateOf(false) }
    var draft by remember(attachment.id) { mutableStateOf(attachment.displayName) }
    var error by remember(attachment.id) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(attachment.id) { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            shape = MaterialTheme.shapes.large,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .testTag("attachmentDialog")
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(attachment.fileName, style = MaterialTheme.typography.titleMedium)

                if (attachment.kind == AttachmentKind.IMAGE) {
                    AttachmentThumbnail(
                        attachment = attachment,
                        file = file,
                        loader = loader,
                        targetPx = PREVIEW_PX,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 120.dp, max = 360.dp)
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .background(MaterialTheme.colorScheme.surfaceVariant),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(attachment.kind.title, style = MaterialTheme.typography.headlineSmall)
                    }
                }

                Text(
                    text = "${attachment.kind.title} · ${attachment.sizeBytes.asByteSize()} · додано ${attachment.addedAtMillis.asFullDateTimeLabel()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                if (editing) {
                    OutlinedTextField(
                        value = draft,
                        onValueChange = {
                            draft = it
                            error = null
                        },
                        label = { Text("Назва (розширення .${attachment.extension} зберігається)") },
                        singleLine = true,
                        isError = error != null,
                        supportingText = error?.let { message -> { Text(message) } },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("renameField")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    error = onRename(draft)
                                    if (error == null) editing = false
                                }
                            },
                            modifier = Modifier.testTag("renameSave")
                        ) { Text("Зберегти") }
                        OutlinedButton(onClick = {
                            editing = false
                            draft = attachment.displayName
                            error = null
                        }) { Text("Скасувати") }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (attachment.kind != AttachmentKind.IMAGE) {
                            Button(onClick = onOpenExternally) { Text("Відкрити") }
                        }
                        OutlinedButton(
                            onClick = { editing = true },
                            modifier = Modifier.testTag("renameStart")
                        ) { Text("Перейменувати") }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (confirmDelete) {
                        TextButton(onClick = onDelete) {
                            Text("Так, видалити", color = MaterialTheme.colorScheme.error)
                        }
                    } else {
                        TextButton(onClick = { confirmDelete = true }) {
                            Text("Видалити", color = MaterialTheme.colorScheme.error)
                        }
                    }
                    TextButton(onClick = onDismiss) { Text("Закрити") }
                }
            }
        }
    }
}
