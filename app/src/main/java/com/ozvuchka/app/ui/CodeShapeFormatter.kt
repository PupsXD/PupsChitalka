package com.ozvuchka.app.ui

/** Token offsets are half-open offsets in the original paragraph. */
enum class CodeTokenKind { HEADING_PREFIX, CONJUNCTION, NEGATION, NUMBER, QUOTE, PARENTHETICAL, TECHNICAL }
data class CodeToken(val start: Int, val end: Int, val kind: CodeTokenKind)
data class CodeShapeLine(
    val text: String,
    val indentLevel: Int,
    val originalStart: Int,
    val originalEnd: Int,
    val isParenthetical: Boolean = false,
    val isHeading: Boolean = false,
    val headingPrefix: String? = null,
    val tokens: List<CodeToken> = emptyList(),
)

/** Formats prose as source-preserving logical lines. */
object CodeShapeFormatter {
    private val codeSignal = Regex("^\\s*(?:def\\s+\\w+\\s*\\(|class\\s+\\w+(?:\\s*[\\{(:]|\\s*$)|(?:fn|func|fun|val|var|const|let)\\s+\\w+\\s*[:=(]|return\\s+\\S|import\\s+[\\w.]+|SELECT\\s+.+\\s+FROM\\b|#include\\s+<)|(?:->|=>|::|(?<!:)//|;\\s*$|\\{\\s*$|^\\s*\\})")

    /** Conservative fallback for multiline source copied from a PDF or older importer. */
    fun isLikelyCodeBlock(text: String): Boolean {
        val lines = text.replace("\r\n", "\n").replace('\r', '\n').lines().filter(String::isNotBlank)
        if (lines.size < 2) return false
        val signals = lines.count { codeSignal.containsMatchIn(it) }
        val indented = lines.count { it.firstOrNull()?.isWhitespace() == true }
        return signals >= 2 || (signals >= 1 && indented >= 1 && lines.size >= 3)
    }

