package com.ozvuchka.app.ui

import com.ozvuchka.app.data.Annotation
import com.ozvuchka.app.data.ParagraphStyle
import com.ozvuchka.app.data.SearchHit
import com.ozvuchka.app.importer.ImportError
import com.ozvuchka.app.speech.AudioProfile
import com.ozvuchka.app.speech.CastMember
import com.ozvuchka.app.speech.DialogueVoices
import com.ozvuchka.app.speech.EmotionLevel
import com.ozvuchka.app.speech.ModelInstallState
import com.ozvuchka.app.speech.RoleVoice
import com.ozvuchka.app.speech.RuVoiceInstallState
import com.ozvuchka.app.speech.RuVoiceUpdateState
import com.ozvuchka.app.speech.SpeechModel
import com.ozvuchka.app.speech.SpeechRole
import com.ozvuchka.app.speech.SpeechTone
import com.ozvuchka.app.speech.SystemEngineInfo
import com.ozvuchka.app.speech.SystemVoiceInfo
import com.ozvuchka.app.speech.VoiceCatalog
import com.ozvuchka.app.speech.VoiceChoice

/** The small, storage-independent model shown in the library. */
data class LibraryBookUi(
    val id: String,
    val title: String,
    val author: String = "Неизвестный автор",
    val format: String = "EPUB",
    val progress: Float = 0f,
    val chapterTitle: String = "",
    val lastOpenedAt: Long = 0L,
    val shelf: String = "",
    val addedAt: Long = 0L,
    val isWebBook: Boolean = false,
)

enum class ReadingMode(val label: String) {
    PAGINATED("Страницы"),
    SCROLL("Лента"),
}

enum class ReaderTheme {
    LIGHT,
    SEPIA,
    DARK,

    /** True black for OLED screens: the pixels are off, which saves battery at night. */
    BLACK,
    ;

    val isDark: Boolean get() = this == DARK || this == BLACK
}

enum class ReaderMargin(val horizontalDp: Int, val label: String) {
    NARROW(16, "Узкие"),
    NORMAL(26, "Обычные"),
    WIDE(40, "Широкие"),
}

/** Reading typefaces: Literata and PT Serif ship with the app, the other two are the phone's own. */
enum class ReaderFont(val label: String) {
    LITERATA("Literata"),
    PT_SERIF("PT Serif"),
    SERIF("С засечками"),
    SANS("Без засечек"),
}

data class ReaderTypography(
    val fontSizeSp: Float = 19f,
    val font: ReaderFont = ReaderFont.LITERATA,
    val lineSpacing: Float = 1.55f,
    val justify: Boolean = true,
    val paragraphIndent: Boolean = true,
    val margin: ReaderMargin = ReaderMargin.NORMAL,
    val codeFormat: Boolean = false,
    val codeLineNumbers: Boolean = true,
)

/** What the reader needs to know about narration of the book on screen. */
data class ReaderNarrationUi(
    val active: Boolean = false,
    val playing: Boolean = false,
    val preparing: Boolean = false,
    /** Paragraph of the visible chapter being spoken; -1 for the chapter title, null elsewhere. */
    val paragraphIndex: Int? = null,
    val textOffset: Int = 0,
    val textLength: Int = 0,
    /** The word being spoken, for voices that report words; -1 when unknown or turned off. */
    val wordOffset: Int = -1,
    val wordLength: Int = 0,
    val speed: Float = 1f,
    val sleepEndsAt: Long? = null,
    val sleepAtChapterEnd: Boolean = false,
    val voiceReady: Boolean = false,
    val voiceLabel: String = "",
    val speakerName: String? = null,
    val tone: SpeechTone = SpeechTone.NEUTRAL,
    val segmentText: String? = null,
)

/** A chapter next to the open one, shown at the edge of the pages so a swipe turns into it. */
data class ChapterContent(
    val index: Int,
    val title: String,
    val paragraphs: List<String>,
    val styles: Map<Int, ParagraphStyle> = emptyMap(),
    val language: String = "ru",
)

/**
 * The state of loading the next web chapter at the end of a web book: the «Загрузить» button,
 * a load in progress with the site's name, a typed failure with a retry, or nothing to load.
 */
sealed interface WebChapterLoadUi {
    /** Mid-book, or the site offers no next link: no chapters left to load. */
    data object None : WebChapterLoadUi
    /** A next link is known and the button may load it. */
    data object Ready : WebChapterLoadUi
    data class Loading(val site: String) : WebChapterLoadUi
    data class Failed(val error: ImportError) : WebChapterLoadUi
}

