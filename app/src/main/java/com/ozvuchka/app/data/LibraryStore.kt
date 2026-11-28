package com.ozvuchka.app.data

import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Copies imported text into the app's private storage so reading survives source-file removal. */
class LibraryStore(context: Context) {
    private val directory = File(context.filesDir, "library").apply { mkdirs() }

    /**
     * Reading positions change on every page turn and every narrated sentence. They live in a
     * small preferences file, so a position update never rewrites a multi-megabyte book file.
     */
    private val positions: SharedPreferences =
        context.applicationContext.getSharedPreferences("reading_positions", Context.MODE_PRIVATE)

    private val index = AtomicFile(File(directory, "library_index.json"))

    @Synchronized
    fun all(): List<Book> = synchronized(storageLock) {
        allMeta().mapNotNull { get(it.id) }
    }

    @Synchronized
    fun get(id: String): Book? = synchronized(storageLock) {
        readBook(fileFor(id))?.let { book ->
            val position = positionOf(id, book.chapters.size) ?: return@let book
            book.copy(currentChapter = position.chapter, chapterProgress = position.progress,
                lastOpenedAt = maxOf(position.openedAt, book.lastOpenedAt))
        }
    }

    private fun readBook(file: File): Book? = runCatching {
        val book = decode(JSONObject(AtomicFile(file).readFully().toString(Charsets.UTF_8)))
        book.takeIf { it.id == file.nameWithoutExtension }
    }.getOrNull()

    @Synchronized
    fun allMeta(): List<BookMeta> = synchronized(storageLock) {
        reconcile().values.map { entry ->
            val meta = entry.meta
            val position = positionOf(meta.id, meta.chapterCount)
            val chapter = position?.chapter ?: meta.currentChapter
            meta.copy(
                currentChapter = chapter, currentChapterTitle = entry.titles.getOrNull(chapter).orEmpty(),
                chapterProgress = position?.progress ?: meta.chapterProgress,
                lastOpenedAt = maxOf(meta.lastOpenedAt, position?.openedAt ?: 0L),
            )
        }.sortedByDescending { maxOf(it.lastOpenedAt, it.addedAt) }
    }

    @Synchronized
    fun shelves(): List<String> = allMeta().map { it.shelf }.filter(String::isNotBlank).distinct().sorted()

    @Synchronized
    fun save(book: Book) = synchronized(storageLock) {
        require(book.chapters.isNotEmpty()) { "A book needs at least one chapter" }
        persist(book)
        writePosition(book.id, book.currentChapter, book.chapterProgress, book.lastOpenedAt)
    }

    private fun persist(book: Book) {
        val file = fileFor(book.id)
        writeJson(AtomicFile(file), encode(book))
        // The book JSON is authoritative; index update is best-effort and auto-rebuilds on next read.
        runCatching {
            reconcile(IndexedBook(book.toMeta(), book.chapters.map(Chapter::title), file.lastModified()))
        }
    }

    @Synchronized
    fun updateMetadata(id: String, title: String, author: String, shelf: String): Book? = synchronized(storageLock) {
        val book = get(id) ?: return null
        book.copy(title = title.trim().ifBlank { book.title }, author = author.trim(), shelf = shelf.trim())
            .also(::persist)
    }

    @Synchronized
    fun appendChapter(id: String, chapter: Chapter): Book? = synchronized(storageLock) {
        val book = get(id) ?: return null
        if (chapter.sourceUrl != null && book.chapters.any { it.sourceUrl == chapter.sourceUrl }) return null
        book.copy(chapters = book.chapters + chapter).also(::persist)
    }

