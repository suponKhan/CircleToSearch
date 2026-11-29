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
 * Unicode hygiene for text leaving the app (M6 "Unicode copy audit").
 *
 * OCR output and screen text routinely contain characters that look fine on
 * screen but misbehave elsewhere: zero-width joiners glued into words, RTL
 * overrides that scramble editors, ligatures that break search, curly quotes
 * and dashes that confuse terminal tools, NBSPs that collapse weirdly in web
 * forms. [sanitize] normalises all of these while keeping the visible text
 * meaning identical.
 */
object TextSanitizer {

    /** Zero-width and directional control characters removed outright. */
    private val INVISIBLES = setOf(
        '\u200B', // ZERO WIDTH SPACE
        '\u200C', // ZERO WIDTH NON-JOINER
        '\u200D', // ZERO WIDTH JOINER
        '\u200E', // LEFT-TO-RIGHT MARK
        '\u200F', // RIGHT-TO-LEFT MARK
        '\u2060', // WORD JOINER
        '\u2066', // LEFT-TO-RIGHT ISOLATE
        '\u2067', // RIGHT-TO-LEFT ISOLATE
        '\u2068', // FIRST STRONG ISOLATE
        '\u2069', // POP DIRECTIONAL ISOLATE
        '\u202A', // LRE
        '\u202B', // RLE
        '\u202C', // PDF
        '\u202D', // LRO
        '\u202E', // RLO
        '\u00AD', // SOFT HYPHEN
        '\uFEFF'  // BOM / ZERO WIDTH NO-BREAK SPACE
    )

    private val TRAILING_SPACES = Regex("[ \\t]+(\\r?\\n)")
    private val MANY_BLANK_LINES = Regex("\\n{3,}")

    /**
     * Applies the full audit pipeline: NFC normalisation, invisible
     * stripping, ligature unfolding, quote and dash folding, NBSP conversion
     * and whitespace tidy-up.
     */
    fun sanitize(raw: String): String {
        // 1. Canonical composition so combining marks compare equal everywhere.
        var s = Normalizer.normalize(raw, Normalizer.Form.NFC)

        // 2. Strip invisible / directional controls.
        s = s.filterNot { it in INVISIBLES }

        // 3. Unfold typographic ligatures (breaks search and copy-paste tools).
        s = s
            .replace("\uFB00", "ff")
            .replace("\uFB01", "fi")
            .replace("\uFB02", "fl")
            .replace("\uFB03", "ffi")
            .replace("\uFB04", "ffl")
            .replace("\uFB05", "st")
            .replace("\uFB06", "st")

        // 4. Fold curly quotes and dashes to their plain equivalents.
        s = s
            .replace('\u2018', '\'')
            .replace('\u2019', '\'')
            .replace('\u201A', '\'')
            .replace('\u201B', '\'')
            .replace('\u201C', '"')
            .replace('\u201D', '"')
            .replace('\u201E', '"')
            .replace('\u201F', '"')
            .replace('\u2032', '\'')
            .replace('\u2033', '"')
            .replace('\u2013', '-')
            .replace('\u2014', '-')
            .replace('\u2212', '-')
            .replace("\u2026", "...")

        // 5. Whitespace hygiene: NBSP and friends to plain spaces.
        s = s
            .replace('\u00A0', ' ')
            .replace('\u2007', ' ')
            .replace('\u202F', ' ')
            .replace('\u3000', ' ')

        // 6. Tidy: no trailing spaces before newlines, max one blank line.
        s = TRAILING_SPACES.replace(s) { m -> m.groupValues[1] }
        s = MANY_BLANK_LINES.replace(s, "\n\n")

        return s.trim()
    }
}
