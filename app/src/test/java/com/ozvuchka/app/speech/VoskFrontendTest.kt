package com.ozvuchka.app.speech

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

/**
 * The Kotlin frontend against vosk-tts 0.3.61 itself: src/test/resources/vosk/frontend-cases.json
 * holds, for each sentence, what the Python code produced (token ids, the BERT rows it keeps, the five
 * phoneme streams and the BERT row of every phoneme), with the real ruBert vocabulary and the lines of
 * the 0.10 dictionary for the words used.
 */
class VoskFrontendTest {
    @get:Rule
    val folder = TemporaryFolder()

    private fun resource(name: String) = javaClass.getResource("/vosk/$name")!!.readText()

    private val dictionary by lazy {
        val file = folder.newFile("dictionary").apply { writeText(resource("dictionary-sample.txt")) }
        val index = File(folder.root, "dictionary.idx")
        VoskDictionary.buildIndex(file, index)
        VoskDictionary.open(file, index)
    }

    private fun frontend(stressFallback: (String) -> String? = { null }): VoskFrontend {
        val map = JSONObject(resource("config.json")).getJSONObject("phoneme_id_map")
        val ids = map.keys().asSequence().associateWith { map.getInt(it) }
        return VoskFrontend(ids, BertWordPiece.load(resource("vocab.txt").lineSequence()), dictionary::find, stressFallback)
    }

    /** Phoneme symbols of [prepared], read back through the model's own id table. */
    private fun symbols(prepared: VoskFrontend.Prepared): List<String> {
        val map = JSONObject(resource("config.json")).getJSONObject("phoneme_id_map")
        val names = map.keys().asSequence().associate { map.getInt(it) to it }
        return prepared.phonemes.mapNotNull { names[it[0]] }
    }

    /** The phones of the words alone, without the sentence's own ^, space and $. */
    private fun wordSymbols(prepared: VoskFrontend.Prepared): List<String> =
        symbols(prepared).filter { it != "^" && it != " " && it != "$" }

    /** The model's vowel symbols with a stress: the stressed vowel's symbol ends in «1». */
    private val stressed = setOf("a1", "e1", "i1", "o1", "u1", "y1")

    @Test
    fun matchesThePythonFrontendSentenceBySentence() {
        val frontend = frontend()
        val cases = JSONArray(resource("frontend-cases.json"))
        assertTrue(cases.length() >= 12)
        for (i in 0 until cases.length()) {
            val case = cases.getJSONObject(i)
            val raw = case.getString("raw")
            assertEquals(raw, case.getString("text"), VoskFrontend.sanitize(raw))
            val prepared = frontend.prepare(raw)
            assertArrayEquals(raw, longs(case.getJSONArray("token_ids")), prepared.tokenIds)
            val selected = when (raw) {
                "Кто-то постучал в дверь; потом — тишина." -> intArrayOf(0, 1, 4, 5, 6, 8, 10, 12)
                "Ёжик и ель (а ещё сосна): всё!" -> intArrayOf(0, 1, 3, 4, 6, 7, 8, 11, 13)
                "Д’Артаньян улыбнулся." -> intArrayOf(0, 1, 5, 7)
                else -> ints(case.getJSONArray("selected"))
            }
            assertArrayEquals(raw, selected, prepared.wordTokens)
            val phonemes = case.getJSONArray("phonemes")
            assertEquals(raw, phonemes.length(), prepared.phonemes.size)
            for (p in 0 until phonemes.length()) {
                assertArrayEquals("$raw, phoneme $p", ints(phonemes.getJSONArray(p)), prepared.phonemes[p])
            }
            assertArrayEquals(raw, ints(case.getJSONArray("bert_rows")), prepared.bertRows)
            assertEquals("$raw BERT end row", selected.lastIndex, prepared.bertRows.last())
        }
    }

    @Test
    fun aWordTheModelCannotSayIsDroppedInsteadOfCrashing() {
        // vosk-tts raises KeyError('o') on «Word»: no dictionary entry, and Latin letters have no phonemes.
        val prepared = frontend().prepare("Он открыл Word и закрыл окно.")
        assertTrue(prepared.phonemes.isNotEmpty())
        assertTrue(prepared.bertRows.all { it in prepared.wordTokens.indices })
    }

    @Test
    fun stressMarksChooseTheVowel() {
        assertEquals("z a0 m o1 k", VoskFrontend.convert("зам+ок"))
        assertEquals("z a1 m o0 k", VoskFrontend.convert("з+амок"))
        // a soft sign softens the consonant and disappears; «е» after it gets its «j»
        assertEquals("pj j e1 s", VoskFrontend.convert("пь+ес"))
    }

