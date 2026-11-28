package com.ozvuchka.app.speech

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import com.ozvuchka.app.R
import com.ozvuchka.app.data.Book
import com.ozvuchka.app.data.Chapter
import com.ozvuchka.app.data.Covers
import com.ozvuchka.app.data.LibraryStore
import com.ozvuchka.app.data.chapterProgressOf
import com.ozvuchka.app.importer.ImportError
import com.ozvuchka.app.importer.ImportReason
import com.ozvuchka.app.importer.ImportResult
import com.ozvuchka.app.importer.WebChapterImporter
import com.ozvuchka.app.importer.toBookChapter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicReference

enum class NarrationPhase { IDLE, PREPARING, PLAYING, PAUSED, ERROR }

data class NarrationState(
    val phase: NarrationPhase = NarrationPhase.IDLE,
    val bookId: String? = null,
    val bookTitle: String? = null,
    val chapterIndex: Int? = null,
    val chapterTitle: String? = null,
    /** -1 while the chapter title is spoken. */
    val paragraphIndex: Int? = null,
    val textOffset: Int = 0,
    val textLength: Int = 0,
    /** The word being spoken inside the sentence, when the voice reports words; -1 otherwise. */
    val wordOffset: Int = -1,
    val wordLength: Int = 0,
    val language: String = "ru",
    val message: String? = null,
    val sleepEndsAt: Long? = null,
    val sleepAtChapterEnd: Boolean = false,
    val isPreview: Boolean = false,
    /** Changes with every new message, so the UI can show the same text twice. */
    val messageId: Long = 0,
    val speakerName: String? = null,
    val tone: SpeechTone = SpeechTone.NEUTRAL,
    val segmentText: String? = null,
) {
    val active: Boolean get() = phase == NarrationPhase.PREPARING || phase == NarrationPhase.PLAYING || phase == NarrationPhase.PAUSED
    val isPlaying: Boolean get() = phase == NarrationPhase.PLAYING || phase == NarrationPhase.PREPARING
}

/**
 * Entry point for narration. Calls come from the visible Activity; the book stays in this process
 * and only an action goes through the Intent, which avoids Binder limits for long books.
 */
object NarrationController {
    internal class PlayRequest(
        val book: Book?,
        val chapter: Int,
        val paragraph: Int,
        val offset: Int,
        val preview: SpeechSegment? = null,
        val previewVoice: VoiceChoice? = null,
        /** A short multi-paragraph sample, read with the saved settings (dialogue voices). */
        val previewParagraphs: List<String>? = null,
        /** Pronunciations for a preview; a book uses its saved ones. */
        val pronunciations: PronunciationDictionary? = null,
    )

    private val mutableState = MutableStateFlow(NarrationState())
    val state: StateFlow<NarrationState> = mutableState

    private val mutableBookUpdates = MutableSharedFlow<String>(extraBufferCapacity = 8)
    /** Ids of books that gained a chapter during narration (the next web chapter). */
    val bookUpdates: SharedFlow<String> = mutableBookUpdates

    internal fun bookUpdated(bookId: String) {
        mutableBookUpdates.tryEmit(bookId)
    }
    private val pending = AtomicReference<PlayRequest?>(null)

    /** Reads [book] from a paragraph and character offset; continues through later chapters. */
    fun playBook(context: Context, book: Book, chapter: Int, paragraph: Int, offset: Int): Boolean {
        if (book.chapters.all { chapterOf -> chapterOf.paragraphs.all { it.isBlank() } }) {
            publish(NarrationState(phase = NarrationPhase.ERROR, bookId = book.id, message = "В книге нет текста для озвучки"))
            return false
        }
        pending.set(PlayRequest(book, chapter.coerceIn(book.chapters.indices), paragraph, offset))
        return start(context, NarrationService.ACTION_PLAY)
    }

    /** Plays a short sample with [voice] without touching reading positions. */
    fun preview(
        context: Context,
        voice: VoiceChoice,
        language: String,
        text: String,
        pronunciations: PronunciationDictionary? = null,
    ): Boolean {
        val segment = SpeechSegment(-1, -2, 0, text.length, text, language, SegmentPause.SENTENCE)
        pending.set(PlayRequest(null, 0, 0, 0, preview = segment, previewVoice = voice, pronunciations = pronunciations))
        return start(context, NarrationService.ACTION_PLAY)
    }

    /**
     * Plays a short dialogue with the saved narrator and character voices; [emotional] picks one whose
     * lines are shouted, mumbled, hissed, whispered and laughed.
     */
    fun previewDialogue(context: Context, language: String, emotional: Boolean = false): Boolean {
        // The last line has no author's words: the narration before it tells whose it is.
        val paragraphs = when {
            emotional && language == "en" -> listOf(
                "“Stop!” she shouted. “Where are you going?”",
                "“I-I don’t know,” he mumbled.",
                "“Don’t you dare lie to me,” she hissed.",
                "He lowered his head and said nothing for a long time.",
                "“I’m sorry,” he whispered at last. “I never meant to hurt you.”",
                "She suddenly laughed. “Silly! I’m not angry.”",
            )
            emotional -> listOf(
                "— Стой! — крикнула она. — Куда ты собрался?",
                "— Я… я не знаю, — неуверенно пробормотал он.",
                "— Не смей мне лгать, — процедила она сквозь зубы.",
                "Он опустил голову и долго молчал.",
                "— Прости, — прошептал он наконец. — Я правда не хотел тебя обидеть.",
                "Она вдруг рассмеялась: — Глупый! Я же не сержусь.",
            )
            language == "en" -> listOf(
                "“Are you coming back?” she whispered.",
                "“Of course,” he said without turning around. “It will all be over by morning.”",
                "She watched him go for a long time.",
                "“I will wait.”",
            )
            else -> listOf(
                "— Ты вернёшься? — спросила она почти шёпотом.",
                "— Конечно, — ответил он, не оборачиваясь. — К утру всё закончится.",
                "Она долго смотрела ему вслед.",
                "— Я буду ждать.",
            )
        }
        pending.set(PlayRequest(null, 0, 0, 0, previewParagraphs = paragraphs))
        return start(context, NarrationService.ACTION_PLAY)
    }