    /** One source line per result; offsets point into [text] and empty lines remain represented. */
    fun formatCodeBlock(text: String): List<CodeShapeLine> {
        if (text.isEmpty()) return emptyList()
        val result = mutableListOf<CodeShapeLine>()
        var start = 0
        while (start <= text.length) {
            val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
            val line = text.substring(start, end)
            val tokens = mutableListOf<CodeToken>()
            val protected = Regex("\"(?:\\\\.|[^\"\\\\])*\"|'(?:\\\\.|[^'\\\\])*'|//.*$|#.*$|/\\*.*?\\*/").findAll(line).toList()
            protected.filter { line.startsWith("//", it.range.first) ||
                (line.startsWith("#", it.range.first) && !line.startsWith("#include", it.range.first, ignoreCase = true)) ||
                line.startsWith("/*", it.range.first) }
                .forEach { tokens += CodeToken(start + it.range.first, start + it.range.last + 1, CodeTokenKind.PARENTHETICAL) }
            fun protectedAt(index: Int) = protected.any { index in it.range }
            Regex("\\b\\d+(?:\\.\\d+)*\\b").findAll(line).filterNot { protectedAt(it.range.first) }
                .forEach { tokens += CodeToken(start + it.range.first, start + it.range.last + 1, CodeTokenKind.NUMBER) }
            Regex("\\b(?:def|class|fn|func|val|var|const|let|return|import|SELECT|FROM|WHERE|if|else|for|while|fun)\\b").findAll(line).filterNot { protectedAt(it.range.first) }
                .forEach { tokens += CodeToken(start + it.range.first, start + it.range.last + 1, CodeTokenKind.TECHNICAL) }
            result += CodeShapeLine(line, 0, start, end, tokens = tokens)
            if (end == text.length) break
            start = end + 1
        }
        return result
    }
    private val conjunctions = setOf(
        "и", "а", "но", "или", "либо", "да", "однако", "зато", "поэтому", "чтобы", "потому", "что", "так", "как",
        "если", "когда", "пока", "хотя", "который", "которая", "которое", "которые", "где", "куда", "откуда", "словно",
        "будто", "ведь", "поскольку", "несмотря", "затем", "потом", "and", "or", "so", "but", "because", "although",
        "though", "while", "when", "if", "unless", "which", "that", "where", "until", "since", "yet", "however", "therefore",
    )
    private val multiwordConjunctions = listOf("потому что", "так как", "несмотря на", "because of")
    private val negations = setOf(
        "не", "ни", "нет", "никогда", "ничего", "никто", "никак", "нигде", "никуда", "ничуть", "вовсе", "без", "нельзя",
        "нисколько", "никого", "никому", "ничем", "not", "never", "no", "none", "nothing", "nobody", "nowhere", "neither", "nor", "without",
    )
    private val prepositions = setOf("в", "на", "с", "к", "от", "из", "для", "через", "перед", "после", "под", "над", "между", "in", "on", "at", "for", "with", "from", "into", "through", "about", "without", "before", "after")
    private val wordRegex = Regex("[\\p{L}]+(?:['’][\\p{L}]+)*", RegexOption.IGNORE_CASE)
    private val urlRegex = Regex("(?i)(?:https?://|www\\.)\\S+")
    private val versionRegex = Regex("(?i)\\b[v]?\\d+(?:\\.\\d+){1,}\\b")
    private val inlineCallRegex = Regex("\\b[\\p{L}_][\\w.]*\\([^()]*\\)")
    private val numberRegex = Regex("(?<![\\p{L}])\\d+(?:[.,]\\d+)*(?:%|(?:st|nd|rd|th)|(?:-?(?:й|я|е|го|му|ом|ый|ая|ое|ые|ого|ому|ым|ых|ыми)))?", RegexOption.IGNORE_CASE)
    private val abbreviations = setOf("mr.", "mrs.", "ms.", "dr.", "prof.", "e.g.", "i.e.", "etc.", "vs.", "fig.", "eq.", "al.", "no.", "г.", "рис.", "табл.", "гл.", "см.", "ст.", "ср.", "т.д.", "т. д.", "т.п.", "т. п.", "т.е.", "т. е.")
    private val quotePairs = mapOf('«' to '»', '“' to '”', '"' to '"')
    private val attributionWords = setOf("сказал", "сказала", "сказали", "спросил", "спросила", "ответил", "ответила", "прошептал", "прошептала", "крикнул", "крикнула", "подумал", "подумала", "said", "asked", "replied", "whispered", "shouted")

    fun format(text: String, heading: Boolean = false, maxLineLength: Int = 64): List<CodeShapeLine> {
        if (text.isEmpty()) return emptyList()
        if (isLikelyCodeBlock(text)) return formatCodeBlock(text)
        val sourceHeading = Regex("^\\s*#{1,2}\\s+").find(text)?.value
        val hasSourceMarker = sourceHeading != null
        val isHeading = heading || hasSourceMarker
        val tokens = scanTokens(text)
        val spans = splitParentheticals(text)
        val lines = mutableListOf<CodeShapeLine>()
        var contextIndent = 0

        for (span in spans) {
            if (span.parenthetical) {
                val parentIndent = (contextIndent + 1).coerceAtMost(3)
                addLine(text, span.start, span.end, parentIndent, true, isHeading, tokens, null, lines)
                continue
            }
            for (sentence in sentenceRanges(text, span.start, span.end)) {
                val sentenceCuts = clauseCuts(text, sentence.first, sentence.last + 1, maxLineLength.coerceAtLeast(24))
                var previousIndent = 0
                for ((pieceIndex, segment) in sentenceCuts.withIndex()) {
                    val indent = when {
                        isDialogueReply(text, segment.start, segment.end) -> 0
                        isAuthorClause(text, segment.start, segment.end) -> 1
                        pieceIndex == 0 -> 0
                        else -> segment.indent.coerceIn(1, 3)
                    }
                    addLine(text, segment.start, segment.end, indent, false, isHeading, tokens, sourceHeading, lines)
                    previousIndent = indent
                }
                contextIndent = previousIndent
            }
        }
        return lines
    }

    private data class Span(val start: Int, val end: Int, val parenthetical: Boolean)
    private data class Segment(val start: Int, val end: Int, val indent: Int)
    private data class Cut(val offset: Int, val indent: Int, val force: Boolean = false)

