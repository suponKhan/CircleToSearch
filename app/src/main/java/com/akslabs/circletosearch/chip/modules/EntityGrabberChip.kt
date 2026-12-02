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
import androidx.compose.material.icons.filled.FactCheck
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.Chip
import com.akslabs.circletosearch.chip.ChipContext
import com.akslabs.circletosearch.chip.ChipError
import com.akslabs.circletosearch.chip.ChipErrorCode
import com.akslabs.circletosearch.chip.ChipEvent
import com.akslabs.circletosearch.chip.ChipPayload
import com.akslabs.circletosearch.chip.ChipTier
import com.akslabs.circletosearch.chip.text.EntityExtractor
import com.akslabs.circletosearch.chip.textOrNull
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import com.akslabs.circletosearch.ocr.TesseractEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Entity grabber (`text.entities`) — wave 2 (M9).
 *
 * Detects the actionable things inside circled text: phone numbers,
 * emails, URLs, carrier tracking numbers, checksum-validated IBANs and
 * dates. Output is a typed [ChipPayload.Entities] so hosts can render
 * tappable chips (dial, mail, open), while pipelines get a plain-text
 * view through [textOrNull] (OCR -> entities -> read aloud works).
 *
 * Fully offline — regex plus integer math, no network, no models.
 */
class EntityGrabberChip : Chip {

    override val id: String = "text.entities"

    override val labelRes: Int = R.string.action_entities_label

    override val descriptionRes: Int = R.string.action_entities_desc

    override val icon = Icons.Default.FactCheck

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

        emit(ChipEvent.Progress(0.7f))
        val entities = EntityExtractor.extract(raw)
        if (entities.isEmpty()) {
            emit(ChipEvent.Failed(ChipError(ChipErrorCode.NO_ENTITIES, R.string.entities_error_none)))
            return@flow
        }

        emit(
            ChipEvent.Completed(
                ChipPayload.Entities(items = entities, sourceText = raw)
            )
        )
    }.flowOn(Dispatchers.Default)
}
