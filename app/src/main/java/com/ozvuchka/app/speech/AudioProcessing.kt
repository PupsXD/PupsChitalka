package com.ozvuchka.app.speech

import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * A spoken word: the audio frame where it starts and its [start, end) range in a text. Engines
 * report ranges in the synthesized text; the player turns them into paragraph offsets.
 */
data class WordMark(val frame: Int, val start: Int, val end: Int)

/**
 * Mono float audio as produced by every synthesizer, with word starts if the engine reports them.
 * [speedUp] above 1 asks to play it that much faster than [sampleRate], which raises its pitch. Such a
 * shift drags the formants along with it, so neural voices no longer ask for one: they take the pace alone.
 */
class SynthesizedAudio(
    val samples: FloatArray,
    val sampleRate: Int,
    val words: List<WordMark> = emptyList(),
    val speedUp: Float = 1f,
)

/**
 * Band-limited resampler (Kaiser-windowed sinc). Voices come at 22.05, 24, 44.1 or 48 kHz and
 * are played through one continuous AudioTrack, so a switch between engines must not change pitch
 * or add aliasing.
 */
internal object Resampler {
    private const val ZERO_CROSSINGS = 16
    private const val TABLE_RESOLUTION = 256
    private const val KAISER_BETA = 8.6

    private val table: FloatArray by lazy {
        val size = ZERO_CROSSINGS * TABLE_RESOLUTION + 1
        val denominator = besselI0(KAISER_BETA)
        FloatArray(size) { index ->
            val x = index.toDouble() / TABLE_RESOLUTION
            val sinc = if (x == 0.0) 1.0 else sin(PI * x) / (PI * x)
            val ratio = x / ZERO_CROSSINGS
            val window = besselI0(KAISER_BETA * sqrt(max(0.0, 1.0 - ratio * ratio))) / denominator
            (sinc * window).toFloat()
        }
    }

    fun resample(input: FloatArray, fromRate: Int, toRate: Int): FloatArray {
        if (fromRate == toRate || input.isEmpty()) return input
        require(fromRate > 0 && toRate > 0)
        val step = fromRate.toDouble() / toRate
        // Downsampling lowers the cutoff to the new Nyquist frequency.
        val cutoff = min(1.0, toRate.toDouble() / fromRate) * 0.97
        val outputLength = floor(input.size / step).toInt().coerceAtLeast(1)
        val output = FloatArray(outputLength)
        val radius = ZERO_CROSSINGS / cutoff
        val kernel = table
        for (n in 0 until outputLength) {
            val position = n * step
            val first = max(0, (position - radius).toInt() + 1)
            val last = min(input.size - 1, (position + radius).toInt())
            var sum = 0.0
            var index = first
            while (index <= last) {
                val distance = abs(position - index) * cutoff * TABLE_RESOLUTION
                val tableIndex = distance.toInt()
                if (tableIndex < kernel.size - 1) {
                    val fraction = (distance - tableIndex).toFloat()
                    val weight = kernel[tableIndex] + (kernel[tableIndex + 1] - kernel[tableIndex]) * fraction
                    sum += input[index] * weight
                }
                index++
            }
            output[n] = (sum * cutoff).toFloat()
        }
        return output
    }

    private fun besselI0(x: Double): Double {
        var sum = 1.0
        var term = 1.0
        val half = x / 2
        var k = 1
        while (k < 50) {
            term *= (half / k) * (half / k)
            sum += term
            if (term < 1e-12 * sum) break
            k++
        }
        return sum
    }
}

internal object AudioShaping {
    /**
     * Removes leading and trailing silence, keeping a short margin so soft consonants survive.
     * The player adds its own, consistent pauses between sentences.
     */
    fun trimSilence(samples: FloatArray, sampleRate: Int, threshold: Float = 0.004f, marginMs: Int = 35): FloatArray {
        val bounds = speechBounds(samples, sampleRate, threshold, marginMs)
        if (bounds.isEmpty()) return FloatArray(0)
        if (bounds.first == 0 && bounds.last == samples.lastIndex) return samples
        return samples.copyOfRange(bounds.first, bounds.last + 1)
    }

