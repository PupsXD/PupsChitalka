package com.ozvuchka.app.speech

import java.text.BreakIterator
import java.util.Locale

/** The spoken text and its exact span in the original paragraph. */
internal data class SpeechChunk(
    val text: String,
    val start: Int,
    val end: Int,
)

/**
 * One unit of narration: a sentence (or a clause of a very long sentence) with its exact place
 * in the book. [paragraph] is -1 for the spoken chapter title.
 */
data class SpeechSegment(
    val chapter: Int,
    val paragraph: Int,
    val start: Int,
    val end: Int,
    val text: String,
    val language: String,
    val pause: SegmentPause,
    val role: SpeechRole = SpeechRole.NARRATOR,
    /** How a character's line is said; the narrator's words are always [SpeechTone.NEUTRAL]. */
    val tone: SpeechTone = SpeechTone.NEUTRAL,
    val speakerKey: String? = null,
    val speakerName: String? = null,
)

/** Who says a segment: the narrator, or a character whose gender may be known from the attribution. */
enum class SpeechRole { NARRATOR, SPEECH, MALE, FEMALE }

/** What follows a segment; the player turns it into silence scaled by speed and user preference. */
enum class SegmentPause(val baseMs: Int) {
    CLAUSE(90),
    /** Between a character's line and the author's words inside one paragraph. */
    TURN(150),
    DIALOGUE_TURN(300),
    SENTENCE(320),
    PARAGRAPH(620),
    TITLE(900),
    CHAPTER_END(1200),
}

private val clauseBreak = setOf(',', ';', ':', '—', '–', ')')
private val sentenceEnd = setOf('.', '!', '?', '…', '»', '"', '”')

internal fun splitForSpeech(text: String, language: String, maxChars: Int = 260): List<SpeechChunk> {
    require(maxChars >= 16)
    if (text.isBlank()) return emptyList()
    val iterator = BreakIterator.getSentenceInstance(Locale.forLanguageTag(language))
    iterator.setText(text)
    val chunks = mutableListOf<SpeechChunk>()

    fun addRange(from: Int, to: Int) {
        var start = from
        var end = to
        // A list bullet is not read aloud.
        while (start < end && (text[start].isWhitespace() || text[start] in "•◦▪■●")) start++
        while (end > start && text[end - 1].isWhitespace()) end--
        if (end > start) {
            val spoken = text.substring(start, end).replace(Regex("[\\s\\p{Z}]+"), " ")
            chunks += SpeechChunk(spoken, start, end)
        }
    }

    // A dialogue line after the author's words, «…не оборачиваясь. — К утру…», is a new sentence,
    // but the sentence iterator treats a dash after a full stop as a continuation.
    val boundaries = sortedSetOf(0, text.length)
    var boundary = iterator.first()
    while (boundary != BreakIterator.DONE) {
        boundaries += boundary
        boundary = iterator.next()
    }
    dialogueTurn.findAll(text).forEach { boundaries += it.range.last + 1 }
    numberedSentence.findAll(text).forEach { boundaries += it.range.last + 1 }
    // An initial, an abbreviation or a date is not the end of a sentence, whatever the iterator
    // makes of its dot: cutting there would read «А.» and «С. Пушкин» as two phrases.
    val sentenceBounds = boundaries.filterNot { splitsAbbreviation(text, it) }.toList()
    for (bound in 1 until sentenceBounds.size) {
        val sentenceStart = sentenceBounds[bound - 1]
        val sentenceEnd = sentenceBounds[bound]
        var cursor = sentenceStart
        while (cursor < sentenceEnd) {
            while (cursor < sentenceEnd && text[cursor].isWhitespace()) cursor++
            if (cursor >= sentenceEnd) break
            if (sentenceEnd - cursor <= maxChars) {
                addRange(cursor, sentenceEnd)
                break
            }
            // A long sentence is cut where a reader would breathe: after a comma, semicolon or dash
            // close to the limit, otherwise between words. Never inside a word.
            val limit = (cursor + maxChars).coerceAtMost(sentenceEnd)
            val lowest = cursor + maxChars / 2
            val split = (limit downTo lowest).firstOrNull { index ->
                index < sentenceEnd && text[index].isWhitespace() && text[index - 1] in clauseBreak
            } ?: (limit downTo lowest).firstOrNull { text[it - 1].isWhitespace() }
                ?: limit
            addRange(cursor, split)
            cursor = split
        }
    }
    return chunks
}

private val dialogueTurn = Regex("(?<=[.!?…][»”\"]?)\\s+(?=[—–―]\\s*\\p{Lu})")

private val numberedSentence = Regex("(?<=\\.)[\\s\\p{Z}]+(?=\\d)")

/** Abbreviations whose dot is part of the word, never the end of a sentence. */
private val abbreviations = setOf(
    "г", "гг", "в", "вв", "д", "е", "к", "н", "п", "т", "см", "ср", "стр", "рис", "ул", "им",
    "проф", "акад", "тов", "др", "пр", "тыс", "руб", "коп", "млн", "млрд", "напр", "ок",
)

