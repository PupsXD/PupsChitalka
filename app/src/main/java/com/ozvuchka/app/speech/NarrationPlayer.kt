package com.ozvuchka.app.speech

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTimestamp
import android.media.AudioTrack
import android.os.Process
import android.util.Log
import com.ozvuchka.app.data.Chapter
import com.ozvuchka.app.data.ParagraphKind
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private const val MAX_QUEUED_SEGMENTS = 8
private const val MAX_AHEAD_SECONDS = 20

/** Sentences of a book in reading order, addressed by a stable index. */
internal interface SegmentSource {
    fun get(index: Int): SpeechSegment?

    /** The paragraph (or title) text a segment was cut from, for exact splitting. */
    fun sourceText(segment: SpeechSegment): String

    /** True while more text may still arrive (the next web chapter is loading). */
    fun mayGrow(): Boolean = false
}

/** Shared pause/cancel gate used immediately before synthesis so a selected segment is retained. */
internal class NarrationSynthesisGate {
    private val lock = Object()
    @Volatile var paused: Boolean = false
        private set
    @Volatile var cancelled: Boolean = false
        private set

    fun pause() { synchronized(lock) { paused = true; lock.notifyAll() } }
    fun resume() { synchronized(lock) { paused = false; lock.notifyAll() } }
    fun cancel() { synchronized(lock) { cancelled = true; lock.notifyAll() } }

    fun awaitActive(): Boolean = synchronized(lock) {
        while (!cancelled && paused) lock.wait(250)
        !cancelled
    }

    fun <T> runWhenActive(action: () -> T): T? = if (awaitActive()) action() else null
}

/** Ordinary queued lookahead must stay within both limits; overlong audio uses a separate handoff. */
internal fun narrationQueueHasRoom(queueSize: Int, queuedFrames: Long, incomingFrames: Int, sampleRate: Int): Boolean {
    val frameLimit = sampleRate.toLong() * MAX_AHEAD_SECONDS
    val underDuration = queuedFrames + incomingFrames <= frameLimit
    return queueSize < MAX_QUEUED_SEGMENTS && underDuration
}

internal fun narrationNeedsDirectHandoff(incomingFrames: Int, sampleRate: Int): Boolean =
    incomingFrames > sampleRate.toLong() * MAX_AHEAD_SECONDS

/** Segments of a book from one chapter onward; later chapters are split only when reached. */
internal class BookSegmentSource(
    chapters: List<Chapter>,
    private val firstChapter: Int,
    /** Cut characters' lines into their own segments, for dialogue voices. */
    val splitDialogue: Boolean = false,
    /** The book's characters, so a name next to a line tells who says it. */
    val cast: Cast = Cast.EMPTY,
) : SegmentSource {
    private val chapters = ArrayList(chapters)
    private val segments = ArrayList<SpeechSegment>()
    private var nextChapter = firstChapter

    /** True while a next web chapter may still come; narration waits at the end instead of stopping. */
    @Volatile var growing = false

    /** Called once when narration runs out of text while [growing]: time to fetch the next chapter. */
    @Volatile var onExhausted: (() -> Unit)? = null

    override fun mayGrow(): Boolean {
        if (growing) onExhausted?.let { callback ->
            onExhausted = null
            callback()
        }
        return growing
    }

    /** A chapter fetched while narration runs; it is split when narration reaches it. */
    @Synchronized
    fun append(chapter: Chapter) {
        chapters += chapter
    }

    @Synchronized
    override fun get(index: Int): SpeechSegment? {
        if (index < 0) return null
        while (index >= segments.size && nextChapter < chapters.size) {
            val chapter = chapters[nextChapter]
            val headings = chapter.styles.filterValues { it.kind == ParagraphKind.HEADING || it.kind == ParagraphKind.SUBHEADING }.keys
            segments += chapterSegments(nextChapter, chapter.title, chapter.paragraphs, splitDialogue = splitDialogue, headings = headings, cast = cast)
            nextChapter++
        }
        return segments.getOrNull(index)
    }

    @Synchronized
    override fun sourceText(segment: SpeechSegment): String {
        val chapter = chapters.getOrNull(segment.chapter) ?: return segment.text
        return if (segment.paragraph < 0) chapter.title.trim() else chapter.paragraphs.getOrNull(segment.paragraph) ?: segment.text
    }

    /** The segment to start from for a reading position; the chapter title is read at a chapter start. */
    @Synchronized
    fun indexOf(chapter: Int, paragraph: Int, offset: Int): Int {
        val atChapterStart = paragraph <= 0 && offset <= 0
        var index = 0
        while (true) {
            val segment = get(index) ?: return max(0, segments.size - 1)
            if (segment.chapter > chapter) return index
            if (segment.chapter == chapter) {
                if (atChapterStart) return index
                if (segment.paragraph > paragraph) return index
                if (segment.paragraph == paragraph && segment.end > offset) return index
            }
            index++
        }
    }
}