    /** File names and mtimes are sufficient for unchanged books. Never cache live preferences. */
    private fun reconcile(replacement: IndexedBook? = null): Map<String, IndexedBook> {
        val cached = runCatching {
            val json = JSONObject(index.readFully().toString(Charsets.UTF_8))
            json.keys().asSequence().associateWith { id ->
                IndexedBook.decode(json.getJSONObject(id)).also { require(it.meta.id == id) }
            }
        }.getOrNull()
        val entries = mutableMapOf<String, IndexedBook>()
        val files = directory.listFiles() ?: throw java.io.IOException("Cannot list library")
        // Android 10 AtomicFile may leave only <id>.json.bak after an interrupted write.
        val books = files.asSequence().filter(File::isFile)
            .map { if (it.name.endsWith(".json.bak")) File(directory, it.name.removeSuffix(".bak")) else it }
            .filter { it.extension == "json" && validBookId.matches(it.nameWithoutExtension) }
            .distinct()
        for (file in books) {
            val id = file.nameWithoutExtension
            val previous = cached?.get(id)
            val entry = when {
                replacement?.meta?.id == id -> replacement
                previous?.modified == file.lastModified() && !backupOf(file).exists() -> previous
                else -> readBook(file)?.let { IndexedBook(it.toMeta(), it.chapters.map(Chapter::title), file.lastModified()) }
            }
            if (entry != null) entries[id] = entry
        }
        if (cached == null || replacement != null || cached.keys != entries.keys ||
            entries.any { (id, entry) -> cached[id] !== entry }
        ) {
            writeJson(index, JSONObject().apply { entries.forEach { (id, entry) -> put(id, entry.encode()) } })
        }
        return entries
    }

    private data class IndexedBook(val meta: BookMeta, val titles: List<String>, val modified: Long) {
        fun encode() = JSONObject().apply {
            put("id", meta.id)
            put("title", meta.title)
            put("author", meta.author)
            put("format", meta.format)
            put("source", meta.source ?: JSONObject.NULL)
            put("shelf", meta.shelf)
            put("chapterCount", meta.chapterCount)
            put("chapterTitles", JSONArray(titles))
            put("currentChapter", meta.currentChapter)
            put("chapterProgress", meta.chapterProgress.toDouble())
            put("addedAt", meta.addedAt)
            put("lastOpenedAt", meta.lastOpenedAt)
            put("isWebBook", meta.isWebBook)
            put("fileModified", modified)
        }

        companion object {
            fun decode(json: JSONObject): IndexedBook {
                val array = json.getJSONArray("chapterTitles")
                val count = json.getInt("chapterCount")
                require(array.length() == count)
                val meta = BookMeta(
                    id = json.getString("id"), title = json.getString("title"), author = json.getString("author"),
                    format = json.getString("format"), source = if (json.isNull("source")) null else json.getString("source"),
                    shelf = json.getString("shelf"), chapterCount = count, currentChapter = json.getInt("currentChapter"),
                    chapterProgress = json.getDouble("chapterProgress").toFloat(), addedAt = json.getLong("addedAt"),
                    lastOpenedAt = json.getLong("lastOpenedAt"), isWebBook = json.getBoolean("isWebBook"),
                )
                return IndexedBook(meta, List(count, array::getString), json.getLong("fileModified"))
            }
        }
    }

    private fun writeJson(target: AtomicFile, json: JSONObject) {
        val stream = target.startWrite()
        try {
            stream.write(json.toString().toByteArray(Charsets.UTF_8))
            target.finishWrite(stream)
        } catch (error: Throwable) {
            target.failWrite(stream)
            throw error
        }
    }

    fun lastOpenedId(): String? = synchronized(storageLock) {
        positions.all.entries.mapNotNull { (id, value) ->
            (value as? String)?.split('|')?.getOrNull(2)?.toLongOrNull()?.let { id to it }
        }.filter { (id, _) -> validBookId.matches(id) && hasBook(fileFor(id)) }.maxByOrNull { it.second }?.first
    }

    fun updatePosition(id: String, chapterIndex: Int, chapterProgress: Float, openedAt: Long? = null) =
        synchronized(storageLock) {
            val previousOpened = storedPosition(id)?.getOrNull(2)?.toLongOrNull() ?: 0L
            writePosition(id, chapterIndex.coerceAtLeast(0), chapterProgress.coerceIn(0f, 1f), openedAt ?: previousOpened)
        }

    @Synchronized
    fun delete(id: String): Boolean = synchronized(storageLock) {
        val file = fileFor(id)
        if (!hasBook(file)) return false
        AtomicFile(file).delete()
        if (hasBook(file)) return false
        positions.edit().remove(id).apply()
        reconcile()
        true
    }

    private fun writePosition(id: String, chapter: Int, progress: Float, openedAt: Long) {
        positions.edit().putString(id, "$chapter|$progress|$openedAt").apply()
    }

    private data class Position(val chapter: Int, val progress: Float, val openedAt: Long)

    private fun storedPosition(id: String): List<String>? = try {
        positions.getString(id, null)?.split('|')
    } catch (_: ClassCastException) {
        null
    }

