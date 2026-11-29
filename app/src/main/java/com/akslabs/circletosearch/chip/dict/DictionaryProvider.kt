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

package com.akslabs.circletosearch.chip.dict

/**
 * A single dictionary entry returned by a [DictionaryProvider].
 *
 * @param term      the headword actually matched.
 * @param phonetic  pronunciation hint, if the dictionary provides one.
 * @param meanings  ordered list of definitions/translations (plain text).
 */
data class DictionaryEntry(
    val term: String,
    val phonetic: String? = null,
    val meanings: List<String> = emptyList()
)

/**
 * Backend contract for the `dict.lookup` chip.
 *
 * PR #3 (M2, StarDict offline dictionary core) registers its lookup engine
 * here at app start with one line:
 *
 * ```
 * DictionaryRegistry.register(StarDictDictionaryProvider(context))
 * ```
 *
 * Keeping the chip behind this interface lets the dictionary work with any
 * backend (StarDict, Wiktionary dump, Kobo-style DB) without the chip or the
 * UI knowing which one is active.
 */
interface DictionaryProvider {

    /** Human-readable backend name, e.g. "StarDict (en-en)". */
    val label: String

    /**
     * Looks up [word]; returns null when the word is unknown. Must be safe to
     * call from any dispatcher.
     */
    suspend fun lookup(word: String): DictionaryEntry?
}

/**
 * Global registration point for dictionary backends (see [DictionaryProvider]).
 */
object DictionaryRegistry {

    @Volatile
    var provider: DictionaryProvider? = null
        private set

    /** Registers [p] as the active backend, replacing any previous one. */
    fun register(p: DictionaryProvider) {
        provider = p
    }

    /** Removes [p] if it is the currently active backend. */
    fun unregister(p: DictionaryProvider) {
        if (provider === p) {
            provider = null
        }
    }
}
