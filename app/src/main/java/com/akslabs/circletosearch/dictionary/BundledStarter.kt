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

package com.akslabs.circletosearch.dictionary

import android.content.Context
import java.io.File

/**
 * Seeds the bundled starter dictionary from
 * `assets/dictionaries/starter/` into `filesDir/dictionaries/starter/` on
 * first run (spec 2.3), exactly like the existing `prepareTessData()`-style
 * flow. The set itself is produced by
 * `scripts/generate_starter_dictionary.py` from GCIDE (GPL, same license as
 * the app), which also writes LICENSE/NOTICE files alongside the output —
 * those are copied here too.
 *
 * The starter is auto-active until the user imports their own set; the
 * engine is language-agnostic, so any sideloaded StarDict set (including
 * English<->Bangla pairs) just works.
 */
class BundledStarter(private val context: Context) {

    /**
     * Copies the bundled set to filesDir if not present yet.
     * @return true when a starter dictionary is available after the call.
     */
    fun ensureSeeded(): Boolean {
        val starterDir = File(File(context.filesDir, DICTIONARIES_DIR), STARTER_DIR)
        if (hasIfo(starterDir)) return true
        val names = context.assets.list(ASSET_PATH) ?: return false
        if (names.isEmpty()) return false
        if (!starterDir.exists() && !starterDir.mkdirs()) return false

        var copied = 0
        for (name in names) {
            try {
                context.assets.open("$ASSET_PATH/$name").use { input ->
                    File(starterDir, name).outputStream().use { output -> input.copyTo(output) }
                }
                copied++
            } catch (e: Exception) {
                // Best effort: a partial set is rejected at open time.
            }
        }
        return copied > 0 && hasIfo(starterDir)
    }

    private fun hasIfo(dir: File): Boolean =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".ifo", true) }?.isNotEmpty() == true

    companion object {
        const val DICTIONARIES_DIR = "dictionaries"
        const val STARTER_DIR = "starter"
        const val ASSET_PATH = "dictionaries/starter"
    }
}