/**
 * Whether [voice] can say a line of [language]: Kokoro reads only English, and its Russian sibling
 * only Russian. Every other engine — Supertonic, Vosk, the system ones — takes any language.
 */
internal fun VoiceChoice.speaks(language: String): Boolean = when (engine) {
    VoiceEngine.KOKORO -> language == "en"
    VoiceEngine.KOKORO_RU -> language != "en"
    else -> true
}

/** A downloaded Kokoro model: the English ones and the Russian pair share one loading path. */
internal val VoiceEngine.isKokoro: Boolean
    get() = this == VoiceEngine.KOKORO || this == VoiceEngine.KOKORO_RU

/**
 * The voice that really reads a line of [language]: the one chosen for it and its role while it knows
 * the language, otherwise the narrator of that language (a Russian line in a book whose narrator is
 * English Kokoro goes to the Russian voice).
 */
internal fun narratorFor(
    settings: SpeechSettings,
    language: String,
    role: SpeechRole,
    characterKey: String? = null,
    characterVoices: Map<String, VoiceChoice> = emptyMap(),
): VoiceChoice {
    val narrator = settings.voiceFor(language)
    val dialogue = settings.dialogueFor(language)
    val chosen = dialogue.voiceFor(role, narrator, characterKey, characterVoices)
    if (chosen.speaks(language)) return chosen
    val fallback = dialogue.voiceFor(role, narrator)
    if (fallback.speaks(language)) return fallback
    if (narrator.speaks(language)) return narrator
    return settings.russianVoice.takeIf { it.speaks(language) } ?: narrator
}

/**
 * Places an engine's word starts in a rendered sentence: frames shift by the trimmed lead-in and
 * scale to the output rate; ranges in the spoken text become offsets in the paragraph [source].
 */
internal fun placeWords(
    words: List<WordMark>,
    trimmedFrames: Int,
    sourceRate: Int,
    outputRate: Int,
    outputLength: Int,
    source: String,
    segment: SpeechSegment,
): List<WordMark> = words.mapNotNull { word ->
    if (word.start < 0 || word.end <= word.start || word.end > segment.text.length) return@mapNotNull null
    val frame = ((word.frame - trimmedFrames).coerceAtLeast(0).toLong() * outputRate / sourceRate)
        .coerceAtMost(outputLength.toLong()).toInt()
    val start = originalOffset(source, segment.start, segment.end, word.start)
    val end = originalOffset(source, segment.start, segment.end, word.end - 1) + 1
    if (end > start) WordMark(frame, start, end) else null
}.sortedBy { it.frame }

private val spokenWord = Regex("[\\p{L}\\p{N}][\\p{L}\\p{N}\\p{M}]*(?:[-'’][\\p{L}\\p{N}\\p{M}]+)*")
private val englishVowelGroups = Regex("[aeiouy]+", RegexOption.IGNORE_CASE)

