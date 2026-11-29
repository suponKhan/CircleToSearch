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

package com.akslabs.circletosearch.data

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.ui.graphics.vector.ImageVector
import com.akslabs.circletosearch.R

/** What an action needs from the host overlay to be able to run. */
enum class Capability {
    /** Needs the captured screenshot / crop. */
    SCREENSHOT,

    /** Needs per-word OCR results with bounds. */
    OCR_WORD_BOUNDS
}

/** Grouping used by the Actions settings screen. */
enum class ActionGroup { WEB_ENGINES, TEXT_ACTIONS, SCANNERS }

/**
 * A modular action that can appear in the Circle to Search overlay.
 *
 * Web search engines implement this directly; every text/scanner action is a
 * Module Chip System chip exposed through
 * [com.akslabs.circletosearch.chip.ChipAction] (see
 * [com.akslabs.circletosearch.chip.ChipRegistry]). The M1 placeholder
 * objects (DictionaryAction, ReadAloudAction, CopyTextAction, QrScanAction)
 * were superseded by real chips with identical ids ("dict.lookup",
 * "tts.read", "copy.text", "qr.scan"), so ActionPreferences keys and user
 * toggles carry over unchanged.
 */
interface CircleAction {
    /** Stable preference key, e.g. "web.google", "dict.lookup", "tts.read". */
    val id: String

    @get:StringRes
    val labelRes: Int

    @get:StringRes
    val descriptionRes: Int

    val icon: ImageVector

    val group: ActionGroup

    val capabilities: Set<Capability>
}

/** Existing web engines wrapped as actions; keeps [SearchEngine] untouched. */
data class WebSearchAction(val engine: SearchEngine) : CircleAction {
    override val id: String get() = "web." + engine.name.lowercase()
    override val labelRes: Int get() = engine.displayNameRes
    override val descriptionRes: Int get() = R.string.action_web_engine_desc
    override val icon: ImageVector get() = Icons.Default.Search
    override val group: ActionGroup get() = ActionGroup.WEB_ENGINES
    override val capabilities: Set<Capability> get() = setOf(Capability.SCREENSHOT)
}
