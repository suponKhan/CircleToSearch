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
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DictionaryImportTest {

    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun `imports a loose four-file set`() {
        val source = StarDictFixture.write(
            temp.newFolder(),
            synonyms = mapOf("apples" to "apple"),
            compressDict = false
        )
        val targetRoot = temp.newFolder()

        val imported = DictionaryImport.importFiles(
            source.listFiles(File::isFile).orEmpty().toList(),
            targetRoot
        )

        assertEquals(File(targetRoot, "Test Dictionary"), imported)
        assertTrue(File(imported, "test.ifo").isFile)
        assertTrue(File(imported, "test.idx").isFile)
        assertTrue(File(imported, "test.dict").isFile)
        assertTrue(File(imported, "test.syn").isFile)

        val entry = StarDictDictionary.open(imported).lookupExact("apple")
        assertTrue(entry != null && entry.definitions.first() == "a round fruit that grows on trees")
    }

    @Test
    fun `imports a zip bundle`() {
        val source = StarDictFixture.write(temp.newFolder(), compressDict = true)
        val zip = File(temp.newFolder(), "bundle.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            for (file in source.listFiles(File::isFile).orEmpty()) {
                out.putNextEntry(ZipEntry(file.name))
                file.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
        val targetRoot = temp.newFolder()

        val imported = DictionaryImport.import(zip, targetRoot)

        assertEquals(File(targetRoot, "Test Dictionary"), imported)
        // The .dz was gunzipped to a plain .dict at import time.
        assertTrue(File(imported, "test.dict").isFile)
        assertFalse(File(imported, "test.dict.dz").exists())
        val entry = StarDictDictionary.open(imported).lookupExact("apple")
        assertTrue(entry != null && entry.definitions.first() == "a round fruit that grows on trees")
    }

    @Test
    fun `imports a zip bundle wrapped in a set directory`() {
        val source = StarDictFixture.write(temp.newFolder())
        val zip = File(temp.newFolder(), "wrapped.zip")
        ZipOutputStream(zip.outputStream()).use { out ->
            for (file in source.listFiles(File::isFile).orEmpty()) {
                out.putNextEntry(ZipEntry("CIDE-1.0/${file.name}"))
                file.inputStream().use { it.copyTo(out) }
                out.closeEntry()
            }
        }
        val targetRoot = temp.newFolder()

        val imported = DictionaryImport.import(zip, targetRoot)
        assertTrue(File(imported, "test.idx").isFile)
    }

    @Test
    fun `rejects a wordcount mismatch`() {
        val source = StarDictFixture.write(temp.newFolder())
        val ifo = File(source, "test.ifo")
        ifo.writeText(
            ifo.readText().replace("wordcount=10", "wordcount=99")
        )
        try {
            DictionaryImport.importFiles(source.listFiles(File::isFile).orEmpty().toList(), temp.newFolder())
            throw AssertionError("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("wordcount"))
        }
    }

    @Test
    fun `rejects an idxfilesize mismatch`() {
        val source = StarDictFixture.write(temp.newFolder())
        val ifo = File(source, "test.ifo")
        ifo.writeText(
            ifo.readText().replace("idxfilesize=", "idxfilesize=1")
        )
        try {
            DictionaryImport.importFiles(source.listFiles(File::isFile).orEmpty().toList(), temp.newFolder())
            throw AssertionError("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
            assertTrue(expected.message!!.contains("idxfilesize"))
        }
    }

    @Test
    fun `rejects a set without an idx file`() {
        val source = StarDictFixture.write(temp.newFolder())
        File(source, "test.idx").delete()
        try {
            DictionaryImport.importFiles(source.listFiles(File::isFile).orEmpty().toList(), temp.newFolder())
            throw AssertionError("expected IOException")
        } catch (expected: java.io.IOException) {
            assertTrue(expected.message!!.contains("idx"))
        }
    }

    @Test
    fun `sanitizes the bookname into a directory name`() {
        assertEquals("My _ Evil_ Dict_", DictionaryImport.sanitizeBookName("My / Evil: Dict?"))
        assertEquals("dictionary", DictionaryImport.sanitizeBookName("///"))
        assertEquals("en-bangla v1", DictionaryImport.sanitizeBookName("en-bangla v1"))
    }

    @Test
    fun `re-import replaces the previous set cleanly`() {
        val source = StarDictFixture.write(temp.newFolder())
        val files = source.listFiles(File::isFile).orEmpty().toList()
        val targetRoot = temp.newFolder()

        DictionaryImport.importFiles(files, targetRoot)
        DictionaryImport.importFiles(files, targetRoot)

        val imported = File(targetRoot, "Test Dictionary")
        assertEquals(
            1,
            imported.listFiles { f -> f.name.endsWith(".ifo") }!!.size
        )
        val dict = StarDictDictionary.open(imported)
        dict.prepare()
        assertEquals(10, dict.entryCount)
    }
}
