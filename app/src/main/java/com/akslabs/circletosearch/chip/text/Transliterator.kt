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

package com.akslabs.circletosearch.chip.text

import java.text.Normalizer

/**
 * Bangla <-> Banglish transliteration for the `text.translit` chip (M9).
 *
 * Two directions:
 *  - [bnToEn]: Bangla script -> phonetic Latin ("আমার সোনার বাংলা" ->
 *    "amar shonar bangla"). Consonants carry the inherent "o" unless a
 *    vowel sign follows or the consonant ends the word; conjuncts merge
 *    through hasanta; special conjuncts ক্ষ/জ্ঞ map to "kkh"/"gg".
 *  - [enToBn]: Banglish -> Bangla ("ami banglay gan gai" -> "আমি বাংলায়
 *    গান গাই"). A common-word dictionary handles the spelling ambiguities
 *    rules cannot (desh -> দেশ, bhasha -> ভাষা, ...), a deterministic
 *    digraph/syllable parser handles everything else.
 *
 * Mixed input is fine: words already in the target script pass through
 * untouched, so "amar বাংলা" still converts to "আমার বাংলা".
 *
 * Pure JVM (no Android imports) so the unit tests cover it.
 */
object Transliterator {

    /** Which way to convert. */
    enum class Direction { BN_TO_EN, EN_TO_BN }

    /** NFC first: ড/ঢ/য + nukta must collapse to their precomposed forms. */
    private fun nfc(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFC)

    /** Guesses the direction from the script mix of [text]. */
    fun detect(text: String): Direction {
        val text = nfc(text)
        var bangla = 0
        var latin = 0
        for (c in text) when {
            c in '\u0980'..'\u09FF' && c.isLetter() -> bangla++
            c in 'a'..'z' || c in 'A'..'Z' -> latin++
        }
        return if (bangla >= latin && bangla > 0) Direction.BN_TO_EN else Direction.EN_TO_BN
    }

    /** Convenience: converts in the [direction] given (or detected). */
    fun convert(text: String, direction: Direction? = null): String =
        when (direction ?: detect(text)) {
            Direction.BN_TO_EN -> bnToEn(text)
            Direction.EN_TO_BN -> enToBn(text)
        }

    // ------------------------------------------------------------------ //
    // Bangla -> Latin
    // ------------------------------------------------------------------ //

    private val CONSONANT_TO_EN = mapOf(
        'ক' to "k", 'খ' to "kh", 'গ' to "g", 'ঘ' to "gh", 'ঙ' to "ng",
        'চ' to "ch", 'ছ' to "chh", 'জ' to "j", 'ঝ' to "jh", 'ঞ' to "ny",
        'ট' to "t", 'ঠ' to "th", 'ড' to "d", 'ঢ' to "dh", 'ণ' to "n",
        'ত' to "t", 'থ' to "th", 'দ' to "d", 'ধ' to "dh", 'ন' to "n",
        'প' to "p", 'ফ' to "ph", 'ব' to "b", 'ভ' to "bh", 'ম' to "m",
        'য' to "j", 'র' to "r", 'ল' to "l", 'শ' to "sh", 'ষ' to "sh",
        'স' to "sh", 'হ' to "h", '\u09DC' to "r", '\u09DD' to "rh", '\u09DF' to "y",
        'ৎ' to "t"
    )

    private val VOWEL_LETTER_TO_EN = mapOf(
        'অ' to "o", 'আ' to "a", 'ই' to "i", 'ঈ' to "i", 'উ' to "u",
        'ঊ' to "u", 'ঋ' to "ri", 'এ' to "e", 'ঐ' to "oi", 'ও' to "o",
        'ঔ' to "ou"
    )

    private val VOWEL_SIGN_TO_EN = mapOf(
        'া' to "a", 'ি' to "i", 'ী' to "i", 'ু' to "u", 'ূ' to "u",
        'ৃ' to "ri", 'ে' to "e", 'ৈ' to "oi", 'ো' to "o", 'ৌ' to "ou"
    )