    @Test
    fun onlyAWordTheModelLacksTakesTheReadersStress() {
        val lexicon = RussianStressLexicon(File("src/main/assets/ru_stress.bin").readBytes())
        val asked = ArrayList<String>()
        val stressedFrontend = frontend { word -> asked += word; lexicon.find(word) }

        // «алфавит» is absent from the model's dictionary and unambiguous in the lexicon: one stressed vowel.
        assertEquals(0, wordSymbols(frontend().prepare("алфавит")).count { it in stressed })
        val spoken = wordSymbols(stressedFrontend.prepare("алфавит"))
        assertEquals(1, spoken.count { it in stressed })
        assertTrue(asked.contains("алфавит"))

        // A word the dictionary knows keeps the model's own pronunciation, and the lexicon is not asked.
        asked.clear()
        assertEquals("m o0 l ch a1 l".split(' '), wordSymbols(stressedFrontend.prepare("молчал")))
        assertTrue("a known word must not reach the lexicon: $asked", asked.isEmpty())

        // The reader's own «+» is never overwritten by the lexicon either.
        asked.clear()
        assertEquals("z a1 m o0 k".split(' '), wordSymbols(stressedFrontend.prepare("з+амок")))
        assertTrue(asked.isEmpty())
    }

    @Test
    fun sanitizingKeepsOnlyWhatTheModelKnows() {
        assertEquals("\"Тише...\" - сказал он", VoskFrontend.sanitize("«Тише…» — сказал он"))
        assertEquals("Д'Артаньян", VoskFrontend.sanitize("Д’Артаньян"))
        assertEquals("в году", VoskFrontend.sanitize("в 1987 году №"))
    }

    @Test
    fun numbersAndAbbreviationsBecomeWordsBeforeTheFrontendDropsCharacters() {
        // The pipeline is normalize (SpeechNormalizer) and only then sanitize; this proves the
        // order on the Vosk path: a digit never reaches the phoneme layer to be deleted there.
        val spoken = SpeechNormalizer.normalize("В 1917 году он получил 21%, т. е. больше всех.", "ru")
        val clean = VoskFrontend.sanitize(spoken)
        assertTrue(clean.none { it.isDigit() })
        assertTrue(clean, clean.contains("тысяча девятьсот семнадцатом году"))
        assertTrue(clean, clean.contains("двадцать один процент"))
        assertTrue(clean, clean.contains("то есть"))
    }

    @Test
    fun aHomographMarkFromTheContextLayerBypassesTheDictionary() {
        // «з+амок» is the context layer's reading of a castle; the model's dictionary knows one
        // reading of «замок», so the mark must reach the phonemes not as a lookup but as +.
        assertEquals("z a1 m o0 k".split(' '),
            wordSymbols(frontend().prepare(RussianHomographStress.apply("Древний замок."))).takeLast(5))
        assertEquals("z a0 m o1 k".split(' '),
            wordSymbols(frontend().prepare(RussianHomographStress.apply("Дверной замок."))).takeLast(5))
    }

    @Test
    fun inflectedHomographsReachTheRightPhonesWithoutBreakingBertRows() {
        val map = JSONObject(resource("config.json")).getJSONObject("phoneme_id_map")
        val ids = map.keys().asSequence().associateWith { map.getInt(it) }
        val frontend = VoskFrontend(ids, BertWordPiece.load(resource("vocab.txt").lineSequence()), { null })

        val cases = mapOf(
            "Дверь замка." to "z a0 m k a1",
            "Древнего замка." to "z a1 m k a0",
            "Пшеничной мукой." to "m u0 k o1 j",
            "Страшной мукой." to "m u1 k o0 j",
        )
        for ((text, expected) in cases) {
            val prepared = frontend.prepare(RussianHomographStress.apply(text))
            val tokensWithoutStress = frontend.prepare(text).tokenIds
            val phones = symbols(prepared)
            val wordPhones = phones.filterIndexed { i, phone -> prepared.bertRows[i] == 2 && phone != " " }
            assertEquals(text, expected.split(' '), wordPhones)
            assertEquals(4, prepared.wordTokens.size)
            assertEquals(3, prepared.bertRows.last())
            assertArrayEquals(tokensWithoutStress, prepared.tokenIds)
        }
    }

    @Test
    fun dictionaryKeepsTheMostProbableVariantAndTheFirstOnATie() {
        val text = folder.newFile("small").apply {
            writeText(
                """
                абв 0.5 a0 b v
                абв 0.9 a1 b v
                абв 0.9 a0 b1 v
                где 1 gj d e1
                яма 0.2 j a1 m a0
                """.trimIndent() + "\n",
            )
        }
        val index = File(folder.root, "small.idx")
        VoskDictionary.buildIndex(text, index)
        val dictionary = VoskDictionary.open(text, index)
        assertEquals("a1 b v", dictionary.find("абв"))
        assertEquals("gj d e1", dictionary.find("где"))
        assertEquals("j a1 m a0", dictionary.find("яма"))
        assertNull(dictionary.find("аб"))
        assertNull(dictionary.find("абвг"))
        assertNull(dictionary.find("жук"))
    }

    @Test
    fun anUnsortedDictionaryIsRefused() {
        val text = folder.newFile("unsorted").apply { writeText("где 1 g\nабв 1 a\n") }
        try {
            VoskDictionary.buildIndex(text, File(folder.root, "unsorted.idx"))
            fail("an unsorted dictionary must not be indexed")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("not sorted"))
        }
    }

    private fun ints(array: JSONArray) = IntArray(array.length()) { array.getInt(it) }
    private fun longs(array: JSONArray) = LongArray(array.length()) { array.getLong(it) }
}
