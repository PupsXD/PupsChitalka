package com.ozvuchka.app.importer

import com.ozvuchka.app.data.Chapter
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.safety.Safelist

data class WebChapter(
    val title: String,
    val html: String,
    val sourceUrl: String,
    val nextUrl: String?,
)

/**
 * A web chapter as book text: its paragraphs, with the site's own title suffix dropped. The
 * paragraphs go through [htmlBlocks], so nested markup (a blockquote inside a blockquote, a
 * list inside a table) is visited once and never duplicated.
 */
fun WebChapter.toBookChapter(): Chapter {
    val body = Jsoup.parseBodyFragment(html).body()
    body.select(junkSelector).remove()
    val blocks = htmlBlocks(body)
    val paragraphs = if (blocks.isNotEmpty()) blocks else body.wholeText()
        .split(Regex("\\n+")).map(String::trim).filter(String::isNotBlank).map { it to null }
    val chapterTitle = title.substringBefore(" | ").trim().ifBlank { title }
    return chapterOf(chapterTitle, paragraphs).copy(sourceUrl = sourceUrl, nextUrl = nextUrl)
}

/**
 * Imports only the URL selected by the reader; [nextUrl] is offered for a separate action.
 * The import reports its [WebImportStage] through [onStage] as it goes and never throws:
 * the outcome is an [ImportResult], whose failures carry a typed [ImportError].
 */
object WebChapterImporter {
    private const val MAX_BROWSER_HTML_CHARS = 4_000_000

    /** Forgets the cookies; every import session starts and ends without borrowed ones. */
    fun clearWebSession() = WebFetch.clearSession()

    suspend fun importChapter(
        url: String,
        onStage: (WebImportStage) -> Unit = {},
    ): ImportResult = withContext(Dispatchers.IO) {
        onStage(WebImportStage.CONNECTING)
        classifyUrl(url)?.let { return@withContext ImportResult.Failure(it) }
        val requestedUrl = canonicalWebUrl(url)!!
        val cookies = CookieJar()
        onStage(WebImportStage.DOWNLOADING)
        val response = when (val fetched = WebFetch.fetch(requestedUrl, allowUrl = { allowsWebRedirect(requestedUrl, it) }, cookies = cookies)) {
            is WebFetch.FetchResult.Ok -> fetched.response
            is WebFetch.FetchResult.Failed -> return@withContext ImportResult.Failure(fetched.error)
        }
        val sourceUrl = canonicalWebUrl(response.url().toString())
            ?: return@withContext ImportResult.Failure(ImportError.of(ImportReason.BAD_URL))

        val contentType = response.contentType().orEmpty().lowercase(Locale.ROOT)
        if (allowedTypes.none(contentType::startsWith)) {
            return@withContext ImportResult.Failure(ImportError.of(ImportReason.NON_HTML))
        }

        val bytes = response.bodyAsBytes()
        val charset = resolveCharset(response.charset(), bytes)
        onStage(WebImportStage.EXTRACTING)
        extractFromHtml(String(bytes, charset), sourceUrl)
    }

    /** Extract a chapter from the current document of the in-app browser. */
    fun extractFromHtml(html: String, sourceUrl: String): ImportResult {
        classifyUrl(sourceUrl)?.let { return ImportResult.Failure(it) }
        if (html.length > MAX_BROWSER_HTML_CHARS) {
            return ImportResult.Failure(ImportError.of(ImportReason.TOO_LARGE))
        }
        val canonical = canonicalWebUrl(sourceUrl)!!
        val document = Jsoup.parse(html, canonical)
        if (isAntibotPage(document)) {
            return ImportResult.Failure(ImportError.of(ImportReason.ANTIBOT))
        }

        structuralEmptyNext(document, canonical)?.let { next ->
            return ImportResult.StructuralEmpty(canonical, next)
        }

        val host = runCatching { java.net.URI(canonical).host }.getOrNull().orEmpty()
        val article = findContentElement(document, host)
            ?: return ImportResult.Failure(pageFailure(document, canonical))
        val content = chapterContent(document, article)
        if (content.text().length < MIN_CHAPTER_CHARS) {
            return ImportResult.Failure(pageFailure(document, canonical))
        }
        // A page short enough to be a teaser that passed the length bar is not a chapter:
        // «продолжение доступно после подписки» must not become book text.
        if (isPaywallText(content.text())) {
            return ImportResult.Failure(ImportError.of(ImportReason.PAYWALL))
        }

        val safeHtml = Jsoup.clean(content.html(), canonical, Safelist.relaxed())
        if (Jsoup.parseBodyFragment(safeHtml).body().text().length < MIN_CHAPTER_CHARS) {
            return ImportResult.Failure(ImportError.of(ImportReason.EMPTY_CONTENT))
        }

        return ImportResult.Success(
            WebChapter(
                title = extractTitle(document, article),
                html = safeHtml,
                sourceUrl = canonical,
                nextUrl = extractNextUrl(document, canonical),
            ),
        )
    }

    /** Why a page did not give chapter text: the guarded pages have their own typed failure. */
    private fun pageFailure(document: Document, sourceUrl: String): ImportError = when {
        isLoginRedirect(document, sourceUrl) -> ImportError.of(ImportReason.LOGIN_REQUIRED)
        isPaywall(document) -> ImportError.of(ImportReason.PAYWALL)
        else -> ImportError.of(ImportReason.EMPTY_CONTENT)
    }

