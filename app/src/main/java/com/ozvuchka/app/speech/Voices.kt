package com.ozvuchka.app.speech

import android.content.Context

enum class VoiceEngine { SUPERTONIC, KOKORO, KOKORO_RU, SYSTEM, VOSK }

/**
 * A voice as stored in preferences: `supertonic:3`, `kokoro:3`, `kokoroRu:2`, `vosk:28` or
 * `system:<engine package>:<voice name>`.
 */
data class VoiceChoice(
    val engine: VoiceEngine,
    val speaker: Int = 0,
    val enginePackage: String = "",
    val voiceName: String = "",
) {
    fun encode(): String = when (engine) {
        VoiceEngine.SUPERTONIC -> "supertonic:$speaker"
        VoiceEngine.KOKORO -> "kokoro:$speaker"
        VoiceEngine.KOKORO_RU -> "kokoroRu:$speaker"
        VoiceEngine.VOSK -> "vosk:$speaker"
        VoiceEngine.SYSTEM -> "system:$enginePackage:$voiceName"
    }

    companion object {
        fun decode(value: String?): VoiceChoice? {
            if (value.isNullOrBlank()) return null
            val parts = value.split(':', limit = 3)
            return when (parts[0]) {
                "supertonic" -> parts.getOrNull(1)?.toIntOrNull()?.let { VoiceChoice(VoiceEngine.SUPERTONIC, it.coerceIn(0, 9)) }
                "kokoro" -> parts.getOrNull(1)?.toIntOrNull()?.let { VoiceChoice(VoiceEngine.KOKORO, it.coerceAtLeast(0)) }
                "kokoroRu" -> parts.getOrNull(1)?.toIntOrNull()?.let {
                    VoiceChoice(VoiceEngine.KOKORO_RU, it.coerceIn(0, VoiceCatalog.KOKORO_RU_SPEAKERS - 1))
                }
                "vosk" -> parts.getOrNull(1)?.toIntOrNull()?.let { VoiceChoice(VoiceEngine.VOSK, it.coerceIn(0, VoiceCatalog.VOSK_SPEAKERS - 1)) }
                "system" -> if (parts.size == 3 && parts[1].isNotBlank()) {
                    VoiceChoice(VoiceEngine.SYSTEM, enginePackage = parts[1], voiceName = parts[2])
                } else null
                else -> null
            }
        }
    }
}

/** A built-in voice preset shown in the voice picker. */
data class VoicePreset(
    val choice: VoiceChoice,
    val title: String,
    val description: String,
    val recommended: Boolean = false,
    val isMale: Boolean? = null,
    val tags: List<String> = emptyList(),
)

object VoiceCatalog {
    /** RuVoice wraps Silero v5 as a system engine: the most natural fast Russian voice on Android today. */
    const val RUVOICE_PACKAGE = "ru.kost.ruvoice"
    const val RUVOICE_RELEASES = "https://github.com/kost-t-human/ruvoice-tts/releases"

    // voice.bin is built from sorted style files: F1…F5 then M1…M5.
    val supertonic: List<VoicePreset> = (0 until 10).map { sid ->
        val female = sid < 5
        VoicePreset(
            choice = VoiceChoice(VoiceEngine.SUPERTONIC, sid),
            title = if (female) "Женский ${sid + 1}" else "Мужской ${sid - 4}",
            description = if (female) "Supertonic · F${sid + 1}" else "Supertonic · M${sid - 4}",
            recommended = sid == 0 || sid == 5,
            isMale = !female,
        )
    }

