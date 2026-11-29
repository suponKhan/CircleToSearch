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

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream

/** A single rendered lookup result. */
data class DictionaryEntry(
    val word: String,
    val bookName: String,
    val definitions: List<String>
)

/**
 * A parsed StarDict dictionary set: one `.ifo`, one `.idx`, one `.dict` (a
 * `.dict.dz` is decompressed to plain `.dict` at open/import time — v1
 * strategy from docs/circle_actions_spec.md, zero new dependencies) and an
 * optional `.syn`.
 *
 * Memory strategy (spec 2.2): the `.idx` is loaded as one ByteArray; a single
 * walk at first lookup records entry-start offsets into an IntArray, so the
 * binary search compares keys directly against the byte array and allocates
 * a String only on a hit. Opening is therefore cheap and the heavy walk is
 * lazy — call [prepare] to force it (e.g. behind a "Preparing dictionary…"
 * state in M3's UI).
 *
 * Pure JVM (no Android imports) so the JVM unit tests cover it.
 */
class StarDictDictionary private constructor(
    val bookName: String,
    val declaredWordCount: Int,
    private val idxFile: File,
    private val dictFile: File,
    private val synFile: File?,
    private val sameTypesequence: String?
) : AutoCloseable {

    /** Lightweight metadata for listing without opening the set. */
    data class Info(val bookName: String, val wordCount: Int, val dir: File)

    private val lock = Any()

    private var ready = false
    private var idxBytes: ByteArray = EMPTY_BYTES
    private var entryStarts = IntArray(0)
    private var synonyms: Map<String, Int> = emptyMap()

    @Volatile
    private var dictAccess: RandomAccessFile? = null

    /** Actual number of index entries; only meaningful after [prepare]. */
    val entryCount: Int
        get() {
            synchronized(lock) {
                return if (ready) entryStarts.size else declaredWordCount
            }
        }

    /** Forces the lazy index walk (.idx load + offsets + .syn parse). */
    fun prepare() {
        ensureReady()
    }

    /** Byte-exact lookup (strcmp semantics, UTF-8 bytes, unsigned). */
    fun lookupExact(word: String): DictionaryEntry? {
        ensureReady()
        val query = word.toByteArray(Charsets.UTF_8)
        var lo = 0
        var hi = entryStarts.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            when (compareBytes(query, entryWordBytes(mid))) {
                0 -> return entryAt(mid)
                -1 -> hi = mid - 1
                else -> lo = mid + 1
            }
        }
        return null
    }

    /**
     * Linear case-insensitive scan. Doubles as the fallback for old
     * conversions whose `.idx` is case-insensitively (not strcmp) sorted,
     * where a byte-wise binary search can miss present entries.
     */
    fun lookupCaseInsensitive(word: String): DictionaryEntry? {
        ensureReady()
        val target = word.lowercase()
        for (i in entryStarts.indices) {
            if (entryWordString(i).lowercase() == target) return entryAt(i)
        }
        return null
    }

    /** Lookup through the `.syn` synonym file, when present. */
    fun lookupSynonym(word: String): DictionaryEntry? {
        ensureReady()
        val index = synonyms[word] ?: return null
        if (index < 0 || index >= entryStarts.size) return null
        return entryAt(index)
    }

    /**
     * Nearest-prefix suggestions from the index neighborhood of where the
     * query would be inserted (spec 2.1 step 4).
     */
    fun suggestions(word: String, maxCount: Int = 8): List<String> {
        ensureReady()
        if (word.isEmpty() || entryStarts.isEmpty()) return emptyList()
        val query = word.toByteArray(Charsets.UTF_8)
        var lo = 0
        var hi = entryStarts.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (compareBytes(entryWordBytes(mid), query) < 0) lo = mid + 1 else hi = mid
        }
        val at = lo
        val lowerQuery = word.lowercase()
        val prefixLen = if (word.length >= 4) (word.length / 2).coerceAtLeast(2) else 1
        val prefix = lowerQuery.take(prefixLen)
        val neighborhood = IntRange((at - 2).coerceAtLeast(0), (at + 5).coerceAtMost(entryStarts.size - 1))
        val prefixed = ArrayList<String>()
        val others = ArrayList<String>()
        for (i in neighborhood) {
            val candidate = entryWordString(i)
            if (candidate.equals(word, ignoreCase = true)) continue
            if (candidate.lowercase().startsWith(prefix)) prefixed.add(candidate) else others.add(candidate)
        }
        val out = LinkedHashSet<String>()
        out.addAll(prefixed)
        out.addAll(others)
        return out.toList().take(maxCount)
    }

    override fun close() {
        synchronized(lock) {
            dictAccess?.let { runCatching(it::close) }
            dictAccess = null
            ready = false
            idxBytes = EMPTY_BYTES
            entryStarts = IntArray(0)
            synonyms = emptyMap()
        }
    }

    // ------------------------------------------------------------------ //
    //  internals
    // ------------------------------------------------------------------ //

    @Synchronized
    private fun ensureReady() {
        if (ready) return
        idxBytes = idxFile.readBytes()
        // Walk once, recording each entry's start offset (word\0 off32 size32).
        var starts = IntArray(if (declaredWordCount > 0) declaredWordCount else 64)
        var count = 0
        var pos = 0
        val size = idxBytes.size
        while (pos < size) {
            var end = pos
            while (end < size && idxBytes[end] != 0.toByte()) end++
            // word + NUL + 8 bytes of offset/size must be complete
            if (end >= size || end + 1 + 8 > size) break
            if (count == starts.size) starts = starts.copyOf(starts.size * 2)
            starts[count++] = pos
            pos = end + 1 + 8
        }
        entryStarts = starts.copyOf(count)
        synonyms = if (synFile != null) parseSynonyms(synFile) else emptyMap()
        ready = true
    }

    private fun parseSynonyms(file: File): Map<String, Int> {
        val bytes = file.readBytes()
        val map = HashMap<String, Int>()
        var pos = 0
        val size = bytes.size
        while (pos < size) {
            var end = pos
            while (end < size && bytes[end] != 0.toByte()) end++
            if (end >= size || end + 1 + 4 > size) break
            val synonym = String(bytes, pos, end - pos, Charsets.UTF_8)
            map[synonym] = readU32(bytes, end + 1)
            pos = end + 1 + 4
        }
        return map
    }

    /** The entry word's bytes, compared without allocating a String. */
    private fun entryWordBytes(entry: Int): ByteArray {
        val start = entryStarts[entry]
        var end = start
        while (end < idxBytes.size && idxBytes[end] != 0.toByte()) end++
        return idxBytes.copyOfRange(start, end)
    }

    private fun entryWordString(entry: Int): String {
        val start = entryStarts[entry]
        var end = start
        while (end < idxBytes.size && idxBytes[end] != 0.toByte()) end++
        return String(idxBytes, start, end - start, Charsets.UTF_8)
    }

    private fun entryAt(entry: Int): DictionaryEntry? {
        val start = entryStarts[entry]
        var end = start
        while (end < idxBytes.size && idxBytes[end] != 0.toByte()) end++
        if (end + 1 + 8 > idxBytes.size) return null
        val word = String(idxBytes, start, end - start, Charsets.UTF_8)
        val offset = readU32(idxBytes, end + 1)
        val length = readU32(idxBytes, end + 5)
        if (length <= 0) return null
        val data = readDictBlock(offset, length) ?: return null
        return DictionaryEntry(word, bookName, renderData(data))
    }

    private fun readDictBlock(offset: Int, length: Int): ByteArray? {
        return try {
            if (dictAccess == null) {
                synchronized(lock) {
                    if (dictAccess == null) {
                        dictAccess = RandomAccessFile(dictFile, "r")
                    }
                }
            }
            val access = dictAccess ?: return null
            val buffer = ByteArray(length)
            synchronized(access) {
                access.seek(offset.toLong())
                var read = 0
                while (read < length) {
                    val n = access.read(buffer, read, length - read)
                    if (n < 0) return null
                    read += n
                }
            }
            buffer
        } catch (e: IOException) {
            null
        }
    }

    // ------------------------------------------------------------------ //
    //  data block rendering (spec 2.2, table-driven)
    // ------------------------------------------------------------------ //

    /**
     * Renders a `.dict` data block into plain-text definition strings.
     *
     * - With `sametypesequence`: items follow the fixed sequence (no type
     *   chars in the data); lowercase = NUL-terminated string (terminator
     *   optional for the last item), uppercase = length-prefixed binary.
     * - Without: each item is `type_char + data`.
     * - Table-driven: `m`/`l`/`t`/`g`/`y` as plain text, `h` via basic
     *   HTML→text, `x` XDXF tag-stripped; everything else is consumed and
     *   skipped (media types, unknown).
     */
    internal fun renderData(data: ByteArray): List<String> {
        val out = ArrayList<String>(2)
        if (sameTypesequence.isNullOrEmpty()) {
            var pos = 0
            while (pos < data.size) {
                val type = data[pos].toInt().toChar()
                pos++
                if (type.isLowerCase()) {
                    val s = readCString(data, pos, data.size)
                    pos = s.second
                    renderType(type, s.first)?.let { if (it.isNotBlank()) out.add(it) }
                } else {
                    if (pos + 4 > data.size) break
                    val length = readU32(data, pos)
                    pos += 4
                    if (length <= 0 || pos + length > data.size) break
                    renderType(type, String(data, pos, length, Charsets.UTF_8))?.let {
                        if (it.isNotBlank()) out.add(it)
                    }
                    pos += length
                }
            }
        } else {
            var pos = 0
            for (type in sameTypesequence) {
                if (pos >= data.size) break
                if (type.isLowerCase()) {
                    val s = readCString(data, pos, data.size)
                    pos = s.second
                    renderType(type, s.first)?.let { if (it.isNotBlank()) out.add(it) }
                } else {
                    if (pos + 4 > data.size) break
                    val length = readU32(data, pos)
                    pos += 4
                    if (length <= 0 || pos + length > data.size) break
                    renderType(type, String(data, pos, length, Charsets.UTF_8))?.let {
                        if (it.isNotBlank()) out.add(it)
                    }
                    pos += length
                }
            }
        }
        return out
    }

    /** Reads a NUL-terminated string; falls back to the block end when unterminated. */
    private fun readCString(data: ByteArray, from: Int, to: Int): Pair<String, Int> {
        var end = from
        while (end < to && data[end] != 0.toByte()) end++
        return Pair(String(data, from, end - from, Charsets.UTF_8), (end + 1).coerceAtMost(to))
    }

    /** The rendering table; adding a type is one line each (spec 2.2). */
    private fun renderType(type: Char, text: String): String? = when (type) {
        'm', 'l', 'g', 'y' -> text.trim()
        't' -> text.trim()
        'h' -> htmlToText(text)
        'x' -> xdxfToText(text)
        else -> null
    }

    /** Basic HTML -> text: drop script/style, tags and entities (spec 2.2). */
    internal fun htmlToText(html: String): String {
        var s = SCRIPT_OR_STYLE.replace(html, "")
        s = BLOCK_BREAKS.replace(s, "\n")
        s = ANY_TAG.replace(s, "")
        s = decodeEntities(s)
        return s.split('\n')
            .map { it.replace(HORIZONTAL_SPACES, " ").trim() }
            .filterNot { it.isBlank() }
            .joinToString("\n")
    }

    /** XDXF -> text: keep tag contents, break on structural tags. */
    internal fun xdxfToText(xdxf: String): String {
        var s = XDXF_BREAKS.replace(xdxf, "\n")
        s = ANY_TAG.replace(s, "")
        s = decodeEntities(s)
        return s.split('\n')
            .map { it.replace(HORIZONTAL_SPACES, " ").trim() }
            .filterNot { it.isBlank() }
            .joinToString("\n")
    }

    private fun decodeEntities(s: String): String {
        var out = s
        for ((entity, replacement) in ENTITIES) out = out.replace(entity, replacement)
        out = NUMERIC_ENTITY.replace(out) { m ->
            val digits = m.groupValues[1]
            val value = if (digits.startsWith("x") || digits.startsWith("X")) {
                digits.substring(1).toIntOrNull(16)
            } else {
                digits.toIntOrNull(10)
            }
            if (value != null && value in 1..0x10FFFF) value.toChar().toString() else m.value
        }
        return out
    }

    companion object {

        private val EMPTY_BYTES = ByteArray(0)

        private val SCRIPT_OR_STYLE =
            Regex("(?is)<script[^>]*>.*?</script>|<style[^>]*>.*?</style>")
        private val BLOCK_BREAKS =
            Regex("(?i)</p>|</div>|</li>|</tr>|</h[1-6]>|<br\\s*/?>|</td>")
        private val XDXF_BREAKS = Regex("(?i)</def>|</k>|</tr>|<br\\s*/?>|</ar>")
        private val ANY_TAG = Regex("(?s)<[^>]*>")
        private val HORIZONTAL_SPACES = Regex("[ \\t\\x0B\\f\\r]+")
        private val NUMERIC_ENTITY = Regex("&#(x?[0-9a-fA-F]+);")
        private val ENTITIES = linkedMapOf(
            "&amp;" to "&",
            "&lt;" to "<",
            "&gt;" to ">",
            "&quot;" to "\"",
            "&apos;" to "'",
            "&#39;" to "'",
            "&nbsp;" to " "
        )

        /** Unsigned big-endian uint32 as a non-negative Int. */
        internal fun readU32(bytes: ByteArray, from: Int): Int =
            ((bytes[from].toInt() and 0xFF) shl 24) or
                ((bytes[from + 1].toInt() and 0xFF) shl 16) or
                ((bytes[from + 2].toInt() and 0xFF) shl 8) or
                (bytes[from + 3].toInt() and 0xFF)

        /** strcmp-style UTF-8 byte comparison (unsigned). */
        internal fun compareBytes(a: ByteArray, b: ByteArray): Int {
            val n = minOf(a.size, b.size)
            for (i in 0 until n) {
                val c = (a[i].toInt() and 0xFF) - (b[i].toInt() and 0xFF)
                if (c != 0) return if (c < 0) -1 else 1
            }
            return a.size.compareTo(b.size)
        }

        /** Lightweight metadata peek without opening the dictionary. */
        internal fun peekInfo(dir: File): Info? {
            val ifo = dir.listFiles { f -> f.isFile && f.name.endsWith(".ifo", true) }
                ?.firstOrNull() ?: return null
            val props = parseIfo(ifo)
            val bookName = props["bookname"]?.takeIf(String::isNotBlank) ?: return null
            val wordCount = props["wordcount"]?.toIntOrNull() ?: return null
            return Info(bookName, wordCount, dir)
        }

        /**
         * Opens a set from a directory containing `<base>.ifo`,
         * `<base>.idx`, `<base>.dict` (or only `<base>.dict.dz`, which is
         * gunzipped next to itself) and optionally `<base>.syn`.
         */
        fun open(dir: File): StarDictDictionary {
            if (!dir.isDirectory) {
                throw IOException("Not a dictionary directory: ${dir.path}")
            }
            val ifo = dir.listFiles { f -> f.isFile && f.name.endsWith(".ifo", true) }
                ?.firstOrNull() ?: throw IOException("No .ifo file in ${dir.path}")
            val props = parseIfo(ifo)
            val bookName = props["bookname"]?.takeIf(String::isNotBlank)
                ?: throw IOException("Malformed .ifo (${ifo.path}): missing bookname")
            val wordCount = props["wordcount"]?.toIntOrNull()
                ?: throw IOException("Malformed .ifo (${ifo.path}): missing wordcount")
            val base = ifo.name.substringBeforeLast('.')
            val idx = sibling(dir, base, "idx")
                ?: throw IOException("No .idx file in ${dir.path}")
            val dictFile = sibling(dir, base, "dict") ?: run {
                val dz = sibling(dir, base, "dict.dz")
                    ?: throw IOException("No .dict/.dict.dz file in ${dir.path}")
                val target = File(dir, "$base.dict")
                decompressDz(dz, target)
                target
            }
            val syn = sibling(dir, base, "syn")
            val sameTypesequence = props["sametypesequence"]
            return StarDictDictionary(
                bookName = bookName,
                declaredWordCount = wordCount,
                idxFile = idx,
                dictFile = dictFile,
                synFile = syn,
                sameTypesequence = sameTypesequence
            )
        }

        internal fun parseIfo(file: File): Map<String, String> {
            val props = LinkedHashMap<String, String>()
            file.forEachLine { line ->
                val eq = line.indexOf('=')
                if (eq > 0) {
                    props[line.substring(0, eq).trim().lowercase()] = line.substring(eq + 1).trim()
                }
            }
            return props
        }

        private fun sibling(dir: File, base: String, ext: String): File? {
            val exact = File(dir, "$base.$ext")
            if (exact.isFile) return exact
            // Be lenient about case (some sideloaded sets use UPPER.IFO etc.)
            return dir.listFiles { f -> f.isFile && f.name.equals("$base.$ext", ignoreCase = true) }
                ?.firstOrNull()
        }

        /** dictzip is gzip-compatible (spec 2.2): a full GZIPInputStream pass is the v1 strategy. */
        internal fun decompressDz(source: File, target: File) {
            GZIPInputStream(source.inputStream()).use { input ->
                target.outputStream().use { output -> input.copyTo(output) }
            }
        }
    }
}