/** All reader settings are supplied by the caller so they can be persisted between launches. */
data class ReaderUiState(
    val bookId: String,
    val title: String,
    val author: String = "",
    val chapterTitle: String,
    val chapterIndex: Int,
    val chapterCount: Int,
    val chapterTitles: List<String> = emptyList(),
    val paragraphs: List<String>,
    /** Headings, notes, captions, pictures and tables of the chapter, by paragraph. */
    val styles: Map<Int, ParagraphStyle> = emptyMap(),
    val previousChapter: ChapterContent? = null,
    val nextChapter: ChapterContent? = null,
    val language: String = "ru",
    val overallProgress: Float = 0f,
    val chapterProgress: Float = 0f,
    val typography: ReaderTypography = ReaderTypography(),
    val theme: ReaderTheme = ReaderTheme.SEPIA,
    val narration: ReaderNarrationUi = ReaderNarrationUi(),
    /** The next web chapter load: a button, a progress, a typed failure, or no more chapters. */
    val webChapterLoad: WebChapterLoadUi = WebChapterLoadUi.None,
    val volumeKeysTurnPages: Boolean = true,
    val keepScreenOn: Boolean = true,
    val highlightWords: Boolean = true,
    /** Bookmarks and highlights of the whole book. */
    val annotations: List<Annotation> = emptyList(),
    /** A request to show a place in this chapter: a bookmark, a quote or a search hit. */
    val jump: ReaderJump? = null,
    /** How many pronunciations the reader saved (for this book and for all books). */
    val pronunciationCount: Int = 0,
    /** Chapters come from a website, one by one. */
    val isWebBook: Boolean = false,
    val autoLoadWebChapters: Boolean = true,
    /**
     * The reader's own brightness: 0..1 sets the screen, below 0 dims further with a veil (night
     * reading); null follows the system.
     */
    val brightness: Float? = null,
    /** The system brightness as a starting point for the swipe. */
    val systemBrightness: Float = 0.5f,
    /** Warm light over the page, from 0 (off) to 1. */
    val warmLight: Float = 0f,
    /** The book's characters and the voices of their lines; null until the book has been read through for names. */
    val characters: List<CastMember>? = null,
    /** Characters' lines are voiced by gender in the book's language, so the characters' genders matter. */
    val voicesByGender: Boolean = false,
    /** Each recurring character automatically receives a distinct voice from the narrator's engine. */
    val voicesAutoCast: Boolean = false,
    /** Voices available in the current narrator's engine for manual per-character assignment. */
    val availableRoleVoices: List<RoleVoice> = emptyList(),
    /** Paginated book view or continuous vertical scroll feed. */
    val readingMode: ReadingMode = ReadingMode.PAGINATED,
    /** Next chapter URL for web books, used by the in-app browser fallback on failed loads. */
    val webNextUrl: String? = null,
)

/** Shows [paragraph] at [offset]; [mark] briefly highlights a search hit. A new [id] repeats a jump. */
data class ReaderJump(val id: Long, val chapter: Int, val paragraph: Int, val offset: Int, val mark: IntRange? = null)

/** A saved pronunciation as listed in the reader: «замок» → «за́мок», for this book or every book. */
data class PronunciationUi(val word: String, val spoken: String, val everyBook: Boolean)

interface ReaderActions {
    /** Reader audio mode can let the screen sleep while narration continues. */
    fun audioModeChanged(active: Boolean) = Unit
    fun back()

    /** Opens chapter [index] at [progress] of it: 0 is its start, 1 its last page. */
    fun changeChapter(index: Int, progress: Float = 0f)
    /** Progress across the whole book, from 0f to 1f. */
    fun readingProgressChanged(overall: Float)
    fun chromeVisibilityChanged(visible: Boolean)
    fun playPause()
    fun readFrom(paragraph: Int, offset: Int)
    fun nextSentence()
    fun previousSentence()
    fun stopNarration()
    fun setSpeed(speed: Float)
    fun setSleepTimer(minutes: Int)
    fun openVoices()
    fun typographyChanged(typography: ReaderTypography)
    fun themeChanged(theme: ReaderTheme)
    fun volumeKeysChanged(enabled: Boolean)
    fun keepScreenOnChanged(enabled: Boolean)
    fun highlightWordsChanged(enabled: Boolean)
    fun autoLoadWebChaptersChanged(enabled: Boolean)
    /** [final] is false while the finger still moves; only the final value is saved. */
    fun brightnessChanged(level: Float?, final: Boolean)
    fun warmLightChanged(level: Float)
    fun export(format: String)
    fun importNextChapter()

    // Pronunciation fixes.
    fun pronunciationOf(word: String): PronunciationUi?
    fun pronunciations(): List<PronunciationUi>
    fun savePronunciation(word: String, spoken: String, everyBook: Boolean)
    fun removePronunciation(word: String)
    fun previewPronunciation(word: String, spoken: String, sentence: String, language: String)

    // Characters' voices.
    /** Finds the book's characters, if that has not been done yet. */
    fun loadCharacters()
    /** Voices [name]'s lines as a man or a woman; null follows the text again. */
    fun setCharacterGender(name: String, gender: SpeechRole?)

    // Bookmarks, highlights and notes.
    fun addAnnotation(annotation: Annotation)
    fun updateAnnotation(annotation: Annotation)
    fun removeAnnotation(id: String)
    fun jumpTo(chapter: Int, paragraph: Int, offset: Int, mark: IntRange? = null)
    suspend fun search(query: String): List<SearchHit>

