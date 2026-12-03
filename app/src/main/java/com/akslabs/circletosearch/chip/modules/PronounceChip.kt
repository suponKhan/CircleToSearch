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
import androidx.compose.material.icons.filled.VolumeUp
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.Chip
import com.akslabs.circletosearch.chip.ChipContext
import com.akslabs.circletosearch.chip.ChipError
import com.akslabs.circletosearch.chip.ChipErrorCode
import com.akslabs.circletosearch.chip.ChipEvent
import com.akslabs.circletosearch.chip.ChipPayload
import com.akslabs.circletosearch.chip.ChipTier
import com.akslabs.circletosearch.chip.dict.DictionaryRegistry
import com.akslabs.circletosearch.chip.textOrNull
import com.akslabs.circletosearch.chip.tts.Sentence
import com.akslabs.circletosearch.chip.tts.TtsSpeaker
import com.akslabs.circletosearch.data.ActionGroup
import com.akslabs.circletosearch.data.Capability
import com.akslabs.circletosearch.ocr.TesseractEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext

/**
 * Pronounce (`tts.word`) — wave 2 (M9).
 *
 * Speaks ONE word clearly with the on-device TTS engine — the language
 * learner's chip. If a dictionary provider is registered, the entry's
 * phonetic hint rides along in the completed payload (term + phonetic),
 * so "circle a word -> Pronounce" shows /fəˈnetɪk/ style hints when the
 * dictionary has them.
 *
 * Word resolution mirrors `dict.lookup`: explicit `dict.word` param,
 * then the first word of the pipeline payload (a [ChipPayload.Definition]
 * counts — "Look Up & Say" chains work), then a fresh OCR pass.
 *
 * `tts.word.repeats` (Int, 1..10, default 1) loop-speaks the word for
 * practice; each repeat streams a [ChipEvent.SpeakRange]. Cancellation
 * stops speech and releases the engine, exactly like `tts.read`.
 */
class PronounceChip : Chip {

    override val id: String = "tts.word"

    override val labelRes: Int = R.string.action_pronounce_label

    override val descriptionRes: Int = R.string.action_pronounce_desc

    override val icon = Icons.Default.VolumeUp

    override val group: ActionGroup = ActionGroup.TEXT_ACTIONS

    override val tier: ChipTier = ChipTier.OFFLINE

    override val capabilities: Set<Capability> =
        setOf(Capability.SCREENSHOT, Capability.OCR_WORD_BOUNDS)

    override fun run(ctx: ChipContext): Flow<ChipEvent> = callbackFlow {
        // -- 1. Resolve the word ------------------------------------------------
        var word = ctx.param<String?>("dict.word", null)?.trim().orEmpty()
        if (word.isEmpty()) {
            word = ctx.payload.textOrNull.orEmpty()
        }
        if (word.isEmpty()) {
            val bitmap = ctx.screenshot
            if (bitmap != null) {
                trySend(ChipEvent.Progress(0.2f, R.string.chip_status_ocr_running))
                val nodes = TesseractEngine.extractText(ctx.appContext, bitmap)
                word = nodes.firstOrNull { it.fullText.isNotBlank() }?.fullText.orEmpty()
            }
        }
        word = word
            .split(Regex("\\s+"))
            .firstOrNull()
            .orEmpty()
            .trim(' ', '.', ',', '!', '?', ':', ';', '"', '\'', '`')

        if (word.isEmpty()) {
            trySend(ChipEvent.Failed(ChipError(ChipErrorCode.NO_TEXT, R.string.tts_error_no_text)))
            close()
            return@callbackFlow
        }

        // -- 2. Optional dictionary phonetic (never blocks pronunciation) -----
        val entry = withContext(Dispatchers.IO) {
            try {
                DictionaryRegistry.provider?.lookup(word)
            } catch (_: Exception) {
                null
            }
        }

        // -- 3. Prepare the engine ---------------------------------------------
        trySend(ChipEvent.Status(R.string.tts_status_starting))
        val speaker = TtsSpeaker(ctx.appContext)
        if (!speaker.awaitReady()) {
            trySend(ChipEvent.Failed(ChipError(ChipErrorCode.TTS_UNAVAILABLE, R.string.tts_error_unavailable)))
            speaker.shutdown()
            close()
            return@callbackFlow
        }

        val repeats = (ctx.param<Int?>("tts.word.repeats", 1) ?: 1).coerceIn(1, 10)
        // One utterance per repeat; char ranges shift per repeat so hosts
        // tracking the loop can tell the passes apart.
        val sentences = List(repeats) { index ->
            Sentence(
                text = word,
                charStart = index * word.length,
                charEnd = index * word.length + word.length
            )
        }

        speaker.setListener(object : TtsSpeaker.Listener {
            override fun onSentenceStart(index: Int, charStart: Int, charEnd: Int, sentenceText: String) {
                trySend(ChipEvent.SpeakRange(index, charStart, charEnd, sentenceText))
            }

            override fun onAllDone() {
                trySend(ChipEvent.Status(R.string.tts_status_done))
                trySend(
                    if (entry != null) {
                        ChipEvent.Completed(
                            ChipPayload.Definition(
                                term = entry.term.ifBlank { word },
                                phonetic = entry.phonetic,
                                meanings = entry.meanings,
                                providerLabel = DictionaryRegistry.provider?.label
                            )
                        )
                    } else {
                        ChipEvent.Completed(
                            ChipPayload.Text(text = word, origin = ChipPayload.Text.Origin.PIPELINE)
                        )
                    }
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
        speaker.enqueue(sentences)

        awaitClose {
            speaker.stop()
            speaker.shutdown()
        }
    }
}
