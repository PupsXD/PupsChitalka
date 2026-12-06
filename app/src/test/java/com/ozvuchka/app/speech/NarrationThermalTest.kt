package com.ozvuchka.app.speech

import com.ozvuchka.app.ui.remainingCharacterSuffixes
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class NarrationThermalTest {
    @Test
    fun selectedNextSegmentWaitsThroughPauseAndSynthesizesAfterResume() {
        val gate = NarrationSynthesisGate()
        val availableNextSegment = "next sentence"
        val entered = CountDownLatch(1)
        val completed = CountDownLatch(1)
        var synthesized: String? = null
        gate.pause()
        val producer = Thread {
            val selected = availableNextSegment
            entered.countDown()
            gate.runWhenActive { synthesized = selected }
            completed.countDown()
        }
        producer.start()
        try {
            assertTrue(entered.await(1, TimeUnit.SECONDS))
            assertFalse(completed.await(40, TimeUnit.MILLISECONDS))
            gate.resume()
            assertTrue(completed.await(1, TimeUnit.SECONDS))
            assertEquals(availableNextSegment, synthesized)
        } finally {
            gate.cancel()
            producer.join(1_000)
        }
    }

    @Test
    fun cancelReleasesPausedSynthesisGateWithoutStartingNextSegment() {
        val gate = NarrationSynthesisGate()
        val completed = CountDownLatch(1)
        var started = false
        gate.pause()
        val producer = Thread {
            gate.runWhenActive { started = true }
            completed.countDown()
        }
        producer.start()
        try {
            gate.cancel()
            assertTrue(completed.await(1, TimeUnit.SECONDS))
            assertFalse(started)
        } finally {
            gate.cancel()
            producer.join(1_000)
        }
    }

    @Test
    fun queuedLookaheadCountsIncomingPcmAndRoutesOverlongSegmentToDirectHandoff() {
        val rate = 1_000
        assertTrue(narrationQueueHasRoom(queueSize = 7, queuedFrames = 19_000, incomingFrames = 1_000, sampleRate = rate))
        assertFalse(narrationQueueHasRoom(queueSize = 7, queuedFrames = 19_001, incomingFrames = 1_000, sampleRate = rate))
        assertFalse(narrationQueueHasRoom(queueSize = 8, queuedFrames = 0, incomingFrames = 1, sampleRate = rate))
        assertFalse(narrationQueueHasRoom(queueSize = 0, queuedFrames = 0, incomingFrames = 21_000, sampleRate = rate))
        assertTrue(narrationNeedsDirectHandoff(incomingFrames = 21_000, sampleRate = rate))
    }

    @Test
    fun remainingCharacterSuffixesMatchParagraphDropSums() {
        val paragraphs = listOf("abc", "", "de", "fghi")
        assertArrayEquals(
            IntArray(paragraphs.size + 1) { index -> paragraphs.drop(index).sumOf(String::length) },
            remainingCharacterSuffixes(paragraphs),
        )
    }
}