    /** The best-rated Kokoro v1.0 English voices; IDs follow sherpa-onnx voices.bin. */
    val kokoro: List<VoicePreset> = listOf(
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO, 3), "Heart", "American · female · A", recommended = true, isMale = false),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO, 2), "Bella", "American · female · A−", isMale = false),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO, 6), "Nicole", "American · female · soft", isMale = false),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO, 21), "Emma", "British · female · B−", isMale = false),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO, 9), "Sarah", "American · female", isMale = false),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO, 5), "Kore", "American · female", isMale = false),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO, 16), "Michael", "American · male", recommended = true, isMale = true),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO, 14), "Fenrir", "American · male", isMale = true),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO, 18), "Puck", "American · male", isMale = true),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO, 26), "George", "British · male", isMale = true),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO, 25), "Fable", "British · male", isMale = true),
    )

    /** British Kokoro voices are trained on en-gb phonemes. */
    fun kokoroLanguage(speaker: Int): String = if (speaker in 20..27) "en-gb" else "en-us"

    const val KOKORO_RU_SPEAKERS = KokoroRu.SPEAKERS

    /** The three Russian Kokoro voices; sveta is the flagship of the model. */
    val kokoroRu: List<VoicePreset> = listOf(
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO_RU, KokoroRu.SVETA), "Свэта", "Русский · женский · чище всех", recommended = true, isMale = false),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO_RU, KokoroRu.MASHA), "Маша", "Русский · женский · мягче", isMale = false),
        VoicePreset(VoiceChoice(VoiceEngine.KOKORO_RU, KokoroRu.DIMA), "Дима", "Русский · мужской", isMale = true),
    )

    fun kokoroRuIsMale(speaker: Int): Boolean = KokoroRu.isMale(speaker)

    /**
     * The Kokoro RU voices that can read characters' lines under a narrator of [narratorSpeaker]: the
     * ones its checkpoint reads. The other download is a second 326 MB model in memory, so a dialogue
     * never mixes Sveta's file with dima's — dima is offered when he is the narrator, not as a role.
     */
    fun kokoroRuRoleVoices(narratorSpeaker: Int, installed: Set<SpeechModel>): List<VoicePreset> {
        val checkpoint = KokoroRu.checkpointFor(narratorSpeaker)
        if (checkpoint !in installed) return emptyList()
        return kokoroRu.filter { KokoroRu.checkpointFor(it.choice.speaker) == checkpoint }
    }

    const val VOSK_SPEAKERS = 57

    /**
     * Vosk TTS 0.10 speakers that are men, by speaker id; the rest are women. The model names its
     * speakers after the people recorded, so the reader sees numbers only. Gender comes from those
     * names and, for three without one, from the measured pitch (tools/voices, 2026-10-01).
     */
    private val voskMen = setOf(
        0, 3, 7, 8, 10, 12, 13, 14, 17, 20, 21, 23, 25, 26, 27, 28, 30, 31, 32, 34, 35, 37, 39, 40, 41,
        43, 45, 47, 50, 52, 54, 55, 56,
    )

    /** The most natural voices of each gender by UTMOS on the test passage. */
    private val voskRecommended = listOf(28, 47, 34, 21, 49, 2, 48, 15)

    // Register and pace follow the comparison passage measured in docs/VOICE_CANDIDATES.md.
    private val voskTimbres = mapOf(
        28 to ("Ровный низкий тембр, отчётливая дикция" to listOf("Дикторский", "Глубокий")),
        47 to ("Низкий тёплый тембр, чуть более быстрый темп" to listOf("Тёплый", "Спокойный")),
        34 to ("Собранный голос с ясными согласными" to listOf("Чёткий")),
        21 to ("Плотный тембр и размеренное фразирование" to listOf("Спокойный", "Выразительный")),
        49 to ("Мягкий голос с плавными переходами" to listOf("Мягкий", "Тёплый")),
        2 to ("Светлый тембр, ясно выделяет слова" to listOf("Чёткий", "Живой")),
        48 to ("Мягкая подача, чуть более быстрый темп" to listOf("Спокойный", "Мягкий")),
        15 to ("Мягкий, чуть более низкий тембр с выразительными акцентами" to listOf("Выразительный")),
        0 to ("Сдержанная подача, средний регистр" to listOf("Спокойный")),
        1 to ("Лёгкий тембр и мягкие согласные" to listOf("Мягкий")),
        3 to ("Более высокий мужской регистр, чёткие окончания" to listOf("Чёткий")),
        4 to ("Светлый тембр, негромкие акценты" to listOf("Спокойный")),
        5 to ("Тёплый низкий регистр, быстрый темп" to listOf("Тёплый")),
        6 to ("Низкий женский регистр и неторопливая речь" to listOf("Глубокий", "Спокойный")),
        7 to ("Плотный голос с уверенной подачей" to listOf("Дикторский")),
        8 to ("Неторопливый голос с плавным фразированием" to listOf("Спокойный", "Мягкий")),
        9 to ("Ясный тембр и ровный ритм" to listOf("Чёткий")),
        10 to ("Очень низкий голос с быстрым разговорным темпом" to listOf("Глубокий", "Живой")),
        11 to ("Бархатистые окончания и плавная речь" to listOf("Тёплый", "Мягкий")),
        12 to ("Низкий тембр и собранная подача" to listOf("Глубокий")),
    )

    fun voskIsMale(speaker: Int): Boolean = speaker in voskMen

    /** Recommended voices first, then men and women by number. */
    val vosk: List<VoicePreset> = (voskRecommended + (0 until VOSK_SPEAKERS)
        .filterNot { it in voskRecommended }.sortedBy { it !in voskMen })
        .map { sid ->
            val male = sid in voskMen
            VoicePreset(
                choice = VoiceChoice(VoiceEngine.VOSK, sid),
                title = "${if (male) "Мужской" else "Женский"} №$sid",
                description = voskTimbres[sid]?.first ?: "Vosk · ${if (male) "мужской" else "женский"}",
                recommended = sid in voskRecommended,
                isMale = male,
                tags = voskTimbres[sid]?.second.orEmpty(),
            )
        }

    fun voskAutoCastPool(male: Boolean): List<VoiceChoice> =
        vosk.filter { it.isMale == male }.map { it.choice }

    fun roleVoicesFor(
        narrator: VoiceChoice,
        installedModels: Set<SpeechModel>,
        systemVoices: List<SystemVoiceInfo> = emptyList(),
    ): List<RoleVoice> {
        val presets = when (narrator.engine) {
            VoiceEngine.VOSK -> vosk
            VoiceEngine.SUPERTONIC -> supertonic
            VoiceEngine.KOKORO -> kokoro
            VoiceEngine.KOKORO_RU -> kokoroRuRoleVoices(narrator.speaker, installedModels)
            VoiceEngine.SYSTEM -> return systemVoices.filter { it.enginePackage == narrator.enginePackage }
                .map { RoleVoice(VoiceChoice(VoiceEngine.SYSTEM, enginePackage = it.enginePackage, voiceName = it.name),
                    it.name, SystemVoices.gender(it)) }
        }
        return presets.map { preset ->
            RoleVoice(preset.choice, preset.title, preset.isMale?.let { if (it) SpeechRole.MALE else SpeechRole.FEMALE })
        }
    }

    fun presetTitle(choice: VoiceChoice): String? =
        (supertonic + kokoro + kokoroRu + vosk).firstOrNull { it.choice == choice }?.let {
            when (choice.engine) {
                VoiceEngine.SUPERTONIC -> "Supertonic · ${it.title}"
                VoiceEngine.KOKORO -> "Kokoro · ${it.title}"
                VoiceEngine.KOKORO_RU -> "Kokoro RU · ${it.title}"
                VoiceEngine.VOSK -> "Vosk · ${it.title}"
                VoiceEngine.SYSTEM -> it.title
            }
        }
}

