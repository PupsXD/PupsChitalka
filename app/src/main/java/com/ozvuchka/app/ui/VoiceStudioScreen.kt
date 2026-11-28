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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.ozvuchka.app.speech.AudioProfile
import com.ozvuchka.app.speech.DialogueMode
import com.ozvuchka.app.speech.DialogueVoices
import com.ozvuchka.app.speech.EmotionLevel
import com.ozvuchka.app.speech.KokoroRu
import com.ozvuchka.app.speech.ModelInstallState
import com.ozvuchka.app.speech.RoleVoice
import com.ozvuchka.app.speech.RuVoiceUpdateState
import com.ozvuchka.app.speech.SpeechModel
import com.ozvuchka.app.speech.SpeechRole
import com.ozvuchka.app.speech.SystemVoiceInfo
import com.ozvuchka.app.speech.SystemVoices
import com.ozvuchka.app.speech.VoiceCatalog
import com.ozvuchka.app.speech.VoiceChoice
import com.ozvuchka.app.speech.VoiceEngine
import com.ozvuchka.app.speech.VoicePreset
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class VoskFilter(val label: String) {
    ALL("Все"),
    RECOMMENDED("Рекомендуем"),
    MALE("Мужские"),
    FEMALE("Женские"),
    FAVORITES("Избранные"),
}

/**
 * Full Voice Studio screen shown in the main «Голоса» navigation tab, organized into three clear
 * tabs: «Диктор» (engine & filterable voice catalog), «Диалоги» (role & auto-cast setup), and
 * «Звук» (emotions, EQ profile, speed, pauses, precision).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceStudioScreen(
    state: VoiceSettingsUi,
    initialLanguage: String,
    actions: VoiceSettingsActions,
    modifier: Modifier = Modifier,
    bottomInsetPadding: PaddingValues = PaddingValues(0.dp),
    initialTab: Int = 0,
) {
    var language by rememberSaveable { mutableStateOf(initialLanguage) }
    var tab by rememberSaveable { mutableIntStateOf(initialTab.coerceIn(0, 2)) }
    var voskFilter by rememberSaveable { mutableStateOf(VoskFilter.ALL) }
    var voskQuery by rememberSaveable { mutableStateOf("") }

    val selected = if (language == "en") state.englishVoice else state.russianVoice
    val dialogue = if (language == "en") state.englishDialogue else state.russianDialogue

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    "Голоса",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    "Офлайн-диктор, роли в диалогах и живые интонации",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            LanguageToggleRow(language = language, onLanguageChange = { language = it })
            CurrentVoiceCard(
                label = if (language == "en") state.englishVoiceLabel else state.russianVoiceLabel,
                voice = selected,
                language = language,
                state = state,
                actions = actions,
            )
        }

        PrimaryTabRow(
            selectedTabIndex = tab,
            containerColor = MaterialTheme.colorScheme.background,
        ) {
            listOf("Диктор", "Диалоги", "Звук").forEachIndexed { index, title ->
                Tab(
                    selected = tab == index,
                    onClick = { tab = index },
                    text = { Text(title, maxLines = 1) },
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 20.dp,
                end = 20.dp,
                top = 16.dp,
                bottom = 28.dp + bottomInsetPadding.calculateBottomPadding(),
            ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (tab) {
                0 -> {
                    item { EnginePicker(state, language, selected, dialogue, actions) }
                    engineVoicesItems(
                        state = state,
                        language = language,
                        selected = selected,
                        dialogue = dialogue,
                        actions = actions,
                        voskFilter = voskFilter,
                        onVoskFilterChange = { voskFilter = it },
                        voskQuery = voskQuery,
                        onVoskQueryChange = { voskQuery = it },
                    )
                }
                1 -> {
                    item { DialogueVoicesCard(state, language, selected, actions) }
                }
                else -> {
                    item { EmotionsCard(state, language, actions) }
                    item { AudioProfileCard(state.audioProfile, actions::setAudioProfile) }
                    item { SpeedAndPausesCard(state, actions) }
                    item { FullPrecisionCard(state, actions) }
                }
            }
        }
    }
}

@Composable
internal fun LanguageToggleRow(language: String, onLanguageChange: (String) -> Unit) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
        SegmentedButton(
            selected = language == "ru",
            onClick = { onLanguageChange("ru") },
            shape = SegmentedButtonDefaults.itemShape(0, 2),
        ) { Text("Русский") }
        SegmentedButton(
            selected = language == "en",
            onClick = { onLanguageChange("en") },
            shape = SegmentedButtonDefaults.itemShape(1, 2),
        ) { Text("English") }
    }
}

@Composable
internal fun StudioCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            content()
        }
    }
}

@Composable
internal fun StudioCardTitle(title: String, badge: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f),
        )
        if (badge != null) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Text(
                    badge,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
internal fun CurrentVoiceCard(
    label: String,
    voice: VoiceChoice,
    language: String,
    state: VoiceSettingsUi,
    actions: VoiceSettingsActions,
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    if (language == "en") "Английский текст читает" else "Русский текст читает",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    label.ifBlank { "Не выбран" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (state.previewVoice == voice) {
                IconButton(onClick = actions::stopPreview) {
                    Icon(
                        Icons.Filled.Stop,
                        contentDescription = "Остановить пример",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            } else {
                IconButton(onClick = { actions.preview(language, voice) }) {
                    Icon(
                        Icons.Filled.PlayArrow,
                        contentDescription = "Прослушать",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/** One synthesizer the reader can use for a language: a downloadable model or an Android TTS engine. */
