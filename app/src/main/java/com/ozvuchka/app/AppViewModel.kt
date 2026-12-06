package com.ozvuchka.app

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ozvuchka.app.conversion.BookExporter
import com.ozvuchka.app.conversion.ExportPicture
import com.ozvuchka.app.data.Annotation
import com.ozvuchka.app.data.AnnotationStore
import com.ozvuchka.app.data.BackupManager
import com.ozvuchka.app.data.Book
import com.ozvuchka.app.data.BookImages
import com.ozvuchka.app.data.BookMeta
import com.ozvuchka.app.data.Chapter
import com.ozvuchka.app.data.Covers
import com.ozvuchka.app.data.LibraryStore
import com.ozvuchka.app.data.SearchHit
import com.ozvuchka.app.data.chapterProgressOf
import com.ozvuchka.app.data.searchBook
import com.ozvuchka.app.data.toMeta
import com.ozvuchka.app.importer.FileBookImporter
import com.ozvuchka.app.importer.FolderImageSink
import com.ozvuchka.app.importer.ImportError
import com.ozvuchka.app.importer.ImportReason
import com.ozvuchka.app.importer.ImportResult
import com.ozvuchka.app.importer.WebBookImporter
import com.ozvuchka.app.importer.WebBookResult
import com.ozvuchka.app.importer.WebChapter
import com.ozvuchka.app.importer.WebChapterImporter
import com.ozvuchka.app.importer.WebImportStage
import com.ozvuchka.app.importer.WebImportUi
import com.ozvuchka.app.importer.imageExtension
import com.ozvuchka.app.importer.siteLabel
import com.ozvuchka.app.importer.toBookChapter
import com.ozvuchka.app.speech.AudioProfile
import com.ozvuchka.app.speech.BookCasts
import com.ozvuchka.app.speech.CastMember
import com.ozvuchka.app.speech.CastStore
import com.ozvuchka.app.speech.DialogueMode
import com.ozvuchka.app.speech.DialogueVoices
import com.ozvuchka.app.speech.EmotionLevel
import com.ozvuchka.app.speech.KokoroRu
import com.ozvuchka.app.speech.ModelInstallState
import com.ozvuchka.app.speech.NarrationController
import com.ozvuchka.app.speech.NarrationPhase
import com.ozvuchka.app.speech.NarrationState
import com.ozvuchka.app.speech.PronunciationDictionary
import com.ozvuchka.app.speech.PronunciationStore
import com.ozvuchka.app.speech.RoleVoice
import com.ozvuchka.app.speech.RuVoiceInstallState
import com.ozvuchka.app.speech.RuVoiceInstaller
import com.ozvuchka.app.speech.SpeechModel
import com.ozvuchka.app.speech.SpeechModels
import com.ozvuchka.app.speech.SpeechRole
import com.ozvuchka.app.speech.SpeechSettings
import com.ozvuchka.app.speech.SynthesisHub
import com.ozvuchka.app.speech.SystemEngineInfo
import com.ozvuchka.app.speech.SystemVoiceInfo
import com.ozvuchka.app.speech.SystemVoices
import com.ozvuchka.app.speech.VoiceCatalog
import com.ozvuchka.app.speech.VoiceChoice
import com.ozvuchka.app.speech.VoiceEngine
import com.ozvuchka.app.speech.dominantLanguage
import com.ozvuchka.app.ui.AppThemeMode
import com.ozvuchka.app.ui.ChapterContent
import com.ozvuchka.app.ui.LibraryBookUi
import com.ozvuchka.app.ui.PronunciationUi
import com.ozvuchka.app.ui.ReaderFont
import com.ozvuchka.app.ui.ReaderJump
import com.ozvuchka.app.ui.ReaderMargin
import com.ozvuchka.app.ui.ReaderNarrationUi
import com.ozvuchka.app.ui.ReaderTheme
import com.ozvuchka.app.ui.ReaderTypography
import com.ozvuchka.app.ui.ReaderUiState
import com.ozvuchka.app.ui.ReadingMode
import com.ozvuchka.app.ui.SettingsUiState
import com.ozvuchka.app.ui.VoiceSettingsUi
import com.ozvuchka.app.ui.WebChapterLoadUi
import com.ozvuchka.app.ui.appUpdateShown
import com.ozvuchka.app.update.AppUpdater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.util.UUID
import kotlin.math.abs

enum class MainDestination(val label: String) {
    LIBRARY("Библиотека"),
    VOICES("Голоса"),
    SETTINGS("Настройки"),
}

/**
 * Process-surviving ViewModel that owns library metadata, open reader state, speech/voice settings,
 * web imports, backup/restore, and update flows so configuration changes (rotation, foldables, dark
 * mode switch) never drop user context or reload the whole library on the UI thread.
 */
