/*
 *
 *  * Copyright (C) 2025 AKS-Labs (original author)
 *  *
 *  * This program is free software: you can redistribute it and/or modify
 *  * it under the terms of the GNU General Public License as published by
 *  * the Free Software Foundation, either version 3 of the License, or
 *  * (at your option) any later version.
 *  *
 *  * This program is distributed in the hope that it will be useful,
 *  * but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  * GNU General Public License for more details.
 *  *
 *  * You should have received a copy of the GNU General Public License
 *  * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 */

package com.akslabs.circletosearch.dictionary

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DictionaryRepositoryTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun repository(vararg extraWords: StarDictFixture.Entry): DictionaryRepository {
        val root = temp.newFolder()
        StarDictFixture.write(
            java.io.File(root, "main"),
            bookName = "Main Dictionary",
            synonyms = mapOf("apples" to "apple"),
            entries = StarDictFixture.defaultEntries() + extraWords.toList()
        )
        return DictionaryRepository(root)
    }

    @Test
    fun `exact match resolves through the exact path`() {
        val result = repository().lookup("apple")
        assertTrue(result is LookupResult.Found)
        result as LookupResult.Found
        assertEquals("apple", result.entry.word)
        assertEquals(LookupPath.EXACT, result.via)
    }

    @Test
    fun `different casing resolves through the case-insensitive path`() {
        val result = repository().lookup("APPLE")
        assertTrue(result is LookupResult.Found)
        result as LookupResult.Found
        assertEquals("apple", result.entry.word)
        assertEquals(LookupPath.CASE_INSENSITIVE, result.via)
    }

    @Test
    fun `inflected form resolves through the synonym file`() {
        val result = repository().lookup("apples")
        assertTrue(result is LookupResult.Found)
        result as LookupResult.Found
        assertEquals("apple", result.entry.word)
        assertEquals(LookupPath.SYNONYM, result.via)
    }

    @Test
    fun `lemma pass strips english inflections`() {
        val repository = repository()
        for ((inflected, base) in listOf(
            "runs" to "run",          // -s
            "cherries" to "cherry",   // -ies -> -y
            "running" to "run",       // -ing with doubled consonant
            "loving" to "love",       // -ing with restored e
            "walked" to "walk",       // -ed
            "loved" to "love",        // -ed with restored e
            "stopped" to "stop",      // -ed with doubled consonant
            "dog's" to "dog"          // possessive
        )) {
            val result = repository.lookup(inflected)
            assertTrue("expected a hit for $inflected but got $result", result is LookupResult.Found)
            result as LookupResult.Found
            assertEquals("lemma of $inflected", base, result.entry.word)
            assertEquals(LookupPath.LEMMA, result.via)
        }
    }

    @Test
    fun `lemma pass is a no-op for non-latin scripts`() {
        val repository = repository(StarDictFixture.Entry("কলম", "pen"))
        val found = repository.lookup("কলম")
        assertTrue(found is LookupResult.Found)
        assertEquals(LookupPath.EXACT, (found as LookupResult.Found).via)

        // A missing non-Latin word must not crash and yields suggestions.
        val miss = repository.lookup("কলমের")
        assertTrue(miss is LookupResult.NotFound)
    }

    @Test
    fun `nfd decomposed queries find nfc entries and vice versa`() {
        // Stored NFC (café), queried NFD (cafe + combining acute).
        val root = temp.newFolder()
        StarDictFixture.write(
            java.io.File(root, "main"),
            bookName = "Main Dictionary",
            entries = listOf(StarDictFixture.Entry("café", "a place to drink coffee"))
        )
        val repository = DictionaryRepository(root)
        val viaNfc = repository.lookup("cafe\u0301")
        assertTrue(viaNfc is LookupResult.Found)
        assertEquals("café", (viaNfc as LookupResult.Found).entry.word)

        // Stored NFD, queried NFC — the NFD retry finds it.
        val root2 = temp.newFolder()
        StarDictFixture.write(
            java.io.File(root2, "main"),
            bookName = "Main Dictionary",
            entries = listOf(StarDictFixture.Entry("cafe\u0301", "a place to drink coffee"))
        )
        val repository2 = DictionaryRepository(root2)
        val viaNfd = repository2.lookup("café")
        assertTrue(viaNfd is LookupResult.Found)
        assertEquals(LookupPath.NFD, (viaNfd as LookupResult.Found).via)
    }

    @Test
    fun `miss returns nearest-prefix suggestions`() {
        val result = repository().lookup("appl")
        assertTrue(result is LookupResult.NotFound)
        val suggestions = (result as LookupResult.NotFound).suggestions
        assertTrue(suggestions.contains("apple"))
        assertTrue(suggestions.contains("apply"))
    }

    @Test
    fun `available dictionaries are listed sorted and first is auto active`() {
        val root = temp.newFolder()
        StarDictFixture.write(
            java.io.File(root, "b-set"),
            bookName = "B Dictionary",
            entries = listOf(StarDictFixture.Entry("bee", "an insect"))
        )
        StarDictFixture.write(
            java.io.File(root, "a-set"),
            bookName = "A Dictionary",
            entries = listOf(StarDictFixture.Entry("ant", "an insect"))
        )
        val repository = DictionaryRepository(root)
        val available = repository.availableDictionaries()
        assertEquals(listOf("A Dictionary", "B Dictionary"), available.map { it.bookName })

        val active = repository.activeDictionary()
        assertNotNull(active)
        assertEquals("A Dictionary", active!!.bookName)
        val result = repository.lookup("ant")
        assertTrue(result is LookupResult.Found)
    }

    @Test
    fun `empty repository returns not found`() {
        val repository = DictionaryRepository(temp.newFolder())
        val result = repository.lookup("anything")
        assertTrue(result is LookupResult.NotFound)
        assertTrue((result as LookupResult.NotFound).suggestions.isEmpty())
    }
}
