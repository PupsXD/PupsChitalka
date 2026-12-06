package com.ozvuchka.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class BackupManagerTest {
    private val context: Context = ApplicationProvider.getApplicationContext()
    private fun prefs(name: String) = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private val manifest = "manifest.json" to """{"version":1,"exportedAt":123}"""

    private fun zip(vararg entries: Pair<String, String>): ByteArray = ByteArrayOutputStream().also { bytes ->
        ZipOutputStream(bytes).use { output ->
            for ((name, text) in entries) {
                output.putNextEntry(ZipEntry(name))
                output.write(text.toByteArray())
                output.closeEntry()
            }
        }
    }.toByteArray()

    @Test fun roundTripRestoresTypedSettingsPositionsAnnotationsAndExistingBooks() {
        val library = LibraryStore(context)
        val book = Book(id = "test", title = "Edited", author = "Writer", shelf = "Fiction", format = "txt",
            chapters = listOf(Chapter("Only chapter", listOf("original text"))))
        library.save(book)
        library.save(book.copy(id = "missing"))
        library.updatePosition("test", 0, 0.75f, 500L)
        prefs("reader").edit().putString("theme", "сепия").putInt("font", 18)
            .putLong("timestamp", 9_007_199_254_740_993L).putFloat("speed", 1.25f)
            .putFloat("zero", -0.0f).putBoolean("resume", true).putStringSet("voices", setOf("Анна", "Bob"))
            .putBoolean("codeFormat", true).putBoolean("codeLineNumbers", false).commit()
        prefs("pronunciations").edit().putString("global", """{"food":"one","lead":"two"}""").commit()
        prefs("characters").edit().putString("test", """{"alice":"f","bob":"m"}""").commit()
        val annotations = AnnotationStore(context)
        val highlight = Annotation(kind = AnnotationKind.HIGHLIGHT, chapter = 0, paragraph = 0, start = 1, end = 3,
            text = "ri", note = "note")
        val expectedAnnotations = listOf(highlight, highlight.copy(id = "bookmark", kind = AnnotationKind.BOOKMARK))
        annotations.save("test", expectedAnnotations)
        File(context.filesDir, "annotations/broken.json").writeText("[oops")
        val bytes = ByteArrayOutputStream()
        val exported = BackupManager.exportBackup(context, bytes)
        val expected = BackupManager.BackupSummary(2, 2, 2, 2, true)
        assertEquals(expected, exported)
        val files = mutableMapOf<String, String>()
        ZipInputStream(bytes.toByteArray().inputStream()).use { input ->
            while (true) {
                val entry = input.nextEntry ?: break
                files[entry.name] = input.readBytes().decodeToString()
            }
        }
        assertEquals(setOf("manifest.json", "shelves.json", "prefs/reader.json", "prefs/reading_positions.json",
            "prefs/pronunciations.json", "prefs/characters.json", "annotations/test.json"), files.keys)
        assertEquals(1, JSONObject(files.getValue("manifest.json")).getInt("version"))
        val encoded = JSONObject(files.getValue("prefs/reader.json"))
        for ((key, tag) in mapOf("theme" to "S", "font" to "I", "timestamp" to "L", "speed" to "F",
            "resume" to "B", "voices" to "SS", "codeFormat" to "B", "codeLineNumbers" to "B")) assertEquals(tag, encoded.getJSONObject(key).getString("t"))

        val original = prefs("reader").all.toMap()
        library.delete("missing")
        library.updateMetadata("test", "Wrong title", "", "")
        assertEquals("Wrong title", library.get("test")!!.title)
        listOf("reader", "reading_positions", "characters", "pronunciations").forEach { prefs(it).edit().clear().commit() }
        annotations.delete("test")
        assertTrue(annotations.list("test").isEmpty())
        prefs("reader").edit().putBoolean("unknown", false).putString("theme", "different").commit()
        assertEquals(expected, BackupManager.importBackup(context, bytes.toByteArray().inputStream()))
        assertEquals(original + ("unknown" to false), prefs("reader").all)
        assertEquals((-0.0f).toRawBits(), prefs("reader").getFloat("zero", 1f).toRawBits())
        assertEquals("""{"food":"one","lead":"two"}""", prefs("pronunciations").getString("global", null))
        assertEquals("""{"alice":"f","bob":"m"}""", prefs("characters").getString("test", null))
        assertEquals(expectedAnnotations, annotations.list("test"))
        assertEquals(book.copy(chapterProgress = 0.75f, lastOpenedAt = 500L), library.get("test"))
        assertEquals(listOf("Fiction"), library.shelves())
        assertNull(library.get("missing"))
    }

    @Test fun rejectsUnsafeOrDamagedArchivesBeforeWritingPreferences() {
        val reader = "prefs/reader.json" to """{"theme":{"t":"S","v":"changed"}}"""
        prefs("reader").edit().putString("theme", "original").commit()
        fun reject(bytes: ByteArray) {
            assertThrows(IllegalArgumentException::class.java) { BackupManager.importBackup(context, bytes.inputStream()) }
            assertEquals("original", prefs("reader").getString("theme", null))
        }
        for (name in listOf("../evil.json", "/absolute", "a\\b", "c:relative", "annotations/bad_id.json")) {
            reject(zip(manifest, reader, name to "[]"))
        }
        reject(zip(reader))
        reject(zip("manifest.json" to """{"version":2}""", reader))
        reject(zip(manifest, reader, "annotations/test.json" to """[{"kind":"unknown"}]"""))
        reject(zip(manifest, reader, "prefs/characters.json" to """{"bad":{"t":"I","v":"42"}}"""))
        val valid = zip(manifest, reader)
        reject(valid.copyOf(valid.size - 20))
    }

    @Test fun uncompressedLimitIsCumulativeAcrossEntries() {
        val large = "z".repeat(10 * 1024 * 1024)
        val bytes = zip(manifest, "extra/one" to large, "extra/two" to large)
        assertThrows(IllegalArgumentException::class.java) { BackupManager.importBackup(context, bytes.inputStream()) }
    }

    @Test
    fun backupRejectsWrongTypeTagForKnownReaderPreferenceWithoutMutatingPrefs() {
        val prefs = context.getSharedPreferences("reader", Context.MODE_PRIVATE)
        prefs.edit().putFloat("fontSizeSp", 20f).commit()
        val bytes = ByteArrayOutputStream().apply {
            ZipOutputStream(this).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json"))
                zip.write("""{"version":1}""".toByteArray())
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("prefs/reader.json"))
                zip.write("""{"fontSizeSp":{"t":"S","v":"not-a-float"}}""".toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        assertThrows(IllegalArgumentException::class.java) { BackupManager.importBackup(context, bytes.inputStream()) }
        org.junit.Assert.assertEquals(20f, prefs.getFloat("fontSizeSp", 0f), 0.001f)
    }
}
