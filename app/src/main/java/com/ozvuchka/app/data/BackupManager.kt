package com.ozvuchka.app.data

import android.content.Context
import android.content.SharedPreferences
import android.util.AtomicFile
import android.util.JsonReader
import android.util.JsonToken
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

typealias BackupSummary = BackupManager.BackupSummary

object BackupManager {
    data class BackupSummary(
        val positions: Int, val annotations: Int, val pronunciations: Int, val characters: Int,
        val settingsRestored: Boolean,
    )

    private const val LIMIT = 20 * 1024 * 1024
    private val prefNames = listOf("reader", "reading_positions", "pronunciations", "characters")
    private val annotationPath = Regex("""annotations/([a-zA-Z0-9-]{1,64})\.json""")

    private data class Metadata(val title: String, val author: String, val shelf: String)

    private class Contents {
        var version: Any? = null
        val prefs = mutableMapOf<String, Map<String, *>>()
        val annotations = mutableMapOf<String, List<Annotation>>()
        val shelves = mutableMapOf<String, Metadata>()

        fun summary(): BackupSummary {
            // Cast and pronunciation stores pack one JSON dictionary per scope or book.
            fun records(name: String) = prefs[name].orEmpty().values.sumOf { value ->
                (value as? String)?.let { runCatching { JSONObject(it).length() }.getOrNull() } ?: 1
            }
            return BackupSummary(prefs["reading_positions"].orEmpty().size, annotations.values.sumOf { it.size },
                records("pronunciations"), records("characters"), "reader" in prefs)
        }
    }

    fun exportBackup(context: Context, output: OutputStream): BackupSummary {
        val contents = Contents()
        ZipOutputStream(output).use { zip ->
            var written = 0
            fun entry(name: String, json: Any) {
                val bytes = json.toString().toByteArray(Charsets.UTF_8)
                require(bytes.size <= LIMIT - written) { "Backup exceeds 20 MB" }
                written += bytes.size
                zip.putNextEntry(ZipEntry(name))
                zip.write(bytes)
                zip.closeEntry()
            }
            entry("manifest.json", JSONObject().put("version", 1).put("exportedAt", System.currentTimeMillis()))
            for (name in prefNames) {
                val values = context.getSharedPreferences(name, Context.MODE_PRIVATE).all
                contents.prefs[name] = values
                entry("prefs/$name.json", JSONObject().apply {
                    values.forEach { (key, value) -> put(key, encodePreference(value)) }
                })
            }
            File(context.filesDir, "annotations").listFiles().orEmpty().forEach { file ->
                val name = "annotations/" + file.name
                val id = annotationPath.matchEntire(name)?.groupValues?.get(1) ?: return@forEach
                if (!file.isFile) return@forEach
                require(file.length() <= LIMIT) { "Annotations exceed 20 MB" }
                val raw = AtomicFile(file).readFully().toString(Charsets.UTF_8)
                val parsed = runCatching {
                    val array = parseJson(raw) as JSONArray
                    array to decodeAnnotations(array)
                }.getOrNull() ?: return@forEach
                contents.annotations[id] = parsed.second
                entry(name, parsed.first)
            }
            val metadata = JSONObject()
            for (book in LibraryStore(context).allMeta()) {
                metadata.put(book.id, JSONObject().put("title", book.title).put("author", book.author).put("shelf", book.shelf))
            }
            entry("shelves.json", metadata)
        }
        return contents.summary()
    }

