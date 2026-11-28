package com.ozvuchka.app.speech

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeechModelSpaceTest {
    @Test
    fun diskBudgetIncludesModelSpecificStagingAndVoskUpgradeSpace() {
        val mib = 1024L * 1024L
        val expected = mapOf(
            SpeechModel.VOSK to 2400L,
            SpeechModel.SUPERTONIC_FULL to 900L,
            SpeechModel.KOKORO_FULL to 800L,
            SpeechModel.KOKORO_RU to 750L,
            SpeechModel.KOKORO_RU_DIMA to 750L,
            SpeechModel.SUPERTONIC to 350L,
            SpeechModel.KOKORO to 350L,
        )
        assertEquals(expected.mapValues { it.value * mib },
            SpeechModel.entries.associateWith { SpeechModels.requiredFreeBytes(it) })
        assertEquals(500L * mib, SpeechModels.requiredFreeBytes(SpeechModel.VOSK, upgrade = true))
    }
}