    private val SIGN_TO_EN = mapOf(
        'ং' to "ng", 'ঁ' to "n", 'ঃ' to "h"
    )

    private val DIGIT_TO_EN = mapOf(
        '০' to "0", '১' to "1", '২' to "2", '৩' to "3", '৪' to "4",
        '৫' to "5", '৬' to "6", '৭' to "7", '৮' to "8", '৯' to "9"
    )

    private const val HASANTA = '্'

    /** Conjuncts with their own sound (checked before the generic rule). */
    private val SPECIAL_CONJUNCTS = mapOf(
        'ক' to mapOf('ষ' to "kkh"),
        'জ' to mapOf('ঞ' to "gg")
    )

    /** Bangla script -> phonetic Latin. */
    fun bnToEn(text: String): String {
        val text = nfc(text)
        val out = StringBuilder()
        var i = 0
        val n = text.length
        while (i < n) {
            val c = text[i]
            when {
                c in CONSONANT_TO_EN -> i = appendConsonant(text, i, out)
                c in VOWEL_LETTER_TO_EN -> {
                    out.append(VOWEL_LETTER_TO_EN.getValue(c))
                    i++
                }
                c in VOWEL_SIGN_TO_EN -> {
                    // A stray sign with no consonant in front (rare).
                    out.append(VOWEL_SIGN_TO_EN.getValue(c))
                    i++
                }
                c in SIGN_TO_EN -> {
                    out.append(SIGN_TO_EN.getValue(c))
                    i++
                }
                c in DIGIT_TO_EN -> {
                    out.append(DIGIT_TO_EN.getValue(c))
                    i++
                }
                c == '\u09BC' -> {
                    // A nukta that survived NFC: drop it silently.
                    i++
                }
                else -> {
                    out.append(c)
                    i++
                }
            }
        }
        return out.toString()
    }

    /**
     * Appends one consonant with its vowel context; returns the index of
     * the first character NOT consumed.
     */
    private fun appendConsonant(text: String, i: Int, out: StringBuilder): Int {
        val c = text[i]
        val next = text.getOrNull(i + 1)

        // Nukta: ড/ঢ/য + ় forms ড় ঢ় য়. NFC does NOT
        // compose these (Unicode composition exclusions), so real Bangla
        // text carries them decomposed — handle both spellings here.
        if (next == '\u09BC') {
            val sound = when (c) {
                '\u09A1' -> "r"      // ড + ় = ড়
                '\u09A2' -> "rh"     // ঢ + ় = ঢ়
                '\u09AF' -> "y"      // য + ় = য়
                else -> CONSONANT_TO_EN.getValue(c)
            }
            val afterNukta = text.getOrNull(i + 2)
            if (afterNukta != null && VOWEL_SIGN_TO_EN.containsKey(afterNukta)) {
                out.append(sound)
                out.append(VOWEL_SIGN_TO_EN.getValue(afterNukta))
                return i + 3
            }
            out.append(sound)
            return i + 2
        }
        // Conjunct: consonant + hasanta + (special|consonant).
        if (next == HASANTA) {
            val after = text.getOrNull(i + 2)
            val special = SPECIAL_CONJUNCTS[c]?.get(after)
            if (special != null) {
                out.append(special)
                return i + 3
            }
            out.append(CONSONANT_TO_EN.getValue(c))
            return i + 2
        }
        // Vowel sign: consonant + sign.
        if (next != null && VOWEL_SIGN_TO_EN.containsKey(next)) {
            out.append(CONSONANT_TO_EN.getValue(c))
            out.append(VOWEL_SIGN_TO_EN.getValue(next))
            return i + 2
        }
        // Word-final / boundary consonant: no inherent vowel (Banglish style).
        if (next == null || !isBanglaLetter(next)) {
            out.append(CONSONANT_TO_EN.getValue(c))
            return i + 1
        }
        // Inherent "o" (also before anusvara: রং -> "rong").
        out.append(CONSONANT_TO_EN.getValue(c))
        out.append('o')
        return i + 1
    }