    fun pause(context: Context) = command(context, NarrationService.ACTION_PAUSE)
    fun resume(context: Context) = command(context, NarrationService.ACTION_RESUME)
    fun toggle(context: Context) = command(context, NarrationService.ACTION_TOGGLE)
    fun stop(context: Context) = command(context, NarrationService.ACTION_STOP)
    fun next(context: Context) = command(context, NarrationService.ACTION_NEXT)
    fun previous(context: Context) = command(context, NarrationService.ACTION_PREVIOUS)

    fun seekBy(context: Context, seconds: Float) {
        if (!state.value.active || !seconds.isFinite() || seconds == 0f) return
        val app = context.applicationContext
        val action = if (seconds < 0f) NarrationService.ACTION_REWIND else NarrationService.ACTION_FORWARD
        runCatching {
            app.startService(Intent(app, NarrationService::class.java).setAction(action)
                .putExtra(NarrationService.EXTRA_SECONDS, seconds))
        }
    }

    fun rewind(context: Context) = seekBy(context, -15f)
    fun fastForward(context: Context) = seekBy(context, 15f)

    /** Minutes until a gentle fade-out; 0 turns the timer off; -1 stops at the end of the chapter. */
    fun setSleepTimer(context: Context, minutes: Int) {
        if (!state.value.active) return
        val app = context.applicationContext
        app.startService(
            Intent(app, NarrationService::class.java)
                .setAction(NarrationService.ACTION_SLEEP)
                .putExtra(NarrationService.EXTRA_MINUTES, minutes)
        )
    }

    /** Re-reads speed and voices; the current sentence restarts with them. */
    fun settingsChanged(context: Context) = command(context, NarrationService.ACTION_SETTINGS)

    internal fun take(): PlayRequest? = pending.getAndSet(null)

    internal fun publish(next: NarrationState) {
        val previous = mutableState.value
        val messageId = if (next.message != null && next.message != previous.message) SystemClock.elapsedRealtime() else previous.messageId
        mutableState.value = next.copy(messageId = messageId)
    }

    internal fun clearMessage() {
        mutableState.value = mutableState.value.copy(message = null)
    }

    private fun start(context: Context, action: String): Boolean {
        val app = context.applicationContext
        return try {
            app.startForegroundService(Intent(app, NarrationService::class.java).setAction(action))
            true
        } catch (error: Exception) {
            pending.set(null)
            publish(NarrationState(phase = NarrationPhase.ERROR, message = "Не удалось запустить озвучку: ${error.message}"))
            false
        }
    }

    private fun command(context: Context, action: String) {
        if (!state.value.active) return
        val app = context.applicationContext
        runCatching { app.startService(Intent(app, NarrationService::class.java).setAction(action)) }
    }
}

/** Owns the synthesizers, the player and the MediaSession, so narration survives the Activity. */
class NarrationService : Service(), NarrationPlayer.Listener {
    private lateinit var hub: SynthesisHub
    private lateinit var player: NarrationPlayer
    private lateinit var mediaSession: MediaSession
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager
    private val handler = Handler(Looper.getMainLooper())
    private val library by lazy { LibraryStore(this) }

    private var book: Book? = null
    private var source: BookSegmentSource? = null
    private var pronunciations = PronunciationDictionary.EMPTY
    private var settings: SpeechSettings? = null
    private var state = NarrationState()
    private var foreground = false
    private var focusRequest: AudioFocusRequest? = null
    private var resumeOnFocusGain = false
    private var noisyRegistered = false
    private var lastSavedAt = 0L
    private var lastIndex = 0
    private var sleepRunnable: Runnable? = null
    private var shownChapter: Int? = null

