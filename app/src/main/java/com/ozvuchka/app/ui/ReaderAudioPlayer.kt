package com.ozvuchka.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ozvuchka.app.data.Covers
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Full-screen audiobook player mode inside the Reader: large editorial cover, live quote card with
 * speaking character & emotion indicator, −15 s / +15 s & sentence transport, speed, and sleep timer.
 */
@Composable
internal fun ReaderAudiobookPlayer(
    bookId: String,
    bookTitle: String,
    author: String,
    chapterTitle: String,
    chapterIndex: Int,
    chapterCount: Int,
    overallProgress: Float,
    chapterProgress: Float,
    liveQuote: String,
    speakerLabel: String?,
    emotionLabel: String?,
    narration: ReaderNarrationUi,
    colors: ReadingColors,
    onBack: () -> Unit,
    onSwitchToText: () -> Unit,
    onPlayPause: () -> Unit,
    onPreviousSentence: () -> Unit,
    onNextSentence: () -> Unit,
    onSeekBy: (Float) -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepTimer: (Int) -> Unit,
    onOpenVoices: () -> Unit,
    onOpenContents: () -> Unit,
) {
    val context = LocalContext.current
    val cover by produceState<ImageBitmap?>(null, bookId) {
        value = withContext(Dispatchers.IO) {
            runCatching { Covers.load(context, bookId, 900)?.asImageBitmap() }.getOrNull()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Top bar
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "К библиотеке", tint = colors.text)
            }
            Column(
                modifier = Modifier.weight(1f).clickable(onClick = onOpenContents),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Глава ${chapterIndex + 1} из $chapterCount",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted,
                )
                Text(
                    chapterTitle.ifBlank { "Глава ${chapterIndex + 1}" },
                    style = MaterialTheme.typography.titleSmall,
                    color = colors.text,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            TextButton(onClick = onSwitchToText) {
                Icon(
                    Icons.AutoMirrored.Filled.MenuBook,
                    contentDescription = null,
                    tint = colors.accent,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(4.dp))
                Text("Текст", color = colors.accent)
            }
        }

        Spacer(Modifier.height(18.dp))

        // Large editorial cover art
        Surface(
            modifier = Modifier.width(176.dp).height(252.dp),
            shape = RoundedCornerShape(18.dp),
            shadowElevation = 10.dp,
            border = BorderStroke(1.dp, colors.line),
        ) {
            if (cover != null) {
                Image(
                    bitmap = cover!!,
                    contentDescription = bookTitle,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(bookCoverPalette(bookId)))
                        .padding(18.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            author.ifBlank { "Аудиокнига" },
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            bookTitle,
                            fontFamily = EditorialSerif,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 22.sp,
                            lineHeight = 26.sp,
                            color = Color.White,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        Text(
            bookTitle,
            style = MaterialTheme.typography.headlineSmall,
            color = colors.text,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (author.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                author,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(16.dp))

        // Live speaking quote + character & emotion badge
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = colors.surface,
            border = BorderStroke(1.dp, colors.line),
        ) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    val badge = listOfNotNull(
                        speakerLabel?.takeIf { it.isNotBlank() } ?: if (narration.active) "Рассказчик" else null,
                        emotionLabel?.takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (badge.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.accent.copy(alpha = 0.14f),
                        ) {
                            Text(
                                badge,
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.accent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }
                    Text(
                        "${(overallProgress * 100).roundToInt()}% книги",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.muted,
                    )
                }
                Text(
                    liveQuote.ifBlank { "Нажмите «Слушать», чтобы продолжить озвучку с текущей позиции." },
                    fontFamily = EditorialSerif,
                    fontSize = 16.sp,
                    lineHeight = 23.sp,
                    fontStyle = if (liveQuote.isBlank()) FontStyle.Italic else FontStyle.Normal,
                    color = if (liveQuote.isBlank()) colors.muted else colors.text,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Progress bar for chapter
        LinearProgressIndicator(
            progress = { chapterProgress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(5.dp).clip(CircleShape),
            color = colors.accent,
            trackColor = colors.line,
        )
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                "Глава: ${(chapterProgress * 100).roundToInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
            )
            Text(
                narration.voiceLabel.ifBlank { "Выберите голос" },
                style = MaterialTheme.typography.labelSmall,
                color = colors.accent,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(onClick = onOpenVoices),
            )
        }

        Spacer(Modifier.height(20.dp))

        // Transport controls: −15 s | Prev | Play/Pause | Next | +15 s
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { onSeekBy(-15f) },
                enabled = narration.active,
                modifier = Modifier.size(52.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.Replay,
                        contentDescription = "Назад на 15 секунд",
                        tint = if (narration.active) colors.text else colors.line,
                        modifier = Modifier.size(24.dp),
                    )
                    Text(
                        "−15с",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (narration.active) colors.muted else colors.line,
                    )
                }
            }
            IconButton(
                onClick = onPreviousSentence,
                enabled = narration.active,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.Filled.SkipPrevious,
                    contentDescription = "Предыдущая фраза",
                    tint = if (narration.active) colors.text else colors.line,
                    modifier = Modifier.size(30.dp),
                )
            }
            Surface(
                onClick = onPlayPause,
                shape = CircleShape,
                color = colors.accent,
                shadowElevation = 4.dp,
                modifier = Modifier.size(68.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    if (narration.preparing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(28.dp),
                            strokeWidth = 2.8.dp,
                            color = colors.surface,
                        )
                    } else {
                        Icon(
                            if (narration.playing) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                            contentDescription = if (narration.playing) "Пауза" else "Слушать",
                            tint = colors.surface,
                            modifier = Modifier.size(36.dp),
                        )
                    }
                }
            }
            IconButton(
                onClick = onNextSentence,
                enabled = narration.active,
                modifier = Modifier.size(48.dp),
            ) {
                Icon(
                    Icons.Filled.SkipNext,
                    contentDescription = "Следующая фраза",
                    tint = if (narration.active) colors.text else colors.line,
                    modifier = Modifier.size(30.dp),
                )
            }
            IconButton(
                onClick = { onSeekBy(+15f) },
                enabled = narration.active,
                modifier = Modifier.size(52.dp),
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.Replay,
                        contentDescription = "Вперёд на 15 секунд",
                        tint = if (narration.active) colors.text else colors.line,
                        modifier = Modifier.size(24.dp).graphicsLayer(scaleX = -1f),
                    )
                    Text(
                        "+15с",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (narration.active) colors.muted else colors.line,
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // Secondary action pills: Speed | Sleep timer | Voices
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            var speedMenu by remember { mutableStateOf(false) }
            Box {
                TextButton(onClick = { speedMenu = true }) {
                    Icon(Icons.Filled.Speed, contentDescription = null, tint = colors.text, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(speechSpeedLabel(narration.speed), color = colors.text)
                }
                DropdownMenu(expanded = speedMenu, onDismissRequest = { speedMenu = false }) {
                    speedPresets.forEach { preset ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    speechSpeedLabel(preset),
                                    fontWeight = if (abs(preset - narration.speed) < 0.01f) FontWeight.Bold else FontWeight.Normal,
                                )
                            },
                            onClick = {
                                speedMenu = false
                                onSetSpeed(preset)
                            },
                        )
                    }
                }
            }

            var sleepMenu by remember { mutableStateOf(false) }
            val sleepActive = narration.sleepEndsAt != null || narration.sleepAtChapterEnd
            Box {
                TextButton(onClick = { sleepMenu = true }, enabled = narration.active) {
                    Icon(
                        Icons.Filled.Bedtime,
                        contentDescription = null,
                        tint = if (sleepActive) colors.accent else colors.text,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    val label = when {
                        narration.sleepAtChapterEnd -> "Конец главы"
                        narration.sleepEndsAt != null -> {
                            val left = ((narration.sleepEndsAt - System.currentTimeMillis()) / 60_000f).roundToInt().coerceAtLeast(1)
                            "$left мин"
                        }
                        else -> "Таймер"
                    }
                    Text(label, color = if (sleepActive) colors.accent else colors.text)
                }
                DropdownMenu(expanded = sleepMenu, onDismissRequest = { sleepMenu = false }) {
                    listOf(10, 20, 30, 45, 60).forEach { minutes ->
                        DropdownMenuItem(
                            text = { Text("Через $minutes мин") },
                            onClick = {
                                sleepMenu = false
                                onSetSleepTimer(minutes)
                            },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text(if (narration.sleepAtChapterEnd) "В конце главы ✓" else "В конце главы") },
                        onClick = {
                            sleepMenu = false
                            onSetSleepTimer(-1)
                        },
                    )
                    if (sleepActive) {
                        DropdownMenuItem(
                            text = { Text("Выключить таймер") },
                            onClick = {
                                sleepMenu = false
                                onSetSleepTimer(0)
                            },
                        )
                    }
                }
            }

            TextButton(onClick = onOpenVoices) {
                Icon(Icons.Filled.RecordVoiceOver, contentDescription = null, tint = colors.text, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Голоса", color = colors.text)
            }
        }
        Spacer(Modifier.height(12.dp))
    }
}

internal val editorialCoverPalettes = listOf(
    listOf(Color(0xFF7D3B26), Color(0xFFB5694B)),
    listOf(Color(0xFF234D46), Color(0xFF4F8275)),
    listOf(Color(0xFF5A4332), Color(0xFF9A7B5D)),
    listOf(Color(0xFF334358), Color(0xFF667C97)),
    listOf(Color(0xFF633742), Color(0xFF9C6672)),
    listOf(Color(0xFF3E4E39), Color(0xFF738B68)),
)

internal fun bookCoverPalette(id: String): List<Color> =
    editorialCoverPalettes[id.hashCode().ushr(1) % editorialCoverPalettes.size]
