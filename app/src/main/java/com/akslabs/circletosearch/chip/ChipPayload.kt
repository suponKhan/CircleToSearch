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

package com.akslabs.circletosearch.chip

import com.akslabs.circletosearch.chip.text.EntityMatch
import com.akslabs.circletosearch.ui.components.TextNode
import com.akslabs.circletosearch.utils.QrResultWithBounds

/**
 * Typed result of a chip run (Chip System v2 execution contract).
 *
 * Pipelines thread a [ChipPayload] from one chip to the next: OCR produces
 * [Text] (with the raw OCR nodes attached), the dictionary chip consumes that
 * and produces [Definition], the entity grabber produces [Entities] from any
 * text, and the read-aloud chip consumes any [Text]-bearing payload. Downstream
 * chips use [textOrNull] as the generic text accessor.
 */
sealed interface ChipPayload {

    /** No payload yet (start of a pipeline, or a chip that produced nothing). */
    data object None : ChipPayload

    /**
     * Cleaned, plain text. [segments] carry character offsets into [text]
     * (used e.g. for karaoke sentence highlighting), [nodes] optionally keep
     * the full-fidelity OCR structure with screen bounds.
     */
    data class Text(
        val text: String,
        val origin: Origin = Origin.OCR,
        val segments: List<Segment> = emptyList(),
        val nodes: List<TextNode> = emptyList()
    ) : ChipPayload {

        /** Where the text came from; useful for provenance display. */
        enum class Origin { OCR, SELECTION, CLIPBOARD, PIPELINE, MANUAL }

        /** A contiguous slice of [text]; offsets are absolute character indices. */
        data class Segment(val text: String, val charStart: Int, val charEnd: Int)
    }

    /** Raw OCR output: ordered text nodes (lines) with per-word bounds. */
    data class Ocr(val nodes: List<TextNode>) : ChipPayload {
        fun plainText(): String = nodes.joinToString("\n") { it.fullText }
    }

    /** Dictionary result for a single term. */
    data class Definition(
        val term: String,
        val phonetic: String? = null,
        val meanings: List<String> = emptyList(),
        val providerLabel: String? = null
    ) : ChipPayload

    /**
     * Structured entities found in text (wave 2, `text.entities`): phones,
     * emails, URLs, tracking numbers, IBANs, dates — each with absolute
     * character offsets into [sourceText] so hosts can highlight them on
     * screen or offer tap actions (dial, mail, open).
     */
    data class Entities(
        val items: List<EntityMatch>,
        val sourceText: String = ""
    ) : ChipPayload {

        /** Pipeline-friendly one-line-per-entity view (not localised). */
        fun plainText(): String =
            items.joinToString("\n") { "${it.kind.name.lowercase()}: ${it.value}" }
    }

    /** QR / barcode results with their bounds in the scanned bitmap. */
    data class Codes(val results: List<QrResultWithBounds>) : ChipPayload
}

/**
 * Generic text view of any payload, used by pipeline steps and by the
 * read-aloud / copy chips to consume whatever the previous chip produced.
 */
val ChipPayload.textOrNull: String?
    get() = when (this) {
        is ChipPayload.Text -> text
        is ChipPayload.Ocr -> plainText()
        is ChipPayload.Definition -> term
        is ChipPayload.Codes -> results.firstOrNull()?.rawText
        is ChipPayload.Entities -> plainText()
        ChipPayload.None -> null
    }
