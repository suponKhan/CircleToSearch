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

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.Chip
import com.akslabs.circletosearch.chip.ChipContext
import com.akslabs.circletosearch.chip.ChipErrorCode
import com.akslabs.circletosearch.chip.ChipError
import com.akslabs.circletosearch.chip.ChipEvent
import com.akslabs.circletosearch.chip.ChipPayload
import com.akslabs.circletosearch.chip.ChipTier
import com.akslabs.circletosearch.chip.text.TextSanitizer
import com.akslabs.circletosearch.chip.textOrNull
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import com.akslabs.circletosearch.ocr.TesseractEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * Copy Clean (`copy.text`) — makes the M1 `copy.text` action real.
 *
 * Resolves text from the pipeline payload (or OCRs the screenshot), runs the
 * M6 unicode audit via [TextSanitizer] and places the result on the clipboard.
 * Pass `copy.sanitize = false` in [ChipContext.params] to copy the raw text
 * untouched.
 */
class CopyCleanChip : Chip {

    override val id: String = "copy.text"

    override val labelRes: Int = R.string.label_copy_text

    override val descriptionRes: Int = R.string.action_copy_text_desc

    override val icon = Icons.Default.ContentCopy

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
            emit(ChipEvent.Progress(0.2f, R.string.chip_status_ocr_running))
            TesseractEngine.extractText(ctx.appContext, bitmap)
                .joinToString("\n") { it.fullText }
        }

        if (raw.isBlank()) {
            emit(ChipEvent.Failed(ChipError(ChipErrorCode.NO_TEXT, R.string.copy_error_no_text)))
            return@flow
        }

        val sanitize: Boolean = ctx.param("copy.sanitize", true) ?: true
        val clean = if (sanitize) TextSanitizer.sanitize(raw) else raw

        try {
            val clipboard =
                ctx.appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("CircleToSearch", clean))
        } catch (e: Exception) {
            emit(
                ChipEvent.Failed(
                    ChipError(ChipErrorCode.UNKNOWN, R.string.copy_error_no_text, e.message, e)
                )
            )
            return@flow
        }

        emit(ChipEvent.Status(R.string.copy_done))
        emit(
            ChipEvent.Completed(
                ChipPayload.Text(
                    text = clean,
                    origin = ChipPayload.Text.Origin.CLIPBOARD
                )
            )
        )
    }.flowOn(Dispatchers.Default)
}
