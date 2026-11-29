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
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.QrCode
import androidx.compose.material.icons.filled.RecordVoiceOver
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
 * Web search engines, the planned Dictionary and Read Aloud chips and the
 * copy/scan tools all implement this interface so they can be enabled,
 * disabled and grouped from a single registry (see [ActionRegistry]).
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

/** OCR a word and look it up in an offline StarDict dictionary (wired in M3). */
object DictionaryAction : CircleAction {
    override val id: String = "dict.lookup"
    override val labelRes: Int = R.string.action_dictionary_label
    override val descriptionRes: Int = R.string.action_dictionary_desc
    override val icon: ImageVector = Icons.Default.MenuBook
    override val group: ActionGroup = ActionGroup.TEXT_ACTIONS
    override val capabilities: Set<Capability> = setOf(Capability.SCREENSHOT, Capability.OCR_WORD_BOUNDS)
}

/** OCR the selection and speak it with on-device TTS (wired in M4/M5). */
object ReadAloudAction : CircleAction {
    override val id: String = "tts.read"
    override val labelRes: Int = R.string.action_read_aloud_label
    override val descriptionRes: Int = R.string.action_read_aloud_desc
    override val icon: ImageVector = Icons.Default.RecordVoiceOver
    override val group: ActionGroup = ActionGroup.TEXT_ACTIONS
    override val capabilities: Set<Capability> = setOf(Capability.SCREENSHOT, Capability.OCR_WORD_BOUNDS)
}

/** The existing copy-text flow, registered as a module (wired in M3). */
object CopyTextAction : CircleAction {
    override val id: String = "copy.text"
    override val labelRes: Int = R.string.label_copy_text
    override val descriptionRes: Int = R.string.action_copy_text_desc
    override val icon: ImageVector = Icons.Default.ContentCopy
    override val group: ActionGroup = ActionGroup.TEXT_ACTIONS
    override val capabilities: Set<Capability> = setOf(Capability.SCREENSHOT, Capability.OCR_WORD_BOUNDS)
}

/** The existing QR scan flow, registered as a module (wired in M3). */
object QrScanAction : CircleAction {
    override val id: String = "qr.scan"
    override val labelRes: Int = R.string.label_scan_qr
    override val descriptionRes: Int = R.string.action_qr_scan_desc
       override val icon: ImageVector = Icons.Default.QrCode
    override val group: ActionGroup = ActionGroup.SCANNERS
    override val capabilities: Set<Capability> = setOf(Capability.SCREENSHOT)
}
