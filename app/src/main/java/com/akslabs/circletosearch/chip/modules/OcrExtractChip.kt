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
import androidx.compose.material.icons.filled.TextFields
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.Chip
import com.akslabs.circletosearch.chip.ChipContext
import com.akslabs.circletosearch.chip.ChipErrorCode
import com.akslabs.circletosearch.chip.ChipError
import com.akslabs.circletosearch.chip.ChipEvent
import com.akslabs.circletosearch.chip.ChipPayload
import com.akslabs.circletosearch.chip.ChipTier
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import com.akslabs.circletosearch.ocr.TesseractEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * OCR Studio (`ocr.extract`) — wave 1 flagship chip.
 *
 * Pure OCR: runs the tiled Tesseract pipeline on the selection (or the whole
 * screenshot when nothing is selected) and produces a [ChipPayload.Text] with
 * the plain text, per-line [ChipPayload.Text.Segment]s and the raw
 * [com.akslabs.circletosearch.ui.components.TextNode]s for bound-aware
 * consumers.
 *
 * This chip is the front door for every text-producing pipeline
 * (OCR -> translate, OCR -> read aloud, OCR -> AI, ...). Fully offline.
 */
class OcrExtractChip : Chip {

    override val id: String = "ocr.extract"

    override val labelRes: Int = R.string.action_ocr_extract_label

    override val descriptionRes: Int = R.string.action_ocr_extract_desc

    override val icon = Icons.Default.TextFields

    override val group: ActionGroup = ActionGroup.TEXT_ACTIONS

    override val tier: ChipTier = ChipTier.OFFLINE

    override val capabilities: Set<Capability> = setOf(Capability.SCREENSHOT)

    override fun run(ctx: ChipContext): Flow<ChipEvent> = flow {
        val bitmap = ctx.screenshot
        if (bitmap == null) {
            emit(ChipEvent.Failed(ChipError(ChipErrorCode.NO_IMAGE, R.string.ocr_error_no_image)))
            return@flow
        }

        emit(ChipEvent.Progress(0.15f, R.string.chip_status_ocr_running))

        val nodes = TesseractEngine.extractText(ctx.appContext, bitmap)
        if (nodes.isEmpty()) {
            emit(ChipEvent.Failed(ChipError(ChipErrorCode.OCR_EMPTY, R.string.ocr_error_empty)))
            return@flow
        }

        // Build the plain text plus absolute character offsets for each line.
        val builder = StringBuilder()
        val segments = mutableListOf<ChipPayload.Text.Segment>()
        for (node in nodes) {
            if (builder.isNotEmpty()) builder.append('\n')
            val start = builder.length
            builder.append(node.fullText)
            segments.add(ChipPayload.Text.Segment(node.fullText, start, builder.length))
        }

        emit(ChipEvent.Progress(1f))
        emit(
            ChipEvent.Completed(
                ChipPayload.Text(
                    text = builder.toString(),
                    origin = ChipPayload.Text.Origin.OCR,
                    segments = segments,
                    nodes = nodes
                )
            )
        )
    }.flowOn(Dispatchers.Default)
}