private class EngineOption(
    val key: String,
    val title: String,
    val subtitle: String,
    val installed: Boolean,
    val choice: VoiceChoice,
    val recommended: Boolean = false,
)

private fun engineKey(voice: VoiceChoice): String = when (voice.engine) {
    VoiceEngine.SUPERTONIC -> "supertonic"
    VoiceEngine.KOKORO -> "kokoro"
    VoiceEngine.KOKORO_RU -> "kokoroRu"
    VoiceEngine.VOSK -> "vosk"
    VoiceEngine.SYSTEM -> "system:${voice.enginePackage}"
}

private fun engineOptions(state: VoiceSettingsUi, language: String): List<EngineOption> = buildList {
    val models = state.installedModels
    if (language == "ru") {
        add(
            EngineOption(
                key = "system:${VoiceCatalog.RUVOICE_PACKAGE}",
                title = "RuVoice · Silero v5",
                subtitle = when {
                    state.ruVoiceInstalled && state.ruVoiceUpdate.stage == RuVoiceUpdateState.Stage.AVAILABLE ->
                        "Живая интонация · вышла новая версия ${state.ruVoiceUpdate.latest}"
                    state.ruVoiceInstalled -> "Живая интонация, ударения по контексту"
                    state.ruVoiceSetup.busy -> ruVoiceProgressLabel(state.ruVoiceSetup).orEmpty()
                    else -> "Не установлен · нажмите, чтобы установить (≈\u00A0230\u00A0МБ)"
                },
                installed = state.ruVoiceInstalled,
                choice = VoiceChoice(VoiceEngine.SYSTEM, enginePackage = VoiceCatalog.RUVOICE_PACKAGE),
                recommended = true,
            ),
        )
        val vosk = SpeechModel.VOSK in models
        add(
            EngineOption(
                key = "vosk",
                title = "Vosk TTS 0.10",
                subtitle = if (vosk) "57 голосов (автокастинг персонажей), ударения и омографы" else "Нужно скачать модель, ${SpeechModel.VOSK.sizeLabel}",
                installed = vosk,
                choice = VoiceChoice(VoiceEngine.VOSK, 28),
            ),
        )
        val kokoroRu = SpeechModel.KOKORO_RU in models
        add(
            EngineOption(
                key = "kokoroRu",
                title = "Kokoro RU · русский",
                subtitle = when {
                    kokoroRu && SpeechModel.KOKORO_RU_DIMA in models -> "Живая интонация, 3 голоса"
                    kokoroRu -> "Живая интонация, Свэта и Маша"
                    else -> "Нужно скачать модель, ≈ 330 МБ"
                },
                installed = kokoroRu,
                choice = VoiceChoice(VoiceEngine.KOKORO_RU, KokoroRu.SVETA),
            ),
        )
    } else {
        val kokoro = SpeechModel.KOKORO in models || SpeechModel.KOKORO_FULL in models
        add(
            EngineOption(
                key = "kokoro",
                title = "Kokoro v1.0",
                subtitle = if (kokoro) "Естественная английская речь" else "Нужно скачать модель, ≈ 350 МБ",
                installed = kokoro,
                choice = VoiceChoice(VoiceEngine.KOKORO, 3),
                recommended = true,
            ),
        )
    }
    val supertonic = SpeechModel.SUPERTONIC in models || SpeechModel.SUPERTONIC_FULL in models
    add(
        EngineOption(
            key = "supertonic",
            title = "Supertonic 3",
            subtitle = if (supertonic) "Встроенный, 10 голосов, очень быстрый" else "Нужно скачать модель, ≈ 130 МБ",
            installed = supertonic,
            choice = VoiceChoice(VoiceEngine.SUPERTONIC, 0),
        ),
    )
    state.systemEngines.filter { it.packageName != VoiceCatalog.RUVOICE_PACKAGE }.forEach { engine ->
        add(
            EngineOption(
                key = "system:${engine.packageName}",
                title = SystemVoices.engineTitle(engine.packageName, engine.label),
                subtitle = "Системный движок Android",
                installed = true,
                choice = VoiceChoice(VoiceEngine.SYSTEM, enginePackage = engine.packageName),
            ),
        )
    }
}

