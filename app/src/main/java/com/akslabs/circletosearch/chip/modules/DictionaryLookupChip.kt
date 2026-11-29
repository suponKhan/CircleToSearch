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
import androidx.compose.material.icons.filled.MenuBook
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.Chip
import com.akslabs.circletosearch.chip.ChipContext
import com.akslabs.circletosearch.chip.ChipErrorCode
import com.akslabs.circletosearch.chip.ChipError
import com.akslabs.circletosearch.chip.ChipEvent
import com.akslabs.circletosearch.chip.ChipPayload
import com.akslabs.circletosearch.chip.ChipTier
import com.akslabs.circletosearch.chip.dict.DictionaryRegistry
import com.akslabs.circletosearch.chip.textOrNull
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import com.akslabs.circletosearch.ocr.TesseractEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.withContext

/**
 * Dictionary (`dict.lookup`) — makes the M1 `dict.lookup` action real once the
 * M2 StarDict core (PR #3) registers its provider in
 * [DictionaryRegistry].
 *
 * Word resolution order:
 *  1. explicit `dict.word` param (overlay pre-selects a tapped word),
 *  2. first word of the pipeline payload text,
 *  3. first word of a fresh OCR pass on the screenshot.
 *
 * Fully offline; the backend decides which dictionary files it uses.
 */
class DictionaryLookupChip : Chip {

    override val id: String = "dict.lookup"

    override val labelRes: Int = R.string.action_dictionary_label

    override val descriptionRes: Int = R.string.action_dictionary_desc

    override val icon = Icons.Default.MenuBook

    override val group: ActionGroup = ActionGroup.TEXT_ACTIONS

    override val tier: ChipTier = ChipTier.OFFLINE

    override val capabilities: Set<Capability> =
        setOf(Capability.SCREENSHOT, Capability.OCR_WORD_BOUNDS)

    override fun run(ctx: ChipContext): Flow<ChipEvent> = flow {
        val provider = DictionaryRegistry.provider
        if (provider == null) {
            emit(
                ChipEvent.Failed(
                    ChipError(ChipErrorCode.NO_DICTIONARY, R.string.dict_error_no_provider)
                )
            )
            return@flow
        }

        // -- 1. Resolve the word ------------------------------------------------
        var word = ctx.param<String?>("dict.word", null)?.trim().orEmpty()
        if (word.isEmpty()) {
            word = ctx.payload.textOrNull?.trim().orEmpty()
        }
        if (word.isEmpty()) {
            val bitmap = ctx.screenshot
            if (bitmap != null) {
                emit(ChipEvent.Progress(0.2f, R.string.chip_status_ocr_running))
                val nodes = TesseractEngine.extractText(ctx.appContext, bitmap)
                word = nodes.firstOrNull { it.fullText.isNotBlank() }?.fullText.orEmpty()
            }
        }

        // Take the first word and strip punctuation OCR likes to keep.
        word = word
            .split(Regex("\\s+"))
            .firstOrNull()
            .orEmpty()
            .trim(
                ' ', '.', ',', '!', '?', ':', ';', '"', '\'', '`',
                '\u2026', '\u00AB', '\u00BB',
                '\u2018', '\u2019', '\u201C', '\u201D',
                '\u300C', '\u300D', '\u300A', '\u300B'
            )

        if (word.isEmpty()) {
            emit(ChipEvent.Failed(ChipError(ChipErrorCode.NO_TEXT, R.string.dict_error_no_word)))
            return@flow
        }

        // -- 2. Look it up ------------------------------------------------------
        emit(ChipEvent.Progress(0.6f))

        val entry = withContext(Dispatchers.IO) {
            try {
                provider.lookup(word)
            } catch (_: Exception) {
                null
            }
        }

        if (entry == null) {
            emit(
                ChipEvent.Failed(
                    ChipError(ChipErrorCode.WORD_NOT_FOUND, R.string.dict_error_not_found, "term=$word")
                )
            )
            return@flow
        }

        emit(
            ChipEvent.Completed(
                ChipPayload.Definition(
                    term = entry.term.ifBlank { word },
                    phonetic = entry.phonetic,
                    meanings = entry.meanings,
                    providerLabel = provider.label
                )
            )
        )
    }.flowOn(Dispatchers.Default)
}
