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

/**
 * Dictionary action preferences, mirroring the other *Preferences classes in
 * this package. Used by the DictionarySettingsScreen (M3); committed with
 * the parser milestone so the pref surface is stable before the UI lands.
 */
class DictionaryPreferences(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /** Bookname of the active dictionary; null = auto (bundled starter / first installed). */
    fun getActiveDictionary(): String? = prefs.getString(KEY_ACTIVE_DICTIONARY, null)

    fun setActiveDictionary(bookName: String?) {
        if (bookName == null) prefs.edit().remove(KEY_ACTIVE_DICTIONARY).apply()
        else prefs.edit().putString(KEY_ACTIVE_DICTIONARY, bookName).apply()
    }

    /** Whether the bundled starter has been seeded to filesDir already. */
    fun isStarterSeeded(): Boolean = prefs.getBoolean(KEY_STARTER_SEEDED, false)

    fun setStarterSeeded(seeded: Boolean) {
        prefs.edit().putBoolean(KEY_STARTER_SEEDED, seeded).apply()
    }

    /** Auto-lookup when the OCR result is a single word (spec 2.1 step 3). Default on. */
    fun isAutoLookupSingleWord(): Boolean = prefs.getBoolean(KEY_AUTO_LOOKUP_SINGLE_WORD, true)

    fun setAutoLookupSingleWord(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_AUTO_LOOKUP_SINGLE_WORD, enabled).apply()
    }

    /** Speaker button on the dictionary card (routes to the TTS module, M4). Default on. */
    fun isSpeakerButtonEnabled(): Boolean = prefs.getBoolean(KEY_SPEAKER_BUTTON, true)

    fun setSpeakerButtonEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_SPEAKER_BUTTON, enabled).apply()
    }

    /**
     * "Search web instead" when the word is not found. Default off — a
     * privacy preference (never silently open a web engine) per spec 2.1.
     */
    fun isWebFallbackEnabled(): Boolean = prefs.getBoolean(KEY_WEB_FALLBACK, false)

    fun setWebFallbackEnabled(enabled: Boolean) {
        prefs.edit().putBoolean(KEY_WEB_FALLBACK, enabled).apply()
    }

    companion object {
        private const val PREFS_NAME = "dictionary_prefs"
        private const val KEY_ACTIVE_DICTIONARY = "active_dictionary"
        private const val KEY_STARTER_SEEDED = "starter_seeded"
        private const val KEY_AUTO_LOOKUP_SINGLE_WORD = "auto_lookup_single_word"
        private const val KEY_SPEAKER_BUTTON = "speaker_button"
        private const val KEY_WEB_FALLBACK = "web_fallback"
    }
}