/** How characters' lines are voiced in one language. */
enum class DialogueMode { OFF, SINGLE, BY_GENDER, AUTO_CAST }

data class DialogueVoices(
    val mode: DialogueMode = DialogueMode.OFF,
    /** Every character's line, in [DialogueMode.SINGLE]. */
    val single: VoiceChoice? = null,
    val male: VoiceChoice? = null,
    val female: VoiceChoice? = null,
) {
    /** A line whose speaker is unknown stays with the narrator rather than risk the wrong gender. */
    fun voiceFor(role: SpeechRole, narrator: VoiceChoice): VoiceChoice = when (mode) {
        DialogueMode.OFF -> narrator
        DialogueMode.SINGLE -> if (role == SpeechRole.NARRATOR) narrator else single ?: narrator
        DialogueMode.BY_GENDER, DialogueMode.AUTO_CAST -> when (role) {
            SpeechRole.MALE -> male ?: narrator
            SpeechRole.FEMALE -> female ?: narrator
            else -> narrator
        }
    }

    fun voiceFor(
        role: SpeechRole,
        narrator: VoiceChoice,
        characterKey: String?,
        characterVoices: Map<String, VoiceChoice>,
    ): VoiceChoice {
        if (mode == DialogueMode.OFF || role == SpeechRole.NARRATOR) return narrator
        if (characterKey != null && (mode == DialogueMode.AUTO_CAST || mode == DialogueMode.BY_GENDER)) {
            characterVoices[characterKey]?.let { return it }
        }
        return voiceFor(role, narrator)
    }

    /**
     * The same mode with voices that sound apart: a character voice that is the narrator's, or not
     * one of [options], is replaced by the first voice of the right gender that nobody else uses.
     * [narrator] is the voice narration really sounds with — for an engine's default, the voice
     * behind it.
     */
    fun withDistinctVoices(options: List<RoleVoice>, narrator: VoiceChoice): DialogueVoices {
        fun kept(choice: VoiceChoice?, vararg taken: VoiceChoice?) =
            choice?.takeIf { picked -> options.any { it.choice == picked } && picked !in taken }
        fun pick(gender: SpeechRole?, vararg taken: VoiceChoice?) =
            options.firstOrNull { (gender == null || it.gender == gender) && it.choice !in taken }?.choice
        return when (mode) {
            DialogueMode.OFF -> this
            DialogueMode.SINGLE -> copy(single = kept(single, narrator) ?: pick(null, narrator))
            DialogueMode.BY_GENDER, DialogueMode.AUTO_CAST -> {
                val man = kept(male, narrator) ?: pick(SpeechRole.MALE, narrator)
                copy(male = man, female = kept(female, narrator, man) ?: pick(SpeechRole.FEMALE, narrator, man))
            }
        }
    }

    /**
     * Character voices that sound like the narrator, so their lines would not stand out: [SpeechRole.MALE]
     * and [SpeechRole.FEMALE] by role, [SpeechRole.SPEECH] for the one voice of every line.
     */
    fun sameAsNarrator(narrator: VoiceChoice): List<SpeechRole> = when (mode) {
        DialogueMode.OFF -> emptyList()
        DialogueMode.SINGLE -> listOfNotNull(SpeechRole.SPEECH.takeIf { single == null || single == narrator })
        DialogueMode.BY_GENDER, DialogueMode.AUTO_CAST -> listOfNotNull(
            SpeechRole.MALE.takeIf { male == null || male == narrator },
            SpeechRole.FEMALE.takeIf { female == null || female == narrator },
        )
    }
}

