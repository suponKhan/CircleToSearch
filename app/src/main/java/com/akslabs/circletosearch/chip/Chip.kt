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
import androidx.compose.ui.graphics.vector.ImageVector
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import kotlinx.coroutines.flow.Flow

/**
 * Privacy tier of a chip, part of the Module Chip System privacy ladder
 * (docs/MODULE_CHIP_SYSTEM.md, section 3):
 *
 * - [OFFLINE]       runs fully on the CPU/GPU, no network, no vendor code.
 * - [DEVICE_MODEL]  a model bundled or downloaded by the app runs locally.
 * - [SYSTEM_AI]     uses the device vendor's AI stack (e.g. Android AICore).
 * - [CLOUD_OPT_IN]  sends data off-device, only after explicit user opt-in.
 *
 * The tier is shown in the Actions settings screen and is enforced by the
 * offline-by-default policy: a chip must never escalate its own tier.
 */
enum class ChipTier(@get:StringRes val labelRes: Int) {
    OFFLINE(R.string.chip_tier_offline),
    DEVICE_MODEL(R.string.chip_tier_device_model),
    SYSTEM_AI(R.string.chip_tier_system_ai),
    CLOUD_OPT_IN(R.string.chip_tier_cloud)
}

/**
 * A modular "chip" of the Module Chip System (Chip System v2).
 *
 * A chip is the executable counterpart of a [com.akslabs.circletosearch.data.CircleAction]
 * (M1): the registry exposes every chip as an action so it appears in the
 * Actions settings sheet, and hosts (overlay screen, pipelines, automations)
 * execute it through [run].
 *
 * Contract:
 *  - [run] returns a cold [Flow] of [ChipEvent]; nothing happens until it is
 *    collected.
 *  - The flow terminates with exactly one [ChipEvent.Completed] (success) or
 *    [ChipEvent.Failed] (failure) and closes immediately afterwards.
 *  - Progress / streaming events ([ChipEvent.Progress], [ChipEvent.SpeakRange],
 *    [ChipEvent.Status]) may be emitted any number of times before the terminal
 *    event.
 *  - Cancellation is honoured: resources (OCR engines, TTS engines, models)
 *    must be released when the collector is cancelled.
 *  - Chips are stateless; all inputs arrive via [ChipContext].
 */
interface Chip {
    /** Stable id, identical to the M1 action id it implements, e.g. "tts.read". */
    val id: String

    @get:StringRes
    val labelRes: Int

    @get:StringRes
    val descriptionRes: Int

    val icon: ImageVector

    /** Settings grouping; mirrors the M1 [ActionGroup]. */
    val group: ActionGroup

    /** Privacy tier, shown to the user and used by the auto-chip router. */
    val tier: ChipTier

    /** What the host must provide for [run] to work. */
    val capabilities: Set<Capability>

    /**
     * Execute the chip. Cold flow: see the class contract. Implementations
     * must emit exactly one terminal [ChipEvent.Completed] or [ChipEvent.Failed].
     */
    fun run(ctx: ChipContext): Flow<ChipEvent>
}