    private val dividerHeading = Regex(
        """(?iu)^(?:(?:part|book|act|часть|том|книга)\s+(?:[ivxlcdm]+|\d+)|пролог)(?:\s*[:.|–—-]\s*.+)?$""",
    )
    private val standardPart = Regex("^(/ebooks/[^/]+/[^/]+/text/)part-[0-9]+$")
    private val standardTitle = Regex("(?i)^.+ - Part [ivxlcdm0-9]+: .+$")

    internal fun structuralEmptyNext(document: Document, sourceUrl: String): String? {
        val uri = runCatching { java.net.URI(sourceUrl) }.getOrNull() ?: return null
        val standard = uri.host.equals("standardebooks.org", ignoreCase = true)
        val section = if (standard) {
            standardPart.matchEntire(uri.path.orEmpty())?.groupValues?.get(1) ?: return null
        } else null
        val title = document.title().trim()
        val heading = (sequenceOf(title) + document.select("h1, h2").asSequence().map { it.text().trim() })
            .firstOrNull(dividerHeading::matches)
        if (heading == null && !(standard && standardTitle.matches(title))) return null
        val body = cleanedContent(document.body())
        val text = body.text()
        if (text.length >= MIN_CHAPTER_CHARS || isLoginRedirect(document, sourceUrl) ||
            isPaywall(document) || isPaywallText(text) || isAntibotPage(document)
        ) return null
        if (heading?.startsWith("Пролог", ignoreCase = true) == true) {
            body.select("h1, h2, a[rel=next], a[rel=prev]").remove()
            if (body.text().isNotBlank() && !body.text().equals(heading, ignoreCase = true)) return null
        }
        val next = extractNextUrl(document, sourceUrl, explicitOnly = true) ?: return null
        if (section != null) {
            val nextPath = java.net.URI(next).path.orEmpty()
            if (!nextPath.startsWith(section) || nextPath == uri.path) return null
        }
        return next
    }

    /** Fetch one chapter through at most three explicitly announced structural dividers. */
    suspend fun importNextChapter(
        url: String,
        importer: suspend (String) -> ImportResult = ::importChapter,
    ): ImportResult {
        var current = url
        val visited = linkedSetOf<String>()
        repeat(MAX_STRUCTURAL_EMPTY_HOPS + 1) { hop ->
            val canonical = canonicalWebUrl(current)
                ?: return ImportResult.Failure(ImportError.of(ImportReason.BAD_URL))
            if (!visited.add(canonical)) {
                return ImportResult.Failure(ImportError.of(ImportReason.EMPTY_CONTENT))
            }
            when (val result = importer(canonical)) {
                is ImportResult.StructuralEmpty -> {
                    if (hop == MAX_STRUCTURAL_EMPTY_HOPS) {
                        return ImportResult.Failure(ImportError.of(ImportReason.EMPTY_CONTENT))
                    }
                    current = result.nextUrl
                }
                else -> return result
            }
        }
        return ImportResult.Failure(ImportError.of(ImportReason.EMPTY_CONTENT))
    }

    private const val MAX_STRUCTURAL_EMPTY_HOPS = 3

    /** The content types a chapter page may come as. */
    private val allowedTypes = listOf(
        "text/html", "application/xhtml+xml", "application/xml", "text/xml",
    )

    /** The typed failure of an error response; the shared fetch does the work. */
    internal fun statusErrorOf(
        statusCode: Int,
        statusMessage: String?,
        url: String,
        charsetHeader: String?,
        body: ByteArray,
    ): ImportError = WebFetch.statusErrorOf(statusCode, statusMessage, url, charsetHeader, body)

    internal fun extractTitle(document: Document, article: org.jsoup.nodes.Element): String {
        val heading = article.closest(".story")?.selectFirst("h1")
            ?: article.selectFirst("h1")
            ?: document.selectFirst("h1[itemprop=name]")
            ?: document.selectFirst("h1")
        val headingText = heading?.clone()?.apply {
            select(".category, [hidden], [aria-hidden=true]").remove()
        }?.text()?.trim().orEmpty()
        val bookTitle = heading?.selectFirst(".category a[rel=up], .category a")
            ?.text()?.trim().orEmpty()
        if (headingText.isNotBlank() && bookTitle.isNotBlank() && headingText != bookTitle) {
            return "$headingText | $bookTitle"
        }
        return headingText.ifBlank {
            breadcrumbTitle(document)
        }.ifBlank {
            document.selectFirst("meta[property=og:title]")?.attr("content")?.trim().orEmpty()
        }.ifBlank {
            document.title().trim()
        }.ifBlank {
            "Глава"
        }
    }

    /**
     * The title from the page's schema.org breadcrumbs: the last two crumbs name the chapter
     * and the book, while the first repeats the site's own name and is dropped. Reader sites
     * put the whole «Читать ... - Страница N - библиотека» line into og:title, so the crumbs
     * come before it. A page without crumbs gives an empty string and falls through.
     */
    private fun breadcrumbTitle(document: Document): String {
        val siteName = document.selectFirst("meta[property=og:site_name]")
            ?.attr("content")?.let(::normalizeText).orEmpty()
        val crumbs = document.select("[itemtype*=BreadcrumbList] [itemprop=name]")
            .map { normalizeText(it.text()) }
            .filter { it.isNotEmpty() && !it.equals(siteName, ignoreCase = true) }
        return when {
            crumbs.size >= 2 -> "${crumbs.last()} | ${crumbs[crumbs.size - 2]}"
            crumbs.size == 1 -> crumbs.single()
            else -> ""
        }
    }
}