    private val idleStop = Runnable { finish(save = true) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var fetchingChapter = false
    private var requestGeneration = 0L
    private var preparation: Job? = null
    private var pauseAfterPreparation = false
    private var preparingRequest: NarrationController.PlayRequest? = null
    private var castVoices = CharacterVoices()

    private data class CharacterVoices(
        val russian: Map<String, VoiceChoice> = emptyMap(),
        val english: Map<String, VoiceChoice> = emptyMap(),
    )

    private data class PreparedPlayback(
        val source: SegmentSource,
        val index: Int,
        val settings: SpeechSettings,
        val pronunciations: PronunciationDictionary,
        val voices: CharacterVoices = CharacterVoices(),
    )

    // Shake to extend the sleep timer: listened to only near its end, so the sensor costs nothing otherwise.
    private var sensorManager: SensorManager? = null
    private var shakeArmed = false
    private var shakeWindowEnd = 0L
    private var lastJoltAt = 0L
    private var lastShakeAt = 0L
    private var pausedBySleep = false
    private val armShake = Runnable { armShakeWindow(SystemClock.elapsedRealtime() + 3 * 60_000L) }
    private val disarmShake = Runnable { disarmShakeWindow() }
    private val shakeListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val (x, y, z) = event.values
            val force = kotlin.math.sqrt(x * x + y * y + z * z) / SensorManager.GRAVITY_EARTH
            if (force < 2.2f) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastShakeAt < 1_500) return
            // Two jolts close together make a shake; one bump of the bed does not.
            if (now - lastJoltAt > 700) {
                lastJoltAt = now
                return
            }
            lastShakeAt = now
            lastJoltAt = 0
            handler.post { onShake() }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) pausePlayback()
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        handler.post {
            when (change) {
                AudioManager.AUDIOFOCUS_GAIN -> if (resumeOnFocusGain) {
                    resumeOnFocusGain = false
                    resumePlayback()
                }
                AudioManager.AUDIOFOCUS_LOSS_TRANSIENT, AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                    if (state.phase == NarrationPhase.PLAYING || state.phase == NarrationPhase.PREPARING) {
                        resumeOnFocusGain = true
                        pausePlayback(keepFocus = true)
                    }
                }
                AudioManager.AUDIOFOCUS_LOSS -> {
                    resumeOnFocusGain = false
                    pausePlayback()
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        hub = SynthesisHub.shared(this)
        hub.hold()
        player = NarrationPlayer(hub, this)
        audioManager = getSystemService(AudioManager::class.java)
        notificationManager = getSystemService(NotificationManager::class.java)
        notificationManager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "Озвучка книг", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
            }
        )
        mediaSession = MediaSession(this, "OzvuchkaNarration")
        mediaSession.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = resumePlayback()
            override fun onPause() = pausePlayback()
            override fun onStop() = finish(save = true)
            override fun onSkipToNext() = skip(+1)
            override fun onSkipToPrevious() = skip(-1)
            override fun onFastForward() = seekBy(+15f)
            override fun onRewind() = seekBy(-15f)
        })
        mediaSession.isActive = true
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> {
                val request = NarrationController.take()
                when {
                    request != null -> startRequest(request)
                    !state.active -> {
                        // Started with startForegroundService(): Android requires startForeground()
                        // even when there turns out to be nothing to play.
                        if (ensureForeground()) {
                            stopForeground(STOP_FOREGROUND_REMOVE)
                            foreground = false
                        }
                        stopSelf(startId)
                    }
                }
            }
            ACTION_PAUSE -> if (state.active) pausePlayback() else stopSelf(startId)
            ACTION_RESUME -> if (state.active) resumePlayback() else stopSelf(startId)
            ACTION_TOGGLE -> when {
                !state.active -> stopSelf(startId)
                state.phase == NarrationPhase.PAUSED || pauseAfterPreparation -> resumePlayback()
                else -> pausePlayback()
            }
            ACTION_NEXT -> skip(+1)
            ACTION_PREVIOUS -> skip(-1)
            ACTION_REWIND -> seekBy(intent.getFloatExtra(EXTRA_SECONDS, -15f))
            ACTION_FORWARD -> seekBy(intent.getFloatExtra(EXTRA_SECONDS, 15f))
            ACTION_STOP -> finish(save = true)
            ACTION_SLEEP -> setSleep(intent.getIntExtra(EXTRA_MINUTES, 0))
            ACTION_SETTINGS -> restartWithNewSettings()
            else -> if (!state.active) stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        cancelPreparation()
        scope.cancel()
        disarmShakeWindow()
        handler.removeCallbacksAndMessages(null)
        player.stop()
        // Keep the voice warm for a few minutes: pressing play again starts at once.
        hub.unhold()
        abandonFocus()
        unregisterNoisy()
        mediaSession.isActive = false
        mediaSession.release()
        if (state.active) publish(state.copy(phase = NarrationPhase.IDLE))
        super.onDestroy()
    }

    // ---------------------------------------------------------------- commands

    private fun startRequest(request: NarrationController.PlayRequest) {
        hub.hold()
        handler.removeCallbacks(idleStop)
        cancelSleep(publishState = false)
        if (player.isActive && state.segmentText != null) saveNow()
        player.stop()
        val target = request.book
        val previewTitle = if (request.preview != null) "Пример голоса" else "Пример диалога"
        source = null
        book = target
        shownChapter = null
        state = NarrationState(
            phase = NarrationPhase.PREPARING,
            bookId = target?.id,
            bookTitle = target?.title ?: previewTitle,
            chapterIndex = request.chapter.takeIf { target != null },
            chapterTitle = target?.chapters?.getOrNull(request.chapter)?.title,
            paragraphIndex = request.paragraph.takeIf { target != null },
            textOffset = request.offset,
            isPreview = target == null,
        )
        cancelPreparation()
        if (!ensureForeground()) return
        publish(state)
        resumeOnFocusGain = false
        requestFocus()
        registerNoisy()
        preparePlayback(request)
    }

    private fun cancelPreparation() {
        requestGeneration++
        preparation?.cancel()
        preparation = null
        preparingRequest = null
        pauseAfterPreparation = false
    }

    private fun preparePlayback(
        request: NarrationController.PlayRequest,
        previousSource: BookSegmentSource? = null,
        previousIndex: Int = 0,
        keepPaused: Boolean = false,
    ) {
        cancelPreparation()
        preparingRequest = request
        pauseAfterPreparation = keepPaused
        val generation = requestGeneration
        preparation = scope.launch {
            try {
                val prepared = withContext(Dispatchers.Default) {
                    prepare(request, previousSource, previousIndex)
                }
                if (generation != requestGeneration) return@launch
                val paused = pauseAfterPreparation || state.phase == NarrationPhase.PAUSED
                pauseAfterPreparation = false
                preparation = null
                preparingRequest = null
                settings = prepared.settings
                pronunciations = prepared.pronunciations
                castVoices = prepared.voices
                lastIndex = prepared.index

                val target = request.book
                if (target != null) {
                    val nextSource = prepared.source as BookSegmentSource
                    val latest = book ?: target
                    if (nextSource !== previousSource) {
                        latest.chapters.drop(target.chapters.size).forEach(nextSource::append)
                        prepareGrowth(nextSource, latest)
                    }
                    source = nextSource
                }
                playPrepared(prepared.source, lastIndex, prepared.settings, paused)
                if (paused) publish(state.copy(phase = NarrationPhase.PAUSED))
                updateSession()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (generation == requestGeneration) {
                    Log.w(TAG, "Narration preparation failed", error)
                    finish(save = false, error = error.message ?: "Не удалось подготовить озвучку")
                }
            }
        }
    }

    private fun prepare(
        request: NarrationController.PlayRequest,
        previousSource: BookSegmentSource?,
        previousIndex: Int,
    ): PreparedPlayback {
        val loaded = SpeechSettings.load(this)
        val preview = request.preview
        val sample = request.previewParagraphs
        val target = request.book
        val result = when {
            preview != null -> {
                val voice = request.previewVoice ?: loaded.voiceFor(preview.language)
                val previewSettings = if (preview.language == "en") {
                    loaded.copy(englishVoice = voice, englishDialogue = DialogueVoices())
                } else {
                    loaded.copy(russianVoice = voice, russianDialogue = DialogueVoices())
                }
                PreparedPlayback(SingleSegmentSource(preview), 0, previewSettings,
                    request.pronunciations ?: PronunciationDictionary.EMPTY)
            }
            sample != null -> {
                val cast = if (loaded.splitsDialogue) Cast.learn(sample) else Cast.EMPTY
                PreparedPlayback(BookSegmentSource(listOf(Chapter("", sample)), 0, splitDialogue = true, cast = cast),
                    0, loaded, PronunciationDictionary.EMPTY, characterVoices(cast, loaded))
            }
            else -> {
                requireNotNull(target)
                val dictionary = PronunciationStore.load(this, target.id)
                val cast = if (loaded.splitsDialogue) BookCasts.forBook(this, target) else Cast.EMPTY
                val voices = characterVoices(cast, loaded)
                if (previousSource != null && previousSource.splitDialogue == loaded.splitsDialogue &&
                    previousSource.cast.choices == cast.choices && previousSource.cast.voiceChoices == cast.voiceChoices &&
                    previousSource.cast.protagonistGender == cast.protagonistGender) {
                    PreparedPlayback(previousSource, previousIndex, loaded, dictionary, voices)
                } else {
                    val here = previousSource?.get(previousIndex)
                    val chapter = here?.chapter ?: request.chapter
                    val nextSource = BookSegmentSource(target.chapters, chapter, loaded.splitsDialogue, cast)
                    val index = nextSource.indexOf(chapter, here?.paragraph ?: request.paragraph, here?.start ?: request.offset)
                    PreparedPlayback(nextSource, index, loaded, dictionary, voices)
                }
            }
        }
        val language = preview?.language ?: sample?.let { dominantLanguage(it) }
            ?: dominantLanguage(target?.chapters?.getOrNull(request.chapter)?.paragraphs.orEmpty())
        if (!hub.isAvailable(result.settings.voiceFor(language), result.settings) &&
            !hub.isAvailable(VoiceChoice(VoiceEngine.SUPERTONIC), result.settings)) {
            throw VoiceUnavailableException("Сначала скачайте голос в настройках озвучки")
        }
        return result
    }

    private fun characterVoices(cast: Cast, settings: SpeechSettings): CharacterVoices {
        val systemPools = HashMap<String, List<SystemVoiceInfo>>()
        val installedModels by lazy { SpeechModel.entries.filter { SpeechModels.isInstalled(this, it) }.toSet() }
        fun assign(language: String): Map<String, VoiceChoice> {
            val dialogue = settings.dialogueFor(language)
            if (dialogue.mode == DialogueMode.OFF) return emptyMap()
            var narrator = narratorFor(settings, language, SpeechRole.NARRATOR)
            val system = if (narrator.engine == VoiceEngine.SYSTEM) {
                systemPools.getOrPut(narrator.enginePackage) {
                    SystemVoices.voices(this, SystemEngineInfo(narrator.enginePackage, narrator.enginePackage))
                }.filter { it.language.substringBefore('-').substringBefore('_') == language && !it.notInstalled }
            } else emptyList()
            if (narrator.engine == VoiceEngine.SYSTEM && narrator.voiceName.isEmpty()) {
                system.firstOrNull { it.isDefault }?.let { narrator = narrator.copy(voiceName = it.name) }
            }
            val pool = VoiceCatalog.roleVoicesFor(narrator, installedModels, system)
            val allowed = pool.mapTo(HashSet()) { it.choice }
            val validPins = cast.voiceChoices.filterValues { pin ->
                pin.engine == narrator.engine &&
                    pin.speaks(language) &&
                    (allowed.isEmpty() || pin in allowed) &&
                    hub.isAvailable(pin, settings)
            }
            if (dialogue.mode != DialogueMode.AUTO_CAST) return validPins
            return cast.withVoiceChoices(validPins).assignVoices(narrator, pool)
        }
        return CharacterVoices(assign("ru"), assign("en"))
    }

    private fun playPrepared(
        segments: SegmentSource, index: Int, loaded: SpeechSettings, paused: Boolean = false,
    ) {
        player.play(segments, index, loaded, stopAtChapterEnd = state.sleepAtChapterEnd,
            pronunciations = pronunciations, characterVoices = castVoices.russian,
            englishCharacterVoices = castVoices.english, initiallyPaused = paused)
    }

    private fun pausePlayback(keepFocus: Boolean = false) {
        if (!state.active || state.phase == NarrationPhase.PAUSED) return
        if (preparation != null) pauseAfterPreparation = true
        player.pause()
        onPaused(keepFocus)
    }

    /** Bookkeeping after the player stopped sound, whoever paused it. */
    private fun onPaused(keepFocus: Boolean = false) {
        if (!keepFocus) abandonFocus()
        if (state.segmentText != null) saveNow()
        publish(state.copy(phase = NarrationPhase.PAUSED))
        updateSession()
        handler.removeCallbacks(idleStop)
        handler.postDelayed(idleStop, IDLE_STOP_MS)
    }

    private fun resumePlayback() {
        if (!state.active) return
        if (!requestFocus()) {
            publish(state.copy(message = "Звук занят другим приложением или звонком"))
            return
        }
        handler.removeCallbacks(idleStop)
        resumeOnFocusGain = false
        if (pausedBySleep) {
            pausedBySleep = false
            disarmShakeWindow()
        }
        pauseAfterPreparation = false
        player.resume()
        val phase = if (preparation != null) NarrationPhase.PREPARING else NarrationPhase.PLAYING
        publish(state.copy(phase = phase, message = null))
        updateSession()
    }

    private fun skip(direction: Int) {
        if (preparation != null) return
        val currentSource = source ?: return
        val activeSettings = settings ?: return
        val current = player.currentIndex ?: lastIndex
        val target = when {
            direction > 0 -> current + 1
            // Like a music player: «back» restarts a sentence that has been playing for a while.
            player.secondsIntoCurrent > 2.5f -> current
            else -> (current - 1).coerceAtLeast(0)
        }
        if (currentSource.get(target) == null) return
        handler.removeCallbacks(idleStop)
        requestFocus()
        lastIndex = target
        playPrepared(currentSource, target, activeSettings)
        publish(state.copy(phase = NarrationPhase.PREPARING))
        updateSession()
    }

    /**
     * Moves about [seconds] back or forward, in whole sentences: the length of a sentence's text
     * and its pause estimate how long it plays at the current speed.
     */
    private fun seekBy(seconds: Float) {
        if (!seconds.isFinite() || seconds == 0f || preparation != null) return
        val currentSource = source ?: return
        val activeSettings = settings ?: return
        val current = player.currentIndex ?: lastIndex
        val charactersPerSecond = 14f * activeSettings.speed
        fun duration(segment: SpeechSegment) = segment.text.length / charactersPerSecond + segment.pause.baseMs / 1000f
        var target = current
        if (seconds < 0) {
            var remaining = -seconds - player.secondsIntoCurrent
            while (remaining > 0 && target > 0) {
                target--
                remaining -= currentSource.get(target)?.let(::duration) ?: break
            }
        } else {
            var remaining = seconds + player.secondsIntoCurrent
            while (true) {
                val here = currentSource.get(target) ?: break
                if (remaining < duration(here) || currentSource.get(target + 1) == null) break
                remaining -= duration(here)
                target++
            }
        }
        if (target == current && seconds > 0 && currentSource.get(current + 1) != null) {
            target = current + 1
        }
        if (target == current && seconds > 0) return
        val wasPaused = state.phase == NarrationPhase.PAUSED
        handler.removeCallbacks(idleStop)
        val startPaused = wasPaused || !requestFocus()
        if (!wasPaused && startPaused) {
            publish(state.copy(phase = NarrationPhase.PAUSED, message = "Звук занят другим приложением или звонком"))
        }
        lastIndex = target
        playPrepared(currentSource, target, activeSettings, paused = startPaused)
        publish(state.copy(phase = if (startPaused) NarrationPhase.PAUSED else NarrationPhase.PREPARING))
        updateSession()
    }

    private fun armShakeWindow(until: Long) {
        shakeWindowEnd = until
        handler.removeCallbacks(disarmShake)
        handler.postDelayed(disarmShake, (until - SystemClock.elapsedRealtime()).coerceAtLeast(0L))
        if (shakeArmed) return
        val manager = sensorManager ?: getSystemService(SensorManager::class.java).also { sensorManager = it } ?: return
        val accelerometer = manager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) ?: return
        shakeArmed = manager.registerListener(shakeListener, accelerometer, SensorManager.SENSOR_DELAY_UI)
    }

    private fun disarmShakeWindow() {
        handler.removeCallbacks(disarmShake)
        if (shakeArmed) sensorManager?.unregisterListener(shakeListener)
        shakeArmed = false
    }

    /** A shake near the end of the sleep timer, or just after it paused, buys ten more minutes. */
    private fun onShake() {
        if (SystemClock.elapsedRealtime() > shakeWindowEnd || !player.isActive) {
            disarmShakeWindow()
            return
        }
        vibrate()
        player.cancelFade()
        if (pausedBySleep && player.isPaused) resumePlayback()
        pausedBySleep = false
        setSleep(10)
        publish(state.copy(message = "Таймер сна продлён на 10 минут"))
    }

    private fun vibrate() {
        val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            getSystemService(Vibrator::class.java)
        }
        runCatching { vibrator?.vibrate(VibrationEffect.createOneShot(60, VibrationEffect.DEFAULT_AMPLITUDE)) }
    }

    private fun restartWithNewSettings() {
        val target = book
        val request = preparingRequest?.let { pending ->
            if (target != null && pending.book != null) {
                NarrationController.PlayRequest(target, pending.chapter, pending.paragraph, pending.offset)
            } else pending
        } ?: target?.let {
            NarrationController.PlayRequest(it, state.chapterIndex ?: 0, state.paragraphIndex ?: 0, state.textOffset)
        } ?: return
        if (!state.active || !ensureForeground()) return
        val wasPaused = state.phase == NarrationPhase.PAUSED || pauseAfterPreparation
        val index = player.currentIndex ?: lastIndex
        player.stop()
        publish(state.copy(phase = NarrationPhase.PREPARING))
        preparePlayback(request, source, index, keepPaused = wasPaused)
    }

    private fun setSleep(minutes: Int) {
        cancelSleep(publishState = false)
        when {
            minutes > 0 -> {
                val runnable = Runnable {
                    sleepRunnable = null
                    player.fadeOutAndPause(6_000) { session ->
                        handler.post {
                            if (session != player.sessionId) return@post
                            publish(state.copy(sleepEndsAt = null))
                            pausedBySleep = true
                            onPaused()
                            armShakeWindow(SystemClock.elapsedRealtime() + 2 * 60_000L)
                        }
                    }
                }
                sleepRunnable = runnable
                handler.postDelayed(runnable, minutes * 60_000L)
                handler.postDelayed(armShake, (minutes * 60_000L - 60_000L).coerceAtLeast(0L))
                publish(state.copy(sleepEndsAt = System.currentTimeMillis() + minutes * 60_000L, sleepAtChapterEnd = false))
            }
            minutes < 0 -> {
                player.setStopAtChapterEnd(true)
                publish(state.copy(sleepAtChapterEnd = true, sleepEndsAt = null))
            }
            else -> publish(state.copy(sleepEndsAt = null, sleepAtChapterEnd = false))
        }
    }

    private fun cancelSleep(publishState: Boolean) {
        sleepRunnable?.let { handler.removeCallbacks(it) }
        sleepRunnable = null
        handler.removeCallbacks(armShake)
        disarmShakeWindow()
        player.setStopAtChapterEnd(false)
        if (publishState) publish(state.copy(sleepEndsAt = null, sleepAtChapterEnd = false))
    }

    private fun finish(save: Boolean, error: String? = null, completed: Boolean = false) {
        cancelPreparation()
        handler.removeCallbacks(idleStop)
        cancelSleep(publishState = false)
        if (save && (state.segmentText != null || completed)) saveNow(completed)
        player.stop()
        abandonFocus()
        unregisterNoisy()
        publish(
            state.copy(
                phase = if (error != null) NarrationPhase.ERROR else NarrationPhase.IDLE,
                message = error ?: state.message.takeIf { completed },
                sleepEndsAt = null,
                sleepAtChapterEnd = false,
            )
        )
        updateSession()
        if (foreground) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            foreground = false
        }
        stopSelf()
    }

    // ---------------------------------------------------------------- player callbacks

    override fun onSegmentStarted(session: Long, index: Int, segment: SpeechSegment) {
        handler.post {
            if (session != player.sessionId) return@post
            lastIndex = index
            val target = book
            val chapter = target?.chapters?.getOrNull(segment.chapter)
            publish(
                state.copy(
                    phase = if (player.isPaused) NarrationPhase.PAUSED else NarrationPhase.PLAYING,
                    chapterIndex = if (target != null) segment.chapter else null,
                    chapterTitle = chapter?.title ?: state.chapterTitle,
                    paragraphIndex = if (target != null) segment.paragraph else null,
                    textOffset = segment.start,
                    textLength = segment.end - segment.start,
                    wordOffset = -1,
                    wordLength = 0,
                    language = segment.language,
                    speakerName = segment.speakerName,
                    tone = segment.tone,
                    segmentText = segment.text,
                )
            )
            if (shownChapter != segment.chapter) {
                shownChapter = segment.chapter
                updateSession()
            }
            if (target != null) prefetchNextWebChapter(target, segment.chapter)
            val now = SystemClock.elapsedRealtime()
            if (now - lastSavedAt > 10_000) saveNow()
        }
    }

    private fun autoLoadsChapters() = getSharedPreferences("reader", MODE_PRIVATE).getBoolean("autoLoadWebChapters", true)

    /** A web book's narration waits at its end for the next chapter, which is fetched when needed. */
    private fun prepareGrowth(bookSource: BookSegmentSource, target: Book) {
        bookSource.growing = target.chapters.lastOrNull()?.nextUrl != null && autoLoadsChapters()
        bookSource.onExhausted = {
            handler.post { if (source === bookSource) book?.let { prefetchNextWebChapter(it, force = true) } }
        }
    }

    /**
     * In the last chapter of a web book the next chapter is fetched in the background, so narration
     * goes on without a stop; the player waits for it if the text runs out first ([force]).
     */
    private fun prefetchNextWebChapter(target: Book, chapter: Int = Int.MAX_VALUE, force: Boolean = false) {
        if (fetchingChapter || (!force && chapter < target.chapters.lastIndex)) return
        val growingSource = source ?: return
        val nextUrl = target.chapters.last().nextUrl
        if (nextUrl == null || !autoLoadsChapters()) {
            growingSource.growing = false
            if (nextUrl == null && force && book?.id == target.id) {
                // The book just ended: say so instead of leaving the PREPARING state dangling.
                publish(state.copy(message = ImportError.of(ImportReason.NEXT_LINK_MISSING).hint))
            }
            return
        }
        fetchingChapter = true
        scope.launch {
            var more = false
            try {
                when (val result = WebChapterImporter.importNextChapter(nextUrl)) {
                    is ImportResult.Success -> {
                        val fetched = result.chapter.toBookChapter()
                        // The reader may have stored this chapter already; either way the library has it now.
                        val stored = withContext(Dispatchers.IO) { library.appendChapter(target.id, fetched) ?: library.get(target.id) }
                        val current = book
                        if (stored != null && current?.id == target.id && stored.chapters.size > current.chapters.size) {
                            val added = stored.chapters.drop(current.chapters.size)
                            book = current.copy(chapters = stored.chapters)
                            source?.let { active -> added.forEach(active::append) }
                            NarrationController.bookUpdated(target.id)
                            more = stored.chapters.last().nextUrl != null
                        }
                    }
                    is ImportResult.Failure -> {
                        Log.w(TAG, "Next web chapter failed: ${result.error.reason}")
                        if (book?.id == target.id) {
                            publish(state.copy(message = "Не удалось загрузить следующую главу: ${result.error.hint}"))
                        }
                    }
                    is ImportResult.StructuralEmpty -> Unit
                }
            } finally {
                // Even a crash in toBookChapter or the library must not block later prefetches.
                fetchingChapter = false
                growingSource.growing = more && autoLoadsChapters()
                val current = book
                if (current?.id == target.id && source !== growingSource) {
                    source?.growing = growingSource.growing
                }
                if (growingSource.growing && current?.id == target.id) {
                    source?.let { prepareGrowth(it, current) }
                }
            }
        }
    }

    override fun onWordStarted(session: Long, index: Int, offset: Int, length: Int) {
        handler.post {
            if (session != player.sessionId || index != lastIndex) return@post
            publish(state.copy(wordOffset = offset, wordLength = length))
        }
    }

    override fun onBufferingChanged(session: Long, buffering: Boolean) {
        handler.post {
            if (session != player.sessionId || player.isPaused) return@post
            val phase = if (buffering) NarrationPhase.PREPARING else NarrationPhase.PLAYING
            if (state.phase != phase) {
                publish(state.copy(phase = phase))
                updateSession()
            }
        }
    }

    override fun onChapterBoundaryPause(session: Long, index: Int, segment: SpeechSegment) {
        handler.post {
            if (session != player.sessionId) return@post
            lastIndex = index
            publish(state.copy(sleepAtChapterEnd = false))
            onPaused()
        }
    }

    override fun onCompleted(session: Long) {
        handler.post {
            if (session != player.sessionId) return@post
            if (state.isPreview) finish(save = false) else finish(save = true, completed = true)
        }
    }

    override fun onError(session: Long, message: String) {
        handler.post {
            if (session != player.sessionId) return@post
            finish(save = true, error = "Ошибка озвучки: $message")
        }
    }

    override fun onVoiceFallback(session: Long, message: String) {
        handler.post {
            if (session == player.sessionId) publish(state.copy(message = message))
        }
    }

    // ---------------------------------------------------------------- state

    private fun publish(next: NarrationState) {
        state = next
        NarrationController.publish(next)
    }

    private fun saveNow(completed: Boolean = false) {
        val target = book ?: return
        val chapterIndex = state.chapterIndex ?: return
        lastSavedAt = SystemClock.elapsedRealtime()
        val chapter = target.chapters.getOrNull(chapterIndex) ?: return
        val progress = when {
            completed -> 1f
            (state.paragraphIndex ?: 0) < 0 -> 0f
            else -> chapterProgressOf(chapter.paragraphs, state.paragraphIndex ?: 0, state.textOffset)
        }
        try {
            library.updatePosition(target.id, chapterIndex, progress)
        } catch (error: Exception) {
            Log.w(TAG, "Could not save narration position", error)
        }
    }

    // ---------------------------------------------------------------- audio focus and output

    private fun requestFocus(): Boolean {
        val request = focusRequest ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            // Ducked speech is hard to follow; pause for navigation prompts and the like instead.
            .setWillPauseWhenDucked(true)
            .setOnAudioFocusChangeListener(focusListener, handler)
            .build()
            .also { focusRequest = it }
        return audioManager.requestAudioFocus(request) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonFocus() {
        focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
    }

    private fun registerNoisy() {
        if (noisyRegistered) return
        val filter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(noisyReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(noisyReceiver, filter)
        }
        noisyRegistered = true
    }

    private fun unregisterNoisy() {
        if (!noisyRegistered) return
        runCatching { unregisterReceiver(noisyReceiver) }
        noisyRegistered = false
    }

    // ---------------------------------------------------------------- media session and notification

    private fun ensureForeground(): Boolean {
        if (foreground) return true
        return try {
            startForeground(NOTIFICATION_ID, buildNotification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            foreground = true
            true
        } catch (error: Exception) {
            publish(state.copy(phase = NarrationPhase.ERROR, message = "Не удалось начать фоновое воспроизведение: ${error.message}"))
            stopSelf()
            false
        }
    }

    /** The open book's cover for the lock screen and the notification; loaded once per book. */
    private var artwork: Pair<String, android.graphics.Bitmap?>? = null

    private fun coverFor(target: Book?): android.graphics.Bitmap? {
        if (target == null) return null
        artwork?.takeIf { it.first == target.id }?.let { return it.second }
        val bitmap = runCatching { Covers.load(this, target.id, 512) }.getOrNull()
        artwork = target.id to bitmap
        return bitmap
    }

    private fun updateSession() {
        val chapterTitle = state.chapterTitle?.takeIf { it.isNotBlank() }
        val metadata = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, chapterTitle ?: state.bookTitle ?: "PupsChitalka")
            .putString(MediaMetadata.METADATA_KEY_ARTIST, state.bookTitle ?: "PupsChitalka")
            .putString(MediaMetadata.METADATA_KEY_ALBUM, book?.author?.takeIf { it.isNotBlank() } ?: "PupsChitalka")
        coverFor(book)?.let { cover ->
            metadata.putBitmap(MediaMetadata.METADATA_KEY_ART, cover)
            metadata.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, cover)
        }
        mediaSession.setMetadata(metadata.build())
        val playbackState = when (state.phase) {
            NarrationPhase.PREPARING -> PlaybackState.STATE_BUFFERING
            NarrationPhase.PLAYING -> PlaybackState.STATE_PLAYING
            NarrationPhase.PAUSED -> PlaybackState.STATE_PAUSED
            NarrationPhase.ERROR -> PlaybackState.STATE_ERROR
            NarrationPhase.IDLE -> PlaybackState.STATE_STOPPED
        }
        mediaSession.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_STOP or PlaybackState.ACTION_SKIP_TO_NEXT or
                        PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_FAST_FORWARD or
                        PlaybackState.ACTION_REWIND
                )
                .setState(playbackState, PlaybackState.PLAYBACK_POSITION_UNKNOWN, settings?.speed ?: 1f)
                .build()
        )
        if (foreground && state.active) updateNotification()
    }

    // MediaStyle notifications attached to an active MediaSession are exempt from
    // Android 13's POST_NOTIFICATIONS runtime permission requirement.
    @SuppressLint("NotificationPermission")
    private fun updateNotification() {
        notificationManager.notify(NOTIFICATION_ID, buildNotification())
    }

    private fun buildNotification(): Notification {
        val paused = state.phase == NarrationPhase.PAUSED
        val contentIntent = packageManager.getLaunchIntentForPackage(packageName)?.let { launch ->
            PendingIntent.getActivity(
                this, 0, launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
        val status = when (state.phase) {
            NarrationPhase.PREPARING -> "Готовлю голос…"
            NarrationPhase.PAUSED -> "На паузе"
            else -> state.bookTitle ?: "Читает нейроголос"
        }
        val builder = Notification.Builder(this, CHANNEL_ID)
        artwork?.takeIf { it.first == book?.id }?.second?.let(builder::setLargeIcon)
        return builder
            .setSmallIcon(R.drawable.ic_stat_narration)
            .setContentTitle(state.chapterTitle?.takeIf { it.isNotBlank() } ?: state.bookTitle ?: "PupsChitalka")
            .setContentText(status)
            .setContentIntent(contentIntent)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setOngoing(!paused)
            .setDeleteIntent(actionIntent(ACTION_STOP, 5))
            .addAction(action(android.R.drawable.ic_media_rew, "−15 с", ACTION_REWIND, 6))
            .addAction(action(android.R.drawable.ic_media_previous, "Назад", ACTION_PREVIOUS, 1))
            .addAction(
                if (paused) {
                    action(android.R.drawable.ic_media_play, "Продолжить", ACTION_TOGGLE, 2)
                } else {
                    action(android.R.drawable.ic_media_pause, "Пауза", ACTION_TOGGLE, 2)
                }
            )
            .addAction(action(android.R.drawable.ic_media_next, "Дальше", ACTION_NEXT, 3))
            .addAction(action(android.R.drawable.ic_menu_close_clear_cancel, "Стоп", ACTION_STOP, 4))
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(mediaSession.sessionToken)
                    .setShowActionsInCompactView(0, 2, 3)
            )
            .build()
    }

    private fun action(icon: Int, title: String, command: String, requestCode: Int): Notification.Action =
        Notification.Action.Builder(
            android.graphics.drawable.Icon.createWithResource(this, icon),
            title,
            actionIntent(command, requestCode),
        ).build()

    private fun actionIntent(action: String, requestCode: Int): PendingIntent = PendingIntent.getService(
        this,
        requestCode,
        Intent(this, NarrationService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val ACTION_PLAY = "com.ozvuchka.app.action.NARRATION_PLAY"
        const val ACTION_PAUSE = "com.ozvuchka.app.action.NARRATION_PAUSE"
        const val ACTION_RESUME = "com.ozvuchka.app.action.NARRATION_RESUME"
        const val ACTION_TOGGLE = "com.ozvuchka.app.action.NARRATION_TOGGLE"
        const val ACTION_STOP = "com.ozvuchka.app.action.NARRATION_STOP"
        const val ACTION_NEXT = "com.ozvuchka.app.action.NARRATION_NEXT"
        const val ACTION_PREVIOUS = "com.ozvuchka.app.action.NARRATION_PREVIOUS"
        const val ACTION_SLEEP = "com.ozvuchka.app.action.NARRATION_SLEEP"
        const val ACTION_SETTINGS = "com.ozvuchka.app.action.NARRATION_SETTINGS"
        const val ACTION_REWIND = "com.ozvuchka.app.action.NARRATION_REWIND"
        const val ACTION_FORWARD = "com.ozvuchka.app.action.NARRATION_FORWARD"
        const val EXTRA_SECONDS = "com.ozvuchka.app.extra.SECONDS"
        const val EXTRA_MINUTES = "com.ozvuchka.app.extra.MINUTES"
        private const val CHANNEL_ID = "ozvuchka_narration"
        private const val NOTIFICATION_ID = 1042
        private const val IDLE_STOP_MS = 30 * 60_000L
        private const val TAG = "OzvuchkaNarration"
    }
}