/** A voice that can read characters' lines, with its gender when the voice's name tells it. */
data class RoleVoice(val choice: VoiceChoice, val title: String, val gender: SpeechRole?)

/** How strongly characters' lines show their [SpeechTone]: «Эмоции в репликах». */
enum class EmotionLevel(val strength: Float) { OFF(0f), SUBTLE(0.5f), VIVID(1f) }

enum class AudioProfile { NEUTRAL, WARM, SPEAKER }

/** Narration preferences shared by the reader UI and the playback service. */
data class SpeechSettings(
    val russianVoice: VoiceChoice,
    val englishVoice: VoiceChoice,
    val speed: Float,
    val pauseScale: Float,
    val supertonicSteps: Int,
    val preferFullModels: Boolean,
    val russianDialogue: DialogueVoices = DialogueVoices(),
    val englishDialogue: DialogueVoices = DialogueVoices(),
    val emotions: EmotionLevel = EmotionLevel.OFF,
    val audioProfile: AudioProfile = AudioProfile.NEUTRAL,
    val favoriteVoices: Set<String> = emptySet(),
) {
    fun voiceFor(language: String): VoiceChoice = if (language == "en") englishVoice else russianVoice

    fun dialogueFor(language: String): DialogueVoices = if (language == "en") englishDialogue else russianDialogue

    /** The voice for a segment: the narrator, or a character voice when dialogue voices are on. */
    fun voiceFor(language: String, role: SpeechRole): VoiceChoice = dialogueFor(language).voiceFor(role, voiceFor(language))

    /** How a segment sounds: a character's line with its tone when emotions are on, anything else plainly. */
    fun prosodyFor(segment: SpeechSegment): Prosody =
        if (segment.role == SpeechRole.NARRATOR) Prosody.NEUTRAL else segment.tone.prosody(emotions.strength)

    /** Some language reads characters' lines with voices of their own. */
    val voicesCharacters: Boolean
        get() = russianDialogue.mode != DialogueMode.OFF || englishDialogue.mode != DialogueMode.OFF

    /** Characters' lines are cut into their own segments only when they are voiced apart or show emotions. */
    val splitsDialogue: Boolean
        get() = voicesCharacters || emotions != EmotionLevel.OFF

    companion object {
        private const val PREFS = "reader"

        fun load(context: Context): SpeechSettings {
            val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            // Older builds stored one Supertonic speaker for every language.
            val legacySpeaker = prefs.getInt("voiceId", 0).coerceIn(0, 9)
            val russian = VoiceChoice.decode(prefs.getString("voiceRu", null))
                ?: VoiceChoice(VoiceEngine.SUPERTONIC, legacySpeaker)
            val english = VoiceChoice.decode(prefs.getString("voiceEn", null))
                ?: if (SpeechModels.isInstalled(context, SpeechModel.KOKORO) ||
                    SpeechModels.isInstalled(context, SpeechModel.KOKORO_FULL)
                ) {
                    VoiceChoice(VoiceEngine.KOKORO, 3)
                } else {
                    VoiceChoice(VoiceEngine.SUPERTONIC, legacySpeaker)
                }
            return SpeechSettings(
                russianVoice = russian,
                englishVoice = english,
                speed = prefs.getFloat("speechSpeed", 1f).coerceIn(0.5f, 2.5f),
                pauseScale = prefs.getFloat("pauseScale", 1f).coerceIn(0.4f, 2f),
                supertonicSteps = prefs.getInt("supertonicSteps", 10).coerceIn(4, 32),
                preferFullModels = prefs.getBoolean("preferFullVoice", true),
                russianDialogue = loadDialogue(prefs, "Ru"),
                englishDialogue = loadDialogue(prefs, "En"),
                emotions = runCatching { EmotionLevel.valueOf(prefs.getString("emotions", null) ?: "OFF") }
                    .getOrDefault(EmotionLevel.OFF),
                audioProfile = runCatching { AudioProfile.valueOf(prefs.getString("audioProfile", null).orEmpty()) }
                    .getOrDefault(AudioProfile.NEUTRAL),
                favoriteVoices = prefs.getStringSet("favoriteVoices", null)?.toSet().orEmpty(),
            )
        }

        private fun loadDialogue(prefs: android.content.SharedPreferences, suffix: String) = DialogueVoices(
            mode = runCatching { DialogueMode.valueOf(prefs.getString("dialogueMode$suffix", null) ?: "OFF") }
                .getOrDefault(DialogueMode.OFF),
            single = VoiceChoice.decode(prefs.getString("dialogueVoice$suffix", null)),
            male = VoiceChoice.decode(prefs.getString("dialogueMale$suffix", null)),
            female = VoiceChoice.decode(prefs.getString("dialogueFemale$suffix", null)),
        )

        private fun android.content.SharedPreferences.Editor.putDialogue(suffix: String, dialogue: DialogueVoices) = apply {
            putString("dialogueMode$suffix", dialogue.mode.name)
            putString("dialogueVoice$suffix", dialogue.single?.encode())
            putString("dialogueMale$suffix", dialogue.male?.encode())
            putString("dialogueFemale$suffix", dialogue.female?.encode())
        }

        fun save(context: Context, settings: SpeechSettings) {
            context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString("voiceRu", settings.russianVoice.encode())
                .putString("voiceEn", settings.englishVoice.encode())
                .putFloat("speechSpeed", settings.speed)
                .putFloat("pauseScale", settings.pauseScale)
                .putInt("supertonicSteps", settings.supertonicSteps)
                .putBoolean("preferFullVoice", settings.preferFullModels)
                .putDialogue("Ru", settings.russianDialogue)
                .putDialogue("En", settings.englishDialogue)
                .putString("emotions", settings.emotions.name)
                .putString("audioProfile", settings.audioProfile.name)
                .putStringSet("favoriteVoices", settings.favoriteVoices.toSet())
                .apply()
        }
    }
}