/** Approximate word starts for engines that return only PCM, distributed over speech before the pause. */
internal fun estimateWordMarks(segment: SpeechSegment, source: String, samples: Int): List<WordMark> {
    if (samples <= 0) return emptyList()
    val text = segment.text
    val matches = spokenWord.findAll(text).toList()
    val weights = matches.mapIndexed { index, word ->
        val vowels = if (segment.language == "en") englishVowelGroups.findAll(word.value).count()
        else word.value.count { it.lowercaseChar() in "аеёиоуыэюя" }
        val following = text.substring(word.range.last + 1, matches.getOrNull(index + 1)?.range?.first ?: text.length)
        val pause = when {
            following.any { it in ".!?…" } -> 1.25f
            following.any { it in ",:;—–―" } -> 0.75f
            else -> 0f
        }
        val letters = word.value.count { it.isLetterOrDigit() }
        max(1, vowels) + 0.18f * (letters - vowels) + pause
    }
    val total = weights.sum()
    var elapsed = 0f
    val marks = matches.mapIndexed { index, word ->
        val frame = (elapsed / total * samples).toInt().coerceAtMost(samples - 1)
        elapsed += weights[index]
        WordMark(frame, word.range.first, word.range.last + 1)
    }
    return placeWords(marks, 0, 1, 1, samples, source, segment)
}

/** A single sentence for voice previews. */
internal class SingleSegmentSource(private val segment: SpeechSegment) : SegmentSource {
    override fun get(index: Int): SpeechSegment? = segment.takeIf { index == 0 }
    override fun sourceText(segment: SpeechSegment): String = segment.text
}

/**
 * Gapless narration: a synthesis thread renders sentences ahead of playback (up to a minute of
 * audio), a writer thread streams them into one AudioTrack, and a monitor reports which sentence
 * is audible right now from the track's presentation timestamp. Pause and resume are instant
 * because nothing is re-synthesized.
 */
