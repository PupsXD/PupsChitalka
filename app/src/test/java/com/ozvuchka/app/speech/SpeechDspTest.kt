package com.ozvuchka.app.speech

import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechDspTest {
    private val rate = 24_000

    private fun sine(hz: Double) = FloatArray(rate / 2) { i -> (0.16 * sin(2 * PI * hz * i / rate)).toFloat() }

    private fun rms(samples: FloatArray, from: Int = rate / 20, to: Int = samples.size - rate / 20) =
        sqrt((from until to).sumOf { samples[it].toDouble() * samples[it] } / (to - from))

    private fun fundamental(samples: FloatArray): Double {
        // Search around the vowel's fundamental, far from its octave and the harmonics.
        val start = rate / 8
        val end = samples.size - start
        val best = (rate / 200..rate / 125).maxBy { lag ->
            var dot = 0.0
            var first = 0.0
            var second = 0.0
            for (i in start until end) {
                val x = samples[i].toDouble()
                val y = samples[i + lag].toDouble()
                dot += x * y
                first += x * x
                second += y * y
            }
            dot / sqrt(first * second)
        }
        return rate.toDouble() / best
    }

    @Test
    fun psolaMovesFundamentalInBothDirectionsAndKeepsLengthAndLevel() {
        val f0 = 160.0
        val vowel = FloatArray(rate / 2) { i ->
            val phase = 2 * PI * f0 * i / rate
            (0.22 * sin(phase) + 0.14 * sin(phase * 2) + 0.09 * sin(phase * 5) +
                0.06 * sin(phase * 8)).toFloat()
        }
        assertEquals(f0, fundamental(vowel), 0.1)
        for (ratio in listOf(1.08f, 0.94f, 0.85f, 1.18f)) {
            val output = PitchShifter.shift(vowel, rate, ratio)
            assertEquals(vowel.size, output.size)
            assertEquals("F0 at $ratio", f0 * ratio, fundamental(output), 1.8)
            assertTrue(output.all { it.isFinite() && it in -1f..1f })
            assertTrue("RMS at $ratio", rms(output) / rms(vowel) in 0.68..1.20)
        }
    }

    @Test
    fun psolaKeepsUnvoicedNoiseAndSilence() {
        val rng = Random(17)
        val noise = FloatArray(rate / 3) { (rng.nextFloat() - 0.5f) / 5f }
        assertArrayEquals(noise, PitchShifter.shift(noise, rate, 1.08f), 0f)
        val silence = FloatArray(rate / 3)
        assertArrayEquals(silence, PitchShifter.shift(silence, rate, 0.94f), 0f)
        val broken = floatArrayOf(Float.NaN, Float.NEGATIVE_INFINITY, Float.MAX_VALUE)
        assertArrayEquals(floatArrayOf(0f, 0f, 1f), PitchShifter.shift(broken, rate, 1.08f), 0f)
        val mixed = sine(160.0) + noise + sine(160.0)
        val shifted = PitchShifter.shift(mixed, rate, 1.08f)
        assertTrue(shifted.all { it.isFinite() })
        val middle = mixed.size / 2
        val span = (rate * 0.04).roundToInt()
        assertArrayEquals(mixed.copyOfRange(middle - span, middle + span),
            shifted.copyOfRange(middle - span, middle + span), 0f)
    }

    private fun eqAt(hz: Double, profile: AudioProfile): Double {
        val input = sine(hz)
        val output = input.copyOf()
        NarratorEq.apply(output, rate, profile)
        return 20 * kotlin.math.log10(rms(output) / rms(input))
    }

    @Test
    fun audioProfilesCutRumbleAndShapeTheIntendedBands() {
        for (profile in AudioProfile.entries) assertTrue("$profile should cut rumble", eqAt(24.0, profile) < -15)
        assertEquals(0.0, eqAt(220.0, AudioProfile.NEUTRAL), 0.1)
        assertEquals(1.2, eqAt(220.0, AudioProfile.WARM), 0.12)
        assertEquals(0.0, eqAt(9000.0, AudioProfile.NEUTRAL), 0.08)
        assertTrue(eqAt(9000.0, AudioProfile.WARM) < -1)
        assertTrue(eqAt(9000.0, AudioProfile.SPEAKER) > 1)
    }

    private fun emotionAt(hz: Double, tone: SpeechTone, strength: Float): Double {
        val input = sine(hz)
        val output = input.copyOf()
        EmotionFilter.apply(output, rate, tone, strength)
        return 20 * kotlin.math.log10(rms(output) / rms(input))
    }

    @Test
    fun emotionFiltersHaveDifferentFrequencyResponsesAndScaleWithStrength() {
        assertEquals(-2.5, emotionAt(400.0, SpeechTone.WHISPER, 1f), 0.15)
        assertTrue(emotionAt(6000.0, SpeechTone.WHISPER, 1f) > 1)
        assertTrue(emotionAt(6000.0, SpeechTone.THOUGHT, 1f) < -2.5)
        assertEquals(emotionAt(6000.0, SpeechTone.THOUGHT, 1f) / 2,
            emotionAt(6000.0, SpeechTone.THOUGHT, 0.5f), 0.05)
        assertEquals(-1.8, emotionAt(280.0, SpeechTone.COLD, 1f), 0.12)
        assertTrue(emotionAt(2400.0, SpeechTone.COLD, 1f) > 0.8)
        val disabled = sine(400.0)
        EmotionFilter.apply(disabled, rate, SpeechTone.WHISPER, 0f)
        assertArrayEquals(sine(400.0), disabled, 0f)
    }

    @Test
    fun emotionalSegmentsNeverChangeTheNeutralVoiceAverage() {
        val calibrated = LoudnessMatcher(targetRms = 0.1f)
        assertEquals(1f, calibrated.gainFor("cast", 0.1f), 0.0001f)
        assertEquals(1f, calibrated.gainFor("cast", 0.4f, updateAverage = false), 0.0001f)
        assertEquals(1f, calibrated.gainFor("cast", 0.02f, updateAverage = false), 0.0001f)
        assertEquals(0.1f / 0.12f, calibrated.gainFor("cast", 0.2f), 0.0001f)
        calibrated.gainFor("new", 0.4f, updateAverage = false)
        assertEquals(1f, calibrated.gainFor("new", 0.1f), 0.0001f)
    }
}