/**
 * Whether [boundary] falls right after the dot of an initial («А. С. Пушкин»), a common
 * abbreviation («5 руб. и копейки», «1820 г.», «т. е.») or inside a date or a decimal
 * («05.12.2020»). Such a dot is not a sentence end and must not become a pause.
 */
private fun splitsAbbreviation(text: String, boundary: Int): Boolean {
    if (boundary <= 0 || boundary >= text.length) return false
    // The iterator puts the boundary after the following space: step back to the dot itself.
    var dot = boundary - 1
    while (dot >= 0 && text[dot].isBoundarySpace()) dot--
    if (dot <= 0 || text[dot] != '.') return false
    var next = boundary
    while (next < text.length && text[next].isBoundarySpace()) next++
    if (text.getOrNull(dot + 1)?.isDigit() == true) return true
    var start = dot
    while (start > 0 && text[start - 1].isLetter()) start--
    val word = text.substring(start, dot)
    if (word.length == 1 && word[0].isUpperCase()) return text.getOrNull(next)?.isUpperCase() == true
    return word.any { it.isLowerCase() } && word.lowercase(Locale.ROOT) in abbreviations
}

/** A non-breaking space separates sentences in a book as a plain one does. */
private fun Char.isBoundarySpace(): Boolean = isWhitespace() || this == '\u00A0'

/**
 * Picks the voice language of a sentence. Letters decide; a sentence switches away from the
 * book language only when the other script clearly dominates, so a Russian sentence quoting an
 * English brand name stays Russian.
 */
fun detectSpeechLanguage(text: CharSequence, fallback: String): String {
    var cyrillic = 0
    var latin = 0
    for (c in text) {
        when {
            c in 'Ѐ'..'ӿ' -> cyrillic++
            c in 'a'..'z' || c in 'A'..'Z' -> latin++
        }
    }
    if (cyrillic == 0 && latin == 0) return fallback
    return if (fallback == "en") {
        if (cyrillic >= 4 && cyrillic > latin * 2) "ru" else "en"
    } else {
        if (latin >= 4 && latin > cyrillic * 2) "en" else "ru"
    }
}

/** The dominant language of a chapter, estimated from its first few thousand characters. */
fun dominantLanguage(paragraphs: List<String>, fallback: String = "ru"): String {
    var cyrillic = 0
    var latin = 0
    var seen = 0
    for (paragraph in paragraphs) {
        for (c in paragraph) {
            when {
                c in 'Ѐ'..'ӿ' -> cyrillic++
                c in 'a'..'z' || c in 'A'..'Z' -> latin++
            }
        }
        seen += paragraph.length
        if (seen > 6_000) break
    }
    if (cyrillic == 0 && latin == 0) return fallback
    return if (cyrillic >= latin) "ru" else "en"
}

/**
 * Splits a chapter into narration segments. The chapter title is spoken first unless the text
 * already starts with it. With [splitDialogue], characters' lines become their own segments with a
 * [SpeechRole], so dialogue voices can read them, and a [SpeechTone], so they can sound as the text
 * says they are said.
 */