@Composable
internal fun EnginePicker(
    state: VoiceSettingsUi,
    language: String,
    selected: VoiceChoice,
    dialogue: DialogueVoices,
    actions: VoiceSettingsActions,
) {
    StudioCard {
        StudioCardTitle("Движок")
        val selectedKey = engineKey(selected)
        engineOptions(state, language).forEachIndexed { idx, option ->
            if (idx > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            }
            val isSelected = option.key == selectedKey
            val onSelect = {
                when {
                    isSelected -> Unit
                    option.choice.enginePackage == VoiceCatalog.RUVOICE_PACKAGE && !option.installed -> {
                        pickNarrator(state, language, dialogue, actions, option.choice)
                        actions.installRuVoice()
                    }
                    else -> {
                        pickNarrator(state, language, dialogue, actions, option.choice)
                        if (option.choice.engine == VoiceEngine.SYSTEM) actions.loadEngineVoices(option.choice.enginePackage)
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onSelect).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = isSelected, onClick = onSelect)
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            option.title,
                            style = MaterialTheme.typography.bodyLarge,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                        if (option.recommended) {
                            Spacer(Modifier.width(6.dp))
                            Icon(
                                Icons.Filled.Star,
                                contentDescription = "Рекомендуем",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(14.dp),
                            )
                        }
                    }
                    Text(
                        option.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (option.installed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

/**
 * Emits the selected engine's download status, optional Vosk filters, and lazy voice rows directly
 * into the parent [LazyColumn] so even Vosk's 57 voices scroll smoothly without nested lists.
 */
@OptIn(ExperimentalLayoutApi::class)
internal fun LazyListScope.engineVoicesItems(
    state: VoiceSettingsUi,
    language: String,
    selected: VoiceChoice,
    dialogue: DialogueVoices,
    actions: VoiceSettingsActions,
    voskFilter: VoskFilter,
    onVoskFilterChange: (VoskFilter) -> Unit,
    voskQuery: String,
    onVoskQueryChange: (String) -> Unit,
) {
    when (selected.engine) {
        VoiceEngine.SUPERTONIC -> {
            item(key = "engine-supertonic") {
                ModelCard(
                    title = "Голоса Supertonic 3",
                    badge = null,
                    description = "Очень быстрый многоязычный голос. Больше шагов синтеза — чище звук, но дольше подготовка.",
                    models = listOf(SpeechModel.SUPERTONIC, SpeechModel.SUPERTONIC_FULL),
                    presets = VoiceCatalog.supertonic,
                    language = language,
                    selected = selected,
                    dialogue = dialogue,
                    state = state,
                    actions = actions,
                    footer = {
                        Text("Шаги синтеза", style = MaterialTheme.typography.labelLarge)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(6 to "Быстро", 10 to "Баланс", 16 to "Качество").forEach { (steps, title) ->
                                FilterChip(
                                    selected = state.supertonicSteps == steps,
                                    onClick = { actions.setSupertonicSteps(steps) },
                                    label = { Text(title) },
                                )
                            }
                        }
                    },
                )
            }
        }
        VoiceEngine.KOKORO -> {
            item(key = "engine-kokoro") {
                ModelCard(
                    title = "Голоса Kokoro v1.0",
                    badge = null,
                    description = "82M параметров, естественная интонация, работает на устройстве. Полная версия звучит чище " +
                        "и в замерах синтезирует в 2,5 раза быстрее компактной; компактная занимает меньше места.",
                    models = listOf(SpeechModel.KOKORO_FULL, SpeechModel.KOKORO),
                    presets = VoiceCatalog.kokoro,
                    language = language,
                    selected = selected,
                    dialogue = dialogue,
                    state = state,
                    actions = actions,
                )
            }
        }
        VoiceEngine.KOKORO_RU -> {
            item(key = "engine-kokoro-ru") {
                ModelCard(
                    title = "Голоса Kokoro RU",
                    badge = null,
                    description = "Русская версия Kokoro на 82 млн параметров: живая интонация, ударения по словарю и контексту омографов. " +
                        "Свэта и Маша — один файл модели, Дима — отдельный, каждый около 330 МБ.",
                    models = listOf(SpeechModel.KOKORO_RU, SpeechModel.KOKORO_RU_DIMA),
                    presets = VoiceCatalog.kokoroRu.filter { preset ->
                        KokoroRu.speechModelFor(preset.choice.speaker) in state.installedModels
                    },
                    language = language,
                    selected = selected,
                    dialogue = dialogue,
                    state = state,
                    actions = actions,
                )
            }
        }
        VoiceEngine.VOSK -> {
            val voskInstalled = SpeechModel.VOSK in state.installedModels
            item(key = "engine-vosk-header") {
                StudioCard {
                    StudioCardTitle("Голоса Vosk TTS", "57 голосов")
                    Text(
                        "57 мужских и женских голосов в одной офлайн-модели, контекстные ударения и омографы. " +
                            "С ускоренным графом запускается за пару секунд и идеально подходит для автокастинга персонажей.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    ModelStatusRow(
                        model = SpeechModel.VOSK,
                        suggested = !voskInstalled,
                        state = state,
                        actions = actions,
                    )
                    if (voskInstalled) {
                        OutlinedTextField(
                            value = voskQuery,
                            onValueChange = onVoskQueryChange,
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = { Text("Номер или тембр (28, тёплый)", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = if (voskQuery.isNotEmpty()) {
                                {
                                    IconButton(onClick = { onVoskQueryChange("") }) {
                                        Icon(Icons.Filled.Close, contentDescription = "Очистить")
                                    }
                                }
                            } else null,
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            VoskFilter.entries.forEach { chip ->
                                FilterChip(
                                    selected = voskFilter == chip,
                                    onClick = { onVoskFilterChange(chip) },
                                    label = { Text(chip.label) },
                                )
                            }
                        }
                    }
                }
            }
            if (voskInstalled) {
                val query = voskQuery.trim().lowercase()
                val filtered = VoiceCatalog.vosk.filter { preset ->
                    val matchesFilter = when (voskFilter) {
                        VoskFilter.ALL -> true
                        VoskFilter.RECOMMENDED -> preset.recommended
                        VoskFilter.MALE -> preset.isMale == true
                        VoskFilter.FEMALE -> preset.isMale == false
                        VoskFilter.FAVORITES -> preset.choice.encode() in state.favoriteVoices
                    }
                    val matchesQuery = query.isEmpty() ||
                        preset.title.lowercase().contains(query) ||
                        preset.description.lowercase().contains(query) ||
                        preset.tags.any { it.lowercase().contains(query) } ||
                        preset.choice.speaker.toString() == query
                    matchesFilter && matchesQuery
                }
                if (filtered.isEmpty()) {
                    item(key = "engine-vosk-empty") {
                        StudioCard {
                            Text(
                                if (voskFilter == VoskFilter.FAVORITES) {
                                    "В избранном пока нет голосов. Отметьте понравившиеся звёздочкой."
                                } else {
                                    "По этому фильтру голоса не найдены."
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                } else {
                    items(filtered, key = { "vosk-${it.choice.speaker}" }) { preset ->
                        val isFavorite = preset.choice.encode() in state.favoriteVoices
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = if (selected == preset.choice) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                1.dp,
                                if (selected == preset.choice) MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                else MaterialTheme.colorScheme.outlineVariant,
                            ),
                        ) {
                            VoiceRow(
                                title = preset.title,
                                subtitle = preset.description,
                                tags = preset.tags,
                                selected = selected == preset.choice,
                                enabled = true,
                                recommended = preset.recommended,
                                previewing = state.previewVoice == preset.choice,
                                favorite = isFavorite,
                                onToggleFavorite = { actions.toggleFavoriteVoice(preset.choice) },
                                onSelect = { pickNarrator(state, language, dialogue, actions, preset.choice) },
                                onPreview = { actions.preview(language, preset.choice) },
                                onStop = actions::stopPreview,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                        }
                    }
                }
            }
        }
        VoiceEngine.SYSTEM -> {
            item(key = "engine-system-${selected.enginePackage}") {
                SystemEngineVoices(state, language, selected, dialogue, actions)
            }
        }
    }
}

@Composable
private fun SystemEngineVoices(
    state: VoiceSettingsUi,
    language: String,
    selected: VoiceChoice,
    dialogue: DialogueVoices,
    actions: VoiceSettingsActions,
) {
    val enginePackage = selected.enginePackage
    LaunchedEffect(enginePackage) { actions.loadEngineVoices(enginePackage) }
    val engine = state.systemEngines.firstOrNull { it.packageName == enginePackage }
    val title = SystemVoices.engineTitle(enginePackage, engine?.label)
    val ruVoice = enginePackage == VoiceCatalog.RUVOICE_PACKAGE
    StudioCard {
        StudioCardTitle("Голоса · $title")
        if (engine == null) {
            if (ruVoice) {
                RuVoiceSetupBody(state.ruVoiceSetup, actions)
            } else {
                Text(
                    "Этот движок сейчас не установлен. Пока его нет, фразы читает Supertonic.",
                    style = MaterialTheme.typography.bodySmall,
                )
            }
            return@StudioCard
        }
        if (ruVoice) RuVoiceUpdateBody(state.ruVoiceVersion, state.ruVoiceUpdate, state.ruVoiceSetup, actions)
        Text(
            if (ruVoice) {
                "Нейросеть Silero v5: интонация, ударения и омографы по контексту, числа и сокращения. " +
                    "Словари ударений и дополнительные голоса — в приложении RuVoice."
            } else {
                "Голоса с пометкой «нужен интернет» отправляют текст фразы в сеть."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        val engineDefault = VoiceChoice(VoiceEngine.SYSTEM, enginePackage = enginePackage)
        val heardDefault = engineDefaultVoice(state, language, enginePackage)
        VoiceRow(
            title = "По умолчанию",
            subtitle = heardDefault?.let { "Сейчас это ${SystemVoices.describe(it)} — голос из настроек движка" }
                ?: "Голос, выбранный в настройках движка",
            selected = selected == engineDefault,
            enabled = true,
            previewing = state.previewVoice == engineDefault,
            onSelect = { pickNarrator(state, language, dialogue, actions, engineDefault) },
            onPreview = { actions.preview(language, engineDefault) },
            onStop = actions::stopPreview,
        )
        val voices = state.engineVoices[enginePackage]?.filter { it.language == language }
        when {
            voices == null || (voices.isEmpty() && enginePackage in state.loadingEngines) -> LoadingRow("Загружаем голоса…")
            voices.isEmpty() -> Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Движок не сообщил отдельных голосов для этого языка.",
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = actions::refreshSystemVoices) { Text("Обновить") }
            }
            else -> voices.take(24).forEach { voice ->
                val choice = VoiceChoice(VoiceEngine.SYSTEM, enginePackage = enginePackage, voiceName = voice.name)
                VoiceRow(
                    title = SystemVoices.describe(voice),
                    subtitle = null,
                    selected = selected == choice,
                    enabled = !voice.notInstalled,
                    previewing = state.previewVoice == choice,
                    favorite = choice.encode() in state.favoriteVoices,
                    onToggleFavorite = { actions.toggleFavoriteVoice(choice) },
                    onSelect = { pickNarrator(state, language, dialogue, actions, choice) },
                    onPreview = { actions.preview(language, choice) },
                    onStop = actions::stopPreview,
                )
            }
        }
        Row {
            TextButton(onClick = { actions.openEngineApp(enginePackage) }) { Text("Открыть $title") }
            TextButton(onClick = actions::openSystemTtsSettings) { Text("Синтез речи Android") }
        }
    }
}

@Composable
private fun ModelCard(
    title: String,
    badge: String?,
    description: String,
    models: List<SpeechModel>,
    presets: List<VoicePreset>,
    language: String,
    selected: VoiceChoice,
    dialogue: DialogueVoices,
    state: VoiceSettingsUi,
    actions: VoiceSettingsActions,
    footer: (@Composable () -> Unit)? = null,
) {
    StudioCard {
        StudioCardTitle(title, badge)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        val installed = models.any { it in state.installedModels }
        models.forEach { model ->
            ModelStatusRow(model, suggested = model == models.first() && !installed, state = state, actions = actions)
        }
        if (installed) {
            presets.forEach { preset ->
                VoiceRow(
                    title = preset.title,
                    subtitle = preset.description,
                    tags = preset.tags,
                    selected = selected == preset.choice,
                    enabled = true,
                    recommended = preset.recommended,
                    previewing = state.previewVoice == preset.choice,
                    favorite = preset.choice.encode() in state.favoriteVoices,
                    onToggleFavorite = { actions.toggleFavoriteVoice(preset.choice) },
                    onSelect = { pickNarrator(state, language, dialogue, actions, preset.choice) },
                    onPreview = { actions.preview(language, preset.choice) },
                    onStop = actions::stopPreview,
                )
            }
            footer?.invoke()
        }
    }
}

@Composable
private fun ModelStatusRow(model: SpeechModel, suggested: Boolean, state: VoiceSettingsUi, actions: VoiceSettingsActions) {
    val install = state.installStates[model]
    val installed = model in state.installedModels
    val upgradeable = model in state.upgradeableModels
    val busy = install?.stage in setOf(
        ModelInstallState.Stage.QUEUED, ModelInstallState.Stage.DOWNLOADING, ModelInstallState.Stage.EXTRACTING,
    )
    val installedBytes = state.modelSizesBytes[model] ?: 0L
    val sizeText = if (installed && installedBytes > 0L) formatStorageSize(installedBytes) else model.sizeLabel
    val label = "${model.variantTitle} · $sizeText"
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                val status = when {
                    install?.stage == ModelInstallState.Stage.FAILED -> install.message ?: "Ошибка загрузки"
                    busy && install?.message != null -> install.message!!
                    busy && install?.stage == ModelInstallState.Stage.QUEUED -> "В очереди"
                    busy && install?.stage == ModelInstallState.Stage.EXTRACTING -> "Распаковка…"
                    busy -> "Загрузка…"
                    installed -> "Установлена"
                    else -> if (suggested) "Не скачана" else "Необязательно"
                }
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (install?.stage == ModelInstallState.Stage.FAILED) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            when {
                busy -> TextButton(onClick = { actions.cancelDownload(model) }) { Text("Отмена") }
                installed -> IconButton(onClick = { actions.delete(model) }) {
                    Icon(
                        Icons.Filled.DeleteOutline,
                        contentDescription = "Удалить модель",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                suggested -> Button(onClick = { actions.download(model) }, shape = RoundedCornerShape(12.dp)) {
                    Icon(Icons.Filled.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Скачать")
                }
                else -> OutlinedButton(onClick = { actions.download(model) }, shape = RoundedCornerShape(12.dp)) {
                    Text("Скачать")
                }
            }
        }
        if (installed && upgradeable && !busy) {
            OutlinedButton(
                onClick = { actions.upgrade(model) },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Ускорить запуск · 226 МБ")
            }
        }
        if (busy) {
            val fraction = install?.fraction
            if (fraction != null) {
                LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (install != null && install.total > 0 && install.stage == ModelInstallState.Stage.DOWNLOADING) {
                Text(
                    "${install.completed / 1_048_576} из ${install.total / 1_048_576} МБ",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/**
 * Character voices come from the narrator's engine, so a scene never jumps between synthesizers.
 */
internal fun characterVoices(
    state: VoiceSettingsUi,
    language: String,
    narrator: VoiceChoice,
    forNarrator: Boolean = false,
): List<RoleVoice> =
    when (narrator.engine) {
        VoiceEngine.SUPERTONIC -> VoiceCatalog.supertonic.map {
            RoleVoice(it.choice, it.title, if (it.choice.speaker < 5) SpeechRole.FEMALE else SpeechRole.MALE)
        }
        VoiceEngine.KOKORO -> VoiceCatalog.kokoro.map {
            val gender = when {
                "female" in it.description -> SpeechRole.FEMALE
                "male" in it.description -> SpeechRole.MALE
                else -> null
            }
            RoleVoice(it.choice, "${it.title} · ${it.description}", gender)
        }
        VoiceEngine.KOKORO_RU -> {
            val presets = if (forNarrator) {
                VoiceCatalog.kokoroRu.filter { KokoroRu.speechModelFor(it.choice.speaker) in state.installedModels }
            } else {
                VoiceCatalog.kokoroRuRoleVoices(narrator.speaker, state.installedModels)
            }
            presets.map {
                val male = VoiceCatalog.kokoroRuIsMale(it.choice.speaker)
                RoleVoice(
                    it.choice,
                    "${it.title} · ${if (male) "мужской" else "женский"}",
                    if (male) SpeechRole.MALE else SpeechRole.FEMALE,
                )
            }
        }
        VoiceEngine.VOSK -> VoiceCatalog.vosk.map {
            RoleVoice(it.choice, it.title, if (VoiceCatalog.voskIsMale(it.choice.speaker)) SpeechRole.MALE else SpeechRole.FEMALE)
        }
        VoiceEngine.SYSTEM -> state.engineVoices[narrator.enginePackage].orEmpty()
            .filter { it.language == language && !it.notInstalled }
            .map { voice ->
                RoleVoice(
                    VoiceChoice(VoiceEngine.SYSTEM, enginePackage = voice.enginePackage, voiceName = voice.name),
                    SystemVoices.describe(voice),
                    SystemVoices.gender(voice),
                )
            }
    }

private fun engineDefaultVoice(state: VoiceSettingsUi, language: String, enginePackage: String): SystemVoiceInfo? =
    state.engineVoices[enginePackage].orEmpty().firstOrNull { it.language == language && it.isDefault }

private fun heardNarrator(state: VoiceSettingsUi, language: String, narrator: VoiceChoice): VoiceChoice {
    if (narrator.engine != VoiceEngine.SYSTEM || narrator.voiceName.isNotEmpty()) return narrator
    return engineDefaultVoice(state, language, narrator.enginePackage)?.let { narrator.copy(voiceName = it.name) } ?: narrator
}

private fun pickNarrator(
    state: VoiceSettingsUi,
    language: String,
    dialogue: DialogueVoices,
    actions: VoiceSettingsActions,
    choice: VoiceChoice,
) {
    val updatedDialogue = dialogue.withDistinctVoices(
        characterVoices(state, language, choice),
        heardNarrator(state, language, choice),
    )
    actions.selectNarratorWithDialogue(language, choice, updatedDialogue)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DialogueVoicesCard(
    state: VoiceSettingsUi,
    language: String,
    narrator: VoiceChoice,
    actions: VoiceSettingsActions,
) {
    val dialogue = if (language == "en") state.englishDialogue else state.russianDialogue
    val options = characterVoices(state, language, narrator)
    val heard = heardNarrator(state, language, narrator)
    var picking by remember { mutableStateOf<String?>(null) }

    StudioCard {
        StudioCardTitle("Голоса персонажей")
        Text(
            "Реплики в диалогах звучат отдельно от речи автора. «По ролям» — три голоса (рассказчик, мужские и женские). " +
                "«Автокастинг» сам подбирает отдельный голос каждому регулярному персонажу книги.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                DialogueMode.OFF to "Как рассказчик",
                DialogueMode.SINGLE to "Свой голос",
                DialogueMode.BY_GENDER to "По ролям",
                DialogueMode.AUTO_CAST to "Автокастинг",
            ).forEach { (mode, title) ->
                FilterChip(
                    selected = dialogue.mode == mode,
                    onClick = { actions.setDialogue(language, dialogue.copy(mode = mode).withDistinctVoices(options, heard)) },
                    label = { Text(title) },
                )
            }
        }
        fun titleOf(choice: VoiceChoice?): String =
            choice?.let { picked -> options.firstOrNull { it.choice == picked }?.title } ?: "как у рассказчика"
        val narratorTitle = when {
            narrator.engine == VoiceEngine.SYSTEM && narrator.voiceName.isEmpty() ->
                engineDefaultVoice(state, language, narrator.enginePackage)?.let { "По умолчанию · ${SystemVoices.describe(it)}" }
                    ?: "По умолчанию"
            else -> titleOf(narrator)
        }
        if (dialogue.mode != DialogueMode.OFF) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            VoicePickRow("Рассказчик", narratorTitle) { picking = "narrator" }
        }
        when (dialogue.mode) {
            DialogueMode.OFF -> Unit
            DialogueMode.SINGLE -> VoicePickRow("Голос реплик", titleOf(dialogue.single)) { picking = "single" }
            DialogueMode.BY_GENDER, DialogueMode.AUTO_CAST -> {
                VoicePickRow("Мужские роли", titleOf(dialogue.male)) { picking = "male" }
                VoicePickRow("Женские роли", titleOf(dialogue.female)) { picking = "female" }
            }
        }
        val sameAsNarrator = dialogue.sameAsNarrator(heard)
        if (dialogue.mode != DialogueMode.OFF && heard.engine == VoiceEngine.SYSTEM && heard.voiceName.isEmpty() && options.isNotEmpty()) {
            Text(
                "Рассказчик читает голосом «По умолчанию» из настроек движка, и какой это голос, неизвестно — " +
                    "он может совпасть с одной из ролей. Выберите рассказчику голос явно.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
        if (sameAsNarrator.isNotEmpty() && options.isNotEmpty()) {
            val who = when {
                SpeechRole.MALE in sameAsNarrator && SpeechRole.FEMALE in sameAsNarrator -> "Мужские и женские роли звучат"
                SpeechRole.MALE in sameAsNarrator -> "Мужские роли звучат"
                SpeechRole.FEMALE in sameAsNarrator -> "Женские роли звучат"
                else -> "Реплики звучат"
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$who голосом рассказчика — переход к диалогу не будет слышен.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.weight(1f),
                )
                if (options.size > 1) {
                    TextButton(onClick = { actions.setDialogue(language, dialogue.withDistinctVoices(options, heard)) }) {
                        Text("Развести")
                    }
                }
            }
        }
        if (dialogue.mode == DialogueMode.BY_GENDER) {
            Text(
                "Если по тексту не понять, кто говорит, реплику читает рассказчик. Пол или личный голос персонажа " +
                    "исправляются в читалке: долгое нажатие на имя или Тт → «Персонажи».",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (dialogue.mode == DialogueMode.AUTO_CAST) {
            Text(
                "Каждый частый персонаж книги получает собственный голос из текущего движка (лучше всего раскрывается на Vosk с 57 голосами). " +
                    "Закрепить голос вручную можно в читалке: Тт → «Персонажи».",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (dialogue.mode != DialogueMode.OFF) {
            if (options.isEmpty() && narrator.engine == VoiceEngine.SYSTEM) LoadingRow("Загружаем голоса движка…")
            if (state.dialoguePreviewing) {
                TextButton(onClick = actions::stopPreview) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Остановить")
                }
            } else {
                TextButton(onClick = { actions.previewDialogue(language) }) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Прослушать диалог")
                }
            }
        }
    }

    picking?.let { slot ->
        val current = when (slot) {
            "narrator" -> narrator
            "male" -> dialogue.male
            "female" -> dialogue.female
            else -> dialogue.single
        }
        val pickable = when {
            slot != "narrator" -> options
            narrator.engine == VoiceEngine.SYSTEM ->
                listOf(RoleVoice(VoiceChoice(VoiceEngine.SYSTEM, enginePackage = narrator.enginePackage), "По умолчанию", null)) + options
            else -> characterVoices(state, language, narrator, forNarrator = true)
        }
        fun usedBy(choice: VoiceChoice): String? = when {
            slot != "narrator" && (choice == narrator || choice == heard) -> "у рассказчика"
            slot != "male" && (dialogue.mode == DialogueMode.BY_GENDER || dialogue.mode == DialogueMode.AUTO_CAST) && choice == dialogue.male -> "у мужских ролей"
            slot != "female" && (dialogue.mode == DialogueMode.BY_GENDER || dialogue.mode == DialogueMode.AUTO_CAST) && choice == dialogue.female -> "у женских ролей"
            slot != "single" && dialogue.mode == DialogueMode.SINGLE && choice == dialogue.single -> "у реплик"
            else -> null
        }
        AlertDialog(
            onDismissRequest = { picking = null },
            confirmButton = { TextButton(onClick = { picking = null }) { Text("Готово") } },
            title = {
                Text(
                    when (slot) {
                        "narrator" -> "Рассказчик"
                        "male" -> "Мужские роли"
                        "female" -> "Женские роли"
                        else -> "Голос реплик"
                    },
                )
            },
            text = {
                LazyColumn(Modifier.height(360.dp)) {
                    items(pickable.size) { index ->
                        val option = pickable[index]
                        val gender = when (option.gender) {
                            SpeechRole.MALE -> "мужской"
                            SpeechRole.FEMALE -> "женский"
                            else -> null
                        }
                        VoiceRow(
                            title = option.title,
                            subtitle = listOfNotNull(gender, usedBy(option.choice)?.let { "уже $it" }).joinToString(" · ").ifEmpty { null },
                            selected = current == option.choice,
                            enabled = true,
                            previewing = state.previewVoice == option.choice,
                            onSelect = {
                                when (slot) {
                                    "narrator" -> pickNarrator(state, language, dialogue, actions, option.choice)
                                    "male" -> actions.setDialogue(language, dialogue.copy(male = option.choice))
                                    "female" -> actions.setDialogue(language, dialogue.copy(female = option.choice))
                                    else -> actions.setDialogue(language, dialogue.copy(single = option.choice))
                                }
                            },
                            onPreview = { actions.preview(language, option.choice) },
                            onStop = actions::stopPreview,
                        )
                    }
                }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EmotionsCard(state: VoiceSettingsUi, language: String, actions: VoiceSettingsActions) {
    StudioCard {
        StudioCardTitle("Эмоции в репликах")
        Text(
            "Крик звучит громче и напряжённее, шёпот — тише и мягче, внутренние мысли — камерно, грусть — ниже и спокойнее. " +
                "Подача определяется по словам автора и знакам в реплике.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                EmotionLevel.OFF to "Нет",
                EmotionLevel.SUBTLE to "Сдержанно",
                EmotionLevel.VIVID to "Ярко",
            ).forEach { (level, title) ->
                FilterChip(
                    selected = state.emotions == level,
                    onClick = { actions.setEmotions(level) },
                    label = { Text(title) },
                )
            }
        }
        if (state.emotions != EmotionLevel.OFF) {
            if (state.emotionsPreviewing) {
                TextButton(onClick = actions::stopPreview) {
                    Icon(Icons.Filled.Stop, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Остановить")
                }
            } else {
                TextButton(onClick = { actions.previewEmotions(language) }) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Прослушать пример")
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AudioProfileCard(
    profile: AudioProfile,
    onSelect: (AudioProfile) -> Unit,
) {
    StudioCard {
        StudioCardTitle("Профиль звучания")
        Text(
            "Мягкий эквалайзер для долгого прослушивания: «Тёплый» убирает резкие шипящие в наушниках, " +
                "«Динамик» делает речь разборчивее на телефоне.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(
                AudioProfile.NEUTRAL to "Чистый",
                AudioProfile.WARM to "Тёплый",
                AudioProfile.SPEAKER to "Динамик",
            ).forEach { (item, title) ->
                FilterChip(
                    selected = profile == item,
                    onClick = { onSelect(item) },
                    label = { Text(title) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SpeedAndPausesCard(state: VoiceSettingsUi, actions: VoiceSettingsActions) {
    StudioCard {
        StudioCardTitle("Темп · ${speechSpeedLabel(state.speed)}")
        var dragging by remember { mutableStateOf<Float?>(null) }
        Slider(
            value = dragging ?: state.speed,
            onValueChange = { dragging = (it * 20).roundToInt() / 20f },
            onValueChangeFinished = {
                dragging?.let(actions::setSpeed)
                dragging = null
            },
            valueRange = 0.6f..2f,
        )
        Text(
            "Темп меняет сама модель, поэтому высота голоса не искажается.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
        Text("Паузы между фразами и абзацами", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            listOf(0.7f to "Короткие", 1f to "Обычные", 1.35f to "Длинные").forEach { (scale, title) ->
                FilterChip(
                    selected = abs(state.pauseScale - scale) < 0.01f,
                    onClick = { actions.setPauseScale(scale) },
                    label = { Text(title) },
                )
            }
        }
    }
}

@Composable
internal fun FullPrecisionCard(state: VoiceSettingsUi, actions: VoiceSettingsActions) {
    StudioCard {
        ToggleRow(
            title = "Полноточные модели",
            subtitle = "Если скачаны обе версии модели, читать полноточной: звук чище, памяти нужно больше",
            checked = state.preferFullModels,
            onChange = actions::setPreferFullModels,
        )
    }
}

@Composable
private fun VoicePickRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.labelLarge)
            Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
        Text("Выбрать", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
private fun LoadingRow(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun VoiceRow(
    title: String,
    subtitle: String?,
    selected: Boolean,
    enabled: Boolean,
    previewing: Boolean,
    onSelect: () -> Unit,
    onPreview: () -> Unit,
    onStop: () -> Unit,
    modifier: Modifier = Modifier,
    recommended: Boolean = false,
    tags: List<String> = emptyList(),
    favorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
) {
    Row(
        modifier = modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onSelect).padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onSelect, enabled = enabled)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                )
                if (recommended) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        Icons.Filled.Star,
                        contentDescription = "Рекомендуем",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            if (subtitle != null) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (tags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    tags.forEach { tag ->
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        ) {
                            Text(
                                tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
        }
        if (onToggleFavorite != null) {
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (favorite) Icons.Filled.Star else Icons.Filled.StarBorder,
                    contentDescription = if (favorite) "Убрать из избранного" else "В избранное",
                    tint = if (favorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        if (previewing) {
            IconButton(onClick = onStop) {
                Icon(
                    Icons.Filled.Stop,
                    contentDescription = "Остановить пример",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        } else {
            IconButton(onClick = onPreview, enabled = enabled) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = "Прослушать",
                    tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
