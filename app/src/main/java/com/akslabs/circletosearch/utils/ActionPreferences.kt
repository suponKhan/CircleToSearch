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

package com.akslabs.circletosearch.utils

import android.content.Context
import android.content.SharedPreferences
import com.akslabs.circletosearch.data.ActionRegistry
import com.akslabs.circletosearch.data.CircleAction
import com.akslabs.circletosearch.data.SearchEngine
import com.akslabs.circletosearch.data.WebSearchAction

/**
 * Per-action enable/disable state, keyed by stable action ids
 * ("web.google", "dict.lookup", ...). Mirrors the other *Preferences
 * classes in this package.
 */
class ActionPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun isEnabled(action: CircleAction): Boolean =
        prefs.getBoolean(KEY_PREFIX + action.id, action.id in ActionRegistry.defaultEnabledIds)

    fun setEnabled(action: CircleAction, enabled: Boolean) {
        prefs.edit().putBoolean(KEY_PREFIX + action.id, enabled).apply()
    }

    /** Ids of all currently enabled actions (for the settings screen state). */
    fun enabledIds(): Set<String> =
        ActionRegistry.all.filter { isEnabled(it) }.map { it.id }.toSet()

    /**
     * The engine tab list for the search overlay: the user's preferred order
     * filtered down to enabled web engine actions. Falls back to the full
     * ordered list if every engine were somehow disabled.
     */
    fun enabledWebEngines(orderedEngines: List<SearchEngine>): List<SearchEngine> {
        val enabled = orderedEngines.filter { isEnabled(WebSearchAction(it)) }
        return if (enabled.isEmpty()) orderedEngines else enabled
    }

    companion object {
        private const val PREFS_NAME = "action_prefs"
        private const val KEY_PREFIX = "is_enabled_"
    }
}
