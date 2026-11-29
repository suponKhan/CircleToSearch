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

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream

/**
 * Builds tiny synthetic StarDict sets (default: 10 entries) for the JVM
 * unit tests — exact/ci/syn/lemma/malformed coverage per spec milestone M2.
 */
object StarDictFixture {

    data class Entry(val word: String, val definition: String, val type: Char = 'm')

    enum class Order { BYTEWISE, CASE_INSENSITIVE }

    /** The canonical 10-entry fixture used across the tests. */
    fun defaultEntries(): List<Entry> = listOf(
        Entry("apple", "a round fruit that grows on trees"),
        Entry("apply", "to put to use"),
        Entry("banana", "a long curved yellow fruit"),
        Entry("cherry", "a small dark red fruit"),
        Entry("dog", "a domestic animal that barks"),
        Entry("love", "a strong feeling of affection"),
        Entry("run", "to move fast on foot"),
        Entry("stop", "to cease moving"),
        Entry("walk", "to move at a slow pace on foot"),
        Entry("hello", "a greeting")
    )

    /**
     * Writes a complete set into [dir]:
     * `<base>.ifo`, `<base>.idx`, `<base>.dict` (or `<base>.dict.dz` when
     * [compressDict]) and `<base>.syn` when [synonyms] is not empty.
     */
    fun write(
        dir: File,
        bookName: String = "Test Dictionary",
        entries: List<Entry> = defaultEntries(),
        synonyms: Map<String, String> = emptyMap(),
        sametypesequence: String? = "m",
        compressDict: Boolean = false,
        order: Order = Order.BYTEWISE,
        base: String = "test"
    ): File {
        require(sametypesequence == null || sametypesequence.length == 1) {
            "fixture builder supports a single sametypesequence type"
        }
        dir.mkdirs()
        val sorted = when (order) {
            Order.BYTEWISE -> entries.sortedWith { a, b -> byteCompare(a.word, b.word) }
            Order.CASE_INSENSITIVE ->
                entries.sortedWith { a, b -> byteCompare(a.word.lowercase(), b.word.lowercase()) }
        }

        // .dict layout
        val dictBytes = ByteArrayOutputStream()
        val offsets = IntArray(sorted.size)
        val sizes = IntArray(sorted.size)
        for ((i, entry) in sorted.withIndex()) {
            offsets[i] = dictBytes.size()
            val payload = entry.definition.toByteArray(Charsets.UTF_8)
            if (sametypesequence != null) {
                dictBytes.write(payload)
                dictBytes.write(0)
            } else {
                dictBytes.write(entry.type.code)
                dictBytes.write(payload)
                dictBytes.write(0)
            }
            sizes[i] = dictBytes.size() - offsets[i]
        }

        // .idx layout: word\0 offset:u32be size:u32be
        val idxBytes = ByteArrayOutputStream()
        for (i in sorted.indices) {
            idxBytes.write(sorted[i].word.toByteArray(Charsets.UTF_8))
            idxBytes.write(0)
            idxBytes.write(u32be(offsets[i]))
            idxBytes.write(u32be(sizes[i]))
        }

        // .syn layout: synonym\0 index:u32be (index into the sorted .idx)
        val synBytes = if (synonyms.isEmpty()) null else run {
            val out = ByteArrayOutputStream()
            synonyms.entries
                .sortedWith { a, b -> byteCompare(a.key, b.key) }
                .forEach { (synonym, target) ->
                    val targetIndex = sorted.indexOfFirst { it.word == target }
                    if (targetIndex >= 0) {
                        out.write(synonym.toByteArray(Charsets.UTF_8))
                        out.write(0)
                        out.write(u32be(targetIndex))
                    }
                }
            out
        }

        File(dir, "$base.ifo").writeText(
            buildString {
                append("StarDict's dict ifo file\n")
                append("version=2.4.2\n")
                append("bookname=$bookName\n")
                append("wordcount=${sorted.size}\n")
                append("idxfilesize=${idxBytes.size()}\n")
                if (sametypesequence != null) append("sametypesequence=$sametypesequence\n")
            }
        )
        File(dir, "$base.idx").writeBytes(idxBytes.toByteArray())
        if (compressDict) {
            GZIPOutputStream(File(dir, "$base.dict.dz").outputStream()).use { gz ->
                gz.write(dictBytes.toByteArray())
            }
        } else {
            File(dir, "$base.dict").writeBytes(dictBytes.toByteArray())
        }
        if (synBytes != null) File(dir, "$base.syn").writeBytes(synBytes.toByteArray())
        return dir
    }

    private fun byteCompare(a: String, b: String): Int {
        val x = a.toByteArray(Charsets.UTF_8)
        val y = b.toByteArray(Charsets.UTF_8)
        val n = minOf(x.size, y.size)
        for (i in 0 until n) {
            val c = (x[i].toInt() and 0xFF) - (y[i].toInt() and 0xFF)
            if (c != 0) return if (c < 0) -1 else 1
        }
        return x.size - y.size
    }

    private fun u32be(v: Int) = byteArrayOf(
        (v ushr 24).toByte(),
        (v ushr 16).toByte(),
        (v ushr 8).toByte(),
        v.toByte()
    )
}
