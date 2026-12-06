package com.ozvuchka.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CodeShapeFormatterTest {
    @Test
    fun sourceBlockKeepsExactLinesAndHeuristicRejectsWrappedProse() {
        val source = "fun main() {\n  val v = 1.2.3\n\n  println(v)\n}"
        assertTrue(CodeShapeFormatter.isLikelyCodeBlock(source))
        val lines = CodeShapeFormatter.formatCodeBlock(source)
        assertEquals(listOf("fun main() {", "  val v = 1.2.3", "", "  println(v)", "}"), lines.map { it.text })
        lines.forEach { assertEquals(source.substring(it.originalStart, it.originalEnd), it.text) }
        assertFalse(CodeShapeFormatter.isLikelyCodeBlock("Let us begin.\nClass comes later."))
    }

    @Test
    fun punctuationSplitterProtectsBackticksVersionsUrlsAndCommonAbbreviations() {
        val source = "Use `a.b()` with v0.3.1 at https://example.test/a.b. e.g. this works. Далее рис. 2 готов."
        val lines = CodeShapeFormatter.format(source)
        assertSourceCoverage(source, lines)
        assertTrue(lines.any { it.text.contains("`a.b()`") })
        assertTrue(lines.any { it.text.contains("v0.3.1") })
        assertTrue(lines.any { it.text.contains("https://example.test/a.b") })
        assertTrue(lines.any { it.text.contains("e.g. this works.") })
        assertTrue(lines.flatMap { it.tokens }.any { it.kind == CodeTokenKind.TECHNICAL && source.substring(it.start, it.end) == "`a.b()`" })
        assertEquals(2, lines.count { it.indentLevel == 0 })
    }

    @Test
    fun parentheticalPassDoesNotSplitCallInsideBackticks() {
        val source = "Call `merge(left, right)` now."
        val lines = CodeShapeFormatter.format(source)
        assertTrue(lines.any { it.text.contains("`merge(left, right)`") })
        assertSourceCoverage(source, lines)
    }

    @Test
    fun sourceFallbackRecognizesFunctionBodiesButNotSentenceInitialKeywords() {
        assertTrue(CodeShapeFormatter.isLikelyCodeBlock("fn ready() {\n    compute()\n}"))
        assertFalse(CodeShapeFormatter.isLikelyCodeBlock("Let us start here.\nClass follows in the next chapter."))
    }

    @Test
    fun sourceSlicesCoverEveryNonWhitespaceCharacterOnceAndInOrder() {
        val source = "Доктор сказал: «Не уходи, потому что 3.14 важно!». Он (тихо) остался — несмотря на дождь."
        val lines = CodeShapeFormatter.format(source)

        assertTrue(lines.isNotEmpty())
        val covered = mutableListOf<Int>()
        lines.forEach { line ->
            assertEquals(source.substring(line.originalStart, line.originalEnd), line.text)
            assertEquals(line.text, line.text.trim())
            covered += (line.originalStart until line.originalEnd).filter { !source[it].isWhitespace() }
        }
        assertEquals(source.indices.filter { !source[it].isWhitespace() }, covered)
    }

    @Test
    fun sentencesAndCommonAbbreviationsAreRecognized() {
        val text = "Dr. Smith bought 3.14 kg. Mrs. Jones agreed! Это конец? Да."
        val lines = CodeShapeFormatter.format(text)
        assertTrue(lines.count { it.indentLevel == 0 } >= 4)
        assertFalse(lines.any { it.text.trim() in setOf("Dr.", "Mrs.") })
        assertTrue(lines.any { it.text.contains("3.14") })
    }

    @Test
    fun decimalAndClosingQuoteDoNotSplitSentence() {
        val text = "Он сказал: «В 3.14 раза!». Потом ушёл."
        val lines = CodeShapeFormatter.format(text)
        assertEquals(2, lines.count { it.indentLevel == 0 })
        assertTrue(lines.any { it.text.contains("!»." ) })
    }

    @Test
    fun clausesAndLongLinesUseNestedIndentWithoutDroppingDelimiters() {
        val text = "Она открыла окно, потому что в комнате было жарко, и включила вентилятор; затем вернулась к книге."
        val lines = CodeShapeFormatter.format(text, maxLineLength = 40)
        assertTrue(lines.any { it.indentLevel == 1 })
        assertTrue(lines.any { it.indentLevel == 2 })
        assertTrue(lines.any { it.text.contains(',') || it.text.contains(';') })
        assertSourceCoverage(text, lines)
    }

    @Test
    fun parentheticalsIncludingNestedGroupsBecomeSeparateIndentedLines() {
        val text = "Он вернулся (очень поздно (почти ночью)) домой."
        val lines = CodeShapeFormatter.format(text)
        val parenthetical = lines.single { it.isParenthetical }
        assertEquals("(очень поздно (почти ночью))", parenthetical.text)
        assertEquals(1, parenthetical.indentLevel)
        assertTrue(parenthetical.tokens.any { it.kind == CodeTokenKind.PARENTHETICAL })
        assertSourceCoverage(text, lines)
    }

    @Test
    fun malformedParenthesesStayInTheSourceAndDoNotLoseCharacters() {
        val text = "Фраза (без закрытия, но целая."
        val lines = CodeShapeFormatter.format(text)
        assertSourceCoverage(text, lines)
        assertTrue(lines.none { it.isParenthetical })
    }

    @Test
    fun dialogueDashStaysWithReplyAndAuthorClauseIsNested() {
        val text = "— Иди домой! — сказал он. — Уже иду."
        val lines = CodeShapeFormatter.format(text)
        assertTrue(lines.any { it.text.contains("— Иди") && it.indentLevel == 0 })
        assertTrue(lines.any { it.text.contains("сказал") && it.indentLevel > 0 })
        assertTrue(lines.any { it.text.contains("— Уже") && it.indentLevel == 0 })
        assertSourceCoverage(text, lines)
    }

    @Test
    fun recognizesRussianEnglishAndMultWordTokensAndQuotedSpans() {
        val text = "Я не уйду, потому что 15%, and I can't stay; «ничего иного» не нужно."
        val tokens = CodeShapeFormatter.format(text).flatMap { it.tokens }
        fun source(token: CodeToken) = text.substring(token.start, token.end)

        assertTrue(tokens.any { it.kind == CodeTokenKind.NEGATION && source(it) == "не" })
        assertTrue(tokens.any { it.kind == CodeTokenKind.NEGATION && source(it) == "can't" })
        assertTrue(tokens.any { it.kind == CodeTokenKind.CONJUNCTION && source(it) == "потому что" })
        assertTrue(tokens.any { it.kind == CodeTokenKind.NUMBER && source(it) == "15%" })
        assertTrue(tokens.any { it.kind == CodeTokenKind.QUOTE && source(it) == "«ничего иного»" })
        assertFalse(tokens.any { it.kind == CodeTokenKind.NEGATION && source(it) == "ничего" })
    }

    @Test
    fun detectsSourceHeadingAndKeepsSyntheticPrefixInMetadata() {
        val text = "## Глава первая"
        val line = CodeShapeFormatter.format(text).single()
        assertEquals(text, line.text)
        assertEquals(null, line.headingPrefix)
        assertTrue(line.isHeading)
        assertTrue(line.tokens.any { it.kind == CodeTokenKind.HEADING_PREFIX && text.substring(it.start, it.end) == "##" })
        assertEquals(0, line.originalStart)
        assertEquals(text.length, line.originalEnd)
    }

    @Test
    fun explicitHeadingKeepsCompatibleSignature() {
        val line = CodeShapeFormatter.format("Глава первая", heading = true).single()
        assertEquals("Глава первая", line.text)
        assertEquals("#", line.headingPrefix)
        assertTrue(line.isHeading)
    }

    @Test
    fun structuralLevelsStayAtOneThenTwoAndLinesAreTrimmedSlices() {
        val source = "Он сказал: первая часть готова, а вложенная часть подождёт; последняя часть проверена."
        val lines = CodeShapeFormatter.format(source)

        assertEquals(listOf("Он сказал:", "первая часть готова,", "а вложенная часть подождёт;", "последняя часть проверена."), lines.map { it.text })
        assertEquals(listOf(0, 1, 2, 1), lines.map { it.indentLevel })
        lines.forEach { line ->
            assertEquals(source.substring(line.originalStart, line.originalEnd), line.text)
            assertEquals(line.text, line.text.trim())
        }
    }

    @Test
    fun authorDashStartsItsOwnNestedLineButDialogueDashStaysWithReply() {
        val text = "— Не спеши, — сказал он. — Он ушёл."
        val lines = CodeShapeFormatter.format(text)
        assertEquals(listOf("— Не спеши,", "— сказал он.", "— Он ушёл."), lines.map { it.text })
        assertEquals(listOf(0, 1, 0), lines.map { it.indentLevel })
    }

    @Test
    fun russianAbbreviationsAndEnglishOrdinalsAreTokensNotSentenceCuts() {
        val text = "Взяли 1st, 2nd, 3rd и 4th места. Далее т. д. и т. п."
        val lines = CodeShapeFormatter.format(text)
        val numbers = lines.flatMap { it.tokens }.filter { it.kind == CodeTokenKind.NUMBER }.map { text.substring(it.start, it.end) }
        assertTrue(numbers.containsAll(listOf("1st", "2nd", "3rd", "4th")))
        assertEquals(2, lines.count { it.indentLevel == 0 })
        assertFalse(lines.any { it.text.trim() in setOf("т.", "д.", "п.") })
    }

    @Test
    fun decimalCommaIsNotAClauseBoundaryAndQuotedNumbersAreOnlyQuoted() {
        val text = "Число 12345,67 важно, а «42» просто цитата."
        val lines = CodeShapeFormatter.format(text)
        assertFalse(lines.any { it.text == "67" })
        val tokens = lines.flatMap { it.tokens }
        assertTrue(tokens.any { it.kind == CodeTokenKind.NUMBER && text.substring(it.start, it.end) == "12345,67" })
        assertTrue(tokens.none { it.kind == CodeTokenKind.NUMBER && text.substring(it.start, it.end) == "42" })
        assertTrue(tokens.any { it.kind == CodeTokenKind.QUOTE && text.substring(it.start, it.end) == "«42»" })
    }

    @Test
    fun multiwordConjunctionsAreSingleTokensWithoutConstituentDuplicates() {
        val text = "Я остался потому что шёл дождь, так как было поздно, несмотря на ветер."
        val tokens = CodeShapeFormatter.format(text).flatMap { it.tokens }
        val conjunctions = tokens.filter { it.kind == CodeTokenKind.CONJUNCTION }.map { text.substring(it.start, it.end) }
        assertTrue(conjunctions.containsAll(listOf("потому что", "так как", "несмотря на")))
        assertFalse(conjunctions.any { it in setOf("потому", "что", "так", "как", "несмотря", "на") })
    }

    @Test
    fun explicitHeadingMetadataAppearsOnlyOnFirstWrappedLine() {
        val lines = CodeShapeFormatter.format("Длинный заголовок состоит из нескольких смысловых частей для переноса", heading = true, maxLineLength = 28)
        assertTrue(lines.size > 1)
        assertEquals(listOf("#"), lines.mapNotNull { it.headingPrefix })
        assertTrue(lines.all { it.isHeading })
    }

    @Test
    fun internalEmDashSeparatesTwoClausesAndKeepsDashOnFirstLine() {
        val source = "Я ушёл — дома было холодно."
        val lines = CodeShapeFormatter.format(source)

        assertEquals(listOf("Я ушёл —", "дома было холодно."), lines.map { it.text })
        assertEquals(listOf(0, 1), lines.map { it.indentLevel })
        assertEquals(source.indexOf("Я"), lines.first().originalStart)
        assertEquals(source.indexOf("—") + 1, lines.first().originalEnd)
        assertEquals(source.indexOf("дома"), lines.last().originalStart)
        lines.forEach { assertEquals(source.substring(it.originalStart, it.originalEnd), it.text) }
    }

    @Test
    fun shortSubordinateClauseAfterCommaStillStartsNestedLine() {
        val source = "Он ушёл, потому что стемнело."
        val lines = CodeShapeFormatter.format(source)

        assertEquals(listOf("Он ушёл,", "потому что стемнело."), lines.map { it.text })
        assertEquals(listOf(0, 1), lines.map { it.indentLevel })
        assertEquals(source.indexOf("Он"), lines.first().originalStart)
        assertEquals(source.indexOf("потому"), lines.last().originalStart)
        lines.forEach { assertEquals(source.substring(it.originalStart, it.originalEnd), it.text) }
    }

    @Test
    fun shortCommaListWithoutConjunctionRemainsOneLine() {
        val simpleList = "Он купил хлеб, молоко."
        assertEquals(listOf(simpleList), CodeShapeFormatter.format(simpleList).map { it.text })

        val twoItems = "Хлеб, молоко."
        assertEquals(listOf(twoItems), CodeShapeFormatter.format(twoItems).map { it.text })
    }

    @Test
    fun abbreviationInsideQuoteDoesNotCreateSentenceBoundary() {
        val source = "I said \"Dr. Smith is here.\" Then I left."
        val lines = CodeShapeFormatter.format(source)

        assertEquals(2, lines.count { it.indentLevel == 0 })
        assertTrue(lines.any { it.text.contains("Dr. Smith is here.") })
        val quote = lines.flatMap { it.tokens }.single { it.kind == CodeTokenKind.QUOTE }
        assertEquals("\"Dr. Smith is here.\"", source.substring(quote.start, quote.end))
    }

    @Test
    fun shortSubordinateClausesAfterCommaUseOneIndentLevel() {
        val russian = "Я ушёл, когда стемнело."
        val russianLines = CodeShapeFormatter.format(russian)
        assertEquals(listOf("Я ушёл,", "когда стемнело."), russianLines.map { it.text })
        assertEquals(listOf(0, 1), russianLines.map { it.indentLevel })
        assertEquals(russian.indexOf("Я"), russianLines[0].originalStart)
        assertEquals(russian.indexOf("когда"), russianLines[1].originalStart)
        russianLines.forEach { assertEquals(russian.substring(it.originalStart, it.originalEnd), it.text) }

        val english = "I left, because it was late."
        val englishLines = CodeShapeFormatter.format(english)
        assertEquals(listOf("I left,", "because it was late."), englishLines.map { it.text })
        assertEquals(listOf(0, 1), englishLines.map { it.indentLevel })
        assertEquals(english.indexOf("because"), englishLines[1].originalStart)
        englishLines.forEach { assertEquals(english.substring(it.originalStart, it.originalEnd), it.text) }
    }

    @Test
    fun shortStandaloneCoordinatorDoesNotSplitAList() {
        val source = "Хлеб и молоко."
        assertEquals(listOf(source), CodeShapeFormatter.format(source).map { it.text })
    }

    private fun assertSourceCoverage(text: String, lines: List<CodeShapeLine>) {
        val covered = mutableListOf<Int>()
        lines.forEach { line ->
            assertEquals(text.substring(line.originalStart, line.originalEnd), line.text)
            assertEquals(line.text, line.text.trim())
            covered += (line.originalStart until line.originalEnd).filter { !text[it].isWhitespace() }
        }
        assertEquals(text.indices.filter { !text[it].isWhitespace() }, covered)
    }
}
