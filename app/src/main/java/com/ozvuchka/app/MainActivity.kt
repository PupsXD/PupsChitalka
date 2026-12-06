package com.ozvuchka.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.ozvuchka.app.data.Annotation
import com.ozvuchka.app.data.SearchHit
import com.ozvuchka.app.importer.retireFinishedWebImport
import com.ozvuchka.app.speech.AudioProfile
import com.ozvuchka.app.speech.DialogueVoices
import com.ozvuchka.app.speech.EmotionLevel
import com.ozvuchka.app.speech.NarrationController
import com.ozvuchka.app.speech.NarrationPhase
import com.ozvuchka.app.speech.RuVoiceInstallState
import com.ozvuchka.app.speech.RuVoiceInstaller
import com.ozvuchka.app.speech.SpeechModel
import com.ozvuchka.app.speech.SpeechModels
import com.ozvuchka.app.speech.SpeechRole
import com.ozvuchka.app.speech.SynthesisHub
import com.ozvuchka.app.speech.VoiceCatalog
import com.ozvuchka.app.speech.VoiceChoice
import com.ozvuchka.app.speech.dominantLanguage
import com.ozvuchka.app.ui.AppThemeMode
import com.ozvuchka.app.ui.AppUpdateActions
import com.ozvuchka.app.ui.LibraryScreen
import com.ozvuchka.app.ui.OzvuchkaTheme
import com.ozvuchka.app.ui.PersistentMiniPlayer
import com.ozvuchka.app.ui.PronunciationUi
import com.ozvuchka.app.ui.ReaderActions
import com.ozvuchka.app.ui.ReaderScreen
import com.ozvuchka.app.ui.ReaderTheme
import com.ozvuchka.app.ui.ReaderTypography
import com.ozvuchka.app.ui.ReadingMode
import com.ozvuchka.app.ui.SettingsActions
import com.ozvuchka.app.ui.SettingsScreen
import com.ozvuchka.app.ui.VoiceSettingsActions
import com.ozvuchka.app.ui.VoiceSettingsSheet
import com.ozvuchka.app.ui.VoiceStudioScreen
import com.ozvuchka.app.ui.WebBrowserImportDialog
import com.ozvuchka.app.ui.appUpdateShown
import com.ozvuchka.app.update.AppUpdater
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private lateinit var vm: AppViewModel

    /** Last chrome state the reader asked for; re-applied on resume, when some launchers restore the bars. */
    private var readerChromeShown = true

    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFile(uri)
    }
    private val createEpub = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/epub+zip")
    ) { uri -> if (uri != null) vm.exportTo(uri, "epub") }
    private val createFb2 = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/x-fictionbook+xml")
    ) { uri -> if (uri != null) vm.exportTo(uri, "fb2") }
    private val createBackup = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip")
    ) { uri -> if (uri != null) vm.exportBackup(uri) }
    private val openBackup = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) vm.importBackup(uri) }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        vm = ViewModelProvider(this)[AppViewModel::class.java]

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                AppUpdater.confirmation.collect { pending ->
                    if (pending == null) return@collect
                    val confirm = AppUpdater.takeConfirmation() ?: return@collect
                    runCatching { startActivity(confirm) }
                        .onFailure { vm.notice = "Не удалось открыть установку обновления: ${it.message}" }
                }
            }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                RuVoiceInstaller.confirmation.collect { pending ->
                    if (pending == null) return@collect
                    val confirm = RuVoiceInstaller.takeConfirmation() ?: return@collect
                    runCatching { startActivity(confirm) }
                        .onFailure { vm.notice = "Не удалось открыть установку RuVoice: ${it.message}" }
                }
            }
        }

        setContent {
            val snackbars = remember { SnackbarHostState() }
            val systemDark = isSystemInDarkTheme()
            val book = vm.currentBook
            var readerAudioMode by remember { mutableStateOf(false) }
            val screenReaderActions = remember {
                object : ReaderActions by readerActions {
                    override fun audioModeChanged(active: Boolean) { readerAudioMode = active }
                }
            }
            val shouldKeepScreenOn = book != null && vm.keepScreenOn && !readerAudioMode
            val dark = when {
                book != null -> vm.readerTheme.isDark
                vm.appTheme == AppThemeMode.LIGHT -> false
                vm.appTheme == AppThemeMode.DARK || vm.appTheme == AppThemeMode.BLACK -> true
                else -> systemDark
            }
            val pureBlack = when {
                book != null -> vm.readerTheme == ReaderTheme.BLACK
                else -> vm.appTheme == AppThemeMode.BLACK
            }

            LaunchedEffect(vm.notice) {
                vm.notice?.let { message ->
                    vm.notice = null
                    snackbars.showSnackbar(message)
                }
            }
            LaunchedEffect(vm.webImport?.stage) {
                retireFinishedWebImport({ vm.webImport?.stage }, vm::dismissWebImport, settleMillis = 1_000)
            }

            OzvuchkaTheme(darkTheme = dark, pureBlack = pureBlack) {
                SideEffect {
                    WindowInsetsControllerCompat(window, window.decorView).apply {
                        isAppearanceLightStatusBars = !dark
                        isAppearanceLightNavigationBars = !dark
                        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                        if (book == null) show(WindowInsetsCompat.Type.systemBars())
                    }
                    val brightness = if (book != null) vm.readerBrightness?.coerceIn(0.01f, 1f) else null
                    val wanted = brightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                    if (window.attributes.screenBrightness != wanted) {
                        window.attributes = window.attributes.apply { screenBrightness = wanted }
                    }
                    if (shouldKeepScreenOn) {
                        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    } else {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    }
                }

                Box(Modifier.fillMaxSize()) {
                    if (book == null) {
                        MainShell(
                            vm = vm,
                            voiceActions = voiceActions,
                            settingsActions = settingsActions,
                            appUpdateActions = appUpdateActions,
                            onImportFile = { openDocument.launch(arrayOf("*/*")) },
                        )
                    } else {
                        BackHandler { vm.closeReader() }
                        val openAudio = vm.openInAudioMode
                        LaunchedEffect(openAudio) {
                            if (openAudio) vm.consumeOpenInAudioMode()
                        }
                        ReaderScreen(
                            state = vm.readerState(book, systemBrightness()),
                            actions = screenReaderActions,
                            pageTurns = vm.pageTurns,
                            initialAudioMode = openAudio,
                        )
                    }

                    if (vm.showVoicesSheet) {
                        VoiceSettingsSheet(
                            state = vm.voiceSettingsUi(),
                            initialLanguage = vm.voicesLanguage,
                            actions = voiceActions,
                            onDismiss = vm::closeVoicesSheet,
                        )
                    }

                    vm.browserImportUrl?.let { initialUrl ->
                        WebBrowserImportDialog(
                            initialUrl = initialUrl,
                            onExtracted = vm::importExtractedFromBrowser,
                            onDismiss = vm::closeBrowserImport,
                        )
                    }

                    if (vm.importing) {
                        Surface(
                            modifier = Modifier.align(Alignment.Center),
                            color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(20.dp),
                            shadowElevation = 12.dp,
                        ) {
                            Column(
                                modifier = Modifier.padding(28.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                CircularProgressIndicator()
                                Text(vm.importProgressText, modifier = Modifier.padding(top = 18.dp))
                            }
                        }
                    }

                    SnackbarHost(
                        snackbars,
                        modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding(),
                    )
                }
            }
        }
        if (savedInstanceState == null) {
            receiveIncomingIntent(intent)
        }
    }

    override fun onResume() {
        super.onResume()
        vm.refreshEngines()
        vm.refreshInstalledModels()
        AppUpdater.checkForUpdate(this)
        if (vm.currentBook != null && !readerChromeShown) readerActions.chromeVisibilityChanged(false)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        receiveIncomingIntent(intent)
    }

    override fun onPause() {
        vm.saveOpenBookPosition()
        super.onPause()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_BACKGROUND) SynthesisHub.shared(this).releaseIfIdle()
    }

    /** Volume keys turn pages while reading silently; during narration they keep adjusting volume. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val direction = when (event.keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> 1
            KeyEvent.KEYCODE_VOLUME_UP -> -1
            else -> 0
        }
        val narratingHere = vm.narration.active && vm.narration.bookId == vm.currentBook?.id
        if (direction != 0 && vm.currentBook != null && vm.volumeKeysTurnPages && !narratingHere && !vm.showVoicesSheet) {
            if (event.action == KeyEvent.ACTION_DOWN) vm.pageTurns.tryEmit(direction)
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    // ---------------------------------------------------------------- actions bridges

    private val readerActions = object : ReaderActions {
        override fun back() = vm.closeReader()
        override fun changeChapter(index: Int, progress: Float) = vm.changeChapter(index, progress)
        override fun readingProgressChanged(overall: Float) = vm.updateReadingProgress(overall)

        override fun chromeVisibilityChanged(visible: Boolean) {
            readerChromeShown = visible
            WindowInsetsControllerCompat(window, window.decorView).apply {
                systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                if (visible) show(WindowInsetsCompat.Type.systemBars()) else hide(WindowInsetsCompat.Type.systemBars())
            }
        }

        override fun playPause() = vm.playPauseCurrentBook()
        override fun readFrom(paragraph: Int, offset: Int) = vm.readFromCurrentBook(paragraph, offset)
        override fun nextSentence() = NarrationController.next(this@MainActivity)
        override fun previousSentence() = NarrationController.previous(this@MainActivity)
        override fun seekBy(seconds: Float) = NarrationController.seekBy(this@MainActivity, seconds)
        override fun stopNarration() = NarrationController.stop(this@MainActivity)
        override fun setSpeed(speed: Float) = vm.updateSpeech { it.copy(speed = speed) }
        override fun setSleepTimer(minutes: Int) = NarrationController.setSleepTimer(this@MainActivity, minutes)

        override fun openVoices() {
            val book = vm.currentBook
            val language = book?.chapters?.getOrNull(book.currentChapter)?.paragraphs?.let { dominantLanguage(it) } ?: "ru"
            vm.openVoicesSheet(language)
        }

        override fun typographyChanged(typography: ReaderTypography) = vm.saveTypography(typography)
        override fun themeChanged(theme: ReaderTheme) = vm.setReaderThemeMode(theme)
        override fun readingModeChanged(mode: ReadingMode) = vm.updateReadingMode(mode)
        override fun volumeKeysChanged(enabled: Boolean) = vm.setVolumeKeys(enabled)
        override fun brightnessChanged(level: Float?, final: Boolean) = vm.setBrightness(level, final)
        override fun warmLightChanged(level: Float) = vm.setWarmLightLevel(level)
        override fun autoLoadWebChaptersChanged(enabled: Boolean) = vm.setAutoLoadWebChaptersFlag(enabled)
        override fun highlightWordsChanged(enabled: Boolean) = vm.setHighlightWordsFlag(enabled)
        override fun keepScreenOnChanged(enabled: Boolean) = vm.setKeepScreenOnFlag(enabled)

        override fun export(format: String) = requestExport(format)
        override fun importNextChapter() = vm.importNextChapter()
        override fun openBrowserForNextChapter(url: String) =
            vm.openBrowserImport(url, appendToBookId = vm.currentBook?.id)

        override fun pronunciationOf(word: String): PronunciationUi? = vm.pronunciationOf(word)
        override fun pronunciations(): List<PronunciationUi> = vm.pronunciations()
        override fun savePronunciation(word: String, spoken: String, everyBook: Boolean) =
            vm.savePronunciation(word, spoken, everyBook)
        override fun removePronunciation(word: String) = vm.removePronunciation(word)
        override fun previewPronunciation(word: String, spoken: String, sentence: String, language: String) =
            vm.previewPronunciation(word, spoken, sentence, language)

        override fun loadCharacters() = vm.loadCharacters()
        override fun setCharacterGender(name: String, gender: SpeechRole?) = vm.setCharacterGender(name, gender)
        override fun setCharacterVoice(name: String, voice: VoiceChoice?) = vm.setCharacterVoice(name, voice)
        override fun previewVoice(language: String, voice: VoiceChoice) = vm.previewVoice(language, voice)

        override fun addAnnotation(annotation: Annotation) = vm.changeAnnotations { it + annotation }
        override fun updateAnnotation(annotation: Annotation) =
            vm.changeAnnotations { list -> list.map { if (it.id == annotation.id) annotation else it } }
        override fun removeAnnotation(id: String) = vm.changeAnnotations { list -> list.filterNot { it.id == id } }
        override fun jumpTo(chapter: Int, paragraph: Int, offset: Int, mark: IntRange?) =
            vm.jumpTo(chapter, paragraph, offset, mark)
        override suspend fun search(query: String): List<SearchHit> = vm.searchCurrentBook(query)

        override fun translate(text: String) = translateText(text)

        override fun copyText(text: String) {
            getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Цитата", text))
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) vm.notice = "Скопировано"
        }

        override fun shareQuote(text: String) {
            val book = vm.currentBook
            val signature = listOfNotNull(book?.title, book?.author?.takeIf { it.isNotBlank() }).joinToString(", ")
            val body = "«${text.trim()}»" + if (signature.isNotBlank()) "\n— $signature" else ""
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
            startActivity(Intent.createChooser(send, "Поделиться цитатой"))
        }
    }

    private val voiceActions = object : VoiceSettingsActions {
        override fun selectVoice(language: String, voice: VoiceChoice) = vm.selectVoice(language, voice)
        override fun selectNarratorWithDialogue(language: String, voice: VoiceChoice, dialogue: DialogueVoices) =
            vm.selectNarratorWithDialogue(language, voice, dialogue)
        override fun preview(language: String, voice: VoiceChoice) = vm.previewVoice(language, voice)
        override fun stopPreview() = vm.stopPreview()
        override fun download(model: SpeechModel) = SpeechModels.install(this@MainActivity, model)
        override fun upgrade(model: SpeechModel) = SpeechModels.upgrade(this@MainActivity, model)
        override fun cancelDownload(model: SpeechModel) = SpeechModels.cancel(model)
        override fun delete(model: SpeechModel) = vm.deleteModel(model)
        override fun setSpeed(speed: Float) = vm.updateSpeech { it.copy(speed = speed) }
        override fun setPauseScale(scale: Float) = vm.updateSpeech { it.copy(pauseScale = scale) }
        override fun setSupertonicSteps(steps: Int) = vm.updateSpeech { it.copy(supertonicSteps = steps) }
        override fun setPreferFullModels(enabled: Boolean) = vm.updateSpeech { it.copy(preferFullModels = enabled) }
        override fun openRuVoicePage() = openUrl(VoiceCatalog.RUVOICE_RELEASES)
        override fun installRuVoice() = RuVoiceInstaller.install(this@MainActivity)
        override fun cancelRuVoice() = RuVoiceInstaller.cancel()
        override fun checkRuVoiceUpdate() = RuVoiceInstaller.checkForUpdate(this@MainActivity, force = true)

        override fun openSystemTtsSettings() {
            try {
                startActivity(Intent("com.android.settings.TTS_SETTINGS"))
            } catch (_: ActivityNotFoundException) {
                startActivity(Intent(android.provider.Settings.ACTION_SETTINGS))
            }
        }

        override fun openEngineApp(enginePackage: String) {
            val launch = packageManager.getLaunchIntentForPackage(enginePackage)
            if (launch != null) startActivity(launch) else openSystemTtsSettings()
        }

        override fun loadEngineVoices(enginePackage: String) = vm.loadEngineVoices(enginePackage)
        override fun refreshSystemVoices() {
            vm.loadSelectedEngineVoices(reload = true)
            vm.refreshEngines()
        }

        override fun setDialogue(language: String, dialogue: DialogueVoices) = vm.setDialogue(language, dialogue)
        override fun previewDialogue(language: String) = vm.previewDialogue(language)
        override fun setEmotions(level: EmotionLevel) = vm.updateSpeech { it.copy(emotions = level) }
        override fun previewEmotions(language: String) = vm.previewEmotions(language)
        override fun setAudioProfile(profile: AudioProfile) = vm.setAudioProfile(profile)
        override fun toggleFavoriteVoice(voice: VoiceChoice) = vm.toggleFavoriteVoice(voice)
    }

    private val settingsActions = object : SettingsActions {
        override fun setAppTheme(mode: AppThemeMode) = vm.setAppThemeMode(mode)
        override fun exportBackup() = createBackup.launch("pupschitalka-backup.pupsbackup.zip")
        override fun importBackup() = openBackup.launch(arrayOf("application/zip", "application/octet-stream", "*/*"))
        override fun deleteModel(model: SpeechModel) = vm.deleteModel(model)
        override fun checkAppUpdate() = vm.checkAppUpdate()
    }

    private val appUpdateActions = object : AppUpdateActions {
        override fun installUpdate() = AppUpdater.install(this@MainActivity)
        override fun cancelUpdate() = AppUpdater.cancel()
        override fun checkUpdate() = vm.checkAppUpdate()
        override fun dismissUpdate() = vm.dismissAppUpdate()
        override fun openReleasesPage() = openUrl(AppUpdater.RELEASES_PAGE)
    }

    // ---------------------------------------------------------------- system helpers

    private fun systemBrightness(): Float =
        runCatching { android.provider.Settings.System.getInt(contentResolver, android.provider.Settings.System.SCREEN_BRIGHTNESS) / 255f }
            .getOrDefault(0.5f).coerceIn(0.05f, 1f)

    private fun openUrl(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: ActivityNotFoundException) {
            vm.notice = "Не найден браузер для ссылки $url"
        }
    }

    private fun translateText(text: String) {
        val intent = Intent(Intent.ACTION_PROCESS_TEXT)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true)
        val handlers = packageManager.queryIntentActivities(intent, 0)
        val preferred = listOf("com.google.android.apps.translate", "ru.yandex.translate", "com.deepl.mobiletranslator", "com.microsoft.translator")
        val translator = preferred.firstNotNullOfOrNull { pkg -> handlers.firstOrNull { it.activityInfo.packageName == pkg } }
        try {
            when {
                translator != null -> startActivity(intent.setClassName(translator.activityInfo.packageName, translator.activityInfo.name))
                handlers.isNotEmpty() -> startActivity(Intent.createChooser(intent, "Перевести"))
                else -> openUrl("https://translate.google.com/?sl=auto&tl=ru&text=" + Uri.encode(text))
            }
        } catch (_: ActivityNotFoundException) {
            openUrl("https://translate.google.com/?sl=auto&tl=ru&text=" + Uri.encode(text))
        }
    }

    private fun requestExport(format: String) {
        val book = vm.currentBook ?: return
        val safeTitle = book.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(60).ifBlank { "Книга" }
        when (format) {
            "epub" -> createEpub.launch("$safeTitle.epub")
            "fb2" -> createFb2.launch("$safeTitle.fb2")
        }
    }

    private fun receiveIncomingIntent(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data?.let { uri ->
                if (uri.scheme == "http" || uri.scheme == "https") vm.importUrl(uri.toString())
                else vm.importFile(uri)
            }
            Intent.ACTION_SEND -> {
                @Suppress("DEPRECATION")
                val sharedFile = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (sharedFile != null) {
                    vm.importFile(sharedFile)
                    return
                }
                val shared = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim().orEmpty()
                val url = Regex("https?://\\S+", RegexOption.IGNORE_CASE)
                    .find(shared)?.value?.trimEnd('.', ',', ')', ']') ?: return
                vm.importUrl(url)
            }
        }
    }
}

