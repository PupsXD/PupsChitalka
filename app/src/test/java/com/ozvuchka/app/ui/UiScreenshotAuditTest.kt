package com.ozvuchka.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.view.inspector.WindowInspector
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.ozvuchka.app.data.Annotation
import com.ozvuchka.app.data.ParagraphKind
import com.ozvuchka.app.data.ParagraphStyle
import com.ozvuchka.app.data.SearchHit
import com.ozvuchka.app.speech.AudioProfile
import com.ozvuchka.app.speech.CastMember
import com.ozvuchka.app.speech.DialogueMode
import com.ozvuchka.app.speech.DialogueVoices
import com.ozvuchka.app.speech.EmotionLevel
import com.ozvuchka.app.speech.RoleVoice
import com.ozvuchka.app.speech.RuVoiceInstallState
import com.ozvuchka.app.speech.SpeechModel
import com.ozvuchka.app.speech.SpeechRole
import com.ozvuchka.app.speech.SpeechTone
import com.ozvuchka.app.speech.VoiceCatalog
import com.ozvuchka.app.speech.VoiceChoice
import com.ozvuchka.app.speech.VoiceEngine
import kotlinx.coroutines.flow.emptyFlow
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.FileOutputStream

/**
 * Native-Skia Robolectric rendering & visual audit suite for every major v0.3 screen across Light,
 * Dark, Sepia, OLED Black, and 1.3x accessibility font scaling. When `OZVUCHKA_SCREENSHOTS_DIR` is
 * set, PNGs are saved for visual inspection; otherwise it validates real bitmap rendering in CI.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class UiScreenshotAuditTest {
    @get:Rule
    val compose = createComposeRule()

    private val sampleBooks = listOf(
        LibraryBookUi(
            id = "book-1",
            title = "Мастер и Маргарита",
            author = "Михаил Булгаков",
            format = "EPUB",
            progress = 0.42f,
            chapterTitle = "Глава 12. Чёрная магия и её разоблачение",
            lastOpenedAt = 4000L,
            shelf = "Классика",
            addedAt = 1000L,
        ),
        LibraryBookUi(
            id = "book-2",
            title = "Дюна",
            author = "Фрэнк Герберт",
            format = "FB2",
            progress = 0.18f,
            chapterTitle = "Часть I. Арракис",
            lastOpenedAt = 3000L,
            shelf = "Фантастика",
            addedAt = 2000L,
        ),
        LibraryBookUi(
            id = "book-3",
            title = "Основатель Тёмного Пути",
            author = "Мосян Тунсю",
            format = "WEB",
            progress = 0.77f,
            chapterTitle = "Глава 54. Облачные Глубины",
            lastOpenedAt = 2500L,
            shelf = "Новеллы",
            addedAt = 2500L,
            isWebBook = true,
        ),
        LibraryBookUi(
            id = "book-4",
            title = "Проектирование систем",
            author = "Алекс Сюй",
            format = "PDF",
            progress = 0.0f,
            chapterTitle = "Глава 1. Масштабирование",
            lastOpenedAt = 0L,
            shelf = "Работа",
            addedAt = 2200L,
        ),
    )

    private val noopVoiceActions = object : VoiceSettingsActions {
        override fun selectVoice(language: String, voice: VoiceChoice) = Unit
        override fun preview(language: String, voice: VoiceChoice) = Unit
        override fun stopPreview() = Unit
        override fun download(model: SpeechModel) = Unit
        override fun upgrade(model: SpeechModel) = Unit
        override fun cancelDownload(model: SpeechModel) = Unit
        override fun delete(model: SpeechModel) = Unit
        override fun setSpeed(speed: Float) = Unit
        override fun setPauseScale(scale: Float) = Unit
        override fun setSupertonicSteps(steps: Int) = Unit
        override fun setPreferFullModels(enabled: Boolean) = Unit
        override fun openSystemTtsSettings() = Unit
        override fun openEngineApp(enginePackage: String) = Unit
        override fun loadEngineVoices(enginePackage: String) = Unit
        override fun refreshSystemVoices() = Unit
        override fun setDialogue(language: String, dialogue: DialogueVoices) = Unit
        override fun previewDialogue(language: String) = Unit
        override fun setEmotions(level: EmotionLevel) = Unit
        override fun previewEmotions(language: String) = Unit
        override fun installRuVoice() = Unit
        override fun cancelRuVoice() = Unit
        override fun openRuVoicePage() = Unit
        override fun checkRuVoiceUpdate() = Unit
    }

    private val noopSettingsActions = object : SettingsActions {
        override fun setAppTheme(mode: AppThemeMode) = Unit
        override fun exportBackup() = Unit
        override fun importBackup() = Unit
        override fun deleteModel(model: SpeechModel) = Unit
        override fun checkAppUpdate() = Unit
    }

    private val noopReaderActions = object : ReaderActions {
        override fun back() = Unit
        override fun changeChapter(index: Int, progress: Float) = Unit
        override fun readingProgressChanged(overall: Float) = Unit
        override fun chromeVisibilityChanged(visible: Boolean) = Unit
        override fun playPause() = Unit
        override fun readFrom(paragraph: Int, offset: Int) = Unit
        override fun nextSentence() = Unit
        override fun previousSentence() = Unit
        override fun stopNarration() = Unit
        override fun setSpeed(speed: Float) = Unit
        override fun setSleepTimer(minutes: Int) = Unit
        override fun openVoices() = Unit
        override fun typographyChanged(typography: ReaderTypography) = Unit
        override fun themeChanged(theme: ReaderTheme) = Unit
        override fun volumeKeysChanged(enabled: Boolean) = Unit
        override fun keepScreenOnChanged(enabled: Boolean) = Unit
        override fun highlightWordsChanged(enabled: Boolean) = Unit
        override fun autoLoadWebChaptersChanged(enabled: Boolean) = Unit
        override fun brightnessChanged(level: Float?, final: Boolean) = Unit
        override fun warmLightChanged(level: Float) = Unit
        override fun export(format: String) = Unit
        override fun importNextChapter() = Unit
        override fun pronunciationOf(word: String): PronunciationUi? = null
        override fun pronunciations(): List<PronunciationUi> = emptyList()
        override fun savePronunciation(word: String, spoken: String, everyBook: Boolean) = Unit
        override fun removePronunciation(word: String) = Unit
        override fun previewPronunciation(word: String, spoken: String, sentence: String, language: String) = Unit
        override fun loadCharacters() = Unit
        override fun setCharacterGender(name: String, gender: SpeechRole?) = Unit
        override fun addAnnotation(annotation: Annotation) = Unit
        override fun updateAnnotation(annotation: Annotation) = Unit
        override fun removeAnnotation(id: String) = Unit
        override fun jumpTo(chapter: Int, paragraph: Int, offset: Int, mark: IntRange?) = Unit
        override suspend fun search(query: String): List<SearchHit> = emptyList()
        override fun translate(text: String) = Unit
        override fun copyText(text: String) = Unit
        override fun shareQuote(text: String) = Unit
    }

    private fun saveCapture(name: String, hostView: View?, preferTopWindow: Boolean = false) {
        compose.waitForIdle()
        val target = if (preferTopWindow) {
            runCatching { WindowInspector.getGlobalWindowViews().lastOrNull { it.width > 0 && it.height > 0 } }
                .getOrNull() ?: hostView?.rootView
        } else {
            hostView?.rootView ?: hostView
        }
        val view = requireNotNull(target) { "No rendered view available for $name" }
        assertTrue("View for $name must have non-zero size (${view.width}x${view.height})", view.width > 100 && view.height > 100)
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        compose.runOnUiThread { view.draw(Canvas(bitmap)) }
        // Verify rendered content is not a solid blank/crashed frame by sampling pixels across the viewport.
        val distinctColors = HashSet<Int>()
        for (y in 0 until bitmap.height step (bitmap.height / 24).coerceAtLeast(1)) {
            for (x in 0 until bitmap.width step (bitmap.width / 16).coerceAtLeast(1)) {
                distinctColors += bitmap.getPixel(x, y)
            }
        }
        assertTrue("Rendered frame for $name appears blank (only ${distinctColors.size} colors)", distinctColors.size >= 4)
        val outDir = (System.getenv("OZVUCHKA_SCREENSHOTS_DIR") ?: System.getProperty("ozvuchka.screenshots.dir"))
            ?.takeIf { it.isNotBlank() } ?: return
        val dir = File(outDir).apply { mkdirs() }
        FileOutputStream(File(dir, "$name.png")).use { out ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
    }

    @Composable
    private fun LibraryShellPreview(
        darkTheme: Boolean,
        books: List<LibraryBookUi>,
        withMiniPlayer: Boolean,
        ruVoiceOffer: RuVoiceInstallState? = null,
    ) {
        OzvuchkaTheme(darkTheme = darkTheme) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                bottomBar = {
                    Column(Modifier.fillMaxWidth()) {
                        if (withMiniPlayer) {
                            PersistentMiniPlayer(
                                bookId = "book-1",
                                bookTitle = "Мастер и Маргарита",
                                chapterTitle = "Глава 12. Чёрная магия",
                                speakerLabel = "Воланд",
                                playing = true,
                                preparing = false,
                                onOpenPlayer = {},
                                onTogglePlay = {},
                                onStop = {},
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 0.dp,
                        ) {
                            NavigationBarItem(
                                selected = true,
                                onClick = {},
                                icon = { Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null) },
                                label = { Text("Библиотека", maxLines = 1) },
                            )
                            NavigationBarItem(
                                selected = false,
                                onClick = {},
                                icon = { Icon(Icons.Filled.RecordVoiceOver, contentDescription = null) },
                                label = { Text("Голоса", maxLines = 1) },
                            )
                            NavigationBarItem(
                                selected = false,
                                onClick = {},
                                icon = { Icon(Icons.Filled.Tune, contentDescription = null) },
                                label = { Text("Настройки", maxLines = 1) },
                            )
                        }
                    }
                },
            ) { inner ->
                Box(Modifier.fillMaxSize().padding(top = inner.calculateTopPadding())) {
                    LibraryScreen(
                        books = books,
                        narratingBookId = if (withMiniPlayer) "book-1" else null,
                        narrationPlaying = withMiniPlayer,
                        onOpenBook = {},
                        onListen = {},
                        onImportFile = {},
                        onImportUrl = {},
                        onDeleteBook = {},
                        onOpenVoices = {},
                        ruVoiceOffer = ruVoiceOffer,
                        ruVoiceActions = noopVoiceActions,
                        showTopVoicesButton = false,
                        bottomInsetPadding = PaddingValues(bottom = inner.calculateBottomPadding()),
                    )
                }
            }
        }
    }

    private fun voskVoiceState() = VoiceSettingsUi(
        russianVoice = VoiceChoice(VoiceEngine.VOSK, 28),
        englishVoice = VoiceChoice(VoiceEngine.KOKORO, 3),
        russianVoiceLabel = "Vosk · Мужской №28",
        englishVoiceLabel = "Kokoro · Heart",
        speed = 1.15f,
        pauseScale = 1f,
        supertonicSteps = 10,
        preferFullModels = true,
        installedModels = setOf(SpeechModel.VOSK, SpeechModel.KOKORO_FULL, SpeechModel.SUPERTONIC),
        russianDialogue = DialogueVoices(
            mode = DialogueMode.AUTO_CAST,
            male = VoiceChoice(VoiceEngine.VOSK, 47),
            female = VoiceChoice(VoiceEngine.VOSK, 49),
        ),
        emotions = EmotionLevel.VIVID,
        audioProfile = AudioProfile.WARM,
        favoriteVoices = setOf(VoiceChoice(VoiceEngine.VOSK, 28).encode(), VoiceChoice(VoiceEngine.VOSK, 49).encode()),
        modelSizesBytes = mapOf(
            SpeechModel.VOSK to 1_180_000_000L,
            SpeechModel.KOKORO_FULL to 356_000_000L,
            SpeechModel.SUPERTONIC to 134_000_000L,
        ),
    )

    private fun sampleReaderState(
        theme: ReaderTheme,
        readingMode: ReadingMode = ReadingMode.PAGINATED,
    ) = ReaderUiState(
        bookId = "book-3",
        title = "Основатель Тёмного Пути",
        author = "Мосян Тунсю",
        chapterTitle = "Глава 54. Облачные Глубины",
        chapterIndex = 53,
        chapterCount = 113,
        chapterTitles = List(113) { "Глава ${it + 1}" },
        paragraphs = listOf(
            "Ночь над горами Гусу стояла прозрачная и холодная. Снег медленно оседал на черепичные крыши павильонов.",
            "— Ты вернёшься до рассвета? — прошептал Лань Чжань, не отводя взгляда от тёмного двора.",
            "Примечание переводчика: «Облачные Глубины» — резиденция ордена Гусу Лань, расположенная высоко в горах.",
            "— Конечно, — усмехнулся Вэй Усянь и легко спрыгнул со стены. — Разве я когда-нибудь нарушал обещания?",
            "Ветер качнул бумажный фонарь у ворот, и длинная тень скользнула по каменным ступеням вниз, к сосновой роще.",
        ),
        styles = mapOf(2 to ParagraphStyle(ParagraphKind.NOTE)),
        language = "ru",
        overallProgress = 0.48f,
        chapterProgress = 0.35f,
        theme = theme,
        readingMode = readingMode,
        narration = ReaderNarrationUi(
            active = true,
            playing = true,
            paragraphIndex = 1,
            textOffset = 0,
            textLength = 32,
            wordOffset = 2,
            wordLength = 2,
            speed = 1.15f,
            voiceReady = true,
            voiceLabel = "Vosk · Мужской №28",
            speakerName = "Лань Чжань",
            tone = SpeechTone.WHISPER,
            segmentText = "— Ты вернёшься до рассвета? — прошептал Лань Чжань, не отводя взгляда от тёмного двора.",
        ),
        voicesAutoCast = true,
        availableRoleVoices = listOf(
            RoleVoice(VoiceChoice(VoiceEngine.VOSK, 28), "Мужской №28", SpeechRole.MALE),
            RoleVoice(VoiceChoice(VoiceEngine.VOSK, 47), "Мужской №47", SpeechRole.MALE),
            RoleVoice(VoiceChoice(VoiceEngine.VOSK, 49), "Женский №49", SpeechRole.FEMALE),
        ),
    )

    @Test
    fun render01_libraryLight() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            LibraryShellPreview(darkTheme = false, books = sampleBooks, withMiniPlayer = true)
        }
        assertTrue(compose.onAllNodesWithText("Библиотека").fetchSemanticsNodes().isNotEmpty())
        saveCapture("01_library_light", host)
    }

    @Test
    fun render02_libraryDark() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            LibraryShellPreview(darkTheme = true, books = sampleBooks, withMiniPlayer = true)
        }
        assertTrue(compose.onAllNodesWithText("Библиотека").fetchSemanticsNodes().isNotEmpty())
        saveCapture("02_library_dark", host)
    }

    @Test
    fun render03_libraryEmpty() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            LibraryShellPreview(
                darkTheme = false,
                books = emptyList(),
                withMiniPlayer = false,
                ruVoiceOffer = RuVoiceInstallState(),
            )
        }
        compose.onNodeWithText("Пока здесь тихо").assertExists()
        saveCapture("03_library_empty", host)
    }

    @Test
    fun render04_libraryFontScale130() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            val base = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(base.density, fontScale = 1.3f)) {
                LibraryShellPreview(darkTheme = false, books = sampleBooks, withMiniPlayer = true)
            }
        }
        assertTrue(compose.onAllNodesWithText("Библиотека").fetchSemanticsNodes().isNotEmpty())
        saveCapture("04_library_font130", host)
    }

    @Test
    fun render05_voiceStudioNarratorVosk() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            OzvuchkaTheme(darkTheme = false) {
                VoiceStudioScreen(state = voskVoiceState(), initialLanguage = "ru", actions = noopVoiceActions, initialTab = 0)
            }
        }
        compose.onNodeWithText("Голоса").assertExists()
        saveCapture("05_voice_studio_narrator_vosk", host)
    }

    @Test
    fun render06_voiceStudioDialoguesAutoCast() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            OzvuchkaTheme(darkTheme = false) {
                VoiceStudioScreen(state = voskVoiceState(), initialLanguage = "ru", actions = noopVoiceActions, initialTab = 1)
            }
        }
        compose.onNodeWithText("Автокастинг").assertExists()
        saveCapture("06_voice_studio_dialogues", host)
    }

    @Test
    fun render07_voiceStudioSoundDark() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            OzvuchkaTheme(darkTheme = true) {
                VoiceStudioScreen(state = voskVoiceState(), initialLanguage = "ru", actions = noopVoiceActions, initialTab = 2)
            }
        }
        compose.onNodeWithText("Профиль звучания").assertExists()
        saveCapture("07_voice_studio_sound_dark", host)
    }

    @Test
    fun render08_readerPaginatedSepia() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            OzvuchkaTheme(darkTheme = false) {
                ReaderScreen(
                    state = sampleReaderState(ReaderTheme.SEPIA, ReadingMode.PAGINATED),
                    actions = noopReaderActions,
                    pageTurns = emptyFlow(),
                )
            }
        }
        compose.onNodeWithText("Основатель Тёмного Пути").assertExists()
        saveCapture("08_reader_paginated_sepia", host)
    }

    @Test
    fun render09_readerScrollDark() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            OzvuchkaTheme(darkTheme = true) {
                ReaderScreen(
                    state = sampleReaderState(ReaderTheme.DARK, ReadingMode.SCROLL),
                    actions = noopReaderActions,
                    pageTurns = emptyFlow(),
                )
            }
        }
        compose.onNodeWithText("Основатель Тёмного Пути").assertExists()
        saveCapture("09_reader_scroll_dark", host)
    }

    @Test
    fun render10_readerAudiobookPlayerDark() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            OzvuchkaTheme(darkTheme = true) {
                ReaderScreen(
                    state = sampleReaderState(ReaderTheme.DARK, ReadingMode.PAGINATED),
                    actions = noopReaderActions,
                    pageTurns = emptyFlow(),
                    initialAudioMode = true,
                )
            }
        }
        compose.onNodeWithText("Лань Чжань · Шёпот").assertExists()
        saveCapture("10_reader_audio_player_dark", host)
    }

    @Test
    fun render11_settingsLight() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            OzvuchkaTheme(darkTheme = false) {
                SettingsScreen(
                    state = SettingsUiState(
                        appTheme = AppThemeMode.LIGHT,
                        installedModels = setOf(SpeechModel.VOSK, SpeechModel.KOKORO_FULL),
                        modelSizesBytes = mapOf(SpeechModel.VOSK to 1_180_000_000L, SpeechModel.KOKORO_FULL to 356_000_000L),
                        appVersionLabel = "Версия от 28.11.2026",
                    ),
                    actions = noopSettingsActions,
                    appUpdateActions = null,
                )
            }
        }
        compose.onNodeWithText("Настройки").assertExists()
        saveCapture("11_settings_light", host)
    }

    @Test
    fun render12_settingsOledBlack() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            OzvuchkaTheme(darkTheme = true, pureBlack = true) {
                SettingsScreen(
                    state = SettingsUiState(
                        appTheme = AppThemeMode.BLACK,
                        installedModels = setOf(SpeechModel.VOSK),
                        modelSizesBytes = mapOf(SpeechModel.VOSK to 1_180_000_000L),
                        appVersionLabel = "Версия от 28.11.2026",
                    ),
                    actions = noopSettingsActions,
                    appUpdateActions = null,
                )
            }
        }
        compose.onNodeWithText("Настройки").assertExists()
        saveCapture("12_settings_oled_black", host)
    }

    @Test
    fun render13_characterVoiceDialog() {
        var host: View? = null
        compose.setContent {
            host = LocalView.current
            OzvuchkaTheme(darkTheme = false) {
                CharacterVoiceDialog(
                    member = CastMember(
                        name = "Лань Чжань",
                        gender = SpeechRole.MALE,
                        mentions = 142,
                        chosen = true,
                        voice = VoiceChoice(VoiceEngine.VOSK, 47),
                    ),
                    actions = noopReaderActions,
                    availableVoices = VoiceCatalog.vosk.take(6).map {
                        RoleVoice(it.choice, it.title, if (it.isMale == true) SpeechRole.MALE else SpeechRole.FEMALE)
                    },
                    language = "ru",
                    onDismiss = {},
                )
            }
        }
        compose.onNodeWithText("Лань Чжань").assertExists()
        saveCapture("13_character_voice_dialog", host, preferTopWindow = true)
    }
}
