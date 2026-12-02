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

/**
 * One detected actionable item in a text (wave 2, `text.entities` chip).
 *
 * [charStart]/[charEnd] are absolute character offsets into the source
 * text, so hosts can highlight the entity on screen and pipelines can
 * slice it back out of the payload.
 */
data class EntityMatch(
    val kind: EntityKind,
    val value: String,
    val charStart: Int,
    val charEnd: Int
)

/** The entity families the extractor knows (all fully offline regex + math). */
enum class EntityKind { PHONE, EMAIL, URL, TRACKING, IBAN, DATE }

/**
 * Offline entity extraction for the `text.entities` chip (M9).
 *
 * Detects phone numbers, emails, URLs, carrier tracking numbers, IBANs
 * (with a mod-97 checksum so typo'd IBANs are not offered as "valid") and
 * common date formats. Detection order resolves ambiguity the way a human
 * would: a 12-digit tracking number is not a phone, an IBAN block is not a
 * phone prefix, and overlapping matches keep the higher-priority kind.
 *
 * Pure JVM (no Android imports) so the unit tests cover it.
 */
object EntityExtractor {

    // Emails are unambiguous; claim them first.
    private val EMAIL = Regex("""[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\.[A-Za-z0-9-]+)+""")

    // URLs: scheme form and bare www form. Trailing punctuation is trimmed
    // after the match so "see https://example.com." does not swallow the dot.
    private val URL = Regex("""(?i)\b(?:https?://|www\.)[^\s<>"')\]]+""")

    // IBAN: country code + check digits + up to 30 alphanumerics, optionally
    // spaced. Validated with the ISO 13616 mod-97 checksum afterwards.
    private val IBAN = Regex("""\b[A-Z]{2}\d{2}(?: ?[A-Z0-9]{2,4}){2,8}\b""")

    // Tracking: UPS 1Z + 16 alphanumerics, FedEx Express 12 digits,
    // USPS 20-22 digits. Pure 10-digit DHL numbers collide with phones and
    // are intentionally not claimed.
    private val TRACKING = Regex("""\b(?:1Z[0-9A-Z]{16}|\d{12}|\d{20,22})\b""")

    // Phones: an optional country prefix, then digits with separators,
    // 10-15 digits total. Must not touch letters (avoids eating IBAN tails).
    private val PHONE = Regex("""(?<![0-9A-Za-z])\+?[0-9][0-9 \-().]{7,}[0-9](?![0-9A-Za-z])""")

    // Dates: ISO (2026-11-29), numeric d/m/yyyy, "29 Nov 2026", "Nov 29, 2026".
    private val MONTHS =
        "jan(?:uary)?|feb(?:ruary)?|mar(?:ch)?|apr(?:il)?|may|jun(?:e)?|jul(?:y)?|aug(?:ust)?|sep(?:t(?:ember)?)?|oct(?:ober)?|nov(?:ember)?|dec(?:ember)?"
    private val DATE_ISO =
        Regex("""\b(?:19|20)\d{2}[-/.](?:0?[1-9]|1[0-2])[-/.](?:0?[1-9]|[12]\d|3[01])\b""")
    private val DATE_NUMERIC =
        Regex("""\b(?:0?[1-9]|[12]\d|3[01])[-/](?:0?[1-9]|1[0-2])[-/](?:19|20)\d{2}\b""")
    private val DATE_TEXT_1 =
        Regex("""(?i)\b(0?[1-9]|[12]\d|3[01])(?:st|nd|rd|th)?[ ]+($MONTHS)[ ,]+((?:19|20)\d{2})\b""")
    private val DATE_TEXT_2 =
        Regex("""(?i)\b($MONTHS)[ ,]+(0?[1-9]|[12]\d|3[01])(?:st|nd|rd|th)?[ ,]+((?:19|20)\d{2})\b""")

    /** Extracts every entity found in [text], in source order. */
    fun extract(text: String): List<EntityMatch> {
        if (text.isBlank()) return emptyList()
        val claimed = ArrayList<IntRange>()
        val out = ArrayList<EntityMatch>()

        fun claim(regex: Regex, kind: EntityKind, validate: (String) -> Boolean = { true }) {
            for (m in regex.findAll(text)) {
                val start = m.range.first
                var end = m.range.last + 1
                // URLs: trim trailing punctuation so a sentence dot is not
                // treated as part of the link.
                if (kind == EntityKind.URL) {
                    val trimmed = m.value.trimEnd(',', '.', ';', '!', '?')
                    end = start + trimmed.length
                }
                if (end <= start) continue
                val span = start until end
                if (claimed.any { it.intersects(span) }) continue
                val value = text.substring(start, end)
                if (!validate(value)) continue
                claimed.add(span)
                out.add(EntityMatch(kind, value, start, end))
            }
        }

        // Priority order: an email/URL is never a phone; an IBAN block wins
        // over digit runs; tracking numbers win over phones (12+ solid digits);
        // dates last so "12/06/2025" is a date, not phone fodder.
        claim(EMAIL, EntityKind.EMAIL)
        claim(URL, EntityKind.URL) { it.isNotBlank() }
        claim(IBAN, EntityKind.IBAN, ::isValidIban)
        claim(TRACKING, EntityKind.TRACKING)
        claim(PHONE, EntityKind.PHONE, ::isPlausiblePhone)
        claim(DATE_ISO, EntityKind.DATE)
        claim(DATE_NUMERIC, EntityKind.DATE)
        claim(DATE_TEXT_1, EntityKind.DATE)
        claim(DATE_TEXT_2, EntityKind.DATE)

        return out.sortedBy { it.charStart }
    }

    /** True when the IBAN's mod-97 checksum is valid (ISO 13616). */
    internal fun isValidIban(raw: String): Boolean {
        val compact = raw.replace(" ", "")
        if (compact.length < 15 || compact.length > 34) return false
        if (!compact.all { it.isLetterOrDigit() }) return false
        if (!compact[0].isLetter() || !compact[1].isLetter()) return false
        if (!compact[2].isDigit() || !compact[3].isDigit()) return false
        val rearranged = compact.substring(4) + compact.substring(0, 4)
        var remainder = 0
        for (c in rearranged) {
            val value = when {
                c.isDigit() -> c - '0'
                c in 'A'..'Z' -> c - 'A' + 10
                else -> return false
            }
            // A letter contributes its two-digit decimal value (10-35).
            remainder = (remainder * (if (value >= 10) 100 else 10) + value) % 97
        }
        return remainder == 1
    }

    /** 10-15 digits with at least three distinct digits (kills "0000000000"). */
    internal fun isPlausiblePhone(raw: String): Boolean {
        val digits = raw.filter { it.isDigit() }
        if (digits.length !in 10..15) return false
        if (raw.any { it.isLetter() }) return false
        return digits.toSet().size >= 3
    }

    private fun IntRange.intersects(other: IntRange): Boolean =
        first <= other.last && other.first <= last
}