    private fun isBanglaLetter(c: Char): Boolean =
        c in CONSONANT_TO_EN || c in VOWEL_LETTER_TO_EN ||
            c in VOWEL_SIGN_TO_EN || c in SIGN_TO_EN

    // ------------------------------------------------------------------ //
    // Latin (Banglish) -> Bangla
    // ------------------------------------------------------------------ //

    /** Ambiguous spellings the syllable rules cannot resolve. */
    private val WORDS_EN_TO_BN = mapOf(
        "ami" to "আমি", "amar" to "আমার", "tumi" to "তুমি", "tomar" to "তোমার",
        "tomake" to "তোমাকে", "bhalobashi" to "ভালোবাসি", "bhalo" to "ভালো",
        "valo" to "ভালো", "shonar" to "সোনার", "sonar" to "সোনার",
        "bangla" to "বাংলা", "banglay" to "বাংলায়", "bangladesh" to "বাংলাদেশ",
        "desh" to "দেশ", "bhasha" to "ভাষা", "bhasa" to "ভাষা", "kotha" to "কথা",
        "gan" to "গান", "gai" to "গাই", "khai" to "খাই", "kheye" to "খেয়ে",
        "dhonnobad" to "ধন্যবাদ", "shikkha" to "শিক্ষা", "chele" to "ছেলে",
        "meye" to "মেয়ে", "shudhu" to "শুধু", "ek" to "এক", "dui" to "দুই",
        "tin" to "তিন", "nam" to "নাম", "bhai" to "ভাই", "bon" to "বোন",
        "choto" to "ছোট", "boro" to "বড়", "jal" to "জল", "ache" to "আছে",
        "nai" to "নাই", "kori" to "করি", "koro" to "করো", "kore" to "করে",
        "janina" to "জানিনা", "janbo" to "জানবো", "ashbo" to "আসবো",
        "jabo" to "যাবো", "khabo" to "খাবো", "dekhbo" to "দেখবো"
    )

    /** Latin digraphs -> single Bangla consonant. Longest match first. */
    private val DIGRAPHS = mapOf(
        "chh" to 'ছ', "ch" to 'চ', "kh" to 'খ', "gh" to 'ঘ', "ph" to 'ফ',
        "bh" to 'ভ', "dh" to 'ধ', "th" to 'থ', "jh" to 'ঝ', "sh" to 'স',
        "ng" to 'ং', "ny" to 'ঞ'
    )

    private val SINGLE_TO_BN = mapOf(
        'k' to 'ক', 'g' to 'গ', 'c' to 'ক', 'j' to 'জ', 't' to 'ত',
        'd' to 'দ', 'n' to 'ন', 'p' to 'প', 'f' to 'ফ', 'b' to 'ব',
        'v' to 'ভ', 'm' to 'ম', 'y' to '\u09DF', 'r' to 'র', 'l' to 'ল',
        'h' to 'হ', 'w' to 'ও', 'x' to 'ক', 'z' to 'জ', 's' to 'স',
        'q' to 'ক'
    )

    /** Vowels after a consonant (vowel signs). */
    private val POST_CONSONANT_VOWELS = mapOf(
        "ai" to "াই", "au" to "াউ", "aa" to "া", "ee" to "ী", "ii" to "ী",
        "oo" to "ূ", "uu" to "ূ", "oi" to "ৈ", "ou" to "ৌ", "ei" to "েই",
        "eu" to "েউ", "ia" to "িয়া", "io" to "িও",
        "a" to "া", "i" to "ি", "u" to "ু", "e" to "ে", "o" to "ো"
    )

    /** Vowels at the start of a word (independent vowel letters). */
    private val INITIAL_VOWELS = mapOf(
        "aa" to "আ", "ai" to "আই", "au" to "আউ", "ee" to "ঈ", "ii" to "ঈ",
        "oo" to "ঊ", "uu" to "ঊ", "oi" to "ঐ", "ou" to "ঔ", "ei" to "এই",
        "a" to "আ", "i" to "ই", "u" to "উ", "e" to "এ", "o" to "ও"
    )