internal class NarrationPlayer(
    private val hub: SynthesisHub,
    private val listener: Listener,
) {
    /**
     * Callbacks arrive on player threads. Each carries the id of the session that produced it,
     * so a late event from a cancelled session (after a skip) can be told apart and ignored.
     */
    interface Listener {
        fun onSegmentStarted(session: Long, index: Int, segment: SpeechSegment)
        /** The word now audible in segment [index], as a range of its paragraph (or title). */
        fun onWordStarted(session: Long, index: Int, offset: Int, length: Int)
        fun onBufferingChanged(session: Long, buffering: Boolean)
        /** Playback stopped before [segment] because a chapter-end sleep timer was set. */
        fun onChapterBoundaryPause(session: Long, index: Int, segment: SpeechSegment)
        fun onCompleted(session: Long)
        fun onError(session: Long, message: String)
        fun onVoiceFallback(session: Long, message: String)
    }

    private val loudness = LoudnessMatcher()
    private val sessionIds = java.util.concurrent.atomic.AtomicLong()
    @Volatile private var session: Session? = null

    /** Id of the running session, or -1. */
    val sessionId: Long get() = session?.id ?: -1L

    val isActive: Boolean get() = session != null
    val isPaused: Boolean get() = session?.paused == true
    val currentIndex: Int? get() = session?.currentIndex

    /** Seconds the current sentence has been playing; used by «previous sentence». */
    val secondsIntoCurrent: Float get() = session?.secondsIntoCurrent() ?: 0f

    @Synchronized
    fun play(
        source: SegmentSource,
        startIndex: Int,
        settings: SpeechSettings,
        stopAtChapterEnd: Boolean = false,
        pronunciations: PronunciationDictionary = PronunciationDictionary.EMPTY,
        characterVoices: Map<String, VoiceChoice> = emptyMap(),
        englishCharacterVoices: Map<String, VoiceChoice> = characterVoices,
        initiallyPaused: Boolean = false,
    ) {
        session?.cancel()
        session = Session(
            source = source,
            startIndex = startIndex,
            settings = settings,
            stopAtChapterEnd = stopAtChapterEnd,
            pronunciations = pronunciations,
            characterVoices = characterVoices,
            englishCharacterVoices = englishCharacterVoices,
        ).also {
            it.start(initiallyPaused)
        }
    }

    @Synchronized
    fun pause() {
        session?.pause()
    }

    @Synchronized
    fun resume() {
        session?.resume()
    }

    @Synchronized
    fun stop() {
        session?.cancel()
        session = null
    }

    fun setStopAtChapterEnd(enabled: Boolean) {
        session?.stopAtChapterEnd = enabled
    }

    @Volatile private var fadeGeneration = 0

    /** Lowers the volume over [durationMs], then pauses: used by the sleep timer. */
    fun fadeOutAndPause(durationMs: Long, onPaused: (session: Long) -> Unit) {
        val current = session ?: return
        val generation = ++fadeGeneration
        thread(name = "narration-fade", isDaemon = true) {
            val steps = 30
            for (step in steps downTo 0) {
                if (current.cancelled || current.paused || generation != fadeGeneration) break
                current.setVolume(step.toFloat() / steps)
                Thread.sleep(durationMs / steps)
            }
            if (generation != fadeGeneration) return@thread
            if (!current.cancelled) {
                current.pause()
                current.setVolume(1f)
                onPaused(current.id)
            }
        }
    }

    /** Stops a sleep fade and brings the volume back: the listener shook the phone for more time. */
    fun cancelFade() {
        fadeGeneration++
        session?.setVolume(1f)
    }

    private class Rendered(
        val index: Int,
        val segment: SpeechSegment,
        val samples: FloatArray,
        /** Word starts in frames of [samples], with paragraph offsets; empty if the engine gave none. */
        val words: List<WordMark> = emptyList(),
    ) {
        @Volatile var startFrame = 0L
        @Volatile var endFrame = 0L
    }

    private inner class Session(
        val id: Long = sessionIds.incrementAndGet(),
        private val source: SegmentSource,
        private val startIndex: Int,
        private val settings: SpeechSettings,
        @Volatile var stopAtChapterEnd: Boolean,
        private val pronunciations: PronunciationDictionary,
        private val characterVoices: Map<String, VoiceChoice>,
        private val englishCharacterVoices: Map<String, VoiceChoice>,
    ) {
        val cancelled: Boolean get() = synthesisGate.cancelled
        val paused: Boolean get() = synthesisGate.paused
        @Volatile var currentIndex: Int = startIndex

        private val lock = Object()
        private val synthesisGate = NarrationSynthesisGate()
        private val queue = ArrayDeque<Rendered>()
        private var queuedFrames = 0L
        /** An indivisible segment over 20 seconds is handed directly to the writer, never queued. */
        private var directHandoff: Rendered? = null
        private var synthesisFinished = false
        @Volatile private var outputRate = 0
        @Volatile private var track: AudioTrack? = null
        @Volatile private var framesWritten = 0L
        @Volatile private var tailPadding = 0L
        private val written = ArrayList<Rendered>()
        @Volatile private var current: Rendered? = null
        private val timestamp = AudioTimestamp()
        /** Voices that failed in this session; later sentences go straight to the fallback. */
        private val brokenVoices = HashSet<VoiceChoice>()

        fun start(initiallyPaused: Boolean) {
            if (initiallyPaused) synthesisGate.pause()
            thread(name = "narration-synth", isDaemon = true) { synthesisLoop() }
            thread(name = "narration-writer", isDaemon = true) { writerLoop() }
            thread(name = "narration-monitor", isDaemon = true) { monitorLoop() }
        }

        fun pause() {
            synthesisGate.pause()
            runCatching { track?.pause() }
            synchronized(lock) { lock.notifyAll() }
        }

        fun resume() {
            synthesisGate.resume()
            runCatching { track?.play() }
            synchronized(lock) { lock.notifyAll() }
        }

        fun setVolume(volume: Float) {
            runCatching { track?.setVolume(volume) }
        }

        fun cancel() {
            synthesisGate.cancel()
            synchronized(lock) { lock.notifyAll() }
            // Silence at once and unblock a writer waiting inside write(); the writer releases the track.
            track?.let { output ->
                runCatching { output.pause() }
                runCatching { output.flush() }
                runCatching { output.stop() }
            }
        }

        fun secondsIntoCurrent(): Float {
            val item = current ?: return 0f
            val output = track ?: return 0f
            val rate = outputRate.takeIf { it > 0 } ?: return 0f
            return ((presentedFrame(output) - item.startFrame).coerceAtLeast(0) / rate.toFloat())
        }

        // ---------------------------------------------------------------- synthesis

        private fun synthesisLoop() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_FOREGROUND)
            try {
                if (!synthesisGate.awaitActive()) return
                val pending = ArrayDeque<Pair<Int, SpeechSegment>>()
                var nextIndex = startIndex
                source.get(startIndex)?.let { first ->
                    // The first clause of a long opening sentence is rendered alone so sound starts sooner.
                    splitForQuickStart(first, source.sourceText(first)).forEach { pending.addLast(startIndex to it) }
                    nextIndex = startIndex + 1
                }
                fun nextFromSource(): Pair<Int, SpeechSegment>? {
                    while (!cancelled) {
                        if (!synthesisGate.awaitActive()) return null
                        source.get(nextIndex)?.let { return (nextIndex to it).also { nextIndex++ } }
                        // The next web chapter is on its way: wait for it rather than end the book.
                        if (!source.mayGrow()) return null
                        synchronized(lock) { lock.wait(250) }
                    }
                    return null
                }
                while (!cancelled) {
                    if (!synthesisGate.awaitActive()) break
                    if (cancelled) break
                    waitForRoom()
                    if (cancelled) break
                    val (index, segment) = pending.removeFirstOrNull() ?: nextFromSource() ?: break
                    val rendered = render(index, segment) ?: continue
                    val overlong = narrationNeedsDirectHandoff(rendered.samples.size, outputRate)
                    var stopped = false
                    synchronized(lock) {
                        while (!cancelled && (paused || directHandoff != null ||
                                (overlong && queue.isNotEmpty()) || (!overlong && !hasQueueRoom(rendered.samples.size)))) {
                            lock.wait(250)
                        }
                        if (cancelled) {
                            stopped = true
                        } else if (overlong) {
                            directHandoff = rendered
                            lock.notifyAll()
                        } else {
                            queue.addLast(rendered)
                            queuedFrames += rendered.samples.size
                            lock.notifyAll()
                        }
                    }
                    if (stopped) break
                }
            } catch (error: Throwable) {
                if (!cancelled) fail(error.message ?: error.javaClass.simpleName)
                Log.w(TAG, "Synthesis stopped", error)
            } finally {
                synchronized(lock) {
                    synthesisFinished = true
                    lock.notifyAll()
                }
            }
        }

        private fun waitForRoom() {
            synchronized(lock) {
                while (!cancelled && !paused) {
                    val full = queue.size >= MAX_QUEUED_SEGMENTS ||
                        directHandoff != null ||
                        (outputRate > 0 && queuedFrames >= outputRate.toLong() * MAX_AHEAD_SECONDS)
                    if (!full) return
                    lock.wait(250)
                }
            }
        }

        private fun hasQueueRoom(incomingFrames: Int): Boolean {
            return outputRate == 0 || narrationQueueHasRoom(queue.size, queuedFrames, incomingFrames, outputRate)
        }

        private fun render(index: Int, segment: SpeechSegment): Rendered? {
            val castVoices = if (segment.language == "en") englishCharacterVoices else characterVoices
            val narrator = narratorFor(settings, segment.language, SpeechRole.NARRATOR)
            var voice = narratorFor(settings, segment.language, segment.role, segment.speakerKey, castVoices)
            if (!hub.isAvailable(voice, settings)) {
                voice = narrator.takeIf { it != voice && hub.isAvailable(it, settings) } ?: fallbackVoice(voice) ?: voice
            }
            if (voice in brokenVoices) {
                voice = narrator.takeIf { it != voice && it !in brokenVoices && hub.isAvailable(it, settings) }
                    ?: fallbackVoice(voice) ?: voice
            }
            // The reader's pronunciations go in the form each engine understands.
            var rewrite = pronunciations.apply(segment.text, stressStyleFor(voice))
            val prosody = settings.prosodyFor(segment)
            val audio = try {
                synthesisGate.runWhenActive {
                    hub.synthesize(voice, rewrite.text, segment.language, settings, prosody, segment.role, segment.tone)
                } ?: return null
            } catch (error: Exception) {
                if (cancelled) return null
                val fallback = narrator.takeIf { it != voice && it !in brokenVoices && hub.isAvailable(it, settings) }
                    ?: fallbackVoice(voice) ?: throw error
                Log.w(TAG, "Voice ${voice.encode()} failed, using ${fallback.encode()}", error)
                brokenVoices += voice
                val noticeText = if (fallback == narrator) {
                    "${error.message ?: "Голос персонажа недоступен"}. Читает голос рассказчика."
                } else {
                    "${error.message ?: "Голос недоступен"}. Читает встроенный голос."
                }
                listener.onVoiceFallback(id, noticeText)
                voice = fallback
                rewrite = pronunciations.apply(segment.text, stressStyleFor(fallback))
                synthesisGate.runWhenActive {
                    hub.synthesize(fallback, rewrite.text, segment.language, settings, prosody, segment.role, segment.tone)
                } ?: return null
            }
            if (cancelled) return null
            val rate = synchronized(lock) {
                if (outputRate == 0) outputRate = audio.sampleRate.coerceIn(8_000, 48_000)
                outputRate
            }
            val bounds = AudioShaping.speechBounds(audio.samples, audio.sampleRate)
            var samples = if (bounds.isEmpty()) FloatArray(0) else audio.samples.copyOfRange(bounds.first, bounds.last + 1)
            var words = emptyList<WordMark>()
            if (samples.isNotEmpty()) {
                // The voice keeps its usual loudness; a shout or a whisper is louder or quieter than that.
                val gain = loudness.gainFor(
                    voice.encode(), AudioShaping.speechRms(samples, audio.sampleRate),
                    updateAverage = segment.tone == SpeechTone.NEUTRAL,
                ) * prosody.gain
                // Played faster than it was rendered, a sound rises in pitch; neural voices keep it at 1.
                val sourceRate = (audio.sampleRate * audio.speedUp).roundToInt()
                samples = Resampler.resample(samples, sourceRate, rate)
                if (voice.engine != VoiceEngine.SYSTEM && settings.emotions != EmotionLevel.OFF &&
                    abs(prosody.pitch - 1f) >= 0.01f) {
                    samples = PitchShifter.shift(samples, rate, prosody.pitch)
                }
                if (settings.emotions != EmotionLevel.OFF) {
                    EmotionFilter.apply(samples, rate, segment.tone, settings.emotions.strength)
                }
                NarratorEq.apply(samples, rate, settings.audioProfile)
                AudioShaping.applyGain(samples, gain)
                AudioShaping.fadeEdges(samples, rate)
                if (audio.words.isNotEmpty()) {
                    val spokenWords = audio.words.map { word ->
                        val range = rewrite.originalRange(word.start, word.end)
                        WordMark(word.frame, range.first, range.last + 1)
                    }
                    words = placeWords(spokenWords, bounds.first, sourceRate, rate, samples.size, source.sourceText(segment), segment)
                } else {
                    words = estimateWordMarks(segment, source.sourceText(segment), samples.size)
                }
            }
            val pauseMs = segment.pause.baseMs * settings.pauseScale /
                settings.speed.coerceAtLeast(0.5f) * segment.tone.pauseMultiplier(settings.emotions.strength)
            val pauseFrames = (rate * pauseMs / 1000f).toInt()
            val output = FloatArray(samples.size + pauseFrames)
            System.arraycopy(samples, 0, output, 0, samples.size)
            return Rendered(index, segment, output, words)
        }

        private fun fallbackVoice(failed: VoiceChoice): VoiceChoice? {
            if (failed.engine == VoiceEngine.SUPERTONIC) return null
            val builtIn = VoiceChoice(VoiceEngine.SUPERTONIC, settings.russianVoice.speaker.takeIf {
                settings.russianVoice.engine == VoiceEngine.SUPERTONIC
            } ?: 0)
            return builtIn.takeIf { hub.isAvailable(it, settings) }
        }

        // ---------------------------------------------------------------- playback

        private fun writerLoop() {
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            var lastChapter: Int? = null
            try {
                while (!cancelled) {
                    val item = synchronized(lock) {
                        while (!cancelled && queue.isEmpty() && directHandoff == null && !synthesisFinished) lock.wait(250)
                        directHandoff ?: queue.firstOrNull()
                    }
                    if (cancelled) break
                    if (item == null) {
                        finishPlayback()
                        break
                    }
                    if (stopAtChapterEnd && lastChapter != null && item.segment.chapter != lastChapter) {
                        waitUntilPlayed(framesWritten)
                        if (cancelled) break
                        stopAtChapterEnd = false
                        pause()
                        listener.onChapterBoundaryPause(id, item.index, item.segment)
                        synchronized(lock) { while (paused && !cancelled) lock.wait(250) }
                        if (cancelled) break
                    }
                    synchronized(lock) {
                        if (directHandoff !== item) {
                            queue.removeFirst()
                            queuedFrames -= item.samples.size
                        } else {
                            directHandoff = null
                        }
                        lock.notifyAll()
                    }
                    val output = ensureTrack()
                    if (cancelled) break
                    item.startFrame = framesWritten
                    item.endFrame = framesWritten + item.samples.size
                    synchronized(written) { written.add(item) }
                    writeFully(output, item.samples)
                    lastChapter = item.segment.chapter
                }
            } catch (error: Throwable) {
                if (!cancelled) fail(error.message ?: "Ошибка вывода звука")
                Log.w(TAG, "Playback stopped", error)
            } finally {
                releaseTrack()
            }
        }

        private fun writeFully(output: AudioTrack, samples: FloatArray) {
            var offset = 0
            while (offset < samples.size && !cancelled) {
                val count = min(WRITE_CHUNK, samples.size - offset)
                val result = output.write(samples, offset, count, AudioTrack.WRITE_BLOCKING)
                if (result < 0) {
                    if (cancelled) return
                    throw IllegalStateException("Ошибка вывода звука ($result)")
                }
                if (result == 0) Thread.sleep(10)
                offset += result
                framesWritten += result
            }
        }

        private fun ensureTrack(): AudioTrack {
            track?.let { return it }
            val rate = outputRate
            val minimum = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
            check(minimum > 0) { "Устройство не поддерживает звук $rate Гц" }
            val output = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(rate)
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setTransferMode(AudioTrack.MODE_STREAM)
                // Half a second of buffer; deep-buffer output lets the CPU sleep between writes.
                .setBufferSizeInBytes(max(minimum * 2, rate * 4 / 2))
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_POWER_SAVING)
                .build()
            if (output.state != AudioTrack.STATE_INITIALIZED) {
                output.release()
                throw IllegalStateException("Не удалось открыть аудиовыход")
            }
            tailPadding = output.bufferSizeInFrames.toLong().coerceAtLeast(rate / 4L)
            track = output
            if (!paused && !cancelled) output.play()
            return output
        }

        private fun finishPlayback() {
            val output = track
            if (output != null) {
                val lastFrame = framesWritten
                // Padding guarantees the final sentence crosses the track's start threshold and plays out.
                writeFully(output, FloatArray(tailPadding.toInt()))
                waitUntilPlayed(lastFrame)
            }
            if (!cancelled) listener.onCompleted(id)
        }

        private fun waitUntilPlayed(target: Long) {
            val output = track ?: return
            var lastPosition = -1L
            var stalledSince = System.currentTimeMillis()
            while (!cancelled) {
                val position = presentedFrame(output)
                if (position >= target) return
                if (paused) {
                    stalledSince = System.currentTimeMillis()
                } else if (position != lastPosition) {
                    lastPosition = position
                    stalledSince = System.currentTimeMillis()
                } else if (System.currentTimeMillis() - stalledSince > 4_000) {
                    Log.w(TAG, "Playback head stalled at $position of $target")
                    return
                }
                Thread.sleep(30)
            }
        }

        private fun releaseTrack() {
            track?.let { output ->
                runCatching { output.pause() }
                runCatching { output.flush() }
                runCatching { output.release() }
            }
            track = null
        }

        /** Frame being heard now: the presentation timestamp, extrapolated, never past the head. */
        private fun presentedFrame(output: AudioTrack): Long {
            val head = output.playbackHeadPosition.toLong() and 0xFFFFFFFFL
            if (paused) return head
            return try {
                if (output.getTimestamp(timestamp) && outputRate > 0) {
                    val elapsed = System.nanoTime() - timestamp.nanoTime
                    (timestamp.framePosition + elapsed * outputRate / 1_000_000_000L).coerceIn(0L, head)
                } else {
                    head
                }
            } catch (_: Exception) {
                head
            }
        }

        // ---------------------------------------------------------------- position

        private fun monitorLoop() {
            var buffering = !paused
            var spokenWord = -1
            listener.onBufferingChanged(id, buffering)
            while (!cancelled) {
                if (paused) {
                    if (buffering && !cancelled) {
                        buffering = false
                        listener.onBufferingChanged(id, false)
                    }
                    synchronized(lock) { while (!cancelled && paused) lock.wait() }
                    continue
                }
                val output = track
                var starving = !paused
                if (output != null && outputRate > 0) {
                    val position = presentedFrame(output)
                    val playing = synchronized(written) {
                        while (written.size > 1 && written[0].endFrame <= position) written.removeAt(0)
                        written.firstOrNull { position < it.endFrame } ?: written.lastOrNull()
                    }
                    if (playing != null && playing !== current) {
                        current = playing
                        currentIndex = playing.index
                        spokenWord = -1
                        if (!cancelled) listener.onSegmentStarted(id, playing.index, playing.segment)
                    }
                    if (playing != null && playing.words.isNotEmpty()) {
                        val into = position - playing.startFrame
                        var word = spokenWord
                        while (word + 1 < playing.words.size && playing.words[word + 1].frame <= into) word++
                        if (word != spokenWord) {
                            spokenWord = word
                            val mark = playing.words[word]
                            if (!cancelled) listener.onWordStarted(id, playing.index, mark.start, mark.end - mark.start)
                        }
                    }
                    val finishing = synchronized(lock) { synthesisFinished && queue.isEmpty() && directHandoff == null }
                    starving = !paused && !finishing && position >= framesWritten - outputRate / 10
                }
                if (starving != buffering && !cancelled) {
                    buffering = starving
                    listener.onBufferingChanged(id, starving)
                }
                if (!paused) Thread.sleep(MONITOR_PERIOD_MS)
            }
        }

        private fun fail(message: String) {
            if (cancelled) return
            cancel()
            listener.onError(id, message)
        }
    }

    companion object {
        private const val TAG = "OzvuchkaPlayer"
        private const val WRITE_CHUNK = 2048
        private const val MONITOR_PERIOD_MS = 40L
    }
}
