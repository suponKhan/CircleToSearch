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

import com.akslabs.circletosearch.chip.ChipRegistry

/**
 * Ordered registry of every circle action.
 *
 * Web engines come from [SearchEngine]; every text/scanner action is a
 * Module Chip System chip exposed through [ChipRegistry.actions]
 * (wave 1: OCR Studio, Dictionary, Read Aloud, Copy Clean, QR Scan).
 * New chips only need to be appended to [ChipRegistry.all]; this registry
 * and the Actions settings screen pick them up automatically.
 *
 * The Actions settings screen is generated from [all]; enabling/disabling is
 * a preference keyed by action id (see utils/ActionPreferences.kt).
 */
object ActionRegistry {

    /** Canonical, ordered list of every circle action. */
    val all: List<CircleAction> = buildList {
        SearchEngine.values().forEach { add(WebSearchAction(it)) }
        addAll(ChipRegistry.actions)
    }

    /**
     * Actions enabled by default: the four web search engines.
     * Chips are opt-in.
     */
    val defaultEnabledIds: Set<String> =
        all.filterIsInstance<WebSearchAction>().map { it.id }.toSet()

    fun byId(id: String): CircleAction? = all.firstOrNull { it.id == id }
}
