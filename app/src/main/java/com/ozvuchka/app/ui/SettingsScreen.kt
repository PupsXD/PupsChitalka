package com.ozvuchka.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.NavigateNext
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.ozvuchka.app.speech.SpeechModel
import com.ozvuchka.app.update.AppUpdateState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

data class SettingsUiState(
    val appTheme: AppThemeMode = AppThemeMode.SYSTEM,
    val installedModels: Set<SpeechModel> = emptySet(),
    val modelSizesBytes: Map<SpeechModel, Long> = emptyMap(),
    val backupBusy: Boolean = false,
    val appVersionLabel: String = "0.3",
    val appUpdate: AppUpdateState? = null,
)

interface SettingsActions {
    fun setAppTheme(mode: AppThemeMode)
    fun exportBackup()
    fun importBackup()
    fun deleteModel(model: SpeechModel)
    fun checkAppUpdate()
}

private val licenseFiles = listOf(
    "Literata (OFL)" to "licenses/Literata-OFL.txt",
    "PT Serif (OFL)" to "licenses/PT-Serif-OFL.txt",
    "Kokoro RU (OpenRAIL)" to "licenses/Kokoro-RU-OpenRAIL.txt",
    "RUAccent (MIT)" to "licenses/RUAccent-MIT.txt",
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    state: SettingsUiState,
    actions: SettingsActions,
    appUpdateActions: AppUpdateActions?,
    modifier: Modifier = Modifier,
    bottomInsetPadding: PaddingValues = PaddingValues(0.dp),
) {
    var pendingDeleteModel by remember { mutableStateOf<SpeechModel?>(null) }
    var activeLicense by remember { mutableStateOf<Pair<String, String>?>(null) }
    val totalModelBytes = remember(state.installedModels, state.modelSizesBytes) {
        state.installedModels.sumOf { state.modelSizesBytes[it] ?: 0L }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
        contentPadding = PaddingValues(
            start = 20.dp,
            end = 20.dp,
            top = 16.dp,
            bottom = 28.dp + bottomInsetPadding.calculateBottomPadding(),
        ),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    "Настройки",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    "Оформление, резервные копии и место на устройстве",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (state.appUpdate != null && appUpdateActions != null) {
            item {
                AppUpdateCard(state.appUpdate, appUpdateActions)
            }
        }

        // Theme section
        item {
            SettingsSection(title = "Тема приложения") {
                Text(
                    "Работает для библиотеки, голосов и настроек. Тема страниц книги настраивается отдельно внутри читалки.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(12.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    AppThemeMode.entries.forEach { mode ->
                        FilterChip(
                            selected = state.appTheme == mode,
                            onClick = { actions.setAppTheme(mode) },
                            label = { Text(mode.label) },
                        )
                    }
                }
            }
        }

        // Backup & Restore section
        item {
            SettingsSection(title = "Резервная копия") {
                Text(
                    "Сохраняет позиции чтения, закладки, заметки, полки, словарь произношений, голоса персонажей и настройки в архив .pupsbackup.zip.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = actions::exportBackup,
                        enabled = !state.backupBusy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Icon(Icons.Filled.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Сохранить")
                    }
                    OutlinedButton(
                        onClick = actions::importBackup,
                        enabled = !state.backupBusy,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f).height(48.dp),
                    ) {
                        Icon(Icons.Filled.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Восстановить")
                    }
                }
            }
        }

        // Storage Manager section
        item {
            SettingsSection(
                title = "Хранилище голосовых моделей",
                trailing = if (totalModelBytes > 0L) formatStorageSize(totalModelBytes) else null,
            ) {
                if (state.installedModels.isEmpty()) {
                    Text(
                        "Встроенные голосовые модели пока не загружены. Скачать их можно во вкладке «Голоса».",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    val ordered = SpeechModel.entries.filter { it in state.installedModels }
                    ordered.forEachIndexed { index, model ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = MaterialTheme.colorScheme.outlineVariant,
                                modifier = Modifier.padding(vertical = 8.dp),
                            )
                        }
                        val bytes = state.modelSizesBytes[model] ?: 0L
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(model.title, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    if (bytes > 0L) formatStorageSize(bytes) else model.sizeLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            IconButton(onClick = { pendingDeleteModel = model }) {
                                Icon(
                                    Icons.Filled.DeleteOutline,
                                    contentDescription = "Удалить ${model.title}",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // About & Updates & Licenses section
        item {
            SettingsSection(title = "О приложении") {
                SettingsRowItem(
                    icon = Icons.Filled.SystemUpdate,
                    title = "Проверить обновления",
                    subtitle = state.appVersionLabel,
                    onClick = actions::checkAppUpdate,
                )
                HorizontalDivider(
                    color = MaterialTheme.colorScheme.outlineVariant,
                    modifier = Modifier.padding(vertical = 4.dp),
                )
                licenseFiles.forEachIndexed { index, (label, path) ->
                    SettingsRowItem(
                        icon = Icons.Filled.Description,
                        title = label,
                        subtitle = "Лицензия открытого компонента",
                        onClick = { activeLicense = label to path },
                    )
                    if (index < licenseFiles.lastIndex) {
                        HorizontalDivider(
                            color = MaterialTheme.colorScheme.outlineVariant,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }

    pendingDeleteModel?.let { model ->
        AlertDialog(
            onDismissRequest = { pendingDeleteModel = null },
            title = { Text("Удалить модель?") },
            text = {
                Text("«${model.title}» будет удалена с устройства, чтобы освободить место. При желании её можно скачать снова во вкладке «Голоса».")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        pendingDeleteModel = null
                        actions.deleteModel(model)
                    },
                ) {
                    Text("Удалить", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteModel = null }) { Text("Отмена") }
            },
        )
    }

    activeLicense?.let { (title, assetPath) ->
        LicenseViewerDialog(title = title, assetPath = assetPath) { activeLicense = null }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    trailing: String? = null,
    content: @Composable () -> Unit,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.fillMaxWidth().padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                if (trailing != null) {
                    Text(
                        trailing,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun SettingsRowItem(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(22.dp),
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (!subtitle.isNullOrBlank()) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Icon(
            Icons.AutoMirrored.Filled.NavigateNext,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun LicenseViewerDialog(title: String, assetPath: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val text by produceState("Загрузка…", assetPath) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.assets.open(assetPath).bufferedReader().use { it.readText() } }
                .getOrDefault("Файл лицензии недоступен.")
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(modifier = Modifier.height(340.dp)) {
                item {
                    Text(text, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Закрыть") }
        },
    )
}

internal fun formatStorageSize(bytes: Long): String {
    if (bytes <= 0L) return "0 МБ"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1024.0) {
        String.format(Locale.forLanguageTag("ru"), "%.2f ГБ", mb / 1024.0)
    } else {
        "${mb.toInt().coerceAtLeast(1)} МБ"
    }
}
