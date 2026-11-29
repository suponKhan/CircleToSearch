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
import androidx.compose.material.icons.filled.RecordVoiceOver
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.Chip
import com.akslabs.circletosearch.chip.ChipContext
import com.akslabs.circletosearch.chip.ChipErrorCode
import com.akslabs.circletosearch.chip.ChipError
import com.akslabs.circletosearch.chip.ChipEvent
import com.akslabs.circletosearch.chip.ChipPayload
import com.akslabs.circletosearch.chip.ChipTier
import com.akslabs.circletosearch.chip.textOrNull
import com.akslabs.circletosearch.chip.tts.TextSplitter
import com.akslabs.circletosearch.chip.tts.TtsSpeaker
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import com.akslabs.circletosearch.ocr.TesseractEngine
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/**
 * Read Aloud (`tts.read`) — wave 1 flagship chip (M4 of the spec).
 *
 * Speaks text with the on-device TextToSpeech engine and streams
 * [ChipEvent.SpeakRange] events as each sentence starts, so hosts can do
 * karaoke-style highlighting. Text resolution order:
 *
 *  1. a [ChipPayload.Text] produced by a previous pipeline step (pure chain use),
 *  2. otherwise OCR runs on the screenshot first (one-tap "circle -> listen").
 *
 * Cancellation stops speech and releases the TTS engine. For interactive
 * play/pause control the overlay uses [TtsSpeaker] directly via
 * chip/ui/ReadAloudOverlayController; this chip is the fire-and-forget /
 * pipeline-embeddable variant.
 */
class ReadAloudChip : Chip {

    override val id: String = "tts.read"

    override val labelRes: Int = R.string.action_read_aloud_label

    override val descriptionRes: Int = R.string.action_read_aloud_desc

    override val icon = Icons.Default.RecordVoiceOver

    override val group: ActionGroup = ActionGroup.TEXT_ACTIONS

    override val tier: ChipTier = ChipTier.OFFLINE

    override val capabilities: Set<Capability> =
        setOf(Capability.SCREENSHOT, Capability.OCR_WORD_BOUNDS)

    // callbackFlow(capacity) was removed in kotlinx.coroutines 1.9; the default
    // BUFFERED channel comfortably holds progress/status/sentence events.
    override fun run(ctx: ChipContext): Flow<ChipEvent> = callbackFlow {
        // -- 1. Resolve the text to speak -------------------------------------
        val fromPipeline = ctx.payload.textOrNull
        val text: String = if (!fromPipeline.isNullOrBlank()) {
            fromPipeline
        } else {
            val bitmap = ctx.screenshot
            if (bitmap == null) {
                trySend(ChipEvent.Failed(ChipError(ChipErrorCode.NO_TEXT, R.string.tts_error_no_text)))
                close()
                return@callbackFlow
            }
            trySend(ChipEvent.Progress(0.2f, R.string.chip_status_ocr_running))
            val nodes = TesseractEngine.extractText(ctx.appContext, bitmap)
            if (nodes.isEmpty()) {
                trySend(ChipEvent.Failed(ChipError(ChipErrorCode.OCR_EMPTY, R.string.tts_error_no_text)))
                close()
                return@callbackFlow
            }
            nodes.joinToString("\n") { it.fullText }
        }

        // -- 2. Prepare the engine --------------------------------------------
        trySend(ChipEvent.Status(R.string.tts_status_starting))
        val speaker = TtsSpeaker(ctx.appContext)
        if (!speaker.awaitReady()) {
            trySend(ChipEvent.Failed(ChipError(ChipErrorCode.TTS_UNAVAILABLE, R.string.tts_error_unavailable)))
            speaker.shutdown()
            close()
            return@callbackFlow
        }

        // -- 3. Speak, streaming sentence highlights --------------------------
        val sentences = TextSplitter.split(text)
        if (sentences.isEmpty()) {
            trySend(ChipEvent.Failed(ChipError(ChipErrorCode.NO_TEXT, R.string.tts_error_no_text)))
            speaker.shutdown()
            close()
            return@callbackFlow
        }

        speaker.setListener(object : TtsSpeaker.Listener {
            override fun onSentenceStart(index: Int, charStart: Int, charEnd: Int, sentenceText: String) {
                trySend(ChipEvent.SpeakRange(index, charStart, charEnd, sentenceText))
            }

            override fun onAllDone() {
                trySend(ChipEvent.Status(R.string.tts_status_done))
                trySend(
                    ChipEvent.Completed(
                        ChipPayload.Text(
                            text = text,
                            origin = ChipPayload.Text.Origin.PIPELINE,
                            segments = sentences.map {
                                ChipPayload.Text.Segment(it.text, it.charStart, it.charEnd)
                            }
                        )
                    )
                )
                close()
            }

            override fun onError(message: String?) {
                trySend(
                    ChipEvent.Failed(
                        ChipError(ChipErrorCode.TTS_SPEAK_FAILED, R.string.tts_error_unavailable, message)
                    )
                )
                close()
            }
        })

        trySend(ChipEvent.Status(R.string.tts_status_reading))
        // TextToSpeech.speak is thread-safe; enqueue returns immediately and
        // playback is chained through the speaker's UtteranceProgressListener.
        speaker.enqueue(sentences)

        awaitClose {
            speaker.stop()
            speaker.shutdown()
        }
    }
}
