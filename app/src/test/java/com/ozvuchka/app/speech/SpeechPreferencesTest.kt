package com.ozvuchka.app.speech

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SpeechPreferencesTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext()

    @Test
    fun settingsPersistAudioProfileFavoredVoicesAndAutoCast() {
        val initial = SpeechSettings.load(context)
        assertEquals(AudioProfile.NEUTRAL, initial.audioProfile)
        assertTrue(initial.favoriteVoices.isEmpty())
        val updated = initial.copy(audioProfile = AudioProfile.WARM,
            favoriteVoices = setOf("vosk:28", "kokoroRu:1"),
            russianDialogue = DialogueVoices(DialogueMode.AUTO_CAST))
        SpeechSettings.save(context, updated)
        assertEquals(updated, SpeechSettings.load(context))
    }

    @Test
    fun clearingOneBookRemovesGenderAndVoiceChoicesOnlyForThatBook() {
        val voice = VoiceChoice(VoiceEngine.VOSK, 17)
        val second = VoiceChoice(VoiceEngine.VOSK, 28)
        CastStore.choose(context, "first", "Алёна", SpeechRole.FEMALE)
        CastStore.chooseVoice(context, "first", "  Алёна ", voice)
        CastStore.chooseVoice(context, "first", "Иван", second)
        CastStore.chooseVoice(context, "second", "Алёна", second)
        assertEquals(mapOf("алена" to voice, "иван" to second), CastStore.voiceChoices(context, "first"))
        CastStore.chooseVoice(context, "first", " Алена ", null)
        assertEquals(mapOf("иван" to second), CastStore.voiceChoices(context, "first"))
        assertEquals(mapOf("алена" to SpeechRole.FEMALE), CastStore.choices(context, "first"))
        CastStore.clearBook(context, "first")
        assertTrue(CastStore.voiceChoices(context, "first").isEmpty())
        assertTrue(CastStore.choices(context, "first").isEmpty())
        assertEquals(mapOf("алена" to second), CastStore.voiceChoices(context, "second"))
    }

    @Test
    fun installedSizeCountsNestedFilesAndReturnsZeroForAnAbsentModel() {
        val model = SpeechModel.KOKORO_RU
        val directory = SpeechModels.directory(context, model)
        assertFalse(directory.exists())
        assertEquals(0L, SpeechModels.installedSizeBytes(context, model))
        val nested = File(directory, "nested")
        assertTrue(nested.mkdirs())
        File(directory, "model.onnx").writeBytes(ByteArray(321))
        File(nested, "voices.bin").writeBytes(ByteArray(85))
        File(nested, "empty").writeBytes(ByteArray(0))
        assertEquals(406L, SpeechModels.installedSizeBytes(context, model))
    }
}
