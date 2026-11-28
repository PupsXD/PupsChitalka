package com.ozvuchka.app.importer

import org.jsoup.Jsoup
import org.junit.Assert.*
import org.junit.Test

class WebDomExtractionTest {
    private val url = "https://serial.example/story"

    @Test fun shortHiddenChallengesAndLongRealChaptersAreDistinguished() {
        for (markup in listOf("<script>var cf_chl_opt = {};</script>", "<script src='/challenge-platform/js'></script>",
            "<img src='/cdn-cgi/challenge/a'>", "<div class='cf-turnstile'></div>", "<div id='cf-browser-verification'></div>")) {
            val challenge = "<title>Reader</title><body>$markup<p>Please wait</p>"
            val result = WebChapterImporter.extractFromHtml(challenge, url) as ImportResult.Failure
            assertEquals(markup, ImportReason.ANTIBOT, result.error.reason)
            assertFalse(isAntibotPage(Jsoup.parse(challenge + "<p>" + "x".repeat(1501) + "</p>")))
        }
    }

    @Test fun onlyContentsLabelsAndBoundedPathOrQueryTokensBlockNext() {
        fun link(path: String, label: String): String? =
            extractNextUrl(Jsoup.parse("<a rel='next' href='$path'>$label</a>", url), url)
        for (path in listOf("/photo-chapter-2", "/stock/2", "/stock-story/2", "/protocol/3")) {
            assertEquals("https://serial.example$path", link(path, "Next chapter"))
        }
        for (path in listOf("/toc", "/contents.html", "/index?view=toc", "/soderzhanie/2")) assertNull(link(path, "Next"))
        for (label in listOf("Содержание", "Table of contents", "TOC")) assertNull(link("/second", label))
        assertEquals("https://serial.example/second", link("/second", "Protocol"))
    }

    @Test fun dividersRequireAnExplicitSameSiteNextAndRejectGuardedOrSubstantivePages() {
        val part = "$url/part-2"
        val next = "$url/chapter-3"
        fun extract(body: String, head: String = "") =
            WebChapterImporter.extractFromHtml("<head>$head</head><body>$body</body>", part)
        val rel = "<a rel='next' href='chapter-3'>Next</a>"
        for (heading in listOf("Part I", "Book II", "Act 1", "Часть 2", "Том 3", "Книга 1", "Пролог")) {
            assertEquals(ImportResult.StructuralEmpty(part, next), extract("<h2>$heading</h2>$rel"))
        }
        assertEquals(ImportResult.StructuralEmpty(part, next), extract("", "<title>Part I</title><link rel='next' href='chapter-3'>"))
        for (body in listOf("<h1>Part I</h1>", "<h1>Part I</h1><a href='chapter-3'>Next</a>",
            "<h1>Part I</h1><a rel='next' href='https://elsewhere.example/next'>Next</a>",
            "<h1>Part I</h1><a rel='next' href='#top'>Next</a>", "<h1>Chapter 2</h1>$rel",
            "<h1>Пролог</h1><p>Она вернулась лишь под утро.</p>$rel",
            "<h1>Part I</h1>" + "<p>Real chapter prose. </p>".repeat(15) + rel)) {
            assertFalse(body, extract(body) is ImportResult.StructuralEmpty)
        }
        for ((guard, reason) in listOf("<input type='password'>" to ImportReason.LOGIN_REQUIRED,
            "premium access" to ImportReason.PAYWALL, "<div id='cf-turnstile'></div>" to ImportReason.ANTIBOT)) {
            assertEquals(reason, (extract("<h1>Part I</h1>$guard$rel") as ImportResult.Failure).error.reason)
        }
    }

    @Test fun browserDomProducesCanonicalSanitizedChapterFromLitmirFixture() {
        val html = javaClass.getResource("/importer/litmir-chapter.html")!!.readText()
            .replace("Билли обратил", "<script>bad()</script>Билли обратил")
        val result = WebChapterImporter.extractFromHtml(html, "https://LITMIR.CLUB/br/?b=149221&p=2#section")
        val chapter = (result as ImportResult.Success).chapter
        assertEquals("Стр.2 | Кракен", chapter.title)
        assertEquals("https://litmir.club/br/?b=149221&p=2", chapter.sourceUrl)
        assertEquals("https://litmir.club/br/?b=149221&p=3", chapter.nextUrl)
        assertTrue(chapter.toBookChapter().paragraphs.any { it.startsWith("Билли обратил внимание") })
        assertFalse(chapter.html.contains("bad()"))
        assertFalse(chapter.html.contains("Оглавление"))
    }

    @Test fun separateCookieSessionsCanInterleaveWithoutClearingOrBorrowingValues() {
        val manual = CookieJar()
        val prefetch = CookieJar()
        manual.remember(url, mapOf("session" to "first"))
        prefetch.remember(url, mapOf("session" to "second"))
        WebFetch.clearSession()
        manual.remember("$url/next", mapOf("page" to "2"))
        assertEquals(mapOf("session" to "first", "page" to "2"), manual.forUrl(url))
        assertEquals(mapOf("session" to "second"), prefetch.forUrl("$url/next"))
        assertTrue(manual.forUrl("https://other.example/next").isEmpty())
    }

    @Test fun browserFallbackIsOfferedForInteractiveFailures() {
        val expected = setOf(ImportReason.ANTIBOT, ImportReason.HTTP_403, ImportReason.HTTP_401,
            ImportReason.LOGIN_REQUIRED, ImportReason.EMPTY_CONTENT)
        assertEquals(expected, ImportReason.entries.filter { ImportError.of(it).supportsBrowserFallback }.toSet())
    }
}
