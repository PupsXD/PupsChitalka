package com.ozvuchka.app.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SpeechTextChunkerTest {
    @Test
    fun russianSentencesKeepOriginalOffsetsAfterSpaceNormalization() {
        val source = "  Он\u00a0остановился у окна.  За стеклом медленно падал снег.  "
        val chunks = splitForSpeech(source, "ru")

        assertEquals(2, chunks.size)
        assertEquals("Он остановился у окна.", chunks[0].text)
        assertEquals("За стеклом медленно падал снег.", chunks[1].text)
        assertEquals("Он\u00a0остановился у окна.", source.substring(chunks[0].start, chunks[0].end))
        assertEquals("За стеклом медленно падал снег.", source.substring(chunks[1].start, chunks[1].end))
    }

    @Test
    fun longSentenceWithNonbreakingSpacesSplitsBetweenWords() {
        val words = List(20) { "путешественник" }
        val source = words.joinToString("\u00a0") + "."
        val chunks = splitForSpeech(source, "ru", maxChars = 48)

        assertTrue(chunks.size > 1)
        assertTrue(chunks.all { it.text.length <= 48 })
        assertTrue(chunks.zipWithNext().all { (a, b) -> a.end < b.start })
        assertEquals(words.joinToString(" ") + ".", chunks.joinToString(" ") { it.text })
        assertTrue(chunks.all { !it.text.startsWith(" ") && !it.text.endsWith(" ") })
    }

    @Test
    fun dialogueLineAfterAuthorWordsStartsNewSentence() {
        val source = "— Конечно, — ответил он, не оборачиваясь. — К утру всё закончится. — и замолчал."
        val chunks = splitForSpeech(source, "ru")

        assertEquals(
            listOf("— Конечно, — ответил он, не оборачиваясь.", "— К утру всё закончится. — и замолчал."),
            chunks.map { it.text },
        )
    }

    @Test
    fun duplicateSentencesPointToTheirOwnOccurrence() {
        val source = "Повтори это. Повтори это."
        val chunks = splitForSpeech(source, "ru")

        assertEquals(2, chunks.size)
        assertEquals("Повтори это.", source.substring(chunks[0].start, chunks[0].end))
        assertEquals("Повтори это.", source.substring(chunks[1].start, chunks[1].end))
        assertTrue(chunks[1].start > chunks[0].end)
    }

    @Test
    fun initialsAreNotSplitIntoPhrases() {
        val source = "А. С. Пушкин родился в Москве. Потом он уехал."
        val chunks = splitForSpeech(source, "ru")

        assertEquals(listOf("А. С. Пушкин родился в Москве.", "Потом он уехал."), chunks.map { it.text })
    }

    @Test
    fun abbreviationsAndDatesDoNotEndASentence() {
        val source = "Он пришёл в 1820 г. и остался до 5 руб. в день. Потом уехал 05.12.2020."
        val chunks = splitForSpeech(source, "ru")

        assertEquals(
            listOf(
                "Он пришёл в 1820 г. и остался до 5 руб. в день.",
                "Потом уехал 05.12.2020.",
            ),
            chunks.map { it.text },
        )
        assertEquals(source.substring(chunks[0].start, chunks[0].end), chunks[0].text.replace(Regex(" +"), " "))
    }

    @Test
    fun aClosingQuoteStaysWithItsSentence() {
        val source = "Она сказала: «Я вернусь». Потом ушла."
        val chunks = splitForSpeech(source, "ru")

        assertEquals(listOf("Она сказала: «Я вернусь».", "Потом ушла."), chunks.map { it.text })
    }

    @Test
    fun periodsAfterAcronymsAndBeforeSpacedNumbersSplitSentences() {
        assertEquals(listOf("США.", "Наступило утро."), splitForSpeech("США. Наступило утро.", "ru").map { it.text })
        assertEquals(listOf("Он вернулся.", "15 минут спустя."),
            splitForSpeech("Он вернулся. 15 минут спустя.", "ru").map { it.text })
        assertEquals(listOf("А. С. Пушкин"), splitForSpeech("А. С. Пушкин", "ru").map { it.text })
        assertEquals(listOf("05.12.2020"), splitForSpeech("05.12.2020", "ru").map { it.text })
        assertEquals(listOf("Цена 3.14 руб. за грамм.", "Я ушёл."),
            splitForSpeech("Цена 3.14 руб. за грамм. Я ушёл.", "ru").map { it.text })
    }

    @Test
    fun rapidDialogueSpansBlankParagraphsAndUsesShorterPauses() {
        val paragraphs = listOf("― Привет!", "", "― Как ты?", "Они улыбнулись.", "― Хорошо.")
        val segments = chapterSegments(0, null, paragraphs, splitDialogue = true)
        assertEquals(listOf(0, 2, 3, 4), segments.map { it.paragraph })
        assertEquals(listOf(SegmentPause.DIALOGUE_TURN, SegmentPause.PARAGRAPH,
            SegmentPause.PARAGRAPH, SegmentPause.CHAPTER_END), segments.map { it.pause })
        assertEquals(300, segments.first().pause.baseMs)
        val singleVoice = chapterSegments(0, null, paragraphs)
        assertEquals(SegmentPause.DIALOGUE_TURN, singleVoice.first().pause)
        assertEquals(SpeechRole.NARRATOR, singleVoice.first().role)
        assertEquals(listOf("Он проснулся.", "― Доброе утро."),
            splitForSpeech("Он проснулся. ― Доброе утро.", "ru").map { it.text })
    }
}
