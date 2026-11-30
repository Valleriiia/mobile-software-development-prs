package app.energymonitor.ui.sensors

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import app.energymonitor.domain.SensorType
import app.energymonitor.domain.ThresholdRule
import app.energymonitor.domain.fmt

/**
 * Редагування допустимого діапазону показника. Порожнє поле означає відсутність межі.
 * Перевірку виконує ViewModel, яка повертає текст помилки або null.
 */
@Composable
fun ThresholdDialog(
    type: SensorType,
    rule: ThresholdRule,
    onSave: (minText: String, maxText: String) -> String?,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    var minText by remember { mutableStateOf(rule.min?.fmt(type.decimals).orEmpty()) }
    var maxText by remember { mutableStateOf(rule.max?.fmt(type.decimals).orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Пороги: ${type.title}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = minText,
                    onValueChange = { minText = it; error = null },
                    label = { Text("Мінімум, ${type.unit}") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                OutlinedTextField(
                    value = maxText,
                    onValueChange = { maxText = it; error = null },
                    label = { Text("Максимум, ${type.unit}") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                error = onSave(minText, maxText)
                if (error == null) onDismiss()
            }) { Text("Зберегти") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onReset(); onDismiss() }) { Text("Типові") }
                TextButton(onClick = onDismiss, modifier = Modifier.padding(start = 4.dp)) { Text("Скасувати") }
            }
        }
    )
}
