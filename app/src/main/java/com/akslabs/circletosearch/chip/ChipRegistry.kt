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

import com.akslabs.circletosearch.chip.modules.CopyCleanChip
import com.akslabs.circletosearch.chip.modules.DictionaryLookupChip
import com.akslabs.circletosearch.chip.modules.EntityGrabberChip
import com.akslabs.circletosearch.chip.modules.OcrExtractChip
import com.akslabs.circletosearch.chip.modules.PronounceChip
import com.akslabs.circletosearch.chip.modules.QrScanChip
import com.akslabs.circletosearch.chip.modules.ReadAloudChip
import com.akslabs.circletosearch.chip.modules.SummarizeChip
import com.akslabs.circletosearch.chip.modules.TransliterateChip
import com.akslabs.circletosearch.chip.modules.UnitConvertChip
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import com.akslabs.circletosearch.data.CircleAction

/**
 * Bridge that exposes a [Chip] as an M1 [CircleAction] so it shows up in the
 * Actions settings sheet and can be toggled with the existing
 * [com.akslabs.circletosearch.utils.ActionPreferences] keys. The chip id and
 * the action id are identical, so enabled/disabled state survives refactors.
 */
data class ChipAction(val chip: Chip) : CircleAction {
    override val id: String get() = chip.id
    override val labelRes: Int get() = chip.labelRes
    override val descriptionRes: Int get() = chip.descriptionRes
    override val icon get() = chip.icon
    override val group: ActionGroup get() = chip.group
    override val capabilities: Set<Capability> get() = chip.capabilities
}

/**
 * Ordered registry of every chip in the Module Chip System.
 *
 * Wave 1 (M7–M10, PR #4) — the five chips that made the original M1
 * placeholders real:
 *
 *  - [OcrExtractChip]       id `ocr.extract` — OCR Studio, clean text out of any screen
 *  - [DictionaryLookupChip] id `dict.lookup` — offline dictionary via [com.akslabs.circletosearch.chip.dict.DictionaryRegistry]
 *  - [ReadAloudChip]        id `tts.read` — OCR + on-device TTS with sentence events
 *  - [CopyCleanChip]        id `copy.text` — unicode-audited copy to clipboard
 *  - [QrScanChip]           id `qr.scan` — QR / barcode detection inside the selection
 *
 * Wave 2 text intelligence (M9, this PR) — five more, all OFFLINE:
 *
 *  - [EntityGrabberChip]  id `text.entities` — phones/emails/URLs/tracking/IBAN/dates
 *  - [UnitConvertChip]    id `text.convert` — kg/mi/F-style unit math + manual-rate currency
 *  - [TransliterateChip]  id `text.translit` — Bangla <-> Banglish
 *  - [SummarizeChip]      id `text.summarize` — extractive TextRank summary
 *  - [PronounceChip]      id `tts.word` — single-word speak with phonetic hint
 *
 * Later waves (Ask AI, local SLM, cloud BYOK, auto-chip router, …) append
 * here; the Actions settings screen and pipelines pick them up unchanged.
 */
object ChipRegistry {

    /** Canonical, ordered list of every chip. */
    val all: List<Chip> = listOf(
        // Wave 1 — core (M7–M10)
        OcrExtractChip(),
        DictionaryLookupChip(),
        ReadAloudChip(),
        CopyCleanChip(),
        QrScanChip(),
        // Wave 2 — text intelligence (M9)
        EntityGrabberChip(),
        UnitConvertChip(),
        TransliterateChip(),
        SummarizeChip(),
        PronounceChip()
    )

    /** The same chips adapted to the M1 action contract. */
    val actions: List<CircleAction> = all.map(::ChipAction)

    fun byId(id: String): Chip? = all.firstOrNull { it.id == id }

    fun actionById(id: String): CircleAction? = actions.firstOrNull { it.id == id }
}