    private fun pairedBacktickRanges(text: String, start: Int, end: Int): List<IntRange> {
        val result = mutableListOf<IntRange>()
        var open = text.indexOf('`', start)
        while (open >= 0 && open < end) {
            val close = text.indexOf('`', open + 1)
            if (close < 0 || close >= end) break
            result += open..close
            open = text.indexOf('`', close + 1)
        }
        return result
    }

    private fun insideBackticks(text: String, index: Int, start: Int = 0, end: Int = text.length): Boolean {
        return pairedBacktickRanges(text, start, end).any { index in it }
    }

    private fun protectedInlineRanges(text: String, start: Int = 0, end: Int = text.length): List<IntRange> {
        val source = text.substring(start, end)
        val urls = urlRegex.findAll(source).mapNotNull { match ->
            var last = match.range.last
            while (last >= match.range.first && source[last] in ".,;:!?)]}") last--
            if (last < match.range.first) null else match.range.first + start..last + start
        }
        return (urls +
            versionRegex.findAll(source).map { it.range.first + start..it.range.last + start } +
            inlineCallRegex.findAll(source).map { it.range.first + start..it.range.last + start }).toList()
    }

    private fun addLine(
        text: String,
        rawStart: Int,
        rawEnd: Int,
        indent: Int,
        parenthetical: Boolean,
        isHeading: Boolean,
        allTokens: List<CodeToken>,
        sourceHeading: String?,
        output: MutableList<CodeShapeLine>,
    ) {
        var start = rawStart.coerceIn(0, text.length)
        var end = rawEnd.coerceIn(start, text.length)
        while (start < end && text[start].isWhitespace()) start++
        while (end > start && text[end - 1].isWhitespace()) end--
        if (start >= end) return
        val lineTokens = allTokens.filter { it.start < end && it.end > start }.toMutableList()
        if (parenthetical) lineTokens += CodeToken(start, end, CodeTokenKind.PARENTHETICAL)
        if (sourceHeading != null && start == text.indexOfFirst { !it.isWhitespace() }) {
            var markerEnd = start
            while (markerEnd < text.length && text[markerEnd] == '#') markerEnd++
            lineTokens += CodeToken(start, markerEnd, CodeTokenKind.HEADING_PREFIX)
        }
        val syntheticPrefix = if (isHeading && sourceHeading == null && output.isEmpty()) "#" else null
        output += CodeShapeLine(
            text = text.substring(start, end),
            indentLevel = indent.coerceIn(0, 3),
            originalStart = start,
            originalEnd = end,
            isParenthetical = parenthetical,
            isHeading = isHeading,
            headingPrefix = syntheticPrefix,
            tokens = lineTokens.distinct().sortedWith(compareBy<CodeToken> { it.start }.thenByDescending { it.end }),
        )
    }

    private fun splitParentheticals(text: String): List<Span> {
        val result = mutableListOf<Span>()
        val protected = pairedBacktickRanges(text, 0, text.length) + protectedInlineRanges(text)
        var plainStart = 0
        var i = 0
        while (i < text.length) {
            if (protected.any { i in it }) { i++; continue }
            if (text[i] != '(') { i++; continue }
            var depth = 1
            var close = i + 1
            while (close < text.length && depth > 0) {
                if (text[close] == '(') depth++
                if (text[close] == ')') depth--
                close++
            }
            if (depth != 0) { i++; continue }
            if (plainStart < i) result += Span(plainStart, i, false)
            result += Span(i, close, true)
            plainStart = close
            i = close
        }
        if (plainStart < text.length) result += Span(plainStart, text.length, false)
        return result
    }

    private fun sentenceRanges(text: String, start: Int, end: Int): List<IntRange> {
        val result = mutableListOf<IntRange>()
        val codeRanges = pairedBacktickRanges(text, start, end)
        val protectedRanges = protectedInlineRanges(text, start, end)
        var sentenceStart = start
        var i = start
        while (i < end) {
            if (text[i] in ".!?…" && codeRanges.none { i in it } && protectedRanges.none { i in it } && isSentenceEnd(text, i, start, end)) {
                var after = i + 1
                while (after < end && (text[after] in "!?…»”\"'’")) after++
                if (after > sentenceStart) result += sentenceStart until after
                sentenceStart = after
                i = after
            } else i++
        }
        if (sentenceStart < end) result += sentenceStart until end
        return result
    }

