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

package com.akslabs.circletosearch.chip.modules

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.QrCode
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.Chip
import com.akslabs.circletosearch.chip.ChipContext
import com.akslabs.circletosearch.chip.ChipErrorCode
import com.akslabs.circletosearch.chip.ChipError
import com.akslabs.circletosearch.chip.ChipEvent
import com.akslabs.circletosearch.chip.ChipPayload
import com.akslabs.circletosearch.chip.ChipTier
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import com.akslabs.circletosearch.utils.QrScanner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn

/**
 * QR Scan (`qr.scan`) — makes the M1 `qr.scan` action real.
 *
 * Wraps the existing multi-resolution [QrScanner] (zxing) so QR/barcode
 * detection is available to pipelines and automations as a chip, with the
 * same results (parsed type + bounds) the QR result sheet already renders.
 */
class QrScanChip : Chip {

    override val id: String = "qr.scan"

    override val labelRes: Int = R.string.label_scan_qr

    override val descriptionRes: Int = R.string.action_qr_scan_desc

    override val icon = Icons.Default.QrCode

    override val group: ActionGroup = ActionGroup.SCANNERS

    override val tier: ChipTier = ChipTier.OFFLINE

    override val capabilities: Set<Capability> = setOf(Capability.SCREENSHOT)

    override fun run(ctx: ChipContext): Flow<ChipEvent> = flow {
        val bitmap = ctx.screenshot
        if (bitmap == null) {
            emit(ChipEvent.Failed(ChipError(ChipErrorCode.NO_IMAGE, R.string.ocr_error_no_image)))
            return@flow
        }

        emit(ChipEvent.Progress(0.3f))

        val results = QrScanner.scanBitmapAll(bitmap)
        if (results.isEmpty()) {
            emit(ChipEvent.Failed(ChipError(ChipErrorCode.NO_CODES, R.string.qr_error_none)))
        } else {
            emit(ChipEvent.Completed(ChipPayload.Codes(results)))
        }
    }.flowOn(Dispatchers.Default)
}
