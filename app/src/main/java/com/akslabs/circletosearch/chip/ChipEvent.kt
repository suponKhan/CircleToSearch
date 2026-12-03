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

import androidx.annotation.StringRes

/** Machine-readable failure reasons, mapped to user-facing strings by chips. */
enum class ChipErrorCode {
    /** No usable text existed for the operation. */
    NO_TEXT,

    /** OCR ran but produced nothing. */
    OCR_EMPTY,

    /** The source bitmap was missing. */
    NO_IMAGE,

    /** No TextToSpeech engine is installed / initialised. */
    TTS_UNAVAILABLE,

    /** The TTS engine failed mid-utterance. */
    TTS_SPEAK_FAILED,

    /** No dictionary provider is registered (M2 StarDict not wired yet). */
    NO_DICTIONARY,

    /** The dictionary provider has no entry for the requested word. */
    WORD_NOT_FOUND,

    /** No QR / barcode was detected. */
    NO_CODES,

    /** A pipeline referenced an unknown chip id. */
    PIPELINE_STEP_MISSING,

    /** Text was scanned but contained no entities (wave 2, `text.entities`). */
    NO_ENTITIES,

    /** Text was scanned but contained no convertible quantities (wave 2, `text.convert`). */
    NO_CONVERSIONS,

    /** The text has no sentences to summarize (wave 2, `text.summarize`). */
    NOTHING_TO_SUMMARIZE,

    /** Anything else. */
    UNKNOWN
}

/**
 * Structured failure of a chip run. [userMessageRes] is optional but chips
 * should set it so any host can surface a localised message without knowing
 * chip internals.
 */
data class ChipError(
    val code: ChipErrorCode,
    @StringRes val userMessageRes: Int? = null,
    val detail: String? = null,
    val cause: Throwable? = null
)

/**
 * Event stream of a [Chip.run] execution (Chip System v2 execution contract).
 *
 * Ordering: zero or more [Progress] / [Status] / [SpeakRange] events, then
 * exactly one terminal event — [Completed] on success, [Failed] on failure —
 * after which the flow closes. Chips must close their flow right after the
 * terminal event so [ChipPipeline] can chain deterministically.
 */
sealed interface ChipEvent {

    /** Long-running work update; [fraction] in 0f..1f when meaningful. */
    data class Progress(val fraction: Float, @StringRes val messageRes: Int? = null) : ChipEvent

    /** Human-visible state change (e.g. "Reading…", "Paused"). */
    data class Status(@StringRes val messageRes: Int) : ChipEvent

    /**
     * Karaoke highlight: the given sentence (absolute character range within
     * the source text) is currently being spoken. Consumers can use this to
     * highlight the range on screen or in the read-aloud bar.
     */
    data class SpeakRange(
        val sentenceIndex: Int,
        val charStart: Int,
        val charEnd: Int,
        val text: String
    ) : ChipEvent

    /** Terminal success. [payload] is the chip's output for pipelines. */
    data class Completed(val payload: ChipPayload) : ChipEvent

    /** Terminal failure. */
    data class Failed(val error: ChipError) : ChipEvent
}
