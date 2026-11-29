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

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow

/**
 * Chains chips into a pipeline (Chip System v2 execution contract).
 *
 * Each chip receives a [ChipContext] whose payload is the [ChipEvent.Completed]
 * payload of the previous chip — e.g. `ocr.extract -> tts.read` runs the OCR
 * first and hands the recognised text to the TTS chip. Progress, status and
 * highlight events of every step are forwarded to the collector, so a single
 * collector can drive one progress indicator for the whole chain.
 *
 * The pipeline stops at the first [ChipEvent.Failed]; the error is forwarded
 * and the returned flow closes. Cancelling the collector cancels the running
 * chip, which is expected to release its resources (TTS engine, OCR engine…).
 */
object ChipPipeline {

    /**
     * Convenience for the flagship chain: OCR then read aloud.
     * Not `const`: `const val` only allows primitives and String, a
     * List<String> property must be a plain `val`.
     */
    val READ_ALOUD_PIPELINE: List<String> = listOf("ocr.extract", "tts.read")

    /**
     * Runs [chipIds] in order, threading payloads.
     *
     * @param start base context; its [ChipContext.payload] seeds the first chip.
     */
    fun run(chipIds: List<String>, start: ChipContext): Flow<ChipEvent> = channelFlow {
        var payload: ChipPayload = start.payload

        for (id in chipIds) {
            val chip = ChipRegistry.byId(id)
            if (chip == null) {
                send(
                    ChipEvent.Failed(
                        ChipError(
                            ChipErrorCode.PIPELINE_STEP_MISSING,
                            detail = "Unknown chip id: $id"
                        )
                    )
                )
                return@channelFlow
            }

            val stepContext = start.copy(payload = payload)
            var stepResult: ChipPayload? = null
            var failed: ChipEvent.Failed? = null

            chip.run(stepContext).collect { event ->
                when (event) {
                    is ChipEvent.Completed -> stepResult = event.payload
                    is ChipEvent.Failed -> {
                        failed = event
                        send(event)
                    }
                    else -> send(event)
                }
            }

            if (failed != null) return@channelFlow
            payload = stepResult ?: payload
        }

        send(ChipEvent.Completed(payload))
    }
}

/**
 * Imperative helper for hosts that just want "run this chip, give me the
 * outcome" (toasts, one-shot actions from services). For streaming UIs collect
 * the chip flow (or [ChipPipeline.run]) directly instead.
 */
object ChipRunner {

    /** Terminal outcome of a single chip execution. */
    data class Outcome(val payload: ChipPayload?, val error: ChipError?)

    /**
     * Executes [chipId] on [ctx] and suspends until the terminal event.
     */
    suspend fun execute(chipId: String, ctx: ChipContext): Outcome {
        val chip = ChipRegistry.byId(chipId)
            ?: return Outcome(null, ChipError(ChipErrorCode.PIPELINE_STEP_MISSING, detail = chipId))

        var payload: ChipPayload? = null
        var error: ChipError? = null
        chip.run(ctx).collect { event ->
            when (event) {
                is ChipEvent.Completed -> payload = event.payload
                is ChipEvent.Failed -> error = event.error
                else -> Unit
            }
        }
        return Outcome(payload, error)
    }
}