    /** The range [trimSilence] keeps; empty when there is no sound at all. */
    fun speechBounds(samples: FloatArray, sampleRate: Int, threshold: Float = 0.004f, marginMs: Int = 35): IntRange {
        if (samples.isEmpty()) return IntRange.EMPTY
        val window = (sampleRate / 200).coerceAtLeast(1) // 5 ms
        fun loud(from: Int): Boolean {
            val end = min(samples.size, from + window)
            var peak = 0f
            for (i in from until end) peak = max(peak, abs(samples[i]))
            return peak > threshold
        }
        var start = 0
        while (start < samples.size && !loud(start)) start += window
        if (start >= samples.size) return IntRange.EMPTY
        var end = samples.size
        while (end > start && !loud(max(start, end - window))) end -= window
        val margin = sampleRate * marginMs / 1000
        return max(0, start - margin) until min(samples.size, end + margin)
    }

    /** RMS over 20 ms frames that are clearly voiced, so pauses do not dilute the estimate. */
    fun speechRms(samples: FloatArray, sampleRate: Int): Float {
        val frame = (sampleRate / 50).coerceAtLeast(1)
        var energy = 0.0
        var count = 0L
        var start = 0
        while (start < samples.size) {
            val end = min(samples.size, start + frame)
            var frameEnergy = 0.0
            for (i in start until end) frameEnergy += samples[i] * samples[i]
            val frameRms = sqrt(frameEnergy / (end - start))
            if (frameRms > 0.01) {
                energy += frameEnergy
                count += end - start
            }
            start = end
        }
        return if (count == 0L) 0f else sqrt(energy / count).toFloat()
    }

    /** Applies gain with a soft knee above -1 dBFS instead of hard clipping. */
    fun applyGain(samples: FloatArray, gain: Float) {
        for (i in samples.indices) {
            val x = samples[i] * gain
            val magnitude = abs(x)
            samples[i] = if (magnitude <= 0.89f) {
                x
            } else {
                val limited = 0.89f + 0.1f * tanh((magnitude - 0.89f) / 0.1f).toFloat()
                if (x < 0) -limited else limited
            }
        }
    }

    /** Short fades prevent clicks where trimmed audio meets silence or another voice. */
    fun fadeEdges(samples: FloatArray, sampleRate: Int, fadeMs: Int = 6) {
        val length = min(samples.size / 2, sampleRate * fadeMs / 1000)
        for (i in 0 until length) {
            val gain = i.toFloat() / length
            samples[i] *= gain
            samples[samples.size - 1 - i] *= gain
        }
    }
}

/**
 * The narrator's presence: a high-pass that takes the rumble of the room out of the voice and a small
 * shelf that lifts the consonants, so a voice from a small speaker sounds warm rather than muffled.
 * Two RBJ biquads, applied before the loudness gain, so the soft limiter still sees the final level.
 */
internal object NarratorEq {
    fun apply(samples: FloatArray, sampleRate: Int, profile: AudioProfile = AudioProfile.SPEAKER) {
        if (samples.isEmpty() || sampleRate < 1_000) return
        Biquad.highPass(75.0, sampleRate).apply(samples)
        when (profile) {
            AudioProfile.NEUTRAL -> Unit
            AudioProfile.WARM -> {
                Biquad.peaking(220.0, sampleRate, 1.2).apply(samples)
                if (sampleRate >= 16_000) Biquad.highShelf(6_000.0, sampleRate, -1.5).apply(samples)
            }
            AudioProfile.SPEAKER -> {
                if (sampleRate >= 16_000) Biquad.highShelf(6_500.0, sampleRate, 1.5).apply(samples)
            }
        }
    }
}

internal object EmotionFilter {
    fun apply(samples: FloatArray, sampleRate: Int, tone: SpeechTone, strength: Float) {
        if (samples.isEmpty() || sampleRate < 8_000 || strength <= 0f) return
        val amount = strength.coerceAtMost(1f)
        when (tone) {
            SpeechTone.WHISPER -> {
                Biquad.peaking(400.0, sampleRate, -2.5 * amount).apply(samples)
                Biquad.highShelf(2_500.0, sampleRate, 1.2 * amount).apply(samples)
            }
            SpeechTone.THOUGHT -> Biquad.highShelf(2_800.0, sampleRate, -3.0 * amount).apply(samples)
            SpeechTone.COLD -> {
                Biquad.peaking(280.0, sampleRate, -1.8 * amount).apply(samples)
                Biquad.peaking(2_400.0, sampleRate, 1.0 * amount).apply(samples)
            }
            else -> Unit
        }
    }
}