class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Context = application.applicationContext
    private val library = LibraryStore(app)
    private val annotationStore = AnnotationStore(app)
    private val preferences = app.getSharedPreferences("reader", Context.MODE_PRIVATE)

    val books = mutableStateListOf<BookMeta>()
    var currentBook by mutableStateOf<Book?>(null)
        private set
    var openInAudioMode by mutableStateOf(false)
        private set
    var selectedTab by mutableStateOf(MainDestination.LIBRARY)

    var importing by mutableStateOf(false)
        private set
    var importProgressText by mutableStateOf("Подготавливаем книгу…")
        private set
    var webImport by mutableStateOf<WebImportUi?>(null)
        private set
    var webChapterLoading by mutableStateOf<String?>(null)
        private set
    var webChapterError by mutableStateOf<Pair<String, ImportError>?>(null)
        private set
    var browserImportUrl by mutableStateOf<String?>(null)
        private set
    /** When non-null, a chapter extracted in the browser appends to this open web book. */
    private var browserTargetBookId: String? = null

    var notice by mutableStateOf<String?>(null)
    var narration by mutableStateOf(NarrationController.state.value)
        private set

    var appTheme by mutableStateOf(AppThemeMode.SYSTEM)
        private set
    var readingMode by mutableStateOf(ReadingMode.PAGINATED)
        private set
    var typography by mutableStateOf(ReaderTypography())
        private set
    var readerTheme by mutableStateOf(ReaderTheme.SEPIA)
        private set
    var volumeKeysTurnPages by mutableStateOf(true)
        private set
    var keepScreenOn by mutableStateOf(true)
        private set
    var highlightWords by mutableStateOf(true)
        private set
    var autoLoadWebChapters by mutableStateOf(true)
        private set
    var readerBrightness by mutableStateOf<Float?>(null)
        private set
    var warmLight by mutableFloatStateOf(0f)
        private set
    private var prefetchingChapterOf: String? = null

    var annotations by mutableStateOf<List<Annotation>>(emptyList())
        private set
    var readerJump by mutableStateOf<ReaderJump?>(null)
        private set
    var pronunciationCount by mutableIntStateOf(0)
        private set
    var castMembers by mutableStateOf<List<CastMember>?>(null)
        private set
    private var castRequest = 0

    var speech by mutableStateOf(SpeechSettings.load(app))
        private set
    var modelStates by mutableStateOf<Map<SpeechModel, ModelInstallState>>(emptyMap())
        private set
    var installedModels by mutableStateOf<Set<SpeechModel>>(emptySet())
        private set
    var upgradeableModels by mutableStateOf<Set<SpeechModel>>(emptySet())
        private set
    var modelSizesBytes by mutableStateOf<Map<SpeechModel, Long>>(emptyMap())
        private set

    var systemEngines by mutableStateOf<List<SystemEngineInfo>>(emptyList())
        private set
    private val installedEngines: Set<String> get() = systemEngines.mapTo(HashSet()) { it.packageName }
    var enginesScanned by mutableStateOf(false)
        private set
    var ruVoiceSetup by mutableStateOf(RuVoiceInstaller.state.value)
        private set
    var ruVoiceUpdate by mutableStateOf(RuVoiceInstaller.update.value)
        private set
    var ruVoiceVersion by mutableStateOf<String?>(null)
        private set
    var ruVoiceOfferDismissed by mutableStateOf(false)
        private set

    var appUpdate by mutableStateOf(AppUpdater.state.value)
        private set
    var appUpdateAsked by mutableStateOf(false)
        private set
    var appUpdateDismissed by mutableLongStateOf(0L)
        private set
    var backupBusy by mutableStateOf(false)
        private set

    var engineVoices by mutableStateOf<Map<String, List<SystemVoiceInfo>>>(emptyMap())
        private set
    var loadingEngines by mutableStateOf<Set<String>>(emptySet())
        private set
    var showVoicesSheet by mutableStateOf(false)
        private set
    var voicesLanguage by mutableStateOf("ru")
        private set
    var previewVoice by mutableStateOf<VoiceChoice?>(null)
        private set
    var previewingEmotions by mutableStateOf(false)
        private set

    val pageTurns = MutableSharedFlow<Int>(extraBufferCapacity = 4)

    init {
        loadPreferences()
        refreshInstalledModels()
        AppUpdater.start(app)?.let { version ->
            notice = "PupsChitalka обновлена: версия от ${AppUpdater.versionDate(version)}"
        }
        appUpdateDismissed = AppUpdater.dismissed(app)

        viewModelScope.launch { NarrationController.state.collect(::onNarrationState) }
        viewModelScope.launch {
            RuVoiceInstaller.state.collect { state ->
                ruVoiceSetup = state
                if (state.stage == RuVoiceInstallState.Stage.DONE) onRuVoiceInstalled(state)
            }
        }
        viewModelScope.launch { RuVoiceInstaller.update.collect { ruVoiceUpdate = it } }
        viewModelScope.launch { AppUpdater.state.collect { appUpdate = it } }
        viewModelScope.launch {
            NarrationController.bookUpdates.collect { id ->
                val fresh = withContext(Dispatchers.IO) { library.get(id) } ?: return@collect
                replaceMeta(fresh.toMeta())
                currentBook?.takeIf { it.id == id }?.let { open ->
                    currentBook = open.copy(chapters = fresh.chapters)
                }
            }
        }
        viewModelScope.launch {
            SpeechModels.states.collect { states ->
                val finished = states.filter { (model, state) ->
                    state.stage == ModelInstallState.Stage.DONE && modelStates[model]?.stage != ModelInstallState.Stage.DONE
                }
                states.values.firstOrNull { state ->
                    state.stage == ModelInstallState.Stage.FAILED && modelStates[state.model]?.stage != ModelInstallState.Stage.FAILED
                }?.let { notice = it.message }
                modelStates = states
                if (finished.isNotEmpty()) {
                    refreshInstalledModels()
                    val upgraded = finished.filterValues { it.upgrade }.keys
                    if (upgraded.isNotEmpty()) {
                        notice = "${SpeechModel.VOSK.title}: запуск ускорен"
                        viewModelScope.launch(Dispatchers.IO) { SynthesisHub.shared(app).releaseIfIdle() }
                    }
                    finished.keys.filterNot { it in upgraded }.forEach(::onModelInstalled)
                }
            }
        }
        reloadLibraryMeta()
    }

    // ---------------------------------------------------------------- library & preferences

    fun reloadLibraryMeta() {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { library.allMeta() }
            books.clear()
            books.addAll(loaded)
        }
    }

    private fun safeFloat(key: String, default: Float): Float =
        runCatching { preferences.getFloat(key, default) }.getOrDefault(default).takeIf { it.isFinite() } ?: default

    private fun safeBool(key: String, default: Boolean): Boolean =
        runCatching { preferences.getBoolean(key, default) }.getOrDefault(default)

    private fun safeString(key: String, default: String? = null): String? =
        runCatching { preferences.getString(key, default) }.getOrDefault(default)

    private fun loadPreferences() {
        appTheme = runCatching {
            AppThemeMode.valueOf(safeString("appTheme", AppThemeMode.SYSTEM.name).orEmpty())
        }.getOrDefault(AppThemeMode.SYSTEM)
        readingMode = runCatching {
            ReadingMode.valueOf(safeString("readingMode", ReadingMode.PAGINATED.name).orEmpty())
        }.getOrDefault(ReadingMode.PAGINATED)
        typography = ReaderTypography(
            fontSizeSp = safeFloat("fontSizeSp", 19f).coerceIn(12f, 40f),
            font = safeString("readerFont")?.let { name -> runCatching { ReaderFont.valueOf(name) }.getOrNull() }
                ?: when {
                    !preferences.contains("useSerif") -> ReaderFont.LITERATA
                    safeBool("useSerif", true) -> ReaderFont.SERIF
                    else -> ReaderFont.SANS
                },
            lineSpacing = safeFloat("lineSpacing", 1.55f).coerceIn(1.1f, 2.4f),
            justify = safeBool("justify", true),
            paragraphIndent = safeBool("paragraphIndent", true),
            margin = runCatching { ReaderMargin.valueOf(safeString("margin") ?: "NORMAL") }
                .getOrDefault(ReaderMargin.NORMAL),
            codeFormat = safeBool("codeFormat", false),
            codeLineNumbers = safeBool("codeLineNumbers", true),
        )
        readerTheme = runCatching {
            ReaderTheme.valueOf(safeString("theme", "SEPIA") ?: "SEPIA")
        }.getOrDefault(ReaderTheme.SEPIA)
        volumeKeysTurnPages = safeBool("volumeKeysTurnPages", true)
        keepScreenOn = safeBool("keepScreenOn", true)
        highlightWords = safeBool("highlightWords", true)
        autoLoadWebChapters = safeBool("autoLoadWebChapters", true)
        readerBrightness = runCatching { preferences.getFloat("readerBrightness", Float.NaN) }
            .getOrDefault(Float.NaN).takeUnless { !it.isFinite() }
        warmLight = safeFloat("warmLight", 0f).coerceIn(0f, 1f)
        ruVoiceOfferDismissed = safeBool("ruVoiceOfferDismissed", false)
    }

    fun setAppThemeMode(mode: AppThemeMode) {
        appTheme = mode
        preferences.edit().putString("appTheme", mode.name).apply()
    }

    fun updateReadingMode(mode: ReadingMode) {
        readingMode = mode
        preferences.edit().putString("readingMode", mode.name).apply()
    }

    fun saveTypography(value: ReaderTypography) {
        typography = value
        preferences.edit()
            .putFloat("fontSizeSp", value.fontSizeSp)
            .putString("readerFont", value.font.name)
            .putFloat("lineSpacing", value.lineSpacing)
            .putBoolean("justify", value.justify)
            .putBoolean("paragraphIndent", value.paragraphIndent)
            .putString("margin", value.margin.name)
            .putBoolean("codeFormat", value.codeFormat)
            .putBoolean("codeLineNumbers", value.codeLineNumbers)
            .apply()
    }

    fun setReaderThemeMode(theme: ReaderTheme) {
        readerTheme = theme
        preferences.edit().putString("theme", theme.name).apply()
    }

    fun setVolumeKeys(enabled: Boolean) {
        volumeKeysTurnPages = enabled
        preferences.edit().putBoolean("volumeKeysTurnPages", enabled).apply()
    }

    fun setKeepScreenOnFlag(enabled: Boolean) {
        keepScreenOn = enabled
        preferences.edit().putBoolean("keepScreenOn", enabled).apply()
    }

    fun setHighlightWordsFlag(enabled: Boolean) {
        highlightWords = enabled
        preferences.edit().putBoolean("highlightWords", enabled).apply()
    }

    fun setAutoLoadWebChaptersFlag(enabled: Boolean) {
        autoLoadWebChapters = enabled
        preferences.edit().putBoolean("autoLoadWebChapters", enabled).apply()
        currentBook?.let(::prefetchWebChapter)
    }

    fun setBrightness(level: Float?, final: Boolean) {
        readerBrightness = level
        if (final) {
            preferences.edit().apply {
                if (level == null) remove("readerBrightness") else putFloat("readerBrightness", level)
            }.apply()
        }
    }

    fun setWarmLightLevel(level: Float) {
        warmLight = level
        preferences.edit().putFloat("warmLight", level).apply()
    }

    fun dismissRuVoiceOffer() {
        ruVoiceOfferDismissed = true
        preferences.edit().putBoolean("ruVoiceOfferDismissed", true).apply()
    }

    fun dismissWebImport() {
        webImport = null
    }

    fun openBrowserImport(url: String, appendToBookId: String? = null) {
        browserTargetBookId = appendToBookId
        browserImportUrl = url
    }

    fun closeBrowserImport() {
        browserImportUrl = null
        browserTargetBookId = null
    }

    // ---------------------------------------------------------------- speech & voices

    fun updateSpeech(change: (SpeechSettings) -> SpeechSettings) {
        val next = change(speech)
        speech = next
        SpeechSettings.save(app, next)
        NarrationController.settingsChanged(app)
    }

    /** Replaces the narrator voice and re-normalizes dialogue voices so no role crosses engines. */
    private fun switchNarratorAuto(language: String, voice: VoiceChoice) {
        updateSpeech { current ->
            val options = roleVoicesFor(voice, language)
            val heard = resolvedNarrator(voice, language)
            if (language == "en") {
                current.copy(
                    englishVoice = voice,
                    englishDialogue = current.englishDialogue.withDistinctVoices(options, heard),
                )
            } else {
                current.copy(
                    russianVoice = voice,
                    russianDialogue = current.russianDialogue.withDistinctVoices(options, heard),
                )
            }
        }
    }

    private fun resolvedNarrator(narrator: VoiceChoice, language: String): VoiceChoice {
        if (narrator.engine != VoiceEngine.SYSTEM || narrator.voiceName.isNotEmpty()) return narrator
        val defaultVoice = engineVoices[narrator.enginePackage].orEmpty()
            .firstOrNull { it.language == language && it.isDefault }
        return defaultVoice?.let { narrator.copy(voiceName = it.name) } ?: narrator
    }

    fun roleVoicesFor(narrator: VoiceChoice, language: String): List<RoleVoice> {
        val sys = engineVoices[narrator.enginePackage].orEmpty()
            .filter { it.language == language && !it.notInstalled }
        return VoiceCatalog.roleVoicesFor(narrator, installedModels, sys)
    }

    fun refreshInstalledModels() {
        viewModelScope.launch {
            val (installed, upgradeable, sizes) = withContext(Dispatchers.IO) {
                val inst = SpeechModel.entries.filter { SpeechModels.isInstalled(app, it) }.toSet()
                val upg = SpeechModel.entries.filter { SpeechModels.isUpgradeable(app, it) }.toSet()
                val sz = inst.associateWith { SpeechModels.installedSizeBytes(app, it) }
                Triple(inst, upg, sz)
            }
            installedModels = installed
            upgradeableModels = upgradeable
            modelSizesBytes = sizes
        }
    }

    fun refreshEngines() {
        viewModelScope.launch {
            val (engines, version) = withContext(Dispatchers.IO) {
                SystemVoices.engines(app) to RuVoiceInstaller.installedVersion(app)
            }
            val found = engines.mapTo(HashSet()) { it.packageName }
            val ruVoiceAppeared = VoiceCatalog.RUVOICE_PACKAGE in found && VoiceCatalog.RUVOICE_PACKAGE !in installedEngines
            systemEngines = engines
            ruVoiceVersion = version
            enginesScanned = true
            engineVoices = engineVoices.filterKeys { it in found }
            if (ruVoiceAppeared && !preferences.getBoolean("voiceRuChosen", false)) {
                switchNarratorAuto("ru", VoiceChoice(VoiceEngine.SYSTEM, enginePackage = VoiceCatalog.RUVOICE_PACKAGE))
                notice = "Найден RuVoice: русский текст читает Silero v5"
            }
            if (showVoicesSheet || selectedTab == MainDestination.VOICES) loadSelectedEngineVoices(reload = true)
        }
    }

    private fun onRuVoiceInstalled(finished: RuVoiceInstallState) {
        RuVoiceInstaller.acknowledge()
        if (finished.previousVersion != null) {
            refreshEngines()
            notice = "RuVoice обновлён" + (finished.version?.let { " до версии $it" } ?: "")
            return
        }
        preferences.edit().putBoolean("voiceRuChosen", true).apply()
        switchNarratorAuto("ru", VoiceChoice(VoiceEngine.SYSTEM, enginePackage = VoiceCatalog.RUVOICE_PACKAGE))
        refreshEngines()
        notice = "RuVoice установлен: русский текст читает Silero v5"
    }

    private fun onModelInstalled(model: SpeechModel) {
        val settings = speech
        when (model) {
            SpeechModel.KOKORO, SpeechModel.KOKORO_FULL -> if (settings.englishVoice.engine == VoiceEngine.SUPERTONIC) {
                switchNarratorAuto("en", VoiceChoice(VoiceEngine.KOKORO, 3))
            }
            SpeechModel.VOSK -> if (settings.russianVoice.engine != VoiceEngine.SYSTEM || !isUsable(settings.russianVoice)) {
                switchNarratorAuto("ru", VoiceChoice(VoiceEngine.VOSK, 28))
            }
            SpeechModel.KOKORO_RU -> if (settings.russianVoice.engine == VoiceEngine.SUPERTONIC) {
                switchNarratorAuto("ru", VoiceChoice(VoiceEngine.KOKORO_RU, KokoroRu.SVETA))
            }
            else -> Unit
        }
        notice = "${model.title}: голос установлен"
    }

    fun openVoicesSheet(language: String) {
        voicesLanguage = language
        showVoicesSheet = true
        loadSelectedEngineVoices(reload = true)
        RuVoiceInstaller.checkForUpdate(app)
    }

    fun closeVoicesSheet() {
        showVoicesSheet = false
    }

    fun onVoicesTabOpened() {
        loadSelectedEngineVoices(reload = true)
        RuVoiceInstaller.checkForUpdate(app)
    }

    fun loadSelectedEngineVoices(reload: Boolean = false) {
        listOf(speech.russianVoice, speech.englishVoice)
            .filter { it.engine == VoiceEngine.SYSTEM }
            .map { it.enginePackage }
            .plus(VoiceCatalog.RUVOICE_PACKAGE)
            .distinct()
            .forEach { loadEngineVoices(it, reload) }
    }

    fun loadEngineVoices(enginePackage: String, reload: Boolean = false) {
        if (enginePackage in loadingEngines || (!reload && enginePackage in engineVoices)) return
        val engine = systemEngines.firstOrNull { it.packageName == enginePackage } ?: return
        loadingEngines = loadingEngines + enginePackage
        viewModelScope.launch {
            val voices = withContext(Dispatchers.IO) {
                runCatching { SystemVoices.voices(app, engine) }.getOrDefault(emptyList())
            }
            engineVoices = engineVoices + (enginePackage to voices)
            loadingEngines = loadingEngines - enginePackage
        }
    }

    fun consumeOpenInAudioMode() {
        openInAudioMode = false
    }

    fun selectNarratorWithDialogue(language: String, voice: VoiceChoice, dialogue: DialogueVoices) {
        if (language != "en") preferences.edit().putBoolean("voiceRuChosen", true).apply()
        updateSpeech { current ->
            if (language == "en") current.copy(englishVoice = voice, englishDialogue = dialogue)
            else current.copy(russianVoice = voice, russianDialogue = dialogue)
        }
        if (isUsable(voice)) SynthesisHub.shared(app).warmUpAsync(voice, speech)
        if (dialogue.mode != DialogueMode.OFF && castMembers == null) loadCharacters()
    }

    fun selectVoice(language: String, voice: VoiceChoice) {
        if (language != "en") preferences.edit().putBoolean("voiceRuChosen", true).apply()
        updateSpeech { if (language == "en") it.copy(englishVoice = voice) else it.copy(russianVoice = voice) }
        if (isUsable(voice)) SynthesisHub.shared(app).warmUpAsync(voice, speech)
    }

    fun toggleFavoriteVoice(voice: VoiceChoice) {
        val encoded = voice.encode()
        updateSpeech { current ->
            val next = if (encoded in current.favoriteVoices) {
                current.favoriteVoices - encoded
            } else {
                current.favoriteVoices + encoded
            }
            current.copy(favoriteVoices = next)
        }
    }

    fun setAudioProfile(profile: AudioProfile) = updateSpeech { it.copy(audioProfile = profile) }

    fun previewVoice(language: String, voice: VoiceChoice) {
        previewVoice = voice
        val sample = if (language == "en") {
            "The old house stood at the end of the lane, and every window was dark. Are you coming back? she whispered."
        } else {
            "Он остановился у окна. За стеклом медленно падал снег. — Ты вернёшься? — спросила она почти шёпотом."
        }
        NarrationController.preview(app, voice, language, sample)
    }

    fun stopPreview() {
        if (narration.isPreview && narration.active) NarrationController.stop(app)
        previewVoice = null
    }

    fun deleteModel(model: SpeechModel) {
        if (narration.active) NarrationController.stop(app)
        viewModelScope.launch {
            withContext(Dispatchers.IO) {
                SpeechModels.delete(app, model)
                SynthesisHub.shared(app).releaseIfIdle()
            }
            refreshInstalledModels()
            notice = "${model.title}: модель удалена"
        }
    }

    fun setDialogue(language: String, dialogue: DialogueVoices) {
        updateSpeech { if (language == "en") it.copy(englishDialogue = dialogue) else it.copy(russianDialogue = dialogue) }
        if (dialogue.mode != DialogueMode.OFF && castMembers == null) loadCharacters()
    }

    fun previewDialogue(language: String) {
        previewVoice = null
        previewingEmotions = false
        NarrationController.previewDialogue(app, language)
    }

    fun previewEmotions(language: String) {
        previewVoice = null
        previewingEmotions = true
        NarrationController.previewDialogue(app, language, emotional = true)
    }

    fun checkAppUpdate() {
        appUpdateAsked = true
        AppUpdater.checkForUpdate(app, force = true)
    }

    fun dismissAppUpdate() {
        appUpdateAsked = false
        if (appUpdate.latest > appUpdate.installed) {
            AppUpdater.dismiss(app)
            appUpdateDismissed = appUpdate.latest
        }
    }

    // ---------------------------------------------------------------- UI models

    fun libraryItems(): List<LibraryBookUi> = books.map { meta ->
        LibraryBookUi(
            id = meta.id,
            title = meta.title,
            author = meta.author.ifBlank { "Неизвестный автор" },
            format = meta.format.uppercase(),
            progress = meta.overallProgress,
            chapterTitle = meta.currentChapterTitle,
            lastOpenedAt = meta.lastOpenedAt,
            shelf = meta.shelf,
            addedAt = meta.addedAt,
            isWebBook = meta.isWebBook,
        )
    }

    fun shelves(): List<String> = books.map { it.shelf }.filter { it.isNotBlank() }.distinct().sorted()

    fun voiceSettingsUi(): VoiceSettingsUi = VoiceSettingsUi(
        russianVoice = speech.russianVoice,
        englishVoice = speech.englishVoice,
        speed = speech.speed,
        pauseScale = speech.pauseScale,
        supertonicSteps = speech.supertonicSteps,
        preferFullModels = speech.preferFullModels,
        installedModels = installedModels,
        upgradeableModels = upgradeableModels,
        installStates = modelStates,
        russianVoiceLabel = voiceLabel(speech.russianVoice),
        englishVoiceLabel = voiceLabel(speech.englishVoice),
        systemEngines = systemEngines,
        engineVoices = engineVoices,
        loadingEngines = loadingEngines,
        previewVoice = previewVoice.takeIf { narration.isPreview && narration.active },
        russianDialogue = speech.russianDialogue,
        englishDialogue = speech.englishDialogue,
        dialoguePreviewing = narration.isPreview && narration.active && previewVoice == null && !previewingEmotions,
        emotions = speech.emotions,
        emotionsPreviewing = narration.isPreview && narration.active && previewVoice == null && previewingEmotions,
        ruVoiceSetup = ruVoiceSetup,
        ruVoiceVersion = ruVoiceVersion,
        ruVoiceUpdate = ruVoiceUpdate,
        audioProfile = speech.audioProfile,
        favoriteVoices = speech.favoriteVoices,
        modelSizesBytes = modelSizesBytes,
    )

    fun settingsUi(): SettingsUiState = SettingsUiState(
        appTheme = appTheme,
        installedModels = installedModels,
        modelSizesBytes = modelSizesBytes,
        backupBusy = backupBusy,
        appVersionLabel = appUpdate.installed.takeIf { it > 0 }?.let { "Версия от ${AppUpdater.versionDate(it)}" } ?: "Версия 0.3",
        appUpdate = appUpdate.takeIf { appUpdateShown(it, appUpdateAsked, appUpdateDismissed) },
    )

    fun readerState(book: Book, systemBrightness: Float): ReaderUiState {
        val chapterIndex = book.currentChapter.coerceIn(book.chapters.indices)
        val chapter = book.chapters[chapterIndex]
        val language = dominantLanguage(chapter.paragraphs)
        val sameBook = narration.active && !narration.isPreview && narration.bookId == book.id
        val voice = speech.voiceFor(language)
        val dialogueMode = speech.dialogueFor(language).mode
        return ReaderUiState(
            bookId = book.id,
            title = book.title,
            author = book.author,
            chapterTitle = chapter.title,
            chapterIndex = chapterIndex,
            chapterCount = book.chapters.size,
            chapterTitles = book.chapters.map { it.title },
            paragraphs = chapter.paragraphs,
            styles = chapter.styles,
            previousChapter = book.chapters.getOrNull(chapterIndex - 1)?.let { neighbour(chapterIndex - 1, it) },
            nextChapter = book.chapters.getOrNull(chapterIndex + 1)?.let { neighbour(chapterIndex + 1, it) },
            language = language,
            overallProgress = book.overallProgress,
            chapterProgress = book.chapterProgress,
            typography = typography,
            theme = readerTheme,
            narration = ReaderNarrationUi(
                active = sameBook,
                playing = sameBook && narration.isPlaying,
                preparing = sameBook && narration.phase == NarrationPhase.PREPARING,
                paragraphIndex = if (sameBook && narration.chapterIndex == chapterIndex) narration.paragraphIndex else null,
                textOffset = narration.textOffset,
                textLength = narration.textLength,
                wordOffset = if (highlightWords) narration.wordOffset else -1,
                wordLength = narration.wordLength,
                speed = speech.speed,
                sleepEndsAt = narration.sleepEndsAt.takeIf { sameBook },
                sleepAtChapterEnd = sameBook && narration.sleepAtChapterEnd,
                voiceReady = isUsable(voice) || isUsable(VoiceChoice(VoiceEngine.SUPERTONIC)),
                voiceLabel = voiceLabel(voice),
                speakerName = narration.speakerName.takeIf { sameBook },
                tone = if (sameBook) narration.tone else com.ozvuchka.app.speech.SpeechTone.NEUTRAL,
                segmentText = narration.segmentText.takeIf { sameBook },
            ),
            webChapterLoad = webChapterLoadUi(book, chapterIndex, chapter),
            volumeKeysTurnPages = volumeKeysTurnPages,
            keepScreenOn = keepScreenOn,
            highlightWords = highlightWords,
            annotations = annotations,
            jump = readerJump,
            pronunciationCount = pronunciationCount,
            isWebBook = book.chapters.any { it.sourceUrl != null },
            autoLoadWebChapters = autoLoadWebChapters,
            brightness = readerBrightness,
            systemBrightness = systemBrightness,
            warmLight = warmLight,
            characters = castMembers,
            voicesByGender = dialogueMode == DialogueMode.BY_GENDER,
            voicesAutoCast = dialogueMode == DialogueMode.AUTO_CAST,
            availableRoleVoices = roleVoicesFor(voice, language),
            readingMode = readingMode,
            webNextUrl = chapter.nextUrl,
        )
    }

    private fun neighbour(index: Int, chapter: Chapter) =
        ChapterContent(index, chapter.title, chapter.paragraphs, chapter.styles, dominantLanguage(chapter.paragraphs))

    private fun webChapterLoadUi(book: Book, chapterIndex: Int, chapter: Chapter): WebChapterLoadUi {
        if (chapterIndex != book.chapters.lastIndex) return WebChapterLoadUi.None
        val error = webChapterError
        val loadingSite = if (webChapterLoading == book.id) siteLabel(chapter.nextUrl.orEmpty()).orEmpty() else null
        return when {
            loadingSite != null -> WebChapterLoadUi.Loading(loadingSite)
            error != null && error.first == book.id && chapter.nextUrl != null -> WebChapterLoadUi.Failed(error.second)
            chapter.nextUrl != null -> WebChapterLoadUi.Ready
            else -> WebChapterLoadUi.None
        }
    }

    fun isUsable(voice: VoiceChoice): Boolean = when (voice.engine) {
        VoiceEngine.SUPERTONIC -> SpeechModel.SUPERTONIC in installedModels || SpeechModel.SUPERTONIC_FULL in installedModels
        VoiceEngine.KOKORO -> SpeechModel.KOKORO in installedModels || SpeechModel.KOKORO_FULL in installedModels
        VoiceEngine.KOKORO_RU -> KokoroRu.checkpointFor(voice.speaker) in installedModels
        VoiceEngine.VOSK -> SpeechModel.VOSK in installedModels
        VoiceEngine.SYSTEM -> voice.enginePackage in installedEngines
    }

    fun voiceLabel(voice: VoiceChoice): String = VoiceCatalog.presetTitle(voice) ?: run {
        val engine = systemEngines.firstOrNull { it.packageName == voice.enginePackage }
        val known = engineVoices[voice.enginePackage]?.firstOrNull { it.name == voice.voiceName }
        val name = when {
            voice.voiceName.isBlank() -> "голос по умолчанию"
            known != null -> SystemVoices.describe(known)
            voice.enginePackage == VoiceCatalog.RUVOICE_PACKAGE -> voice.voiceName.substringBefore('-').replaceFirstChar { it.uppercase() }
            else -> voice.voiceName
        }
        "${SystemVoices.engineTitle(voice.enginePackage, engine?.label)} · $name"
    }

    // ---------------------------------------------------------------- narration tracking

    private fun onNarrationState(state: NarrationState) {
        val previous = narration
        narration = state
        if (!state.active) {
            previewVoice = null
            previewingEmotions = false
        }
        if (state.message != null && state.messageId != previous.messageId) notice = state.message
        val visible = currentBook ?: return
        if (state.isPreview || state.bookId != visible.id || state.chapterIndex == null) return
        if (!state.active) {
            if (previous.active && previous.bookId == visible.id) {
                viewModelScope.launch {
                    val saved = withContext(Dispatchers.IO) { library.get(visible.id) } ?: return@launch
                    if (currentBook?.id == saved.id) {
                        val refreshed = currentBook?.copy(currentChapter = saved.currentChapter, chapterProgress = saved.chapterProgress)
                        currentBook = refreshed
                        refreshed?.let { replaceMeta(it.toMeta()) }
                    }
                }
            }
            return
        }
        val chapter = visible.chapters.getOrNull(state.chapterIndex) ?: return
        val paragraph = state.paragraphIndex ?: return
        val progress = if (paragraph < 0) 0f else chapterProgressOf(chapter.paragraphs, paragraph, state.textOffset)
        if (state.chapterIndex != visible.currentChapter || abs(progress - visible.chapterProgress) > 0.0001f) {
            val updated = visible.copy(currentChapter = state.chapterIndex, chapterProgress = progress)
            currentBook = updated
            replaceMeta(updated.toMeta())
        }
    }

    // ---------------------------------------------------------------- open / close / read

    fun openBook(id: String, audioMode: Boolean = false) {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { library.get(id) }
            if (loaded == null) {
                notice = "Книга не найдена"
                return@launch
            }
            openLoadedBook(loaded, audioMode)
        }
    }

    private fun openLoadedBook(book: Book, audioMode: Boolean = false) {
        val opened = book.copy(lastOpenedAt = System.currentTimeMillis())
        openInAudioMode = audioMode
        currentBook = opened
        replaceMeta(opened.toMeta())
        library.updatePosition(opened.id, opened.currentChapter, opened.chapterProgress, opened.lastOpenedAt)
        warmUpVoice(opened)
        prefetchWebChapter(opened)
        annotations = emptyList()
        readerJump = null
        castMembers = null
        refreshPronunciationCount()
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { runCatching { annotationStore.list(opened.id) }.getOrDefault(emptyList()) }
            if (currentBook?.id == opened.id) annotations = loaded
        }
        if (speech.splitsDialogue) loadCharacters()
    }

    fun listenFromLibrary(id: String) {
        if (narration.active && narration.bookId == id && !narration.isPreview) {
            NarrationController.toggle(app)
            return
        }
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) { library.get(id) } ?: return@launch
            openLoadedBook(loaded, audioMode = false)
            val (paragraph, offset) = loaded.position()
            startNarration(loaded, loaded.currentChapter, paragraph, offset)
        }
    }

    fun closeReader() {
        currentBook?.let { book ->
            saveReadingPosition(book)
            val index = books.indexOfFirst { it.id == book.id }
            val meta = book.toMeta()
            if (index >= 0) {
                books.removeAt(index)
                books.add(0, meta)
            }
        }
        currentBook = null
        openInAudioMode = false
    }

    fun saveOpenBookPosition() {
        currentBook?.let(::saveReadingPosition)
    }

    private fun saveReadingPosition(book: Book) {
        library.updatePosition(book.id, book.currentChapter, book.chapterProgress)
    }

    fun changeChapter(index: Int, progress: Float = 0f) {
        val book = currentBook ?: return
        if (index !in book.chapters.indices) return
        val within = progress.coerceIn(0f, 1f)
        val updated = book.copy(currentChapter = index, chapterProgress = within)
        currentBook = updated
        replaceMeta(updated.toMeta())
        library.updatePosition(book.id, index, within)
        prefetchWebChapter(updated)
        if (narration.active && narration.bookId == book.id && !narration.isPreview) {
            val (paragraph, offset) = if (within > 0f) updated.position() else 0 to 0
            NarrationController.playBook(app, updated, index, paragraph, offset)
        }
    }

    fun updateReadingProgress(overall: Float) {
        val book = currentBook ?: return
        if (narration.active && narration.bookId == book.id && narration.chapterIndex == book.currentChapter) return
        val within = (overall * book.chapters.size - book.currentChapter).coerceIn(0f, 1f)
        if (abs(within - book.chapterProgress) < 0.0001f) return
        val updated = book.copy(chapterProgress = within)
        currentBook = updated
        replaceMeta(updated.toMeta())
        library.updatePosition(book.id, book.currentChapter, within)
    }

    fun playPauseCurrentBook() {
        val book = currentBook ?: return
        if (narration.active && !narration.isPreview && narration.bookId == book.id) {
            NarrationController.toggle(app)
            return
        }
        val (paragraph, offset) = book.position()
        startNarration(book, book.currentChapter, paragraph, offset)
    }

    fun readFromCurrentBook(paragraph: Int, offset: Int) {
        val book = currentBook ?: return
        startNarration(book, book.currentChapter, paragraph, offset)
    }

    private fun startNarration(book: Book, chapter: Int, paragraph: Int, offset: Int) {
        val language = dominantLanguage(book.chapters.getOrNull(chapter)?.paragraphs.orEmpty())
        if (!isUsable(speech.voiceFor(language)) && !isUsable(VoiceChoice(VoiceEngine.SUPERTONIC))) {
            notice = "Сначала выберите и скачайте голос"
            openVoicesSheet(language)
            return
        }
        NarrationController.playBook(app, book, chapter, paragraph, offset)
    }

    private fun warmUpVoice(book: Book) {
        val language = dominantLanguage(book.chapters.getOrNull(book.currentChapter)?.paragraphs.orEmpty())
        val voice = speech.voiceFor(language)
        if (isUsable(voice)) SynthesisHub.shared(app).warmUpAsync(voice, speech)
    }

    // ---------------------------------------------------------------- characters & pronunciations & annotations

    fun loadCharacters() {
        val book = currentBook ?: return
        val request = ++castRequest
        viewModelScope.launch {
            val members = withContext(Dispatchers.Default) { BookCasts.forBook(app, book).members() }
            if (request == castRequest && currentBook?.id == book.id) castMembers = members
        }
    }

    fun setCharacterGender(name: String, gender: SpeechRole?) {
        val book = currentBook ?: return
        CastStore.choose(app, book.id, name, gender)
        loadCharacters()
        NarrationController.settingsChanged(app)
        notice = when (gender) {
            SpeechRole.MALE -> "$name: реплики читает мужской голос"
            SpeechRole.FEMALE -> "$name: реплики читает женский голос"
            else -> "$name: голос снова подсказывает текст"
        }
    }

    fun setCharacterVoice(name: String, voice: VoiceChoice?) {
        val book = currentBook ?: return
        CastStore.chooseVoice(app, book.id, name, voice)
        loadCharacters()
        NarrationController.settingsChanged(app)
        notice = if (voice == null) {
            "$name: голос подбирается автоматически"
        } else {
            "$name: закреплён голос ${voiceLabel(voice)}"
        }
    }

    fun pronunciationOf(word: String): PronunciationUi? =
        PronunciationStore.find(app, currentBook?.id, word)?.let { (spoken, ownBook) ->
            PronunciationUi(word, spoken, everyBook = !ownBook)
        }

    fun pronunciations(): List<PronunciationUi> {
        val id = currentBook?.id
        val own = if (id == null) emptyList() else {
            PronunciationStore.entries(app, id).map { PronunciationUi(it.key, it.value, everyBook = false) }
        }
        val shared = PronunciationStore.entries(app, null).map { PronunciationUi(it.key, it.value, everyBook = true) }
        return (own + shared).sortedBy { it.word }
    }

    fun savePronunciation(word: String, spoken: String, everyBook: Boolean) {
        PronunciationStore.put(app, currentBook?.id, word, spoken, everyBook)
        refreshPronunciationCount()
        NarrationController.settingsChanged(app)
        notice = "«$word» будет звучать как «${PronunciationDictionary.display(spoken)}»"
    }

    fun removePronunciation(word: String) {
        PronunciationStore.remove(app, currentBook?.id, word)
        refreshPronunciationCount()
        NarrationController.settingsChanged(app)
    }

    fun previewPronunciation(word: String, spoken: String, sentence: String, language: String) {
        val voice = speech.voiceFor(language)
        previewVoice = voice
        NarrationController.preview(app, voice, language, sentence, PronunciationDictionary(mapOf(word to spoken)))
    }

    private fun refreshPronunciationCount() {
        val id = currentBook?.id
        pronunciationCount = PronunciationStore.entries(app, null).size + (id?.let { PronunciationStore.entries(app, it).size } ?: 0)
    }

    fun changeAnnotations(change: (List<Annotation>) -> List<Annotation>) {
        val book = currentBook ?: return
        val updated = change(annotations)
        annotations = updated
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { annotationStore.save(book.id, updated) }
                .onFailure { withContext(Dispatchers.Main) { notice = "Не удалось сохранить закладки: ${it.message}" } }
        }
    }

    fun jumpTo(chapter: Int, paragraph: Int, offset: Int, mark: IntRange? = null) {
        val book = currentBook ?: return
        val paragraphs = book.chapters.getOrNull(chapter)?.paragraphs ?: return
        val progress = if (paragraph < 0) 0f else chapterProgressOf(paragraphs, paragraph, offset)
        val updated = book.copy(currentChapter = chapter, chapterProgress = progress)
        currentBook = updated
        replaceMeta(updated.toMeta())
        library.updatePosition(book.id, chapter, progress)
        readerJump = ReaderJump(System.nanoTime(), chapter, paragraph, offset, mark)
    }

    suspend fun searchCurrentBook(query: String): List<SearchHit> {
        val book = currentBook ?: return emptyList()
        return withContext(Dispatchers.Default) { searchBook(book.chapters, query) }
    }

    // ---------------------------------------------------------------- library mutations, imports, backup

    fun editBookMetadata(id: String, title: String, author: String, shelf: String) {
        viewModelScope.launch {
            val updated = withContext(Dispatchers.IO) { library.updateMetadata(id, title, author, shelf) }
            if (updated == null) {
                notice = "Не удалось обновить данные книги"
                return@launch
            }
            replaceMeta(updated.toMeta())
            if (currentBook?.id == id) {
                currentBook = currentBook?.copy(title = updated.title, author = updated.author, shelf = updated.shelf)
            }
            notice = "Изменения сохранены"
        }
    }

    fun deleteBook(id: String) {
        if (narration.bookId == id && narration.active) NarrationController.stop(app)
        viewModelScope.launch {
            try {
                val removed = withContext(Dispatchers.IO) {
                    runCatching { annotationStore.delete(id) }
                    runCatching { Covers.delete(app, id) }
                    runCatching { BookImages.delete(app, id) }
                    PronunciationStore.clearBook(app, id)
                    CastStore.clearBook(app, id)
                    BookCasts.forget(id)
                    library.delete(id)
                }
                if (removed) {
                    books.removeAll { it.id == id }
                    if (currentBook?.id == id) currentBook = null
                    notice = "Книга удалена из библиотеки"
                } else {
                    notice = "Книга уже удалена"
                }
            } catch (error: Exception) {
                notice = "Не удалось удалить книгу: ${error.message ?: "ошибка записи"}"
            }
        }
    }

    fun importFile(uri: Uri) {
        if (importing) return
        importing = true
        importProgressText = "Читаем файл…"
        viewModelScope.launch {
            try {
                val book = FileBookImporter.importBook(app, uri) { message ->
                    viewModelScope.launch(Dispatchers.Main) { importProgressText = message }
                }.copy(lastOpenedAt = System.currentTimeMillis())
                withContext(Dispatchers.IO) { library.save(book) }
                books.add(0, book.toMeta())
                openLoadedBook(book)
                if (book.warnings.isNotEmpty()) notice = book.warnings.take(2).joinToString(" ")
            } catch (error: Exception) {
                notice = "Не удалось открыть файл: ${error.message ?: "неизвестная ошибка"}"
            } finally {
                importing = false
                importProgressText = "Подготавливаем книгу…"
            }
        }
    }

    fun importUrl(url: String) {
        if (webImport?.isActive == true) return
        val site = siteLabel(url).orEmpty()
        webImport = WebImportUi(WebImportStage.CONNECTING, url, site)
        viewModelScope.launch {
            try {
                val result = WebChapterImporter.importChapter(url) { stage ->
                    webImport = webImport?.copy(stage = stage)
                }
                when (result) {
                    is ImportResult.StructuralEmpty -> {
                        val error = ImportError.of(ImportReason.EMPTY_CONTENT)
                        webImport = WebImportUi(WebImportStage.FAILED, url, site, error = error)
                        notice = error.hint
                    }
                    is ImportResult.Failure -> {
                        webImport = WebImportUi(WebImportStage.FAILED, url, site, error = result.error)
                        notice = "Не удалось добавить главу: ${result.error.hint}"
                    }
                    is ImportResult.Success -> {
                        webImport = webImport?.copy(stage = WebImportStage.SAVING)
                        saveExtractedWebChapter(result.chapter, appendToBookId = null)
                        webImport = webImport?.copy(stage = WebImportStage.DONE)
                    }
                }
            } catch (error: Exception) {
                val crash = ImportError(ImportReason.NETWORK, "Не удалось загрузить главу: ${error.message ?: "неизвестная ошибка"}", retryable = true)
                webImport = WebImportUi(WebImportStage.FAILED, url, site, error = crash)
                notice = crash.hint
            }
        }
    }

    fun importExtractedFromBrowser(chapter: WebChapter) {
        val targetId = browserTargetBookId
        closeBrowserImport()
        viewModelScope.launch {
            try {
                saveExtractedWebChapter(chapter, appendToBookId = targetId)
            } catch (error: Exception) {
                notice = "Не удалось сохранить главу: ${error.message ?: "ошибка записи"}"
            }
        }
    }

    private suspend fun saveExtractedWebChapter(chapter: WebChapter, appendToBookId: String?) {
        if (appendToBookId != null) {
            val appended = withContext(Dispatchers.IO) {
                library.appendChapter(appendToBookId, chapter.toBookChapter())
            }
            if (appended == null) {
                val stillExists = withContext(Dispatchers.IO) { library.get(appendToBookId) != null }
                if (stillExists) notice = "Эта глава уже есть в книге"
                return
            }
            webChapterError = webChapterError?.takeIf { it.first != appended.id }
            if (currentBook?.id == appended.id) {
                val advanced = appended.copy(currentChapter = appended.chapters.lastIndex, chapterProgress = 0f)
                library.updatePosition(advanced.id, advanced.currentChapter, 0f)
                currentBook = advanced
                replaceMeta(advanced.toMeta())
            } else {
                replaceMeta(appended.toMeta())
            }
            notice = "Глава добавлена"
            return
        }
        val existingMeta = books.firstOrNull { it.source == chapter.sourceUrl }
        if (existingMeta != null) {
            openBook(existingMeta.id)
            return
        }
        val titleParts = chapter.title.split(" | ", limit = 2)
        val bookTitle = titleParts.getOrNull(1)?.trim().orEmpty().ifBlank { chapter.title }
        val book = Book(
            title = bookTitle,
            format = "web",
            source = chapter.sourceUrl,
            chapters = listOf(chapter.toBookChapter()),
            lastOpenedAt = System.currentTimeMillis(),
        )
        withContext(Dispatchers.IO) { library.save(book) }
        books.add(0, book.toMeta())
        openLoadedBook(book)
    }

    fun importWebBook(url: String) {
        if (webImport?.isActive == true) return
        val site = siteLabel(url).orEmpty()
        webImport = WebImportUi(WebImportStage.CONNECTING, url, site, wholeBook = true)
        viewModelScope.launch {
            val bookId = UUID.randomUUID().toString()
            val imageFolder = BookImages.directory(app, bookId)
            var imported = false
            try {
                val result = WebBookImporter.importBook(
                    url = url,
                    onStage = { stage -> webImport = webImport?.copy(stage = stage) },
                    images = FolderImageSink(imageFolder),
                    cacheDir = app.cacheDir,
                )
                when (result) {
                    is WebBookResult.Failure -> {
                        webImport = WebImportUi(WebImportStage.FAILED, url, site, error = result.error, wholeBook = true)
                        notice = "Не удалось скачать книгу: ${result.error.hint}"
                    }
                    is WebBookResult.Success -> {
                        webImport = webImport?.copy(stage = WebImportStage.SAVING)
                        val existing = books.firstOrNull {
                            it.source == result.book.source && it.format == result.book.format
                        }
                        if (existing != null) {
                            openBook(existing.id)
                            notice = "Эта книга уже есть в библиотеке"
                            webImport = webImport?.copy(stage = WebImportStage.DONE)
                            return@launch
                        }
                        val book = result.book.copy(id = bookId, lastOpenedAt = System.currentTimeMillis())
                        withContext(Dispatchers.IO) { library.save(book) }
                        result.cover?.let { cover -> runCatching { Covers.save(app, book.id, cover) } }
                        books.add(0, book.toMeta())
                        openLoadedBook(book)
                        imported = true
                        webImport = webImport?.copy(stage = WebImportStage.DONE)
                        if (book.warnings.isNotEmpty()) notice = book.warnings.take(2).joinToString(" ")
                    }
                }
            } catch (error: Exception) {
                val crash = ImportError(
                    ImportReason.NETWORK,
                    "Не удалось скачать книгу: ${error.message ?: "неизвестная ошибка"}",
                    retryable = true,
                )
                webImport = WebImportUi(WebImportStage.FAILED, url, site, error = crash, wholeBook = true)
                notice = crash.hint
            } finally {
                if (!imported) imageFolder.deleteRecursively()
            }
        }
    }

    fun importNextChapter() {
        val book = currentBook ?: return
        val bookId = book.id
        val nextUrl = book.chapters.lastOrNull()?.nextUrl ?: return
        if (webChapterLoading == bookId || prefetchingChapterOf == bookId) return
        webChapterError = webChapterError?.takeIf { it.first != bookId }
        webChapterLoading = bookId
        viewModelScope.launch {
            try {
                when (val result = WebChapterImporter.importNextChapter(nextUrl)) {
                    is ImportResult.StructuralEmpty -> Unit
                    is ImportResult.Failure -> {
                        webChapterError = bookId to result.error
                        notice = "Не удалось загрузить следующую главу: ${result.error.hint}"
                    }
                    is ImportResult.Success -> {
                        val appended = withContext(Dispatchers.IO) {
                            library.appendChapter(bookId, result.chapter.toBookChapter())
                        }
                        if (appended == null) {
                            val stillExists = withContext(Dispatchers.IO) { library.get(bookId) != null }
                            if (stillExists) notice = "Эта глава уже есть в книге"
                        } else if (currentBook?.id == bookId) {
                            val advanced = appended.copy(
                                currentChapter = appended.chapters.lastIndex,
                                chapterProgress = 0f,
                            )
                            library.updatePosition(bookId, advanced.currentChapter, 0f)
                            replaceMeta(advanced.toMeta())
                            currentBook = advanced
                        } else {
                            replaceMeta(appended.toMeta())
                        }
                    }
                }
            } catch (error: Exception) {
                webChapterError = bookId to ImportError(
                    ImportReason.NETWORK,
                    "Не удалось загрузить главу: ${error.message ?: "неизвестная ошибка"}",
                    retryable = true,
                )
            } finally {
                webChapterLoading = null
            }
        }
    }

    private fun prefetchWebChapter(book: Book) {
        if (!autoLoadWebChapters || prefetchingChapterOf == book.id) return
        if (book.currentChapter < book.chapters.lastIndex) return
        val nextUrl = book.chapters.lastOrNull()?.nextUrl ?: return
        if (narration.active && narration.bookId == book.id && !narration.isPreview) return
        prefetchingChapterOf = book.id
        viewModelScope.launch {
            try {
                when (val result = WebChapterImporter.importNextChapter(nextUrl)) {
                    is ImportResult.Success -> {
                        val fetched = result.chapter.toBookChapter()
                        webChapterError = webChapterError?.takeIf { it.first != book.id }
                        val updated = withContext(Dispatchers.IO) { library.appendChapter(book.id, fetched) } ?: return@launch
                        replaceMeta(updated.toMeta())
                        currentBook?.takeIf { it.id == book.id }?.let { open ->
                            currentBook = open.copy(chapters = updated.chapters)
                        }
                    }
                    is ImportResult.StructuralEmpty -> Unit
                    is ImportResult.Failure -> {
                        webChapterError = book.id to result.error
                    }
                }
            } catch (error: Exception) {
                webChapterError = book.id to ImportError(
                    ImportReason.NETWORK,
                    "Не удалось загрузить главу: ${error.message ?: "неизвестная ошибка"}",
                    retryable = true,
                )
            } finally {
                prefetchingChapterOf = null
            }
        }
    }

    fun exportTo(uri: Uri, format: String) {
        val book = currentBook ?: return
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use {
                        BookExporter.write(book, format, it) { name -> exportPicture(book.id, name) }
                    } ?: error("Не удалось создать файл")
                }
                notice = "Книга сохранена в формате ${format.uppercase()}"
            } catch (error: Exception) {
                notice = "Не удалось сохранить книгу: ${error.message ?: "ошибка записи"}"
            }
        }
    }

    private fun exportPicture(bookId: String, name: String): ExportPicture? {
        val bytes = BookImages.bytes(app, bookId, name) ?: return null
        return when (imageExtension(bytes)) {
            "png" -> ExportPicture(bytes, "image/png", "png")
            "jpg" -> ExportPicture(bytes, "image/jpeg", "jpg")
            "gif" -> ExportPicture(bytes, "image/gif", "gif")
            else -> {
                val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
                val flat = Bitmap.createBitmap(decoded.width, decoded.height, Bitmap.Config.ARGB_8888)
                android.graphics.Canvas(flat).apply {
                    drawColor(android.graphics.Color.WHITE)
                    drawBitmap(decoded, 0f, 0f, null)
                }
                decoded.recycle()
                val output = ByteArrayOutputStream()
                flat.compress(Bitmap.CompressFormat.JPEG, 90, output)
                flat.recycle()
                ExportPicture(output.toByteArray(), "image/jpeg", "jpg")
            }
        }
    }

    fun exportBackup(uri: Uri) {
        if (backupBusy) return
        backupBusy = true
        viewModelScope.launch {
            try {
                val summary = withContext(Dispatchers.IO) {
                    app.contentResolver.openOutputStream(uri)?.use { BackupManager.exportBackup(app, it) }
                        ?: error("Не удалось создать файл резервной копии")
                }
                notice = "Копия сохранена: позиций ${summary.positions}, закладок ${summary.annotations}"
            } catch (error: Exception) {
                notice = "Не удалось сохранить копию: ${error.message ?: "ошибка записи"}"
            } finally {
                backupBusy = false
            }
        }
    }

    fun importBackup(uri: Uri) {
        if (backupBusy) return
        backupBusy = true
        viewModelScope.launch {
            try {
                val summary = withContext(Dispatchers.IO) {
                    app.contentResolver.openInputStream(uri)?.use { BackupManager.importBackup(app, it) }
                        ?: error("Не удалось открыть файл резервной копии")
                }
                loadPreferences()
                speech = SpeechSettings.load(app)
                NarrationController.settingsChanged(app)
                reloadLibraryMeta()
                notice = "Восстановлено: позиций ${summary.positions}, закладок ${summary.annotations}"
            } catch (error: Exception) {
                notice = "Не удалось восстановить копию: ${error.message ?: "повреждённый архив"}"
            } finally {
                backupBusy = false
            }
        }
    }

    private fun replaceMeta(meta: BookMeta) {
        val index = books.indexOfFirst { it.id == meta.id }
        if (index >= 0) books[index] = meta
    }
}