    private fun isSentenceEnd(text: String, index: Int, start: Int, end: Int): Boolean {
        var tick = text.indexOf('`', start)
        while (tick >= 0 && tick < end) {
            val close = text.indexOf('`', tick + 1)
            if (close < 0 || close >= end) break
            if (index in tick..close) return false
            tick = text.indexOf('`', close + 1)
        }
        val tokenStart = (index downTo start).firstOrNull { text[it].isWhitespace() }?.plus(1) ?: start
        val tokenEnd = (index + 1 until end).firstOrNull { text[it].isWhitespace() } ?: end
        val token = text.substring(tokenStart, tokenEnd)
        val version = Regex("[vV]?\\d+(?:\\.\\d+){1,}").find(token)
        if (token.contains("://") && index < tokenEnd - 1 && text.getOrNull(index + 1)?.isLetterOrDigit() == true) return false
        if (version != null && index < tokenEnd - 1 && text.getOrNull(index + 1)?.isDigit() == true) return false
        if (text[index] == '.' && index > start && index + 1 < end && text[index - 1].isDigit() && (text[index + 1].isDigit() || text[index + 1] == ',')) return false
        if (text[index] == '.') {
            var wordStart = index
            while (wordStart > start && !text[wordStart - 1].isWhitespace()) wordStart--
            while (wordStart < index && text[wordStart] in "\"'’«“(") wordStart++
            val candidate = text.substring(wordStart, index + 1).lowercase()
            if (candidate in abbreviations || Regex("(?:\\p{L}\\.){2,}$").containsMatchIn(candidate)) return false
            if (candidate == "т." && index + 2 < end && text[index + 1].isWhitespace() && text[index + 2].lowercaseChar() in setOf('д', 'п', 'е')) return false
            if (candidate == "д." || candidate == "п." || candidate == "е.") {
                val contextStart = (index - 5).coerceAtLeast(start)
                val context = text.substring(contextStart, index + 1).lowercase()
                if (context.endsWith("т. $candidate")) return false
            }
        }
        var next = index + 1
        while (next < end && text[next] in "!?…»”\"'’") next++
        return next == end || text[next].isWhitespace()
    }

