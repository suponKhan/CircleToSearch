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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtractiveSummarizerTest {

    private val phone = listOf(
        "The new phone has an excellent battery.",
        "The camera takes sharp photos in daylight.",
        "Battery life lasts two days of heavy use.",
        "The screen is bright but reflective.",
        "Photos at night look noisy and soft.",
        "The price is fair for what you get."
    )

    @Test
    fun `summary keeps at most the requested sentences, verbatim, in order`() {
        val text = phone.joinToString(" ")
        val summary = ExtractiveSummarizer.summarize(text, maxSentences = 3)

        assertTrue(summary.sentences.isNotEmpty())
        assertTrue(summary.sentences.size <= 3)
        // Verbatim extractive: every picked sentence exists in the source.
        for (sentence in summary.sentences) {
            assertTrue(phone.contains(sentence))
        }
        // Original reading order, ascending character offsets.
        val positions = summary.sentences.map { phone.indexOf(it) }
        assertEquals(positions.sorted(), positions)
        for (i in summary.sentences.indices) {
            assertEquals(summary.sentences[i], text.substring(summary.charStarts[i], summary.charEnds[i]))
        }
    }

    @Test
    fun `the battery cluster outranks unrelated sentences`() {
        val text = phone.joinToString(" ")
        val summary = ExtractiveSummarizer.summarize(text, maxSentences = 3)
        val joined = summary.sentences.joinToString(" ").lowercase()
        assertTrue(joined.contains("battery"))
    }

    @Test
    fun `maxSentences is honoured`() {
        val text = phone.joinToString(" ")
        val summary = ExtractiveSummarizer.summarize(text, maxSentences = 2)
        assertEquals(2, summary.sentences.size)
    }

    @Test
    fun `ratio mode picks a proportional number of sentences`() {
        val text = phone.joinToString(" ")
        val summary = ExtractiveSummarizer.summarize(text, maxSentences = 5, ratio = 0.5f)
        assertEquals(3, summary.sentences.size)
    }

    @Test
    fun `single sentence text comes back unchanged`() {
        val text = "Only one sentence here."
        val summary = ExtractiveSummarizer.summarize(text)
        assertEquals(listOf("Only one sentence here."), summary.sentences)
        assertEquals(0, summary.charStarts[0])
        assertEquals(text.length, summary.charEnds[0])
    }

    @Test
    fun `blank text produces an empty summary`() {
        assertEquals(0, ExtractiveSummarizer.summarize("   ").sentences.size)
    }

    @Test
    fun `bangla sentences are ranked too`() {
        val text = "ঢাকা বাংলাদেশের রাজধানী। ঢাকা শহর খুব বড়। বৃষ্টি হচ্ছে এখন।"
        val summary = ExtractiveSummarizer.summarize(text, maxSentences = 2)
        assertTrue(summary.sentences.isNotEmpty())
        val sentences = listOf("ঢাকা বাংলাদেশের রাজধানী।", "ঢাকা শহর খুব বড়।", "বৃষ্টি হচ্ছে এখন।")
        for (s in summary.sentences) {
            assertTrue(sentences.contains(s))
        }
    }
}
