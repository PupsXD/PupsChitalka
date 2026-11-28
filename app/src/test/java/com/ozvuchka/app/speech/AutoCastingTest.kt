package com.ozvuchka.app.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoCastingTest {
    private fun lines(paragraphs: List<String>, cast: Cast = Cast.learn(paragraphs)) =
        chapterSegments(0, null, paragraphs, splitDialogue = true, cast = cast)
            .filter { it.role != SpeechRole.NARRATOR }

    @Test
    fun separateRussianAndEnglishSpeakersAreNamedWithinOneParagraph() {
        val russian = lines(listOf("«— Привет, — сказал Иван. — Здравствуй, — ответила Маша.»"))
        assertEquals(listOf("Привет,", "Здравствуй,"), russian.map { it.text })
        assertEquals(listOf("иван", "маша"), russian.map { it.speakerKey })
        assertEquals(listOf("Иван", "Маша"), russian.map { it.speakerName })
        assertEquals(listOf(SpeechRole.MALE, SpeechRole.FEMALE), russian.map { it.role })
        val leadsIntoSpeech = lines(listOf("— Привет! — Иван закричал. Маша ответила: — Здравствуй!"))
        assertEquals(listOf("иван", "маша"), leadsIntoSpeech.map { it.speakerKey })
        val tones = lines(listOf("— СТОЙ! — рявкнул Иван. — Сейчас, — сказала Маша."))
        assertEquals(listOf(SpeechTone.ANGRY, SpeechTone.NEUTRAL), tones.map { it.tone })

        val english = lines(listOf("“Hello,” John said. “Hi,” Mary replied."))
        assertEquals(listOf("Hello,", "Hi,"), english.map { it.text })
        assertEquals(listOf("john", "mary"), english.map { it.speakerKey })
        assertEquals(listOf("John", "Mary"), english.map { it.speakerName })
        assertEquals(listOf(SpeechRole.MALE, SpeechRole.FEMALE), english.map { it.role })
    }

    @Test
    fun aSingleInterruptedLineKeepsItsSpeaker() {
        val speech = lines(listOf("— Иди, — прошептала Маша, — пока нас не увидели."))
        assertEquals(listOf("маша", "маша"), speech.map { it.speakerKey })
        assertEquals(listOf(SpeechTone.WHISPER, SpeechTone.WHISPER), speech.map { it.tone })
    }

    @Test
    fun firstPersonVotesComeFromNarrationAndRespectDominance() {
        val narration = listOf("Я вошла в комнату.", "Я устала.", "Я была готова.", "Я был уверен.")
        val dialogue = listOf("— Я пришёл! — сказал Иван.", "Я говорю: — Всё хорошо.")
        val cast = Cast.learn(narration + dialogue)
        assertEquals(SpeechRole.FEMALE, cast.protagonistGender)
        val speech = lines(narration + dialogue, cast)
        assertEquals(SpeechRole.FEMALE, speech.last().role)
        assertNull(speech.last().speakerKey)
        assertEquals(SpeechRole.MALE, Cast.learn(listOf("Я был уверен.")).protagonistGender)
        assertNull(Cast.learn(listOf("Я вошла. Я был уверен.")).protagonistGender)
        assertNull(Cast.learn(listOf("— Я устала, — сказала Маша.")).protagonistGender)
    }

    @Test
    fun firstPersonAttributionsKeepTheProtagonistDistinctFromNamedSpeakers() {
        val speech = lines(listOf(
            "Маша кивнула.",
            "— Всё в порядке, — сказала Маша.",
            "— Не верится, — подумала я.",
            "— Точно, — сказал я.",
        ))
        assertEquals(listOf(SpeechRole.FEMALE, SpeechRole.FEMALE, SpeechRole.MALE), speech.map { it.role })
        assertEquals(listOf("маша", null, null), speech.map { it.speakerKey })
        assertEquals(SpeechTone.THOUGHT, speech[1].tone)
    }

    private fun vosk(id: Int) = VoiceChoice(VoiceEngine.VOSK, id)

    @Test
    fun deterministicCastingUsesMentionOrderSkipsNarratorAndReservesOverrides() {
        val cast = Cast.learn(listOf(
            "Иван сказал. Иван кивнул. Иван вернулся. Иван ушёл. Иван задумался.",
            "Пётр сказал. Пётр кивнул. Пётр вернулся.",
            "Дмитрий ответил. Дмитрий улыбнулся.",
            "Андрей сказал.",
            "Маша сказала. Маша вернулась.",
            "Квим здесь.",
        )).withVoiceChoices(mapOf(" ПЁТР " to vosk(34), "Редкий" to vosk(21)))
        val pool = listOf(
            RoleVoice(vosk(28), "narrator", SpeechRole.MALE),
            RoleVoice(vosk(34), "manual", SpeechRole.MALE),
            RoleVoice(vosk(47), "first free", SpeechRole.MALE),
            RoleVoice(vosk(21), "second manual", SpeechRole.MALE),
            RoleVoice(vosk(0), "second free", SpeechRole.MALE),
            RoleVoice(vosk(49), "first woman", SpeechRole.FEMALE),
        )
        val expected = mapOf("петр" to vosk(34), "редкий" to vosk(21), "иван" to vosk(47),
            "дмитрий" to vosk(0), "андрей" to vosk(34), "маша" to vosk(49))
        assertEquals(expected, cast.assignVoices(vosk(28), pool))
        assertEquals(expected, cast.assignVoices(vosk(28), pool))
        assertEquals(vosk(34), cast.voiceOf(" Пётр "))
        assertEquals(vosk(21), cast.members().first { it.key == "редкий" }.voice)
        assertNull(cast.voiceOf("иван"))
    }

    @Test
    fun roleVoicePoolsKeepCheckpointAndEngineBoundaries() {
        assertEquals(listOf(28, 47, 34, 21), VoiceCatalog.voskAutoCastPool(true).take(4).map { it.speaker })
        assertEquals(listOf(49, 2, 48, 15), VoiceCatalog.voskAutoCastPool(false).take(4).map { it.speaker })
        assertEquals(57, VoiceCatalog.roleVoicesFor(vosk(28), setOf(SpeechModel.VOSK)).size)
        assertTrue(VoiceCatalog.vosk.count { it.tags.isNotEmpty() } >= 20)
        assertEquals(10, VoiceCatalog.roleVoicesFor(VoiceChoice(VoiceEngine.SUPERTONIC), emptySet()).size)
        assertEquals(11, VoiceCatalog.roleVoicesFor(VoiceChoice(VoiceEngine.KOKORO), emptySet()).size)
        assertEquals(listOf(KokoroRu.SVETA, KokoroRu.MASHA),
            VoiceCatalog.roleVoicesFor(VoiceChoice(VoiceEngine.KOKORO_RU, KokoroRu.SVETA),
                setOf(SpeechModel.KOKORO_RU, SpeechModel.KOKORO_RU_DIMA)).map { it.choice.speaker })
        val system = SystemVoiceInfo(VoiceCatalog.RUVOICE_PACKAGE, "RuVoice", "aidar", "ru", false, false, 100)
        assertEquals(listOf(RoleVoice(VoiceChoice(VoiceEngine.SYSTEM,
            enginePackage = VoiceCatalog.RUVOICE_PACKAGE, voiceName = "aidar"), "aidar", SpeechRole.MALE)),
            VoiceCatalog.roleVoicesFor(VoiceChoice(VoiceEngine.SYSTEM, enginePackage = VoiceCatalog.RUVOICE_PACKAGE),
                emptySet(), listOf(system, system.copy(enginePackage = "other"))))
    }

    @Test
    fun characterVoiceOverridesAffectNamedRolesInGenderModesOnly() {
        val narrator = vosk(28)
        val assigned = mapOf("иван" to vosk(47))
        val auto = DialogueVoices(DialogueMode.AUTO_CAST, male = vosk(34))
        assertEquals(vosk(47), auto.voiceFor(SpeechRole.SPEECH, narrator, "иван", assigned))
        assertEquals(vosk(34), auto.voiceFor(SpeechRole.MALE, narrator))
        assertEquals(narrator, auto.voiceFor(SpeechRole.NARRATOR, narrator, "иван", assigned))
        assertEquals(vosk(47), auto.copy(mode = DialogueMode.BY_GENDER).voiceFor(SpeechRole.MALE, narrator, "иван", assigned))
        assertEquals(narrator, auto.copy(mode = DialogueMode.OFF).voiceFor(SpeechRole.MALE, narrator, "иван", assigned))
    }
}
