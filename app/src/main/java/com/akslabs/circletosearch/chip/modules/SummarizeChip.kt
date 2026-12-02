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

package com.akslabs.circletosearch.chip.modules

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Summarize
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.Chip
import com.akslabs.circletosearch.chip.ChipContext
import com.akslabs.circletosearch.chip.ChipError
import com.akslabs.circletosearch.chip.ChipErrorCode
import com.akslabs.circletosearch.chip.ChipEvent
import com.akslabs.circletosearch.chip.ChipPayload
import com.akslabs.circletosearch.chip.ChipTier
import com.akslabs.circletosearch.chip.text.ExtractiveSummarizer
import com.akslabs.circletosearch.chip.textOrNull
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import com.akslabs.circletosearch.ocr.TesseractEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Summarize (`text.summarize`) — wave 2 (M9).
 *
 * Offline extractive summarization: TextRank over the same
 * [com.akslabs.circletosearch.chip.tts.TextSplitter] sentences the Read
 * Aloud chip uses, TF-IDF-weighted overlap, power iteration — then the
 * top sentences are re-emitted in ORIGINAL reading order with their
 * character offsets attached (reusable for on-screen highlighting).
 *
 * Params: `summarize.sentences` (Int, default 3) or `summarize.ratio`
 * (Float 0.05..0.5) for a proportional length. The "deep summary" route
 * (Ask AI, tier 3) stays a separate future chip — this one is honest
 * OFFLINE: deterministic math, no model, no network.
 */
class SummarizeChip : Chip {

    override val id: String = "text.summarize"

    override val labelRes: Int = R.string.action_summarize_label

    override val descriptionRes: Int = R.string.action_summarize_desc

    override val icon = Icons.Default.Summarize

    override val group: ActionGroup = ActionGroup.TEXT_ACTIONS

    override val tier: ChipTier = ChipTier.OFFLINE

    override val capabilities: Set<Capability> =
        setOf(Capability.SCREENSHOT, Capability.OCR_WORD_BOUNDS)

    override fun run(ctx: ChipContext): Flow<ChipEvent> = flow {
        val fromPipeline = ctx.payload.textOrNull
        val raw: String = if (!fromPipeline.isNullOrBlank()) {
            fromPipeline
        } else {
            val bitmap = ctx.screenshot
            if (bitmap == null) {
                emit(ChipEvent.Failed(ChipError(ChipErrorCode.NO_TEXT, R.string.copy_error_no_text)))
                return@flow
            }
            emit(ChipEvent.Progress(0.3f, R.string.chip_status_ocr_running))
            TesseractEngine.extractText(ctx.appContext, bitmap)
                .joinToString("\n") { it.fullText }
        }

        if (raw.isBlank()) {
            emit(ChipEvent.Failed(ChipError(ChipErrorCode.NO_TEXT, R.string.copy_error_no_text)))
            return@flow
        }

        emit(ChipEvent.Progress(0.6f))
        val maxSentences = (ctx.param<Int?>("summarize.sentences", null) ?: 3)
            .coerceIn(1, 10)
        val ratio = ctx.param<Float?>("summarize.ratio", null)?.coerceIn(0.05f, 0.5f)

        val summary = ExtractiveSummarizer.summarize(raw, maxSentences, ratio)
        if (summary.sentences.isEmpty()) {
            emit(ChipEvent.Failed(ChipError(ChipErrorCode.NOTHING_TO_SUMMARIZE, R.string.summarize_error_short)))
            return@flow
        }

        val segments = summary.sentences.indices.map { i ->
            ChipPayload.Text.Segment(summary.sentences[i], summary.charStarts[i], summary.charEnds[i])
        }
        emit(
            ChipEvent.Completed(
                ChipPayload.Text(
                    text = summary.sentences.joinToString(" "),
                    origin = ChipPayload.Text.Origin.PIPELINE,
                    segments = segments
                )
            )
        )
    }.flowOn(Dispatchers.Default)
}