/** RBJ filters in transposed direct form II, with coefficients normalized by a0. */
private class Biquad(
    b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double,
) {
    private val b0 = b0 / a0
    private val b1 = b1 / a0
    private val b2 = b2 / a0
    private val a1 = a1 / a0
    private val a2 = a2 / a0

    fun apply(samples: FloatArray) {
        var z1 = 0.0
        var z2 = 0.0
        for (index in samples.indices) {
            val x = samples[index].toDouble()
            val y = b0 * x + z1
            z1 = b1 * x - a1 * y + z2
            z2 = b2 * x - a2 * y
            samples[index] = y.toFloat()
        }
    }

    companion object {
        fun highPass(hz: Double, rate: Int): Biquad {
            val w = 2 * PI * hz / rate
            val c = cos(w)
            val alpha = sin(w) / sqrt(2.0)
            return Biquad((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + alpha, -2 * c, 1 - alpha)
        }

        fun peaking(hz: Double, rate: Int, db: Double): Biquad {
            val w = 2 * PI * hz / rate
            val a = 10.0.pow(db / 40)
            val alpha = sin(w) / 2
            val middle = -2 * cos(w)
            return Biquad(1 + alpha * a, middle, 1 - alpha * a, 1 + alpha / a, middle, 1 - alpha / a)
        }

        fun highShelf(hz: Double, rate: Int, db: Double): Biquad {
            val w = 2 * PI * hz / rate
            val a = 10.0.pow(db / 40)
            val c = cos(w)
            val edge = sqrt(2 * a) * sin(w)
            return Biquad(
                a * ((a + 1) + (a - 1) * c + edge),
                -2 * a * ((a - 1) + (a + 1) * c),
                a * ((a + 1) + (a - 1) * c - edge),
                (a + 1) - (a - 1) * c + edge,
                2 * ((a - 1) - (a + 1) * c),
                (a + 1) - (a - 1) * c - edge,
            )
        }
    }
}

/**
 * Time-domain pitch-synchronous overlap/add. Whole waveform pulses are moved closer together or
 * further apart, so each pulse keeps its original spectrum and playback keeps its original length.
 */
internal object PitchShifter {
    fun shift(samples: FloatArray, sampleRate: Int, pitchRatio: Float): FloatArray {
        val input = if (samples.all { it in -1f..1f }) samples else FloatArray(samples.size) { i ->
            samples[i].takeIf { it.isFinite() }?.coerceIn(-1f, 1f) ?: 0f
        }
        if (sampleRate < 8_000 || !pitchRatio.isFinite() || abs(pitchRatio - 1f) < 0.001f) return input
        val ratio = pitchRatio.coerceIn(0.85f, 1.18f)
        val hop = sampleRate / 100
        if (input.size < 4 * hop) return input

        val periods = IntArray((input.size + hop - 1) / hop)
        for (frame in periods.indices) {
            periods[frame] = findPeriod(input, sampleRate, frame * hop + hop / 2)
        }
        // Fill an isolated tracking dropout only when its neighbors agree on the pitch.
        for (frame in 1 until periods.lastIndex) {
            val left = periods[frame - 1]
            val right = periods[frame + 1]
            if (periods[frame] == 0 && left > 0 && right > 0 && abs(left - right) < left / 8) {
                periods[frame] = (left + right) / 2
            }
        }

        val output = input.copyOf()
        var frame = 0
        while (frame < periods.size) {
            if (periods[frame] == 0) {
                frame++
                continue
            }
            val first = frame++
            while (frame < periods.size && periods[frame] > 0 &&
                abs(periods[frame] - periods[frame - 1]) < periods[frame - 1] / 3) frame++
            if (frame - first >= 3) {
                overlapVoiced(input, output, periods, hop, first * hop, min(input.size, frame * hop), ratio)
            }
        }
        return output
    }

    /** Normalized, mean-free autocorrelation. Short lags win ties between a period and its multiples. */
    private fun findPeriod(input: FloatArray, rate: Int, center: Int): Int {
        val stride = max(1, rate / 8_000)
        val minLag = rate / (stride * 420)
        val maxLag = rate / (stride * 55)
        val halfWindow = rate / 100
        val from = center - halfWindow
        val until = center + halfWindow
        if (from - maxLag * stride / 2 < 0 || until + maxLag * stride / 2 >= input.size) return 0
        val scores = FloatArray(maxLag + 1)
        var strongest = 0f
        for (lag in minLag..maxLag) {
            var xSum = 0f
            var ySum = 0f
            var xx = 0f
            var yy = 0f
            var xy = 0f
            var n = 0
            val delay = lag * stride
            val left = delay / 2
            for (i in from until until step stride) {
                val x = input[i - left]
                val y = input[i + delay - left]
                xSum += x
                ySum += y
                xx += x * x
                yy += y * y
                xy += x * y
                n++
            }
            val powerX = xx - xSum * xSum / n
            val powerY = yy - ySum * ySum / n
            if (min(powerX, powerY) < n * 0.000004f) continue
            val correlation = ((xy - xSum * ySum / n) / sqrt(powerX * powerY)).coerceIn(-1f, 1f)
            scores[lag] = correlation
            strongest = max(strongest, correlation)
        }
        val threshold = max(0.72f, strongest - 0.075f)
        for (lag in minLag until maxLag) {
            val peak = scores[lag]
            if (peak < threshold || peak < scores[lag - 1] || peak < scores[lag + 1]) continue
            val curvature = 2 * peak - scores[lag - 1] - scores[lag + 1]
            val fractional = if (curvature > 0f) (scores[lag + 1] - scores[lag - 1]) / (2 * curvature) else 0f
            return ((lag + fractional) * stride).roundToInt()
        }
        return 0
    }

    private fun overlapVoiced(
        input: FloatArray, output: FloatArray, periods: IntArray, hop: Int, start: Int, end: Int, ratio: Float,
    ) {
        val marks = ArrayList<Int>()
        var mark = peakNear(input, start + periods[start / hop] / 2, periods[start / hop] / 2, start, end)
        while (mark < end) {
            marks += mark
            val period = periods[mark / hop]
            if (mark + period >= end) break
            mark = peakNear(input, mark + period, period / 6, mark + 1, end)
        }
        if (marks.size < 3) return

        val sum = FloatArray(end - start)
        val weights = FloatArray(sum.size)
        var source = 0
        var target = marks.first().toFloat()
        while (target < end) {
            while (source < marks.lastIndex && target >= (marks[source] + marks[source + 1]) * 0.5f) source++
            val center = marks[source]
            val period = periods[center / hop]
            val radius = max(1, (period * 1.2f).roundToInt())
            val destination = target.roundToInt()
            val first = maxOf(-radius, start - destination, -center)
            val last = minOf(radius, end - 1 - destination, input.lastIndex - center)
            for (offset in first..last) {
                val position = offset.toFloat() / radius
                val shape = 1f - position * position
                val weight = shape * shape
                val index = destination + offset - start
                sum[index] += input[center + offset] * weight
                weights[index] += weight
            }
            target += period / ratio
        }
        for (i in sum.indices) {
            if (weights[i] < 0.01f) continue
            val mix = (min(i, sum.lastIndex - i).toFloat() / hop).coerceIn(0f, 1f)
            val dry = input[start + i]
            output[start + i] = (dry * (1 - mix) + sum[i] / weights[i] * mix).coerceIn(-1f, 1f)
        }
    }

    private fun peakNear(input: FloatArray, center: Int, radius: Int, start: Int, end: Int): Int {
        var peak = center.coerceIn(start, end - 1)
        for (i in max(start, center - radius)..min(end - 1, center + radius)) {
            if (input[i] > input[peak]) peak = i
        }
        return peak
    }
}

/**
 * Keeps each voice at a similar loudness. The gain follows a slow average per voice, so
 * a whisper stays quieter than a shout, but a quiet engine is not quieter than a loud one.
 */
internal class LoudnessMatcher(private val targetRms: Float = 0.085f) {
    private val averages = HashMap<String, Float>()

    @Synchronized
    fun gainFor(voiceKey: String, segmentRms: Float, updateAverage: Boolean = true): Float {
        val previous = averages[voiceKey]
        if (!updateAverage && previous != null) return (targetRms / previous).coerceIn(0.5f, 3.0f)
        if (!segmentRms.isFinite() || segmentRms <= 0f) return 1f
        val average = if (previous == null) segmentRms else previous * 0.8f + segmentRms * 0.2f
        if (updateAverage) averages[voiceKey] = average
        return (targetRms / average).coerceIn(0.5f, 3.0f)
    }
}

/** Reads the WAV files written by Android's TextToSpeech.synthesizeToFile into mono floats. */
internal object WavReader {
    fun read(file: File): SynthesizedAudio {
        RandomAccessFile(file, "r").use { input ->
            val header = ByteArray(12)
            input.readFully(header)
            require(String(header, 0, 4, Charsets.US_ASCII) == "RIFF" && String(header, 8, 4, Charsets.US_ASCII) == "WAVE") {
                "Движок вернул не WAV"
            }
            var channels = 1
            var sampleRate = 0
            var bits = 16
            var format = 1
            while (input.filePointer + 8 <= input.length()) {
                val chunkHeader = ByteArray(8)
                input.readFully(chunkHeader)
                val id = String(chunkHeader, 0, 4, Charsets.US_ASCII)
                val size = ByteBuffer.wrap(chunkHeader, 4, 4).order(ByteOrder.LITTLE_ENDIAN).int.toLong() and 0xFFFFFFFFL
                when (id) {
                    "fmt " -> {
                        val fmt = ByteArray(size.toInt().coerceAtLeast(16))
                        input.readFully(fmt, 0, size.toInt())
                        val buffer = ByteBuffer.wrap(fmt).order(ByteOrder.LITTLE_ENDIAN)
                        format = buffer.getShort(0).toInt() and 0xFFFF
                        channels = (buffer.getShort(2).toInt() and 0xFFFF).coerceAtLeast(1)
                        sampleRate = buffer.getInt(4)
                        bits = buffer.getShort(14).toInt() and 0xFFFF
                        if (format == 0xFFFE && size >= 26) format = buffer.getShort(24).toInt() and 0xFFFF
                    }
                    "data" -> {
                        require(sampleRate > 0) { "В WAV нет формата" }
                        // Some engines leave the data size at 0 or 0xFFFFFFFF while streaming.
                        val available = input.length() - input.filePointer
                        val length = if (size == 0L || size > available) available else size
                        val data = ByteArray(length.toInt())
                        input.readFully(data)
                        return SynthesizedAudio(decode(data, format, bits, channels), sampleRate)
                    }
                    else -> input.seek(input.filePointer + size + (size and 1))
                }
            }
        }
        throw IllegalStateException("В WAV нет звука")
    }

    private fun decode(data: ByteArray, format: Int, bits: Int, channels: Int): FloatArray {
        val buffer = ByteBuffer.wrap(data).order(ByteOrder.LITTLE_ENDIAN)
        val bytesPerSample = bits / 8
        require(bytesPerSample in 1..4) { "Неподдерживаемый формат звука" }
        val frames = data.size / (bytesPerSample * channels)
        val output = FloatArray(frames)
        for (frame in 0 until frames) {
            var sum = 0f
            for (channel in 0 until channels) {
                val offset = (frame * channels + channel) * bytesPerSample
                sum += when {
                    format == 3 && bits == 32 -> buffer.getFloat(offset)
                    bits == 8 -> ((data[offset].toInt() and 0xFF) - 128) / 128f
                    bits == 16 -> buffer.getShort(offset) / 32768f
                    bits == 24 -> {
                        val value = (data[offset].toInt() and 0xFF) or
                            ((data[offset + 1].toInt() and 0xFF) shl 8) or
                            (data[offset + 2].toInt() shl 16)
                        value / 8_388_608f
                    }
                    else -> buffer.getInt(offset) / 2_147_483_648f
                }
            }
            output[frame] = sum / channels
        }
        return output
    }
}
