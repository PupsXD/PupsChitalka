package com.ozvuchka.app.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * In-reader modal sheet for quick voice, dialogue, emotion, and sound adjustments. Reuses the
 * exact same Voice Studio sections in a single smooth LazyColumn.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VoiceSettingsSheet(
    state: VoiceSettingsUi,
    initialLanguage: String,
    actions: VoiceSettingsActions,
    onDismiss: () -> Unit,
) {
    var language by rememberSaveable { mutableStateOf(initialLanguage) }
    var voskFilter by rememberSaveable { mutableStateOf(VoskFilter.ALL) }
    var voskQuery by rememberSaveable { mutableStateOf("") }

    ModalBottomSheet(
        onDismissRequest = {
            actions.stopPreview()
            onDismiss()
        },
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        val selected = if (language == "en") state.englishVoice else state.russianVoice
        val dialogue = if (language == "en") state.englishDialogue else state.russianDialogue

        LazyColumn(
            modifier = Modifier.fillMaxWidth(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Text("Голоса и озвучка", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Язык каждой фразы определяется автоматически: русские фразы читает русский голос, английские — английский.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item { LanguageToggleRow(language = language, onLanguageChange = { language = it }) }
            item {
                CurrentVoiceCard(
                    label = if (language == "en") state.englishVoiceLabel else state.russianVoiceLabel,
                    voice = selected,
                    language = language,
                    state = state,
                    actions = actions,
                )
            }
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
            item { DialogueVoicesCard(state, language, selected, actions) }
            item { EmotionsCard(state, language, actions) }
            item { AudioProfileCard(state.audioProfile, actions::setAudioProfile) }
            item { SpeedAndPausesCard(state, actions) }
            item { FullPrecisionCard(state, actions) }
        }
    }
}
