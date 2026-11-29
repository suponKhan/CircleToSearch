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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class StarDictDictionaryTest {

    @get:Rule
    val temp = TemporaryFolder()

    private fun openDefault(): StarDictDictionary {
        val dir = StarDictFixture.write(temp.newFolder(), synonyms = mapOf("apples" to "apple"))
        return StarDictDictionary.open(dir)
    }

    @Test
    fun `open parses ifo metadata`() {
        val dict = openDefault()
        assertEquals("Test Dictionary", dict.bookName)
        assertEquals(10, dict.declaredWordCount)
        dict.prepare()
        assertEquals(10, dict.entryCount) // entryCount reports the walked .idx after prepare()
    }

    @Test
    fun `exact lookup finds entry and definitions`() {
        val dict = openDefault()
        val entry = dict.lookupExact("apple")
        assertNotNull(entry)
        assertEquals("apple", entry!!.word)
        assertEquals("Test Dictionary", entry.bookName)
        assertEquals(listOf("a round fruit that grows on trees"), entry.definitions)
    }

    @Test
    fun `exact lookup is byte sensitive by itself`() {
        val dict = openDefault()
        assertNull(dict.lookupExact("APPLE"))
    }

    @Test
    fun `case-insensitive fallback scan finds entry`() {
        val dict = openDefault()
        val entry = dict.lookupCaseInsensitive("APPLE")
        assertNotNull(entry)
        assertEquals("apple", entry!!.word)
    }

    @Test
    fun `case-insensitive scan works on ci-sorted dictionaries`() {
        // Old conversions are case-insensitively sorted, which breaks a
        // byte-wise binary search — the linear ci scan must still find it.
        val dir = StarDictFixture.write(
            temp.newFolder(),
            entries = listOf(
                StarDictFixture.Entry("apple", "fruit"),
                StarDictFixture.Entry("Banana", "curved fruit"),
                StarDictFixture.Entry("cherry", "small fruit")
            ),
            order = StarDictFixture.Order.CASE_INSENSITIVE
        )
        val dict = StarDictDictionary.open(dir)
        val entry = dict.lookupCaseInsensitive("banana")
        assertNotNull(entry)
        assertEquals("Banana", entry!!.word)
    }

    @Test
    fun `synonym lookup resolves through syn file`() {
        val dict = openDefault()
        val entry = dict.lookupSynonym("apples")
        assertNotNull(entry)
        assertEquals("apple", entry!!.word)
    }

    @Test
    fun `suggestions come from the index neighborhood`() {
        val dict = openDefault()
        val suggestions = dict.suggestions("appl")
        assertTrue(suggestions.contains("apple"))
        assertTrue(suggestions.contains("apply"))
        // Prefix matches come first, ahead of mere neighbors.
        assertTrue(suggestions.indexOf("apple") < suggestions.indexOf("banana"))
        assertTrue(suggestions.indexOf("apply") < suggestions.indexOf("banana"))
    }

    @Test
    fun `dict dz variant is decompressed at open`() {
        val dir = StarDictFixture.write(temp.newFolder(), compressDict = true)
        val dict = StarDictDictionary.open(dir)
        assertTrue(File(dir, "test.dict").isFile) // open() gunzipped it next to the .dz
        val entry = dict.lookupExact("apple")
        assertNotNull(entry)
        assertEquals("a round fruit that grows on trees", entry!!.definitions.first())
    }

    @Test
    fun `blocks without sametypesequence carry their type char`() {
        val dir = StarDictFixture.write(
            temp.newFolder(),
            entries = listOf(
                StarDictFixture.Entry("apple", "a round fruit", 'm'),
                StarDictFixture.Entry("run", "to move fast on foot", 't')
            ),
            sametypesequence = null
        )
        val dict = StarDictDictionary.open(dir)
        assertEquals(listOf("a round fruit"), dict.lookupExact("apple")?.definitions)
        assertEquals(listOf("to move fast on foot"), dict.lookupExact("run")?.definitions)
    }

    @Test
    fun `html content is stripped to text`() {
        val dir = StarDictFixture.write(
            temp.newFolder(),
            entries = listOf(
                StarDictFixture.Entry(
                    "apple",
                    "<p>See <script>alert('x')</script><b>apple</b> &amp; fruit.</p>",
                    'h'
                )
            ),
            sametypesequence = null
        )
        val dict = StarDictDictionary.open(dir)
        val text = dict.lookupExact("apple")?.definitions?.first() ?: ""
        assertTrue(text.contains("See apple & fruit."))
        assertTrue(!text.contains("<"))
        assertTrue(!text.contains("script"))
    }

    @Test
    fun `xdxf content is tag-stripped to text`() {
        val dir = StarDictFixture.write(
            temp.newFolder(),
            entries = listOf(
                StarDictFixture.Entry("apple", "<ar><k>apple</k><def>a round fruit</def></ar>", 'x')
            ),
            sametypesequence = null
        )
        val dict = StarDictDictionary.open(dir)
        val text = dict.lookupExact("apple")?.definitions?.first() ?: ""
        assertTrue(text.contains("a round fruit"))
        assertTrue(!text.contains("<ar>"))
    }

    @Test
    fun `malformed ifo without bookname is rejected`() {
        val dir = temp.newFolder()
        File(dir, "test.ifo").writeText("version=2.4.2\nwordcount=3\n")
        File(dir, "test.idx").writeBytes(ByteArray(0))
        try {
            StarDictDictionary.open(dir)
            throw AssertionError("expected IOException")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message!!.contains("bookname"))
        }
    }

    @Test
    fun `missing idx is rejected`() {
        val dir = temp.newFolder()
        File(dir, "test.ifo").writeText(
            "StarDict's dict ifo file\nversion=2.4.2\nbookname=X\nwordcount=1\n"
        )
        File(dir, "test.dict").writeBytes(ByteArray(0))
        try {
            StarDictDictionary.open(dir)
            throw AssertionError("expected IOException")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message!!.contains("idx"))
        }
    }

    @Test
    fun `non-latin script words look up unchanged`() {
        // The engine is script-agnostic (spec: any StarDict set works).
        val dir = StarDictFixture.write(
            temp.newFolder(),
            entries = listOf(StarDictFixture.Entry("কলম", "pen"))
        )
        val dict = StarDictDictionary.open(dir)
        val entry = dict.lookupExact("কলম")
        assertNotNull(entry)
        assertEquals(listOf("pen"), entry!!.definitions)
    }
}
