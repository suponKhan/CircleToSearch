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
import androidx.compose.material.icons.filled.Translate
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.Chip
import com.akslabs.circletosearch.chip.ChipContext
import com.akslabs.circletosearch.chip.ChipError
import com.akslabs.circletosearch.chip.ChipErrorCode
import com.akslabs.circletosearch.chip.ChipEvent
import com.akslabs.circletosearch.chip.ChipPayload
import com.akslabs.circletosearch.chip.ChipTier
import com.akslabs.circletosearch.chip.text.Transliterator
import com.akslabs.circletosearch.chip.textOrNull
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import com.akslabs.circletosearch.ocr.TesseractEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Transliterator (`text.translit`) — wave 2 (M9).
 *
 * Bangla <-> Banglish for mixed-script users: "আমার সোনার বাংলা" ->
 * "amar shonar bangla" and back. Direction is auto-detected from the
 * script mix unless the `translit.direction` param pins it
 * ("bn2en" / "en2bn" / "auto").
 *
 * Deterministic tables and rules — no model, no network. Words already in
 * the target script pass through untouched.
 */
class TransliterateChip : Chip {

    override val id: String = "text.translit"

    override val labelRes: Int = R.string.action_translit_label

    override val descriptionRes: Int = R.string.action_translit_desc

    override val icon = Icons.Default.Translate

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

        emit(ChipEvent.Progress(0.7f))
        val direction = when (ctx.param<String?>("translit.direction", "auto")) {
            "bn2en" -> Transliterator.Direction.BN_TO_EN
            "en2bn" -> Transliterator.Direction.EN_TO_BN
            else -> null // auto-detect
        }
        val result = Transliterator.convert(raw, direction)

        emit(
            ChipEvent.Completed(
                ChipPayload.Text(
                    text = result,
                    origin = ChipPayload.Text.Origin.PIPELINE
                )
            )
        )
    }.flowOn(Dispatchers.Default)
}