    // Text actions.
    fun translate(text: String)
    fun copyText(text: String)
    fun shareQuote(text: String)

    // Extended v0.3 actions (default no-ops keep legacy test fakes compatible).
    fun seekBy(seconds: Float) = Unit
    fun readingModeChanged(mode: ReadingMode) = Unit
    fun setCharacterVoice(name: String, voice: VoiceChoice?) = Unit
    fun previewVoice(language: String, voice: VoiceChoice) = Unit
    fun openBrowserForNextChapter(url: String) = Unit
}

/** Remaining source characters from each paragraph, computed once per chapter snapshot. */
internal fun remainingCharacterSuffixes(paragraphs: List<String>): IntArray {
    val suffixes = IntArray(paragraphs.size + 1)
    for (index in paragraphs.indices.reversed()) suffixes[index] = suffixes[index + 1] + paragraphs[index].length
    return suffixes
}

/** Voice settings for both languages, downloads and installed system engines. */
data class VoiceSettingsUi(
    val russianVoice: VoiceChoice,
    val englishVoice: VoiceChoice,
    /** What the reader shows as the current voice: «RuVoice · Xenia», «Supertonic · Женский 1». */
    val russianVoiceLabel: String = "",
    val englishVoiceLabel: String = "",
    val speed: Float,
    val pauseScale: Float,
    val supertonicSteps: Int,
    val preferFullModels: Boolean,
    val installedModels: Set<SpeechModel> = emptySet(),
    /** Installed models that can gain a faster start from a small download (an old Vosk install). */
    val upgradeableModels: Set<SpeechModel> = emptySet(),
    val installStates: Map<SpeechModel, ModelInstallState> = emptyMap(),
    /** Android TTS engines installed on the phone. */
    val systemEngines: List<SystemEngineInfo> = emptyList(),
    /** Voices of each engine asked so far, by package; an empty list means the engine reported none. */
    val engineVoices: Map<String, List<SystemVoiceInfo>> = emptyMap(),
    val loadingEngines: Set<String> = emptySet(),
    /** The voice whose sample is playing now. */
    val previewVoice: VoiceChoice? = null,
    val russianDialogue: DialogueVoices = DialogueVoices(),
    val englishDialogue: DialogueVoices = DialogueVoices(),
    /** The sample dialogue is playing. */
    val dialoguePreviewing: Boolean = false,
    /** How strongly characters' lines show their emotions. */
    val emotions: EmotionLevel = EmotionLevel.OFF,
    /** The sample of emotional lines is playing. */
    val emotionsPreviewing: Boolean = false,
    /** Getting RuVoice from inside the app. */
    val ruVoiceSetup: RuVoiceInstallState = RuVoiceInstallState(),
    /** `versionName` of the RuVoice on the phone. */
    val ruVoiceVersion: String? = null,
    /** Whether a newer RuVoice is out. */
    val ruVoiceUpdate: RuVoiceUpdateState = RuVoiceUpdateState(),
    /** EQ audio profile for narration. */
    val audioProfile: AudioProfile = AudioProfile.NEUTRAL,
    /** Encoded [VoiceChoice] strings starred by the reader. */
    val favoriteVoices: Set<String> = emptySet(),
    /** Installed disk size per model in bytes, for storage UI. */
    val modelSizesBytes: Map<SpeechModel, Long> = emptyMap(),
) {
    val ruVoiceInstalled: Boolean get() = systemEngines.any { it.packageName == VoiceCatalog.RUVOICE_PACKAGE }
}

interface VoiceSettingsActions : RuVoiceSetupActions {
    fun selectVoice(language: String, voice: VoiceChoice)
    fun preview(language: String, voice: VoiceChoice)
    fun stopPreview()
    fun download(model: SpeechModel)
    /** Adds what a small extra download brings to an installed model: Vosk's fast graph. */
    fun upgrade(model: SpeechModel)
    fun cancelDownload(model: SpeechModel)
    fun delete(model: SpeechModel)
    fun setSpeed(speed: Float)
    fun setPauseScale(scale: Float)
    fun setSupertonicSteps(steps: Int)
    fun setPreferFullModels(enabled: Boolean)
    fun openSystemTtsSettings()
    /** Opens the engine's own app, where RuVoice keeps its voices, stress dictionaries and packs. */
    fun openEngineApp(enginePackage: String)
    fun loadEngineVoices(enginePackage: String)
    fun refreshSystemVoices()
    fun setDialogue(language: String, dialogue: DialogueVoices)
    fun previewDialogue(language: String)
    fun setEmotions(level: EmotionLevel)
    fun previewEmotions(language: String)
    fun setAudioProfile(profile: AudioProfile) = Unit
    fun toggleFavoriteVoice(voice: VoiceChoice) = Unit
    fun selectNarratorWithDialogue(language: String, voice: VoiceChoice, dialogue: DialogueVoices) {
        selectVoice(language, voice)
        setDialogue(language, dialogue)
    }
}
