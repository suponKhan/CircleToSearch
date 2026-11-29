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

package com.akslabs.circletosearch.chip.tts

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import kotlinx.coroutines.CompletableDeferred
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Small wrapper around Android's [TextToSpeech] used by the Read Aloud chip
 * and the read-aloud overlay bar.
 *
 * Features:
 *  - lazy async init with [awaitReady];
 *  - sentence queue built by [TextSplitter]; each sentence is spoken as its
 *    own utterance and chained, so progress can be reported per sentence;
 *  - [pause] / [resume] / [stop] with callback suppression, safe to call from
 *    any thread (callbacks are marshalled to the main thread);
 *  - deterministic resource release via [shutdown].
 */
class TtsSpeaker(context: Context) : TextToSpeech.OnInitListener {

    interface Listener {
        /** Called on the main thread when sentence [index] starts playing. */
        fun onSentenceStart(index: Int, charStart: Int, charEnd: Int, text: String)

        /** Called on the main thread when the whole queue finished. */
        fun onAllDone()

        /** Called on the main thread when the engine reported an error. */
        fun onError(message: String?)
    }

    private val tts = TextToSpeech(context.applicationContext, this)
    private val ready = CompletableDeferred<Boolean>()
    private val main = Handler(Looper.getMainLooper())
    private val released = AtomicBoolean(false)

    @Volatile
    private var listener: Listener? = null

    @Volatile
    private var sentences: List<Sentence> = emptyList()

    @Volatile
    private var current: Int = 0

    @Volatile
    private var paused: Boolean = false

    override fun onInit(status: Int) {
        val ok = status == TextToSpeech.SUCCESS
        if (ok) {
            try {
                val result = tts.setLanguage(Locale.getDefault())
                if (result == TextToSpeech.LANG_MISSING_DATA ||
                    result == TextToSpeech.LANG_NOT_SUPPORTED
                ) {
                    // Keep whatever default language the engine ships with;
                    // forcing one here would break engines with limited data.
                }
            } catch (_: Exception) {
                // Engine-specific quirks must never crash the overlay.
            }
        }
        ready.complete(ok)
        installProgressListener()
    }

    /** Suspends until the engine is initialised; false when unavailable. */
    suspend fun awaitReady(): Boolean = ready.await()

    fun setListener(l: Listener) {
        listener = l
    }

    /** Replaces the queue and starts speaking from the first sentence. */
    fun enqueue(list: List<Sentence>) {
        if (released.get()) return
        sentences = list
        current = 0
        paused = false
        speakCurrent()
    }

    fun pause() {
        if (released.get() || paused) return
        paused = true
        main.post {
            try {
                tts.stop()
            } catch (_: Exception) {
            }
        }
    }

    fun resume() {
        if (released.get() || !paused) return
        paused = false
        main.post { speakCurrent() }
    }

    fun isPaused(): Boolean = paused

    /** Stops playback. The instance can be reused via [enqueue]. */
    fun stop() {
        paused = false
        main.post {
            try {
                tts.stop()
            } catch (_: Exception) {
            }
        }
    }

    /** Releases the engine. The instance must not be used afterwards. */
    fun shutdown() {
        if (!released.compareAndSet(false, true)) return
        paused = false
        try {
            tts.stop()
        } catch (_: Exception) {
        }
        try {
            tts.shutdown()
        } catch (_: Exception) {
        }
    }

    private fun installProgressListener() {
        try {
            tts.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {
                    val index = utteranceId?.removePrefix(UTTERANCE_PREFIX)?.toIntOrNull() ?: return
                    val sentence = sentences.getOrNull(index) ?: return
                    main.post {
                        if (!released.get()) {
                            listener?.onSentenceStart(index, sentence.charStart, sentence.charEnd, sentence.text)
                        }
                    }
                }

                override fun onDone(utteranceId: String?) {
                    if (paused || released.get()) return
                    val index = utteranceId?.removePrefix(UTTERANCE_PREFIX)?.toIntOrNull() ?: return
                    if (index != current) return
                    current = index + 1
                    main.post { speakCurrent() }
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                    if (released.get()) return
                    main.post { listener?.onError("TTS error on utterance $utteranceId") }
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                    if (released.get()) return
                    main.post { listener?.onError("TTS error $errorCode on utterance $utteranceId") }
                }

                override fun onStop(utteranceId: String?, interrupted: Boolean) {
                    // pause()/stop() land here; chaining resumes via resume().
                }
            })
        } catch (_: Exception) {
        }
    }

    private fun speakCurrent() {
        if (released.get() || paused) return
        val sentence = sentences.getOrNull(current)
        if (sentence == null) {
            main.post { listener?.onAllDone() }
            return
        }
        try {
            tts.speak(sentence.text, TextToSpeech.QUEUE_ADD, null, UTTERANCE_PREFIX + current)
        } catch (e: Exception) {
            main.post { listener?.onError(e.message ?: "TTS speak failed") }
        }
    }

    private companion object {
        const val UTTERANCE_PREFIX = "cts_sent_"
    }
}
