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

package com.akslabs.circletosearch.chip.tts

/**
 * One speakable unit with absolute character offsets into the source text,
 * used by the Read Aloud chip for karaoke highlighting
 * ([com.akslabs.circletosearch.chip.ChipEvent.SpeakRange]).
 */
data class Sentence(
    val text: String,
    val charStart: Int,
    val charEnd: Int
)

/**
 * Splits text into speakable sentences for the Read Aloud chip.
 *
 * Rules:
 *  - Sentence enders are `. ! ? … । 。 ！ ？` (the Bangla dari `।` included,
 *    added with the wave-2 text intelligence chips so Bangla sentences
 *    split for TTS and summarization alike), optionally followed by
 *    closing quotes/brackets, and only count when followed by whitespace
 *    or the end of the text (so "3.14", "v1.2" survive).
 *  - Sentences longer than 280 characters are soft-wrapped at the last
 *    punctuation or space inside the window so TTS engines get small,
 *    responsive utterances.
 *  - Offsets always point into the ORIGINAL text, not the trimmed pieces.
 */
object TextSplitter {

    private const val MAX_LEN = 280
    private val ENDERS = charArrayOf('.', '!', '?', '\u2026', '\u0964', '\u3002', '\uFF01', '\uFF1F')
    private val CLOSERS = charArrayOf('"', '\u201D', '\u2019', ')', ']', '\u00BB', '\u300D')

    fun split(text: String): List<Sentence> {
        val out = mutableListOf<Sentence>()
        val n = text.length
        var start = 0
        var i = 0

        while (i < n) {
            val c = text[i]
            if (ENDERS.contains(c)) {
                var end = i + 1
                while (end < n && CLOSERS.contains(text[end])) end++
                val boundary = end >= n || text[end].isWhitespace()
                if (boundary) {
                    push(text, start, end, out)
                    while (end < n && text[end].isWhitespace()) end++
                    start = end
                    i = start
                    continue
                }
                i = end
                continue
            }
            i++
        }
        if (start < n) push(text, start, n, out)

        return out.filter { it.text.isNotBlank() }
    }

    private fun push(text: String, from: Int, to: Int, out: MutableList<Sentence>) {
        var segStart = from
        while (segStart < to) {
            var segEnd = minOf(to, segStart + MAX_LEN)
            if (segEnd < to) {
                val window = text.substring(segStart, segEnd)
                val breakAt = maxOf(
                    window.lastIndexOf(", "),
                    window.lastIndexOf("; "),
                    window.lastIndexOf('\uFF1A'),
                    window.lastIndexOf('\u060C'),
                    window.lastIndexOf(' ')
                )
                if (breakAt > MAX_LEN / 2) segEnd = segStart + breakAt + 1
            }
            val raw = text.substring(segStart, segEnd)
            val trimmed = raw.trim()
            if (trimmed.isNotEmpty()) {
                val lead = raw.length - raw.trimStart().length
                out.add(
                    Sentence(
                        text = trimmed,
                        charStart = segStart + lead,
                        charEnd = segStart + lead + trimmed.length
                    )
                )
            }
            segStart = segEnd
            while (segStart < to && text[segStart].isWhitespace()) segStart++
        }
    }
}
