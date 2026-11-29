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
import java.nio.file.Files
import java.util.zip.ZipInputStream

/**
 * Sideload core (spec 2.3): accepts the four-file set (any member, e.g. the
 * `.ifo`) or a single `.zip` bundle, validates it, gunzips a `.dict.dz` to a
 * plain `.dict` (v1 strategy), and stores the set under
 * `filesDir/dictionaries/<sanitized-bookname>/` with every file renamed to
 * the `.ifo`'s base name (StarDict sets must share one base name).
 *
 * Validation: `.ifo` parses (bookname + wordcount), `.idx` and `.dict`
 * (or `.dict.dz`) present, the number of `.idx` entries matches the declared
 * wordcount and the declared `idxfilesize` matches the actual `.idx` size.
 *
 * Pure JVM (no Android imports); the SAF file picker + manage/delete UI
 * ships with M3. The import core is covered by unit tests.
 */
object DictionaryImport {

    /** Imports a `.zip` bundle, a member file of a set, or a directory holding the set. */
    fun import(source: File, targetRoot: File): File = when {
        !source.exists() -> throw IOException("Import source not found: ${source.path}")
        source.isDirectory -> importFiles(source.listFiles(File::isFile).orEmpty().toList(), targetRoot)
        source.name.endsWith(".zip", ignoreCase = true) -> importZip(source, targetRoot)
        else -> importFiles(listOf(source), targetRoot)
    }

    /** Imports a `.zip` bundle containing the set (paths are flattened; no path traversal). */
    fun importZip(zip: File, targetRoot: File): File {
        val staging = Files.createTempDirectory("cts-import").toFile()
        try {
            ZipInputStream(zip.inputStream().buffered()).use { input ->
                var entry = input.nextEntry
                while (entry != null) {
                    if (!entry.isDirectory) {
                        val name = File(entry.name).name
                        val out = File(staging, name)
                        out.outputStream().buffered().use { output -> input.copyTo(output) }
                    }
                    entry = input.nextEntry
                }
            }
            return importFiles(staging.listFiles(File::isFile).orEmpty().toList(), targetRoot)
        } finally {
            staging.deleteRecursively()
        }
    }

    /** Imports a four-file set given as loose files (the `.ifo` at least, plus `.idx` and `.dict`/`.dict.dz`). */
    fun importFiles(files: List<File>, targetRoot: File): File {
        val ifo = files.firstOrNull { it.isFile && it.name.endsWith(".ifo", true) }
            ?: throw IOException("No .ifo file in the imported set")
        val props = StarDictDictionary.parseIfo(ifo)
        val bookName = props["bookname"]?.takeIf(String::isNotBlank)
            ?: throw IOException("Malformed .ifo (${ifo.path}): missing bookname")
        val declaredWordCount = props["wordcount"]?.toIntOrNull()
            ?: throw IOException("Malformed .ifo (${ifo.path}): missing wordcount")
        val declaredIdxSize = props["idxfilesize"]?.toLongOrNull()

        val base = ifo.name.substringBeforeLast('.')
        val idx = files.firstOrNull { it.isFile && it.name.equals("$base.idx", true) }
            ?: throw IOException("No .idx file in the imported set (expected $base.idx)")
        val dict = files.firstOrNull { it.isFile && it.name.equals("$base.dict", true) }
        val dictDz = files.firstOrNull { it.isFile && it.name.equals("$base.dict.dz", true) }
        if (dict == null && dictDz == null) {
            throw IOException("No .dict/.dict.dz file in the imported set (expected $base.dict)")
        }
        val syn = files.firstOrNull { it.isFile && it.name.equals("$base.syn", true) }

        // Walk the .idx to count complete entries (same walk as the parser).
        val idxBytes = idx.readBytes()
        val actualCount = countIdxEntries(idxBytes)
        if (actualCount != declaredWordCount) {
            throw IllegalArgumentException(
                "Dictionary validation failed: .ifo declares wordcount=$declaredWordCount " +
                    "but .idx has $actualCount entries"
            )
        }
        if (declaredIdxSize != null && declaredIdxSize != idxBytes.size.toLong()) {
            throw IllegalArgumentException(
                "Dictionary validation failed: .ifo declares idxfilesize=$declaredIdxSize " +
                    "but .idx is ${idxBytes.size} bytes"
            )
        }

        // Store under <targetRoot>/<sanitized bookname>/, replacing any previous import.
        val targetDir = File(targetRoot, sanitizeBookName(bookName))
        if (targetDir.exists()) targetDir.deleteRecursively()
        if (!targetDir.mkdirs()) {
            throw IOException("Could not create ${targetDir.path}")
        }

        // Everything is renamed to the .ifo's base name.
        idx.copyTo(File(targetDir, "$base.idx"), overwrite = true)
        when {
            dict != null -> dict.copyTo(File(targetDir, "$base.dict"), overwrite = true)
            else -> StarDictDictionary.decompressDz(dictDz!!, File(targetDir, "$base.dict"))
        }
        syn?.copyTo(File(targetDir, "$base.syn"), overwrite = true)
        ifo.copyTo(File(targetDir, "$base.ifo"), overwrite = true)

        return targetDir
    }

    internal fun countIdxEntries(idxBytes: ByteArray): Int {
        var count = 0
        var pos = 0
        val size = idxBytes.size
        while (pos < size) {
            var end = pos
            while (end < size && idxBytes[end] != 0.toByte()) end++
            if (end >= size || end + 1 + 8 > size) break
            count++
            pos = end + 1 + 8
        }
        return count
    }

    /** Filesystem-safe directory name derived from the bookname. */
    internal fun sanitizeBookName(name: String): String {
        val cleaned = name.map { c ->
            if (c.isLetterOrDigit() || c == ' ' || c == '-' || c == '_') c else '_'
        }.joinToString("").trim().replace(Regex("\\s+"), " ")
        return if (cleaned.any { it.isLetterOrDigit() }) cleaned else "dictionary"
    }
}
