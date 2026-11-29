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

package com.akslabs.circletosearch.chip.ui

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * One-line Read Aloud UI for Compose hosts.
 *
 * ```
 * ReadAloudBar(
 *     bitmap = selectedBitmap ?: screenshot,
 *     modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)
 * )
 * ```
 *
 * Runs the OCR -> TTS chain on [bitmap] (the selection crop when one
 * exists, otherwise the full screenshot) and shows a compact bar with
 * play/pause, the sentence being read, and stop. Dismisses itself after
 * finishing; [onFinished] fires when playback completes naturally.
 */
@Composable
fun ReadAloudBar(
    bitmap: Bitmap?,
    modifier: Modifier = Modifier,
    onFinished: () -> Unit = {}
) {
    val context = LocalContext.current
    var visible by remember(bitmap) { mutableStateOf(true) }

    if (!visible) {
        Box(modifier = modifier)
        return
    }

    val controller = remember(bitmap) {
        ReadAloudOverlayController(
            context = context,
            bitmap = bitmap,
            onDismissed = {
                visible = false
                onFinished()
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose { controller.release() }
    }

    AndroidView(factory = { controller.barView }, modifier = modifier)
}