    private fun clauseCuts(text: String, start: Int, end: Int, maxLength: Int): List<Segment> {
        val words = wordRegex.findAll(text.substring(start, end)).toList()
        val lowered = words.map { it.value.lowercase() }
        val cuts = mutableListOf<Cut>()
        val codeRanges = pairedBacktickRanges(text, start, end)
        val protectedRanges = protectedInlineRanges(text, start, end)
        var nesting = 0
        var currentIndent = 0
        var i = start
        while (i < end) {
            if (codeRanges.any { i in it } || protectedRanges.any { i in it }) { i++; continue }
            when (text[i]) {
                '(' -> nesting++
                ')' -> nesting = (nesting - 1).coerceAtLeast(0)
                ':', ';' -> if (nesting == 0) {
                    currentIndent = 1
                    if (i + 1 < end) cuts += Cut(i + 1, currentIndent, force = true)
                }
                ',' -> if (nesting == 0 && !(i > start && i + 1 < end && text[i - 1].isDigit() && text[i + 1].isDigit())) {
                    currentIndent = when (currentIndent) { 0 -> 1; 1 -> 2; else -> 2 }
                    if (i + 1 < end) cuts += Cut(i + 1, currentIndent)
                }
                '—' -> if (nesting == 0 && isAuthorDash(text, i, end)) {
                    if (i > start) cuts += Cut(i, 1, force = true)
                } else if (nesting == 0 && i > start && i + 1 < end && !isDialogueDash(text, i, start)) {
                    currentIndent = nestedIndent(currentIndent)
                    cuts += Cut(i + 1, currentIndent, force = true)
                }
            }
            i++
        }
        for (wordIndex in words.indices) {
            val word = lowered[wordIndex]
            val absolute = start + words[wordIndex].range.first
            if (codeRanges.any { absolute in it } || protectedRanges.any { absolute in it }) continue
            val phraseEnd = multiwordConjunctions.firstOrNull { phrase ->
                val parts = phrase.split(' ')
                parts.indices.all { partIndex -> lowered.getOrNull(wordIndex + partIndex) == parts[partIndex] }
            }
            if (phraseEnd != null) {
                val prior = if (wordIndex > 0) lowered[wordIndex - 1] else ""
                if (absolute > start && prior !in setOf("потому", "так", "несмотря", "because")) {
                    val startsSubclause = word in setOf("потому", "так", "несмотря", "because") ||
                        (wordIndex > 0 && text.substring(start + words[wordIndex - 1].range.last + 1, absolute).contains(','))
                    val between = if (wordIndex > 0) text.substring(start + words[wordIndex - 1].range.last + 1, absolute) else ""
                    val nextIndent = if (between.contains(',')) currentIndent.coerceAtLeast(1) else nestedIndent(currentIndent)
                    cuts += Cut(absolute, nextIndent, force = startsSubclause)
                    currentIndent = nextIndent
                }
                continue
            }
            if (word in conjunctions && word !in setOf("потому", "так", "как", "что", "несмотря", "на")) {
                if (wordIndex > 0 && absolute > start) {
                    val previousWordEnd = start + words[wordIndex - 1].range.last + 1
                    val commaBefore = text.substring(previousWordEnd, absolute).contains(',')
                    val isSubordinating = word in setOf("если", "когда", "пока", "хотя", "который", "которая", "которое", "которые", "где", "куда", "откуда", "словно", "будто", "поскольку", "although", "though", "while", "when", "if", "unless", "which", "that", "where", "until", "since", "because")
                    val nextIndent = if (commaBefore && isSubordinating) currentIndent.coerceAtLeast(1) else nestedIndent(currentIndent)
                    cuts += Cut(absolute, nextIndent, force = commaBefore && isSubordinating)
                    currentIndent = nextIndent
                }
            }
        }

        val ordered = cuts.sortedBy { it.offset }
        val result = mutableListOf<Segment>()
        var cursor = start
        var inheritedIndent = 0
        for (candidate in ordered) {
            val cut = candidate.offset
            if (cut <= cursor || cut >= end) continue
            val forcedBoundary = candidate.force || text[cut - 1] == ':' || text[cut - 1] == ';' || text[cut] == '—'
            if (cut - cursor < 18 && !forcedBoundary) continue
            result += Segment(cursor, cut, inheritedIndent)
            cursor = cut
            inheritedIndent = candidate.indent
        }
        if (cursor < end) result += Segment(cursor, end, inheritedIndent)
        if (result.isEmpty()) result += Segment(start, end, 0)

        val wrapped = mutableListOf<Segment>()
        for (segment in result) {
            var partStart = segment.start
            val partEnd = segment.end
            while (partEnd - partStart > maxLength) {
                val viable = words.filter {
                    val position = start + it.range.first
                    position > partStart + 20 && position < partEnd - 1 && position <= partStart + maxLength &&
                        codeRanges.none { position in it } && protectedRanges.none { range -> position in range }
                }
                val candidate = viable.lastOrNull { it.value.lowercase() in conjunctions || it.value.lowercase() in prepositions } ?: viable.lastOrNull()
                if (candidate == null) break
                var cut = start + candidate.range.first
                while (cut > partStart && text[cut - 1].isWhitespace()) cut--
                val wordsLeft = wordRegex.findAll(text.substring(partStart, cut)).count()
                val wordsRight = wordRegex.findAll(text.substring(cut, partEnd)).count()
                if (cut <= partStart || wordsLeft < 3 || wordsRight < 3) break
                wrapped += Segment(partStart, cut, segment.indent)
                partStart = cut
            }
            if (partStart < partEnd) wrapped += Segment(partStart, partEnd, if (partStart == segment.start) segment.indent else (segment.indent + 1).coerceAtMost(3))
        }
        return wrapped
    }

    private fun isAuthorDash(text: String, dash: Int, end: Int): Boolean {
        val next = wordRegex.find(text.substring(dash + 1, end))?.value?.lowercase() ?: return false
        return next in attributionWords
    }