    private fun positionOf(id: String, count: Int): Position? {
        val stored = storedPosition(id) ?: return null
        val chapter = stored.getOrNull(0)?.toIntOrNull() ?: return null
        val progress = stored.getOrNull(1)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: return null
        return Position(chapter.coerceIn(0, (count - 1).coerceAtLeast(0)), progress.coerceIn(0f, 1f),
            stored.getOrNull(2)?.toLongOrNull() ?: 0L)
    }

    private fun fileFor(id: String): File {
        require(validBookId.matches(id)) { "Invalid book id" }
        return File(directory, "$id.json")
    }

    private fun backupOf(file: File) = File(directory, file.name + ".bak")
    private fun hasBook(file: File) = file.isFile || backupOf(file).isFile

    private fun encode(book: Book) = JSONObject().apply {
        put("id", book.id)
        put("title", book.title)
        put("author", book.author)
        put("shelf", book.shelf)
        put("format", book.format)
        put("source", book.source)
        put("currentChapter", book.currentChapter)
        put("chapterProgress", book.chapterProgress.toDouble())
        put("addedAt", book.addedAt)
        put("lastOpenedAt", book.lastOpenedAt)
        put("warnings", JSONArray(book.warnings))
        put("chapters", JSONArray().apply {
            book.chapters.forEach { chapter ->
                put(JSONObject().apply {
                    put("title", chapter.title)
                    put("paragraphs", JSONArray(chapter.paragraphs))
                    put("sourceUrl", chapter.sourceUrl)
                    put("nextUrl", chapter.nextUrl)
                    if (chapter.styles.isNotEmpty()) put("styles", encodeStyles(chapter.styles))
                })
            }
        })
    }

    internal companion object {
        private val storageLock = Any()
        internal val validBookId = Regex("[a-zA-Z0-9-]{1,64}")

        /** `{"12": {"kind": "IMAGE", "image": "p24-1.webp", "width": 900, "height": 640}, "15": {"kind": "CAPTION"}}` */
        fun encodeStyles(styles: Map<Int, ParagraphStyle>) = JSONObject().apply {
            styles.toSortedMap().forEach { (index, style) ->
                put(index.toString(), JSONObject().apply {
                    put("kind", style.kind.name)
                    if (style.image != null) {
                        put("image", style.image)
                        put("width", style.width)
                        put("height", style.height)
                    }
                })
            }
        }

        fun decodeStyles(json: JSONObject): Map<Int, ParagraphStyle> = buildMap {
            json.keys().forEach { key ->
                val index = key.toIntOrNull() ?: return@forEach
                val item = json.optJSONObject(key) ?: return@forEach
                // A kind this version does not know is shown as plain text.
                val kind = runCatching { ParagraphKind.valueOf(item.getString("kind")) }.getOrNull() ?: return@forEach
                put(
                    index,
                    ParagraphStyle(
                        kind = kind,
                        image = item.optString("image").takeUnless { it.isBlank() || it == "null" },
                        width = item.optInt("width"),
                        height = item.optInt("height"),
                    ),
                )
            }
        }
    }

    private fun decode(json: JSONObject): Book {
        val chapters = json.getJSONArray("chapters").let { array ->
            (0 until array.length()).map { index ->
                val chapter = array.getJSONObject(index)
                val paragraphs = chapter.getJSONArray("paragraphs")
                Chapter(
                    title = chapter.optString("title"),
                    paragraphs = (0 until paragraphs.length()).map(paragraphs::getString),
                    sourceUrl = chapter.optString("sourceUrl").takeUnless { it.isBlank() || it == "null" },
                    nextUrl = chapter.optString("nextUrl").takeUnless { it.isBlank() || it == "null" },
                    styles = chapter.optJSONObject("styles")?.let(::decodeStyles).orEmpty(),
                )
            }
        }
        val warnings = json.optJSONArray("warnings")
        return Book(
            id = json.getString("id"),
            title = json.getString("title"),
            author = json.optString("author"),
            shelf = json.optString("shelf"),
            format = json.getString("format"),
            chapters = chapters,
            source = json.optString("source").takeUnless { it.isBlank() || it == "null" },
            currentChapter = json.optInt("currentChapter"),
            chapterProgress = json.optDouble("chapterProgress", 0.0).toFloat(),
            addedAt = json.optLong("addedAt"),
            warnings = if (warnings == null) emptyList() else (0 until warnings.length()).map(warnings::getString),
            lastOpenedAt = json.optLong("lastOpenedAt"),
        )
    }
}
