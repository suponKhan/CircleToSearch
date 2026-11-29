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
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/** How a successful lookup resolved its entry (spec 2.1 step 4). */
enum class LookupPath { EXACT, CASE_INSENSITIVE, SYNONYM, LEMMA, NFD }

/** Result of a dictionary lookup. */
sealed class LookupResult {

    data class Found(
        val entry: DictionaryEntry,
        val via: LookupPath
    ) : LookupResult()

    data class NotFound(
        val suggestions: List<String>
    ) : LookupResult()
}

/**
 * Lookup pipeline over the dictionaries installed under a root directory
 * (`filesDir/dictionaries` on device): exact match, case-insensitive match,
 * `.syn` synonyms, a simple English lemma pass (-s/-es/-ed/-ing/'s with
 * doubling fixes; a no-op for non-Latin scripts), an NFD retry for
 * decomposed queries, then nearest-prefix suggestions (spec 2.1).
 *
 * The bundled starter is auto-active until the user imports their own set
 * (M3's DictionarySettingsScreen will make this selectable); for now the
 * first dictionary alphabetically is the active one. Pure JVM for tests.
 */
class DictionaryRepository(private val root: File) {

    private val cache = ConcurrentHashMap<String, StarDictDictionary>()

    /** Metadata of every valid dictionary under [root], sorted by bookname. */
    fun availableDictionaries(): List<StarDictDictionary.Info> =
        root.listFiles(File::isDirectory)
            ?.mapNotNull { StarDictDictionary.peekInfo(it) }
            ?.sortedBy { it.bookName.lowercase() }
            ?: emptyList()

    /** Opens (and caches) a dictionary by bookname. */
    fun openDictionary(bookName: String): StarDictDictionary? {
        cache[bookName]?.let { return it }
        val info = availableDictionaries().firstOrNull {
            it.bookName.equals(bookName, ignoreCase = true)
        } ?: return null
        return runCatching { StarDictDictionary.open(info.dir) }.getOrNull()?.also {
            cache[bookName] = it
        }
    }

    /** The auto-active dictionary: the first alphabetically (starter until a sideload). */
    fun activeDictionary(): StarDictDictionary? {
        val info = availableDictionaries().firstOrNull() ?: return null
        return openDictionary(info.bookName)
    }

    fun lookup(word: String): LookupResult {
        val dictionary = activeDictionary() ?: return LookupResult.NotFound(emptyList())
        return lookup(word, dictionary)
    }

    /** The full pipeline (spec 2.1 step 4) against one dictionary. */
    fun lookup(word: String, dictionary: StarDictDictionary): LookupResult {
        val trimmed = word.trim()
        if (trimmed.isEmpty()) return LookupResult.NotFound(emptyList())

        val nfc = Normalizer.normalize(trimmed, Normalizer.Form.NFC)
        findWithLemmas(nfc, dictionary)?.let { return LookupResult.Found(it.entry, it.via) }

        // Bangla conjuncts and other decomposed forms abound (spec 2.2):
        // retry the whole pipeline with the NFD form on total miss.
        val nfd = Normalizer.normalize(trimmed, Normalizer.Form.NFD)
        if (nfd != nfc) {
            findWithLemmas(nfd, dictionary)?.let { return LookupResult.Found(it.entry, LookupPath.NFD) }
        }

        return LookupResult.NotFound(dictionary.suggestions(nfc))
    }

    private data class Hit(val entry: DictionaryEntry, val via: LookupPath)

    private fun findWithLemmas(form: String, dictionary: StarDictDictionary): Hit? {
        dictionary.lookupExact(form)?.let { return Hit(it, LookupPath.EXACT) }
        dictionary.lookupCaseInsensitive(form)?.let { return Hit(it, LookupPath.CASE_INSENSITIVE) }
        dictionary.lookupSynonym(form)?.let { return Hit(it, LookupPath.SYNONYM) }
        for (candidate in lemmaCandidates(form)) {
            dictionary.lookupExact(candidate)?.let { return Hit(it, LookupPath.LEMMA) }
            dictionary.lookupCaseInsensitive(candidate)?.let { return Hit(it, LookupPath.LEMMA) }
            dictionary.lookupSynonym(candidate)?.let { return Hit(it, LookupPath.LEMMA) }
        }
        return null
    }

    /**
     * Simple English inflection candidates: possessive, plural -s/-es/-ies,
     * -ing/-ed with e-restoration and doubled-consonant fixes. Latin letters
     * (plus the possessive apostrophe) only — anything else returns an
     * empty list, so non-Latin scripts (Bangla, CJK, …) pass through
     * untouched (spec 2.1 step 4).
     */
    internal fun lemmaCandidates(word: String): List<String> {
        if (word.length < 4) return emptyList()
        if (!word.all { it in 'a'..'z' || it in 'A'..'Z' || it == '\'' }) return emptyList()
        val lower = word.lowercase()
        val out = LinkedHashSet<String>()
        fun add(candidate: String) {
            if (candidate.length >= 2 && candidate != lower && candidate != word) out.add(candidate)
        }
        // Possessive first, then inflection rules on the remainder
        // (so "running's" yields "run" as well as "running").
        val base = if (lower.endsWith("'s")) lower.dropLast(2) else lower
        if (base != lower) add(base)
        // Additive plural rules: each may fire; wrong candidates just miss.
        if (base.endsWith("ies")) add(base.dropLast(3) + "y") // cherries -> cherry
        if (base.endsWith("es")) add(base.dropLast(2))        // boxes -> box
        if (base.endsWith("s") && !base.endsWith("ss")) {
            add(base.dropLast(1))                              // antiques -> antique
        }
        if (base.endsWith("ing")) {
            val stem = base.dropLast(3)
            add(stem)
            add(stem + "e")             // loving -> love
            addUndoubled(stem, ::add)   // running -> run
        }
        if (base.endsWith("ed")) {
            val stem = base.dropLast(2)
            add(stem)
            add(stem + "e")             // loved -> love
            addUndoubled(stem, ::add)   // stopped -> stop
        }
        return out.toList()
    }

    private fun addUndoubled(stem: String, add: (String) -> Unit) {
        if (stem.length >= 3) {
            val last = stem[stem.length - 1]
            if (last == stem[stem.length - 2] && last !in VOWELS) {
                add(stem.dropLast(1))
            }
        }
    }

    companion object {
        private const val VOWELS = "aeiou"
    }
}
