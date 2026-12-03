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
import androidx.compose.material.icons.filled.SwapHoriz
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.Chip
import com.akslabs.circletosearch.chip.ChipContext
import com.akslabs.circletosearch.chip.ChipError
import com.akslabs.circletosearch.chip.ChipErrorCode
import com.akslabs.circletosearch.chip.ChipEvent
import com.akslabs.circletosearch.chip.ChipPayload
import com.akslabs.circletosearch.chip.ChipTier
import com.akslabs.circletosearch.chip.text.UnitConverter
import com.akslabs.circletosearch.chip.textOrNull
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import com.akslabs.circletosearch.ocr.TesseractEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Unit & currency converter (`text.convert`) — wave 2 (M9).
 *
 * Finds quantities like "5 kg", "98.6 F", "72 mph", "100 USD" in the
 * circled text and converts each into its family's friendly targets with
 * pure offline arithmetic. Currencies only convert through the
 * `convert.rates` param (a `Map<String, Double>` of manual rates: value
 * of 1 unit per ISO code in any common base) — never a network call; the
 * tier-3 BYOK rate fetcher is deliberately a different, future chip.
 *
 * Output is formatted lines ("5 kg = 11.02 lb = 5000 g"), so pipelines
 * can hand it straight to read-aloud or copy.
 */
class UnitConvertChip : Chip {

    override val id: String = "text.convert"

    override val labelRes: Int = R.string.action_convert_label

    override val descriptionRes: Int = R.string.action_convert_desc

    override val icon = Icons.Default.SwapHoriz

    override val group: ActionGroup = ActionGroup.TEXT_ACTIONS

    override val tier: ChipTier = ChipTier.OFFLINE

    override val capabilities: Set<Capability> =
        setOf(Capability.SCREENSHOT, Capability.OCR_WORD_BOUNDS)

    @Suppress("UNCHECKED_CAST")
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

        emit(ChipEvent.Progress(0.6f))
        val quantities = UnitConverter.find(raw)
        if (quantities.isEmpty()) {
            emit(ChipEvent.Failed(ChipError(ChipErrorCode.NO_CONVERSIONS, R.string.convert_error_none)))
            return@flow
        }

        val rates: Map<String, Double> =
            ctx.param<Map<String, Double>>("convert.rates", emptyMap()) ?: emptyMap()

        val lines = quantities.map { quantity ->
            val conversion = UnitConverter.convert(quantity, rates)
            if (conversion.targets.isEmpty()) {
                conversion.source
            } else {
                conversion.source + " = " + conversion.targets.joinToString(" = ")
            }
        }

        emit(
            ChipEvent.Completed(
                ChipPayload.Text(
                    text = lines.joinToString("\n"),
                    origin = ChipPayload.Text.Origin.PIPELINE
                )
            )
        )
    }.flowOn(Dispatchers.Default)
}