fun chapterSegments(
    chapterIndex: Int,
    title: String?,
    paragraphs: List<String>,
    maxChars: Int = 260,
    splitDialogue: Boolean = false,
    /** Paragraphs after which to pause as after a title: headings. */
    headings: Set<Int> = emptySet(),
    /** The book's characters, so a name in the author's words tells who speaks. */
    cast: Cast = Cast.EMPTY,
): List<SpeechSegment> {
    val chapterLanguage = dominantLanguage(paragraphs)
    val result = mutableListOf<SpeechSegment>()
    val spokenTitle = title?.trim().orEmpty()
    val firstParagraph = paragraphs.firstOrNull { it.isNotBlank() }?.trim().orEmpty()
    if (spokenTitle.isNotEmpty() && !sameText(spokenTitle, firstParagraph)) {
        result += SpeechSegment(
            chapter = chapterIndex,
            paragraph = -1,
            start = 0,
            end = spokenTitle.length,
            text = spokenTitle,
            language = detectSpeechLanguage(spokenTitle, chapterLanguage),
            pause = SegmentPause.TITLE,
        )
    }
    val speakers = SpeakerTracker(cast)
    val nonBlank = paragraphs.indices.filter { paragraphs[it].isNotBlank() }
    nonBlank.forEachIndexed { indexInChapter, paragraphIndex ->
        val paragraph = paragraphs[paragraphIndex]
        val paragraphLanguage = detectSpeechLanguage(paragraph, chapterLanguage)
        // A table row is read cell by cell, with a short pause between the cells.
        if ('\t' in paragraph) {
            var cellStart = 0
            val cells = paragraph.split('\t')
            cells.forEachIndexed { cellIndex, cell ->
                val chunks = splitForSpeech(cell, paragraphLanguage, maxChars)
                chunks.forEachIndexed { index, chunk ->
                    val lastOfRow = cellIndex == cells.lastIndex && index == chunks.lastIndex
                    result += SpeechSegment(
                        chapter = chapterIndex,
                        paragraph = paragraphIndex,
                        start = cellStart + chunk.start,
                        end = cellStart + chunk.end,
                        text = chunk.text,
                        language = detectSpeechLanguage(chunk.text, paragraphLanguage),
                        pause = if (lastOfRow) SegmentPause.PARAGRAPH else SegmentPause.TURN,
                    )
                }
                cellStart += cell.length + 1
            }
            return@forEachIndexed
        }
        val heading = paragraphIndex in headings
        val structure = if (heading) null else dialogueParts(paragraph, paragraphLanguage)
        val parts = structure.takeIf { splitDialogue }
        val assignments = parts?.let { speakers.assignmentsFor(paragraph, it, paragraphLanguage) }
            ?: run {
                if (splitDialogue) {
                    if (heading) speakers.sceneBreak() else speakers.narration(paragraph, paragraphLanguage)
                }
                null
            }
        val tones = parts?.let { lineTones(paragraph, it, paragraphLanguage, assignments.orEmpty()) }
        val spans = parts ?: listOf(VoicePart(0, paragraph.length, speech = false))
        val rapidTurn = structure?.lastOrNull()?.speech == true && nonBlank.getOrNull(indexInChapter + 1)?.let { nextIndex ->
            val next = paragraphs[nextIndex]
            nextIndex !in headings && '\t' !in next &&
                dialogueParts(next, detectSpeechLanguage(next, chapterLanguage))?.firstOrNull()?.speech == true
        } == true
        spans.forEachIndexed { partIndex, part ->
            val assignment = assignments?.getOrNull(partIndex)
            val chunks = splitForSpeech(paragraph.substring(part.start, part.end), paragraphLanguage, maxChars)
                .map { SpeechChunk(it.text, it.start + part.start, it.end + part.start) }
            val lastPart = partIndex == spans.lastIndex
            // «— Ты куда? — спросил отец»: the attribution follows the line at once.
            val attributionNext = spans.getOrNull(partIndex + 1)?.let { next ->
                part.speech && !next.speech && paragraph[next.start].isLowerCase()
            } == true
            chunks.forEachIndexed { index, chunk ->
                val last = index == chunks.lastIndex
                val ending = chunk.text.trimEnd().lastOrNull()
                result += SpeechSegment(
                    chapter = chapterIndex,
                    paragraph = paragraphIndex,
                    start = chunk.start,
                    end = chunk.end,
                    text = chunk.text,
                    language = detectSpeechLanguage(chunk.text, paragraphLanguage),
                    pause = when {
                        last && lastPart && paragraphIndex in headings -> SegmentPause.TITLE
                        last && lastPart && rapidTurn -> SegmentPause.DIALOGUE_TURN
                        last && lastPart -> SegmentPause.PARAGRAPH
                        last && attributionNext -> SegmentPause.TURN
                        ending != null && ending in sentenceEnd -> SegmentPause.SENTENCE
                        last -> SegmentPause.TURN
                        else -> SegmentPause.CLAUSE
                    },
                    role = assignment?.role ?: SpeechRole.NARRATOR,
                    speakerKey = assignment?.characterKey,
                    speakerName = assignment?.characterName,
                    // The author's words about the line hold for all of it; otherwise each sentence shows its own.
                    tone = if (!part.speech) SpeechTone.NEUTRAL else tones?.getOrNull(partIndex)
                        ?: sentenceTone(chunk.text, goesOn = !last) ?: SpeechTone.NEUTRAL,
                )
            }
        }
    }
    if (result.isNotEmpty()) {
        result[result.lastIndex] = result.last().copy(pause = SegmentPause.CHAPTER_END)
    }
    return result
}

/**
 * Splits a segment that opens a playback session so the first sound comes sooner: the first
 * clause of a long sentence is synthesized on its own.
 */
internal fun splitForQuickStart(
    segment: SpeechSegment,
    source: String,
    minHead: Int = 30,
    maxHead: Int = 120,
): List<SpeechSegment> {
    val text = segment.text
    if (text.length < 100) return listOf(segment)
    val cut = (minHead..minOf(maxHead, text.length - 25)).firstOrNull { index ->
        text[index] == ' ' && text[index - 1] in clauseBreak
    } ?: return listOf(segment)
    val boundary = originalOffset(source, segment.start, segment.end, cut)
    if (boundary <= segment.start || boundary >= segment.end) return listOf(segment)
    return listOf(
        segment.copy(end = boundary, text = text.substring(0, cut), pause = SegmentPause.CLAUSE),
        segment.copy(start = boundary, text = text.substring(cut + 1)),
    )
}

/**
 * Maps a position in spoken text (whitespace runs collapsed to one space) back to the source
 * span [from, to), so highlighting stays exact after a segment is split.
 */
internal fun originalOffset(source: String, from: Int, to: Int, spokenIndex: Int): Int {
    var spoken = 0
    var index = from
    val end = to.coerceAtMost(source.length)
    while (index < end && spoken < spokenIndex) {
        if (source[index].isWhitespace()) {
            while (index < end && source[index].isWhitespace()) index++
        } else {
            index++
        }
        spoken++
    }
    while (index < end && source[index].isWhitespace()) index++
    return index
}

private fun sameText(a: String, b: String): Boolean {
    fun key(value: String) = value.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
    return key(a) == key(b)
}