@Composable
private fun MainShell(
    vm: AppViewModel,
    voiceActions: VoiceSettingsActions,
    settingsActions: SettingsActions,
    appUpdateActions: AppUpdateActions,
    onImportFile: () -> Unit,
) {
    val narration = vm.narration
    val activeMiniPlayer = narration.active && !narration.isPreview && narration.bookId != null
    val context = androidx.compose.ui.platform.LocalContext.current

    val navIcon: (MainDestination) -> androidx.compose.ui.graphics.vector.ImageVector = { dest ->
        when (dest) {
            MainDestination.LIBRARY -> Icons.AutoMirrored.Filled.MenuBook
            MainDestination.VOICES -> Icons.Filled.RecordVoiceOver
            MainDestination.SETTINGS -> Icons.Filled.Tune
        }
    }

    val selectDestination: (MainDestination) -> Unit = { destination ->
        vm.selectedTab = destination
        if (destination == MainDestination.VOICES) vm.onVoicesTabOpened()
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val useRail = maxWidth >= 600.dp

        if (useRail) {
            Row(Modifier.fillMaxSize()) {
                NavigationRail(
                    modifier = Modifier.fillMaxHeight().statusBarsPadding().navigationBarsPadding(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                ) {
                    MainDestination.entries.forEach { dest ->
                        NavigationRailItem(
                            selected = vm.selectedTab == dest,
                            onClick = { selectDestination(dest) },
                            icon = { Icon(navIcon(dest), contentDescription = dest.label) },
                            label = { Text(dest.label) },
                        )
                    }
                }
                Column(Modifier.weight(1f).fillMaxHeight().statusBarsPadding()) {
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        MainTabContent(
                            vm = vm,
                            voiceActions = voiceActions,
                            settingsActions = settingsActions,
                            appUpdateActions = appUpdateActions,
                            onImportFile = onImportFile,
                            bottomInsetPadding = PaddingValues(bottom = if (activeMiniPlayer) 8.dp else 12.dp),
                        )
                    }
                    if (activeMiniPlayer) {
                        PersistentMiniPlayer(
                            bookId = narration.bookId!!,
                            bookTitle = narration.bookTitle.orEmpty().ifBlank { "Аудиокнига" },
                            chapterTitle = narration.chapterTitle.orEmpty(),
                            speakerLabel = narration.speakerName,
                            playing = narration.isPlaying,
                            preparing = narration.phase == NarrationPhase.PREPARING,
                            onOpenPlayer = { vm.openBook(narration.bookId!!, audioMode = true) },
                            onTogglePlay = { NarrationController.toggle(context) },
                            onStop = { NarrationController.stop(context) },
                            modifier = Modifier.navigationBarsPadding(),
                        )
                    }
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                contentWindowInsets = WindowInsets.safeDrawing,
                bottomBar = {
                    Column(Modifier.fillMaxWidth()) {
                        if (activeMiniPlayer) {
                            PersistentMiniPlayer(
                                bookId = narration.bookId!!,
                                bookTitle = narration.bookTitle.orEmpty().ifBlank { "Аудиокнига" },
                                chapterTitle = narration.chapterTitle.orEmpty(),
                                speakerLabel = narration.speakerName,
                                playing = narration.isPlaying,
                                preparing = narration.phase == NarrationPhase.PREPARING,
                                onOpenPlayer = { vm.openBook(narration.bookId!!, audioMode = true) },
                                onTogglePlay = { NarrationController.toggle(context) },
                                onStop = { NarrationController.stop(context) },
                            )
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 0.dp,
                        ) {
                            MainDestination.entries.forEach { dest ->
                                NavigationBarItem(
                                    selected = vm.selectedTab == dest,
                                    onClick = { selectDestination(dest) },
                                    icon = { Icon(navIcon(dest), contentDescription = dest.label) },
                                    label = { Text(dest.label, maxLines = 1) },
                                )
                            }
                        }
                    }
                },
            ) { innerPadding ->
                Box(Modifier.fillMaxSize().padding(top = innerPadding.calculateTopPadding())) {
                    MainTabContent(
                        vm = vm,
                        voiceActions = voiceActions,
                        settingsActions = settingsActions,
                        appUpdateActions = appUpdateActions,
                        onImportFile = onImportFile,
                        bottomInsetPadding = PaddingValues(bottom = innerPadding.calculateBottomPadding()),
                    )
                }
            }
        }
    }
}

@Composable
private fun MainTabContent(
    vm: AppViewModel,
    voiceActions: VoiceSettingsActions,
    settingsActions: SettingsActions,
    appUpdateActions: AppUpdateActions,
    onImportFile: () -> Unit,
    bottomInsetPadding: PaddingValues,
) {
    val narration = vm.narration
    when (vm.selectedTab) {
        MainDestination.LIBRARY -> {
            LibraryScreen(
                books = vm.libraryItems(),
                narratingBookId = narration.bookId.takeIf { narration.active && !narration.isPreview },
                narrationPlaying = narration.isPlaying,
                onOpenBook = { vm.openBook(it, audioMode = false) },
                onListen = vm::listenFromLibrary,
                onImportFile = onImportFile,
                onImportUrl = vm::importUrl,
                onImportBook = vm::importWebBook,
                onDismissWebImport = vm::dismissWebImport,
                onDeleteBook = vm::deleteBook,
                onOpenVoices = {
                    vm.selectedTab = MainDestination.VOICES
                    vm.onVoicesTabOpened()
                },
                ruVoiceOffer = vm.ruVoiceSetup.takeIf {
                    vm.enginesScanned &&
                        vm.systemEngines.none { engine -> engine.packageName == VoiceCatalog.RUVOICE_PACKAGE } &&
                        (!vm.ruVoiceOfferDismissed || it.busy || it.stage == RuVoiceInstallState.Stage.FAILED)
                },
                ruVoiceActions = voiceActions,
                onDismissRuVoice = vm::dismissRuVoiceOffer,
                appUpdate = vm.appUpdate.takeIf { appUpdateShown(it, vm.appUpdateAsked, vm.appUpdateDismissed) },
                appUpdateActions = appUpdateActions,
                appVersion = vm.appUpdate.installed.takeIf { it > 0 }?.let { "Версия от ${AppUpdater.versionDate(it)}" },
                webImport = vm.webImport,
                shelves = vm.shelves(),
                onEditBook = vm::editBookMetadata,
                onOpenBrowserImport = { url -> vm.openBrowserImport(url, appendToBookId = null) },
                showTopVoicesButton = false,
                bottomInsetPadding = bottomInsetPadding,
            )
        }
        MainDestination.VOICES -> {
            VoiceStudioScreen(
                state = vm.voiceSettingsUi(),
                initialLanguage = vm.voicesLanguage,
                actions = voiceActions,
                bottomInsetPadding = bottomInsetPadding,
            )
        }
        MainDestination.SETTINGS -> {
            SettingsScreen(
                state = vm.settingsUi(),
                actions = settingsActions,
                appUpdateActions = appUpdateActions,
                bottomInsetPadding = bottomInsetPadding,
            )
        }
    }
}
