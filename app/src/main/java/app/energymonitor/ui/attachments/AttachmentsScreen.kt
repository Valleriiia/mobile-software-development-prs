package app.energymonitor.ui.attachments

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.energymonitor.data.files.AndroidIncomingFiles
import app.energymonitor.data.media.ThumbnailLoader
import app.energymonitor.domain.Attachment
import app.energymonitor.domain.AttachmentKind
import app.energymonitor.domain.AttachmentSort
import app.energymonitor.domain.ContentFormat
import app.energymonitor.domain.asByteSize
import app.energymonitor.ui.common.openFile
import app.energymonitor.ui.nav.ScreenHeader
import app.energymonitor.ui.reading.ChipRow
import app.energymonitor.ui.reading.SelectableChip
import app.energymonitor.viewmodel.AttachmentsViewModel

private const val GRID_COLUMNS = 3
private const val THUMBNAIL_PX = 256

private val PICKER_TYPES = arrayOf("image/*", ContentFormat.PDF.mimeType, ContentFormat.DOCX.mimeType)

/**
 * Файли вибраного енергетичного об'єкта. Екран побудований на LazyColumn, а
 * сітка складається з рядків по три клітинки: так мініатюри вантажаться лише для
 * видимих рядків, а не всіх фото одразу.
 */
@Composable
fun AttachmentsScreen(
    viewModel: AttachmentsViewModel,
    loader: ThumbnailLoader,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val state by viewModel.state.collectAsState()
    val context = LocalContext.current
    var opened by remember { mutableStateOf<Attachment?>(null) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) viewModel.import(uris.map { AndroidIncomingFiles.from(context, it) })
    }
    val rows = remember(state.visible) { state.visible.chunked(GRID_COLUMNS) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { ScreenHeader(title = "Фото та документи", onBack = onBack) }

        item {
            when {
                state.metersLoading -> Text("Завантаження об'єктів…", style = MaterialTheme.typography.bodyMedium)
                state.metersError != null -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(state.metersError.orEmpty(), color = MaterialTheme.colorScheme.error)
                    OutlinedButton(onClick = { viewModel.loadMeters(force = true) }) { Text("Повторити") }
                }
                state.meters.isEmpty() -> Text("Об'єктів не знайдено", style = MaterialTheme.typography.bodyMedium)
                else -> ChipRow(
                    options = state.meters,
                    selected = state.selectedMeter ?: state.meters.first(),
                    label = { it.name },
                    onSelect = { viewModel.selectMeter(it.id) }
                )
            }
        }

        if (state.selectedMeterId != null) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.selectedMeter?.let {
                        Text(
                            "${it.name} · ${it.building}, ${it.floor} поверх",
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Button(
                            onClick = { picker.launch(PICKER_TYPES) },
                            enabled = !state.importing,
                            modifier = Modifier.testTag("addFiles")
                        ) { Text(if (state.importing) "Додавання…" else "Додати файли") }
                        SelectableChip("Сітка", state.gridMode, { viewModel.setGridMode(true) })
                        SelectableChip("Список", !state.gridMode, { viewModel.setGridMode(false) })
                    }
                    state.notice?.let { message ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(message, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            OutlinedButton(onClick = viewModel::dismissNotice) { Text("OK") }
                        }
                    }
                }
            }

            item {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SelectableChip("Усі", state.query.kind == null, { viewModel.setKind(null) })
                        AttachmentKind.values().forEach { kind ->
                            SelectableChip(kind.title, state.query.kind == kind, { viewModel.setKind(kind) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        ChipRow(
                            options = AttachmentSort.values().toList(),
                            selected = state.query.sort,
                            label = { it.title },
                            onSelect = viewModel::setSort,
                            modifier = Modifier.weight(1f)
                        )
                        SelectableChip(
                            text = if (state.query.descending) "↓" else "↑",
                            selected = false,
                            onClick = viewModel::toggleDirection
                        )
                    }
                    Text(
                        text = "Файлів: ${state.summary.count} (фото ${state.summary.imageCount}, документів ${state.summary.documentCount}) · ${state.summary.totalBytes.asByteSize()}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (state.visible.isEmpty() && !state.loading) {
                item {
                    Text(
                        text = if (state.summary.count == 0) "У цього об'єкта ще немає файлів"
                        else "За вибраним типом файлів немає",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.testTag("emptyHint")
                    )
                }
            }

            if (state.gridMode) {
                items(items = rows, key = { row -> row.first().id }) { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        row.forEach { attachment ->
                            AttachmentCell(
                                attachment = attachment,
                                loader = loader,
                                file = viewModel.fileOf(attachment),
                                onClick = { opened = attachment },
                                modifier = Modifier.weight(1f)
                            )
                        }
                        // Неповний останній рядок добивається порожніми місцями, щоб клітинки мали однакову ширину.
                        repeat(GRID_COLUMNS - row.size) { Spacer(modifier = Modifier.weight(1f)) }
                    }
                }
            } else {
                items(items = state.visible, key = { it.id }) { attachment ->
                    AttachmentListRow(
                        attachment = attachment,
                        loader = loader,
                        file = viewModel.fileOf(attachment),
                        onClick = { opened = attachment }
                    )
                }
            }
        }
    }

    // Діалог тримає останній стан вкладення зі списку: після перейменування вікно показує нову назву.
    val dialogItem = opened?.let { current -> state.visible.firstOrNull { it.id == current.id } ?: current }
    if (dialogItem != null) {
        val file = viewModel.fileOf(dialogItem)
        AttachmentDialog(
            attachment = dialogItem,
            file = file,
            loader = loader,
            onRename = { viewModel.rename(dialogItem.id, it) },
            onDelete = {
                loader.evict(dialogItem.id)
                viewModel.delete(dialogItem.id)
                opened = null
            },
            onOpenExternally = {
                if (!openFile(context, file, dialogItem.mimeType)) {
                    viewModel.showNotice("Немає програми для відкриття файлів ${dialogItem.kind.title}")
                }
            },
            onDismiss = { opened = null }
        )
    }
}

@Composable
private fun AttachmentCell(
    attachment: Attachment,
    loader: ThumbnailLoader,
    file: java.io.File,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Card(modifier = modifier.clickable(onClick = onClick).testTag("attachment_${attachment.id}")) {
        Column {
            Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
                AttachmentPreview(attachment, loader, file, Modifier.fillMaxSize())
            }
            Column(modifier = Modifier.padding(8.dp)) {
                Text(
                    text = attachment.displayName,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = attachment.sizeBytes.asByteSize(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun AttachmentListRow(
    attachment: Attachment,
    loader: ThumbnailLoader,
    file: java.io.File,
    onClick: () -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag("attachment_${attachment.id}")) {
        Row(
            modifier = Modifier.padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.aspectRatio(1f).weight(0.18f)) {
                AttachmentPreview(attachment, loader, file, Modifier.fillMaxSize())
            }
            Column(modifier = Modifier.weight(0.82f)) {
                Text(attachment.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    text = "${attachment.kind.title} · ${attachment.sizeBytes.asByteSize()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/** Мініатюра для фото і позначка типу для документів, у яких попереднього перегляду немає. */
@Composable
private fun AttachmentPreview(attachment: Attachment, loader: ThumbnailLoader, file: java.io.File, modifier: Modifier) {
    if (attachment.kind == AttachmentKind.IMAGE) {
        AttachmentThumbnail(attachment, file, loader, THUMBNAIL_PX, modifier)
    } else {
        Box(
            modifier = modifier.background(MaterialTheme.colorScheme.secondaryContainer),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = attachment.extension.uppercase(),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}