    /** Banglish -> Bangla script, word by word (unknown words use rules). */
    fun enToBn(text: String): String {
        if (text.isBlank()) return text
        val text = nfc(text)
        return text.split(Regex("\\s+")).joinToString(" ") { word -> enWordToBn(word) }
    }

    private fun enWordToBn(rawWord: String): String {
        if (rawWord.isEmpty()) return rawWord
        // Already Bangla (or not Latin at all): pass through untouched.
        if (rawWord.any { it in '\u0980'..'\u09FF' }) return rawWord
        if (rawWord.none { it in 'a'..'z' || it in 'A'..'Z' }) return rawWord

        val word = rawWord.lowercase()
        WORDS_EN_TO_BN[word]?.let { return it }

        val out = StringBuilder()
        var i = 0
        val n = word.length
        var atWordStart = true

        while (i < n) {
            val c = word[i]
            if (!c.isLetter()) {
                out.append(c)
                i++
                continue
            }
            val rest = word.substring(i)

            // A leading vowel becomes an independent vowel letter.
            if (atWordStart) {
                val initial = matchLongestString(rest, INITIAL_VOWELS)
                if (initial != null) {
                    out.append(INITIAL_VOWELS.getValue(initial))
                    i += initial.length
                    atWordStart = false
                    continue
                }
            }
            atWordStart = false

            // Consonant cluster: digraphs first, then singles. Doubled
            // letters become conjuncts (kk -> ক্ক) via appendCluster.
            val cluster = StringBuilder()
            var j = i
            while (j < n && word[j].isLetter() && !isVowelStart(word, j)) {
                val digraph = matchLongestChar(word.substring(j), DIGRAPHS)
                if (digraph != null) {
                    cluster.append(DIGRAPHS.getValue(digraph))
                    j += digraph.length
                } else if (word[j] in SINGLE_TO_BN) {
                    cluster.append(SINGLE_TO_BN.getValue(word[j]))
                    j++
                } else {
                    break
                }
            }

            if (cluster.isEmpty()) {
                // Vowel without a consonant in front (mid-word).
                val vowel = matchLongestString(rest, POST_CONSONANT_VOWELS)
                if (vowel != null) {
                    out.append(POST_CONSONANT_VOWELS.getValue(vowel))
                    i += vowel.length
                } else {
                    out.append(c)
                    i++
                }
                continue
            }
            i = j

            // Vowel after the cluster becomes a vowel sign.
            val postVowel = if (i < n) matchLongestString(word.substring(i), POST_CONSONANT_VOWELS) else null
            appendCluster(out, cluster)
            if (postVowel != null) {
                out.append(POST_CONSONANT_VOWELS.getValue(postVowel))
                i += postVowel.length
            }
            // Word-final cluster: bare consonants (kal -> কাল, kotha -> কথা).
        }
        return out.toString()
    }

    /**
     * Joins cluster letters: true consonants in a row become a conjunct
     * with hasanta (ক ক -> ক্ক, স ত র -> স্ত্র); ং never takes a hasanta,
     * so ং + ল stays "ংল" (বাংলা).
     */
    private fun appendCluster(out: StringBuilder, cluster: StringBuilder) {
        for (idx in cluster.indices) {
            val ch = cluster[idx]
            out.append(ch)
            if (ch != 'ং' && idx < cluster.length - 1 && cluster[idx + 1] != 'ং') {
                out.append(HASANTA)
            }
        }
    }

    /** True when a vowel sequence starts at [j] (so a cluster ends there). */
    private fun isVowelStart(word: String, j: Int): Boolean {
        val rest = word.substring(j)
        return matchLongestString(rest, POST_CONSONANT_VOWELS) != null
    }

    private fun matchLongestString(s: String, table: Map<String, String>): String? =
        table.keys.filter { s.startsWith(it) }.maxByOrNull { it.length }

    private fun matchLongestChar(s: String, table: Map<String, Char>): String? =
        table.keys.filter { s.startsWith(it) }.maxByOrNull { it.length }
}
