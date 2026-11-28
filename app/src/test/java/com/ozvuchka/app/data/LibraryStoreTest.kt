package com.ozvuchka.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.File
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
// API 29 performs AtomicFile replacement through a backup file. Its rename operations
// also work on Windows, where java.io.File.renameTo cannot replace an existing target.
@Config(sdk = [29])
class LibraryStoreTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private val store = LibraryStore(context)
    private val directory = File(context.filesDir, "library")
    private val index = File(directory, "library_index.json")
    private val prefs = context.getSharedPreferences("reading_positions", Context.MODE_PRIVATE)
    private val book = Book(id = "alpha", title = "A", format = "fb2", addedAt = 10,
        chapters = listOf(Chapter("Opening", listOf("Private paragraph content")),
            Chapter("Finale", listOf("Last paragraph"), sourceUrl = "https://example.org/2")))

    @Test fun freshStoreUsesIndexAndResolvesLivePositionWithoutReadingChapterText() {
        store.save(book)
        store.save(book.copy(id = "beta", addedAt = 20))
        assertEquals(listOf("beta", "alpha"), store.allMeta().map { it.id })
        assertFalse(index.readText().contains("Private paragraph content"))
        val file = File(directory, "alpha.json")
        val modified = file.lastModified()
        file.writeText("Unreadable if the fast path opens this book")
        assertTrue(file.setLastModified(modified))
        prefs.edit().putString("alpha", "1|0.5|40").putString("library_index", "0|0|500").commit()
        val reopened = LibraryStore(context)
        val result = reopened.allMeta().first()
        assertEquals("alpha", reopened.lastOpenedId())
        assertEquals("alpha", result.id)
        assertEquals("Finale", result.currentChapterTitle)
        assertEquals(0.75f, result.overallProgress, 0f)
        assertEquals(40L, result.lastOpenedAt)
        assertTrue(result.isWebBook)
        assertNull(reopened.get("alpha"))
    }

    @Test fun rebuildsMissingAndInvalidIndexAndReconcilesChangesFromDisk() {
        store.save(book)
        val file = File(directory, "alpha.json")
        val legacy = JSONObject(file.readText()).apply { remove("shelf") }
        file.writeText(legacy.toString())
        assertTrue(index.delete())
        assertEquals("", store.allMeta().single().shelf)
        assertTrue(index.isFile)
        for (broken in listOf("{broken", """{"alpha":{}}""")) {
            index.writeText(broken)
            assertEquals(book.toMeta(), LibraryStore(context).allMeta().single())
            assertTrue(JSONObject(index.readText()).has("alpha"))
        }
        val oldTime = file.lastModified()
        legacy.put("title", "External edit")
        file.writeText(legacy.toString())
        assertTrue(file.setLastModified(oldTime + 5000))
        File(directory, "beta.json").writeText(legacy.put("id", "beta").toString())
        assertEquals(listOf("External edit", "External edit"), store.allMeta().map { it.title })
        assertTrue(file.delete())
        assertEquals(listOf("beta"), store.allMeta().map { it.id })
        assertFalse(JSONObject(index.readText()).has("alpha"))
        assertEquals("beta", store.all().single().id)
    }

    @Test fun interruptedLegacyAtomicWriteRecoversBookAndRepairsIndex() {
        store.save(book)
        val file = File(directory, "alpha.json")
        assertTrue(file.renameTo(File(directory, "alpha.json.bak")))
        assertTrue(index.delete())
        assertEquals(book.toMeta(), store.allMeta().single())
        assertTrue(file.isFile)
        assertEquals(book, store.get("alpha"))
    }

    @Test fun metadataAppendPositionAndDeletionStayConsistentAcrossInstances() {
        val other = LibraryStore(context)
        store.save(book)
        other.save(book.copy(id = "beta", shelf = "Drama"))
        other.save(book.copy(id = "gamma", shelf = "Drama"))
        store.updatePosition("alpha", 1, 0.25f, 777)
        val edited = other.updateMetadata("alpha", " New title ", " Author  ", " Fantasy ")!!
        assertEquals("Author", edited.author)
        assertEquals("Fantasy", edited.shelf)
        assertEquals("New title", other.updateMetadata("alpha", " ", "Author", "Fantasy")!!.title)
        assertEquals(edited, store.get("alpha"))
        assertEquals(listOf("Drama", "Fantasy"), store.shelves())
        assertNull(store.updateMetadata("missing", "", "", ""))
        val next = Chapter("Afterword", listOf("new text"), sourceUrl = "https://example.org/3")
        assertEquals(3, store.appendChapter("alpha", next)!!.chapters.size)
        assertNull(other.appendChapter("alpha", next))
        assertEquals(3, other.allMeta().first().chapterCount)
        assertEquals("Finale", other.allMeta().first().currentChapterTitle)
        other.updatePosition("alpha", 2, 0f)
        assertEquals("Afterword", store.allMeta().first().currentChapterTitle)
        assertEquals(777L, store.get("alpha")!!.lastOpenedAt)
        assertTrue(store.delete("alpha"))
        assertFalse(prefs.contains("alpha"))
        assertEquals(listOf("Drama"), other.shelves())
        assertFalse(JSONObject(index.readText()).has("alpha"))
    }
}