    fun importBackup(context: Context, input: InputStream): BackupSummary {
        // ZipFile checks the central directory, so a truncated stream cannot look like a complete backup.
        val archive = File.createTempFile("restore-", ".zip", context.cacheDir)
        val contents = try {
            archive.outputStream().use { output ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                var bytes = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    bytes += count
                    require(bytes <= LIMIT * 2L) { "Backup container too large" }
                    output.write(buffer, 0, count)
                }
            }
            ZipFile(archive).use(::readContents)
        } catch (error: Exception) {
            throw IllegalArgumentException("Invalid backup: " + error.message, error)
        } finally {
            archive.delete()
        }
        // All entries have been validated before any durable state changes.
        for ((name, values) in contents.prefs) {
            val editor = context.getSharedPreferences(name, Context.MODE_PRIVATE).edit()
            values.forEach { (key, value) -> putPreference(editor, key, value) }
            if (!editor.commit()) throw IOException("Could not restore $name")
        }
        val annotations = AnnotationStore(context)
        contents.annotations.forEach { (id, entries) -> annotations.save(id, entries) }
        val library = LibraryStore(context)
        contents.shelves.forEach { (id, meta) -> library.updateMetadata(id, meta.title, meta.author, meta.shelf) }
        return contents.summary()
    }

    private fun readContents(zip: ZipFile): Contents {
        val contents = Contents()
        val names = mutableSetOf<String>()
        var remaining = LIMIT
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        for (entry in zip.entries()) {
            val name = entry.name
            require(name.isNotEmpty() && ".." !in name && !name.startsWith('/') && '\\' !in name && ':' !in name)
            require(names.add(name)) { "Duplicate entry $name" }
            require(entry.size in 0..remaining.toLong()) { "Backup exceeds 20 MB" }
            val crc = CRC32()
            val bytes = ByteArrayOutputStream()
            zip.getInputStream(entry).use { stream ->
                while (true) {
                    val count = stream.read(buffer)
                    if (count < 0) break
                    require(count <= remaining) { "Backup exceeds 20 MB" }
                    remaining -= count
                    crc.update(buffer, 0, count)
                    bytes.write(buffer, 0, count)
                }
            }
            require(bytes.size().toLong() == entry.size && crc.value == entry.crc) { "Damaged entry $name" }
            if (entry.isDirectory) continue
            fun json() = parseJson(bytes.toByteArray().decodeToString(throwOnInvalidSequence = true))
            when {
                name == "manifest.json" -> contents.version = (json() as JSONObject).get("version")
                name == "shelves.json" -> {
                    val metadata = json() as JSONObject
                    for (id in metadata.keys()) {
                        require(LibraryStore.validBookId.matches(id))
                        val item = metadata.getJSONObject(id)
                        contents.shelves[id] = Metadata(item.get("title") as String, item.get("author") as String,
                            item.get("shelf") as String)
                    }
                }
                name.startsWith("annotations/") -> {
                    val id = requireNotNull(annotationPath.matchEntire(name)) { "Invalid annotation path" }.groupValues[1]
                    contents.annotations[id] = decodeAnnotations(json() as JSONArray)
                }
                name.startsWith("prefs/") -> {
                    val pref = prefNames.find { name == "prefs/$it.json" } ?: continue
                    val data = json() as JSONObject
                    val decoded = data.keys().asSequence().associateWith { decodePreference(data.getJSONObject(it)) }
                    validatePreferences(pref, decoded)
                    contents.prefs[pref] = decoded
                }
            }
        }
        require(contents.version == 1L) { "Missing or unsupported backup manifest" }
        return contents
    }

    private fun decodeAnnotations(array: JSONArray) =
        AnnotationStore.decode(array).also { require(it.size == array.length()) { "Invalid annotation" } }

    private fun encodePreference(value: Any?): JSONObject {
        val (type, encoded) = when (value) {
            is String -> "S" to value
            is Int -> "I" to value
            is Long -> "L" to value
            // JSON numbers cannot represent infinity or preserve signed zero on every Android version.
            is Float -> "F" to value.toString()
            is Boolean -> "B" to value
            is Set<*> -> "SS" to JSONArray(value)
            else -> throw IllegalArgumentException("Invalid preference type")
        }
        return JSONObject().put("t", type).put("v", encoded)
    }

    private fun decodePreference(tagged: JSONObject): Any {
        val value = tagged.get("v")
        return when (tagged.getString("t")) {
            "S" -> value as String
            "I" -> (value as Long).also { require(it in Int.MIN_VALUE..Int.MAX_VALUE) }.toInt()
            "L" -> value as Long
            "F" -> value.toString().toFloat().also { require(it.isFinite()) { "Non-finite float preference" } }
            "B" -> value as Boolean
            "SS" -> (value as JSONArray).let { array -> List(array.length()) { array.get(it) as String }.toSet() }
            else -> throw IllegalArgumentException("Unknown preference type")
        }
    }

    private fun validatePreferences(prefName: String, values: Map<String, Any>) {
        when (prefName) {
            "reading_positions", "pronunciations", "characters" -> {
                for ((key, value) in values) {
                    require(value is String) { "Preference $prefName.$key must be String" }
                }
            }
            "reader" -> {
                for ((key, value) in values) {
                    when (key) {
                        "fontSizeSp" -> require(value is Float && value in 8f..64f) { "Invalid $key" }
                        "lineSpacing" -> require(value is Float && value in 0.8f..3.5f) { "Invalid $key" }
                        "readerBrightness" -> require(value is Float && value in -1f..1f) { "Invalid $key" }
                        "warmLight" -> require(value is Float && value in 0f..1f) { "Invalid $key" }
                        "speechSpeed" -> require(value is Float && value in 0.25f..4f) { "Invalid $key" }
                        "pauseScale" -> require(value is Float && value in 0.2f..4f) { "Invalid $key" }
                        "voiceId" -> require(value is Int && value in 0..64) { "Invalid $key" }
                        "supertonicSteps" -> require(value is Int && value in 1..64) { "Invalid $key" }
                        "useSerif", "justify", "paragraphIndent", "volumeKeysTurnPages",
                        "keepScreenOn", "highlightWords", "autoLoadWebChapters",
                        "ruVoiceOfferDismissed", "preferFullVoice", "voiceRuChosen",
                        "codeFormat", "codeLineNumbers" ->
                            require(value is Boolean) { "Invalid $key" }
                        "appTheme", "readingMode", "readerFont", "margin", "theme",
                        "voiceRu", "voiceEn", "dialogueModeRu", "dialogueModeEn",
                        "dialogueVoiceRu", "dialogueVoiceEn", "dialogueMaleRu", "dialogueMaleEn",
                        "dialogueFemaleRu", "dialogueFemaleEn", "emotions", "audioProfile" ->
                            require(value is String) { "Invalid $key" }
                        "favoriteVoices" -> require(value is Set<*>) { "Invalid $key" }
                    }
                }
            }
        }
    }

    private fun putPreference(editor: SharedPreferences.Editor, key: String, value: Any?) {
        when (value) {
            is String -> editor.putString(key, value)
            is Int -> editor.putInt(key, value)
            is Long -> editor.putLong(key, value)
            is Float -> editor.putFloat(key, value)
            is Boolean -> editor.putBoolean(key, value)
            is Set<*> -> editor.putStringSet(key, value.map { it as String }.toSet())
            else -> error("Invalid preference type")
        }
    }

    /** Android's JSONObject(String) accepts trailing text and non-JSON syntax. */
    private fun parseJson(text: String): Any = JsonReader(text.reader()).use { reader ->
        fun value(depth: Int): Any {
            require(depth <= 64) { "JSON nesting limit exceeded" }
            return when (reader.peek()) {
                JsonToken.BEGIN_OBJECT -> JSONObject().apply {
                    reader.beginObject()
                    while (reader.hasNext()) {
                        val key = reader.nextName()
                        require(!has(key)) { "Duplicate JSON key" }
                        put(key, value(depth + 1))
                    }
                    reader.endObject()
                }
                JsonToken.BEGIN_ARRAY -> JSONArray().apply {
                    reader.beginArray()
                    while (reader.hasNext()) put(value(depth + 1))
                    reader.endArray()
                }
                JsonToken.STRING -> reader.nextString()
                JsonToken.NUMBER -> reader.nextString().let { it.toLongOrNull() ?: it.toDouble() }
                JsonToken.BOOLEAN -> reader.nextBoolean()
                JsonToken.NULL -> { reader.nextNull(); JSONObject.NULL }
                else -> throw IllegalArgumentException("Invalid JSON value")
            }
        }
        value(0).also { require(reader.peek() == JsonToken.END_DOCUMENT) }
    }
}
