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

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect

/**
 * Everything a chip may touch when [Chip.run] executes.
 *
 * Hosts build one [ChipContext] per execution; [ChipPipeline] derives a copy
 * per pipeline step, replacing [payload] with the output of the previous chip.
 *
 * @param appContext      application context (never an Activity).
 * @param screenshot      the bitmap the user acted on — the selection crop if
 *                        one exists, otherwise the full screenshot.
 * @param selectionBounds bounds of the selection inside the original full
 *                        screenshot, when known.
 * @param payload         output of the previous chip in a pipeline, if any.
 * @param params          per-run parameters (e.g. "dict.word", "copy.sanitize").
 */
data class ChipContext(
    val appContext: Context,
    val screenshot: Bitmap? = null,
    val selectionBounds: Rect? = null,
    val payload: ChipPayload = ChipPayload.None,
    val params: Map<String, Any?> = emptyMap()
) {
    /** Typed parameter accessor; returns [default] when absent or mistyped. */
    @Suppress("UNCHECKED_CAST")
    fun <T> param(key: String, default: T?): T? {
        @Suppress("UNCHECKED_CAST")
        return params[key] as? T ?: default
    }

    /** True when a previous chip produced usable text. */
    fun hasPayloadText(): Boolean = !payload.textOrNull.isNullOrBlank()
}
