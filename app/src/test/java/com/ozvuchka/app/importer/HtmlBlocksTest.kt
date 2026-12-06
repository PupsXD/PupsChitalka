package com.ozvuchka.app.importer

import com.ozvuchka.app.data.Chapter
import com.ozvuchka.app.data.ParagraphKind
import com.ozvuchka.app.data.ParagraphStyle
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.File

class HtmlBlocksTest {
    @Test
    fun htmlBookImportKeepsCodeStyleAndLayout() {
        val file = File.createTempFile("html-code-", ".html")
        try {
            file.writeText("<html><body><p>Before code.</p><pre>  val x = 1<br><br>  return x</pre><p>After code.</p></body></html>")
            val book = readTextBook(file, "Fallback", "HTML")
            val chapter = book.chapters.single()
            assertEquals(listOf("Before code.", "  val x = 1\n\n  return x", "After code."), chapter.paragraphs)
            assertEquals(ParagraphStyle(ParagraphKind.CODE), chapter.styles[1])
        } finally {
            file.delete()
        }
    }

    @Test
    fun codeBlocksKeepIndentBlankLinesAndNestedHighlightMarkup() {
        val body = Jsoup.parse("""
            <pre><code>  val answer = 42<br><br>    println(answer)</code></pre>
            <div class="sourceCode"><p>if ok {<span class="kw"> return</span> true
            }</p></div>
            <code>standalone()</code>
            <p>Use <code>inline_value</code> safely.</p>
        """).body()
        assertEquals(
            listOf(
                "  val answer = 42\n\n    println(answer)" to ParagraphStyle(ParagraphKind.CODE),
                "if ok { return true\n            }" to ParagraphStyle(ParagraphKind.CODE),
                "standalone()" to ParagraphStyle(ParagraphKind.CODE),
                "Use inline_value safely." to null,
            ),
            htmlBlocks(body),
        )
        assertEquals("  first  item\n\n second", normalizeCodeText("\r\n  first\titem\r\n\r\n second\r"))
    }

    @Test
    fun headingsPicturesCaptionsAndTablesKeepTheirLook() {
        val body = Jsoup.parse(
            """
            <h2>Pools</h2>
            <p>A pool gathers resources.</p>
            <figure><img src="pool.png" alt="A pool"/><figcaption>Figure 1. A pool</figcaption></figure>
            <table><tr><th>Tweak</th><th>Wins</th></tr><tr><td>No tweaks</td><td>929</td></tr></table>
            <div class="note">Tip: pools can be empty.</div>
            <img src="missing.png" alt="Lost picture"/>
            """.trimIndent(),
        ).body()
        val picture = ParagraphStyle(ParagraphKind.IMAGE, "img1.png", 640, 480)
        val blocks = htmlBlocks(body) { element -> if (element.attr("src") == "pool.png") picture else null }
        assertEquals(
            listOf(
                "Pools" to ParagraphStyle(ParagraphKind.HEADING),
                "A pool gathers resources." to null,
                "" to picture,
                "Figure 1. A pool" to ParagraphStyle(ParagraphKind.CAPTION),
                "Tweak\tWins" to ParagraphStyle(ParagraphKind.TABLE_HEADER),
                "No tweaks\t929" to ParagraphStyle(ParagraphKind.TABLE_ROW),
                "Tip: pools can be empty." to ParagraphStyle(ParagraphKind.NOTE),
                "Иллюстрация: Lost picture" to null,
            ),
            blocks,
        )
        val chapter = chapterOf("Chapter", blocks)
        assertEquals(setOf(0, 2, 3, 4, 5, 6), chapter.styles.keys)
    }

    @Test
    fun aLongChapterIsSplitWithItsLooks() {
        val paragraphs = List(6) { "x".repeat(10) }
        val chapter = Chapter("Book", paragraphs, styles = mapOf(1 to ParagraphStyle(ParagraphKind.HEADING), 4 to ParagraphStyle(ParagraphKind.CAPTION)))
        val parts = splitLongChapter(chapter, maxChapterChars = 30)
        assertEquals(listOf("Book", "Часть 2"), parts.map { it.title })
        assertEquals(mapOf(1 to ParagraphStyle(ParagraphKind.HEADING)), parts[0].styles)
        assertEquals(mapOf(1 to ParagraphStyle(ParagraphKind.CAPTION)), parts[1].styles)
    }
}
