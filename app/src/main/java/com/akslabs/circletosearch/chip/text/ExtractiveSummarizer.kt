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

import com.akslabs.circletosearch.chip.tts.TextSplitter
import kotlin.math.ln
import kotlin.math.sqrt

/**
 * Extractive summary result: the picked sentences verbatim, plus their
 * character offsets in the source text (for highlight-on-screen reuse).
 */
data class Summary(
    val sentences: List<String>,
    val charStarts: List<Int>,
    val charEnds: List<Int>
) {
    companion object {
        val EMPTY = Summary(emptyList(), emptyList(), emptyList())
    }
}

/**
 * Offline extractive summarizer for the `text.summarize` chip (M9).
 *
 * TextRank over the sentences produced by
 * [TextSplitter] (so karaoke offsets and summary offsets always agree):
 *
 *  1. tokenize sentences into content words (stopwords for English and
 *     Bangla removed),
 *  2. build a sentence-similarity graph — TF-IDF-weighted word overlap,
 *  3. run power iteration (damping 0.85, 30 rounds) for PageRank scores,
 *  4. pick the top-k sentences, output them in ORIGINAL reading order
 *     (an extractive summary must never reorder the text).
 *
 * Deterministic, no model, no network — an honest OFFLINE tier chip. The
 * "deep summary" tier-3 route (Ask AI) stays a separate future chip.
 *
 * Pure JVM (no Android imports) so the unit tests cover it.
 */
object ExtractiveSummarizer {

    private const val DAMPING = 0.85
    private const val ITERATIONS = 30

    // \p{M} matters for Bangla: vowel signs (া ি ী …) are combining marks,
    // so without them "রাজধানী" would shatter into letter fragments.
    private val WORD = Regex("[\\p{L}\\p{M}\\p{N}]{2,}")

    /** English + Bangla stopwords (the usual function words). */
    private val STOPWORDS = setOf(
        // English
        "the", "a", "an", "and", "or", "but", "if", "then", "than", "so",
        "of", "to", "in", "on", "at", "by", "for", "with", "from", "as",
        "is", "are", "was", "were", "be", "been", "being", "am",
        "it", "its", "this", "that", "these", "those", "there", "here",
        "he", "she", "they", "them", "his", "her", "their", "we", "you",
        "i", "me", "my", "our", "your", "us",
        "not", "no", "do", "does", "did", "have", "has", "had", "will",
        "would", "can", "could", "should", "shall", "may", "might",
        "what", "which", "who", "whom", "when", "where", "why", "how",
        "all", "any", "both", "each", "few", "more", "most", "other",
        "some", "such", "only", "own", "same", "too", "very", "just",
        "also", "into", "over", "under", "about", "after", "before",
        "between", "out", "off", "up", "down", "again", "once",
        // Bangla
        "এবং", "কিন্তু", "তাই", "তখন", "যখন", "যে", "যা", "এই", "ওই", "সেই",
        "একটি", "একটা", "কোনো", "কোথাও", "কিছু", "অনেক", "আরও", "তবে",
        "হয়", "ছিল", "আছে", "করে", "করা", "করবে", "হবে", "হওয়া",
        "তার", "তাদের", "আমার", "আমাদের", "তোমার", "তোমাদের", "নিজের",
        "জন্য", "সঙ্গে", "সাথে", "দ্বারা", "মধ্যে", "উপরে", "নিচে",
        "আগে", "পরে", "ভিতরে", "বাইরে", "দিকে", "কাছে", "প্রতি"
    )

    /**
     * Summarizes [text]. [maxSentences] caps the result (default 3);
     * [ratio] (0.05..0.5) instead picks ceil(ratio * n) sentences when set.
     * Returns [Summary.EMPTY] when there is nothing to summarize.
     */
    fun summarize(text: String, maxSentences: Int = 3, ratio: Float? = null): Summary {
        val sentences = TextSplitter.split(text)
        if (sentences.isEmpty()) return Summary.EMPTY
        if (sentences.size == 1) return summaryOf(listOf(0), sentences)

        val k = when {
            ratio != null -> (sentences.size * ratio).toInt().coerceAtLeast(1)
            else -> maxSentences.coerceAtLeast(1)
        }
        val limit = minOf(k, sentences.size)

        val tokens = sentences.map { tokenize(it.text) }
        val idf = idfOf(tokens)
        val scores = textRank(tokens, idf)

        // Top-limit sentences by score, ties broken by original position,
        // then re-sorted into reading order for the output.
        val picked = scores.indices
            .sortedWith(compareByDescending<Int> { scores[it] }.thenBy { it })
            .take(limit)
            .sorted()
        return summaryOf(picked, sentences)
    }

    private fun summaryOf(indices: List<Int>, sentences: List<com.akslabs.circletosearch.chip.tts.Sentence>): Summary =
        Summary(
            sentences = indices.map { sentences[it].text },
            charStarts = indices.map { sentences[it].charStart },
            charEnds = indices.map { sentences[it].charEnd }
        )

    private fun tokenize(sentence: String): List<String> =
        WORD.findAll(sentence)
            .map { it.value.lowercase() }
            .filter { it !in STOPWORDS }
            .toList()

    /** idf(t) = ln(1 + N / df(t)); words appearing everywhere weigh less. */
    private fun idfOf(tokens: List<List<String>>): Map<String, Double> {
        val df = HashMap<String, Int>()
        for (sentence in tokens) {
            for (word in sentence.toSet()) df[word] = (df[word] ?: 0) + 1
        }
        val n = tokens.size.toDouble()
        return df.mapValues { ln(1.0 + n / it.value) }
    }

    /** TF-IDF-weighted cosine-ish overlap between two token lists. */
    private fun similarity(a: List<String>, b: List<String>, idf: Map<String, Double>): Double {
        if (a.isEmpty() || b.isEmpty()) return 0.0
        val weightsA = a.groupingBy { it }.eachCount()
            .mapValues { (word, count) -> count * (idf[word] ?: 0.0) }
        val weightsB = b.groupingBy { it }.eachCount()
            .mapValues { (word, count) -> count * (idf[word] ?: 0.0) }
        var dot = 0.0
        for ((word, weight) in weightsA) {
            val other = weightsB[word] ?: continue
            dot += weight * other
        }
        if (dot <= 0.0) return 0.0
        val normA = sqrt(weightsA.values.sumOf { it * it })
        val normB = sqrt(weightsB.values.sumOf { it * it })
        if (normA <= 0.0 || normB <= 0.0) return 0.0
        return dot / (normA * normB)
    }

    /** Power iteration of the PageRank equation on the similarity graph. */
    private fun textRank(tokens: List<List<String>>, idf: Map<String, Double>): DoubleArray {
        val n = tokens.size
        val weights = Array(n) { i ->
            DoubleArray(n) { j ->
                if (i == j) 0.0 else similarity(tokens[i], tokens[j], idf)
            }
        }
        // Out-degree weight of each node (for score redistribution).
        val outWeight = DoubleArray(n)
        for (i in 0 until n) outWeight[i] = weights[i].sum().let { if (it > 0.0) it else 1.0 }

        var scores = DoubleArray(n) { 1.0 }
        repeat(ITERATIONS) {
            val next = DoubleArray(n)
            for (i in 0 until n) {
                var sum = 0.0
                for (j in 0 until n) {
                    val w = weights[j][i]
                    if (w > 0.0) sum += w / outWeight[j] * scores[j]
                }
                next[i] = (1.0 - DAMPING) + DAMPING * sum
            }
            scores = next
        }
        return scores
    }
}
