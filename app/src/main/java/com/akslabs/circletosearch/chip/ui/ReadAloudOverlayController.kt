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

import android.content.Context
import android.graphics.Bitmap
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import com.akslabs.circletosearch.R
import com.akslabs.circletosearch.chip.tts.Sentence
import com.akslabs.circletosearch.chip.tts.TextSplitter
import com.akslabs.circletosearch.chip.tts.TtsSpeaker
import com.akslabs.circletosearch.ocr.TesseractEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * The Read Aloud overlay bar (M4 UX): a small floating panel that runs the
 * OCR -> TTS chain on the selected bitmap and shows the sentence currently
 * being spoken (karaoke highlight v1; screen punch-out highlighting is the
 * M5 polish step).
 *
 * Built with classic Views (no Compose) so it can be hosted anywhere: the
 * overlay Activity's compose tree via AndroidView (see [ReadAloudBar]), a
 * WindowManager floating view from the accessibility service, or tests.
 *
 * Buttons: play/pause (context sensitive, replays after Done) and stop.
 */
class ReadAloudOverlayController(
    context: Context,
    private val bitmap: Bitmap?,
    private val onDismissed: () -> Unit = {}
) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val main = Handler(Looper.getMainLooper())

    private var speaker: TtsSpeaker? = null
    private var sentences: List<Sentence> = emptyList()
    private var runJob: Job? = null
    private var autoDismiss: Runnable? = null
    private var finished = false
    private var released = false

    private lateinit var statusText: TextView
    private lateinit var sentenceText: TextView
    private lateinit var playPauseButton: ImageButton

    /** The floating bar; add it wherever the host wants it. */
    val barView: View = buildBar(context)

    init {
        startRun()
    }

    /** Cancels playback, OCR and any pending callbacks; safe to call twice. */
    fun release() {
        if (released) return
        released = true
        cancelAutoDismiss()
        runJob?.cancel()
        speaker?.stop()
        speaker?.shutdown()
        speaker = null
        scope.cancel()
    }

    // -- internals ---------------------------------------------------------

    private fun startRun() {
        if (bitmap == null) {
            setStatus(appContext.getString(R.string.tts_error_no_text))
            return
        }
        setStatus(appContext.getString(R.string.chip_status_ocr_running))
        runJob = scope.launch {
            val text = withContext(Dispatchers.Default) {
                TesseractEngine.extractText(appContext, bitmap)
            }.joinToString("\n") { it.fullText }

            if (text.isBlank()) {
                setStatus(appContext.getString(R.string.tts_error_no_text))
                return@launch
            }

            sentences = TextSplitter.split(text)
            val sp = TtsSpeaker(appContext)
            speaker = sp
            try {
                if (!sp.awaitReady()) {
                    setStatus(appContext.getString(R.string.tts_error_unavailable))
                    return@launch
                }

                sp.setListener(object : TtsSpeaker.Listener {
                    override fun onSentenceStart(index: Int, charStart: Int, charEnd: Int, text: String) {
                        sentenceText.text = text
                        setStatus(appContext.getString(R.string.tts_status_reading))
                        setPlayPauseIcon(playing = true)
                    }

                    override fun onAllDone() {
                        finished = true
                        sentenceText.text = ""
                        setStatus(appContext.getString(R.string.tts_status_done))
                        setPlayPauseIcon(playing = false)
                        scheduleAutoDismiss()
                    }

                    override fun onError(message: String?) {
                        setStatus(appContext.getString(R.string.tts_error_unavailable))
                        setPlayPauseIcon(playing = false)
                    }
                })

                setPlayPauseIcon(playing = true)
                sp.enqueue(sentences)
            } catch (e: CancellationException) {
                sp.shutdown()
                throw e
            }
        }
    }

    private fun togglePlayPause() {
        val sp = speaker ?: return
        if (finished) {
            // Replay from the beginning.
            finished = false
            cancelAutoDismiss()
            setStatus(appContext.getString(R.string.tts_status_reading))
            setPlayPauseIcon(playing = true)
            sp.enqueue(sentences)
        } else if (sp.isPaused()) {
            sp.resume()
            setStatus(appContext.getString(R.string.tts_status_reading))
            setPlayPauseIcon(playing = true)
        } else {
            sp.pause()
            setStatus(appContext.getString(R.string.tts_status_paused))
            setPlayPauseIcon(playing = false)
        }
    }

    private fun stopPlayback() {
        cancelAutoDismiss()
        speaker?.stop()
        onDismissed()
    }

    private fun setStatus(text: String) {
        if (this::statusText.isInitialized) {
            statusText.text = text
        }
    }

    private fun setPlayPauseIcon(playing: Boolean) {
        if (!this::playPauseButton.isInitialized) return
        playPauseButton.setImageResource(
            if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
        playPauseButton.contentDescription = appContext.getString(
            if (playing) R.string.cd_read_aloud_pause else R.string.cd_read_aloud_play
        )
    }

    private fun scheduleAutoDismiss() {
        cancelAutoDismiss()
        val r = Runnable {
            if (!released) onDismissed()
        }
        autoDismiss = r
        main.postDelayed(r, 2500L)
    }

    private fun cancelAutoDismiss() {
        autoDismiss?.let { main.removeCallbacks(it) }
        autoDismiss = null
    }

    private fun buildBar(context: Context): View {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        statusText = TextView(context).apply {
            setTextColor(0xFF9AA0A6.toInt())
            textSize = 11f
        }

        sentenceText = TextView(context).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 14f
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }

        playPauseButton = ImageButton(context).apply {
            setImageResource(android.R.drawable.ic_media_pause)
            background = null
            contentDescription = context.getString(R.string.cd_read_aloud_pause)
            setOnClickListener { togglePlayPause() }
        }

        val stopButton = ImageButton(context).apply {
            setImageResource(android.R.drawable.ic_menu_close_clear_cancel)
            background = null
            contentDescription = context.getString(R.string.cd_read_aloud_stop)
            setOnClickListener { stopPlayback() }
        }

        playPauseButton.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))
        stopButton.layoutParams = LinearLayout.LayoutParams(dp(44), dp(44))

        val textColumn = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(12), 0)
            addView(statusText)
            addView(sentenceText)
        }
        textColumn.layoutParams =
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(playPauseButton)
            addView(textColumn)
            addView(stopButton)
        }

        return LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
            background = GradientDrawable().apply {
                cornerRadius = 28f * density
                setColor(0xF2181A1C.toInt())
            }
            elevation = 8f * density
            addView(row)
        }
    }
}