    private fun nestedIndent(indent: Int): Int = when (indent) { 0 -> 1; 1 -> 2; else -> 2 }

    private fun isDialogueReply(text: String, start: Int, end: Int): Boolean {
        val first = (start until end).firstOrNull { !text[it].isWhitespace() } ?: return false
        if (text[first] != '—' && text[first] != '-') return false
        return !isAuthorDash(text, first, end)
    }

    private fun isDialogueDash(text: String, dash: Int, start: Int): Boolean {
        if (dash <= start) return false
        return text.substring(start, dash).all { it.isWhitespace() }
    }

    private fun isAuthorClause(text: String, start: Int, end: Int): Boolean {
        val first = (start until end).firstOrNull { !text[it].isWhitespace() } ?: return false
        return (text[first] == '—' || text[first] == '-') && isAuthorDash(text, first, end)
    }

    private fun scanTokens(text: String): List<CodeToken> {
        val tokens = mutableListOf<CodeToken>()
        val quotes = mutableListOf<IntRange>()
        var quoteStart = -1
        var closing: Char? = null
        for (i in text.indices) {
            val character = text[i]
            if (quoteStart < 0 && character in quotePairs.keys) {
                quoteStart = i
                closing = quotePairs.getValue(character)
            } else if (quoteStart >= 0 && character == closing) {
                quotes += quoteStart until i + 1
                quoteStart = -1
                closing = null
            }
        }
        for (quote in quotes) tokens += CodeToken(quote.first, quote.last + 1, CodeTokenKind.QUOTE)
        fun quoted(offset: Int) = quotes.any { offset in it }

        val protectedTerms = protectedInlineRanges(text)
        for (match in numberRegex.findAll(text)) {
            if (!quoted(match.range.first) && !insideBackticks(text, match.range.first) &&
                protectedTerms.none { match.range.first in it }) tokens += CodeToken(match.range.first, match.range.last + 1, CodeTokenKind.NUMBER)
        }
        val backtickRanges = Regex("`[^`]*`").findAll(text).map { it.range }.toList()
        backtickRanges.forEach { range -> tokens += CodeToken(range.first, range.last + 1, CodeTokenKind.TECHNICAL) }
        val identifiers = Regex("(?<![\\p{L}\\d_])(?:[A-Z][A-Z0-9_]{2,}|[a-z][A-Za-z0-9]*[A-Z][A-Za-z0-9]*|[a-zA-Z]+_[a-zA-Z0-9_]+)(?![\\p{L}\\d_])")
        for (match in identifiers.findAll(text)) {
            if (backtickRanges.none { match.range.first in it } && !quoted(match.range.first))
                tokens += CodeToken(match.range.first, match.range.last + 1, CodeTokenKind.TECHNICAL)
        }
        val words = wordRegex.findAll(text).toList()
        val lower = words.map { it.value.lowercase() }
        val consumed = mutableSetOf<Int>()
        for (i in words.indices) {
            val phrase = multiwordConjunctions.firstOrNull { value ->
                val parts = value.split(' ')
                parts.indices.all { lower.getOrNull(i + it) == parts[it] }
            }
            if (phrase != null && !quoted(words[i].range.first)) {
                val parts = phrase.split(' ')
                val lastIndex = i + parts.lastIndex
                tokens += CodeToken(words[i].range.first, words[lastIndex].range.last + 1, CodeTokenKind.CONJUNCTION)
                for (wordIndex in i..lastIndex) consumed += wordIndex
            }
        }
        for ((index, match) in words.withIndex()) {
            val start = match.range.first
            if (quoted(start) || index in consumed) continue
            val word = lower[index]
            when {
                word.endsWith("n't") || word.endsWith("n’t") || word in negations -> tokens += CodeToken(start, match.range.last + 1, CodeTokenKind.NEGATION)
                word in conjunctions && word !in setOf("потому", "так", "как", "что", "несмотря", "на") -> tokens += CodeToken(start, match.range.last + 1, CodeTokenKind.CONJUNCTION)
            }
        }
        return tokens
    }
}
