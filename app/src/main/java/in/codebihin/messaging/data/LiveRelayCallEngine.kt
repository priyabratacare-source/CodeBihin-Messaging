package `in`.codebihin.messaging.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.*
import java.io.File
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Fallback Zero-Fail Calling Engine: Hands-free Two-Way Duplex Audio Relay over Supabase.
 * Uses AudioSource.MIC + USAGE_MEDIA + AudioManager.MODE_NORMAL so speaker/earpiece output
 * never gets silenced by Unisoc/Infinix Smart 6 HD SCO routing bugs.
 */
class LiveRelayCallEngine(
    private val context: Context,
    private val callId: String,
    private val myUid: String,
    private val onStateText: (String) -> Unit
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var prevAudioMode = AudioManager.MODE_NORMAL
    private var focusRequest: AudioFocusRequest? = null

    @Volatile private var running = false
    @Volatile private var muted = false
    @Volatile private var speakerOn = true
    private var txJob: Job? = null
    private var rxJob: Job? = null
    private var playJob: Job? = null
    private var activeRecorder: MediaRecorder? = null
    private var activePlayer: MediaPlayer? = null
    private var lastFrameId = 0L
    private var txSeq = 0L
    private val playQueue = ConcurrentLinkedQueue<String>()

    private fun postStatus(text: String) {
        mainHandler.post { if (running) onStateText(text) }
    }

    private fun requestCallAudioFocus() {
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(null, AudioManager.STREAM_MUSIC, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        }
    }

    fun start(startMuted: Boolean, defaultSpeaker: Boolean) {
        if (running) return
        running = true
        muted = startMuted
        speakerOn = defaultSpeaker
        runCatching {
            prevAudioMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_NORMAL
            audioManager.isSpeakerphoneOn = defaultSpeaker
            val maxVol = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            val curVol = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            if (curVol < maxVol / 2) {
                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, (maxVol * 0.78f).toInt(), 0)
            }
        }
        requestCallAudioFocus()
        postStatus("Live Relay Audio Active")

        // TX Loop: continuous 1.4s lightweight AAC/M4A voice frames
        txJob = scope.launch {
            while (isActive && running) {
                if (muted) {
                    delay(200L)
                    continue
                }
                val file = File(context.cacheDir, "calltx_${System.currentTimeMillis()}.m4a")
                val recErr = runCatching {
                    val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context)
                    else @Suppress("DEPRECATION") MediaRecorder()
                    mr.setAudioSource(MediaRecorder.AudioSource.MIC)
                    mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    mr.setAudioSamplingRate(16000)
                    mr.setAudioEncodingBitRate(32000)
                    mr.setOutputFile(file.absolutePath)
                    mr.prepare()
                    mr.start()
                    activeRecorder = mr
                    null
                }.exceptionOrNull()

                if (recErr != null) {
                    postStatus("Mic busy: ${recErr.localizedMessage?.take(36) ?: "retrying"}")
                    runCatching { activeRecorder?.release() }
                    activeRecorder = null
                    delay(700L)
                    continue
                }

                delay(1400L)
                runCatching { activeRecorder?.stop() }
                runCatching { activeRecorder?.release() }
                activeRecorder = null

                if (running && !muted && file.exists() && file.length() > 350L) {
                    val bytes = runCatching { file.readBytes() }.getOrNull()
                    file.delete()
                    if (bytes != null && bytes.isNotEmpty()) {
                        val seqNow = ++txSeq
                        launch {
                            runCatching {
                                val up = SupabaseHelper.uploadCallAudioBytes(
                                    folder = "calls/$callId",
                                    fileName = "f_${myUid.take(6)}_$seqNow.m4a",
                                    bytes = bytes
                                )
                                CallEngineApi.insertAudioFrame(
                                    callId = callId,
                                    senderUid = myUid,
                                    seq = seqNow,
                                    audioUrl = up.publicUrl,
                                    durationMs = 1400
                                )
                            }.onFailure {
                                postStatus("Audio send issue — retrying")
                            }
                        }
                    }
                } else {
                    file.delete()
                }
            }
        }

        // RX Poll Loop: fetch peer voice frames immediately
        rxJob = scope.launch {
            while (isActive && running) {
                runCatching {
                    val frames = CallEngineApi.fetchAudioFrames(callId, lastFrameId)
                    frames.forEach { f ->
                        if (f.id > lastFrameId) lastFrameId = f.id
                        if (f.senderUid != myUid && f.audioUrl.startsWith("https://")) {
                            playQueue.offer(f.audioUrl)
                            postStatus("Receiving peer audio…")
                        }
                    }
                }
                delay(450L)
            }
        }

        // Playback Loop: loud, crisp sequential USAGE_MEDIA output
        playJob = scope.launch {
            while (isActive && running) {
                val url = playQueue.poll()
                if (url == null) {
                    delay(100L)
                    continue
                }
                val done = CompletableDeferred<Unit>()
                val mp = MediaPlayer()
                activePlayer = mp
                val started = runCatching {
                    mp.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    mp.setVolume(1.0f, 1.0f)
                    mp.setDataSource(url)
                    mp.setOnPreparedListener {
                        it.setVolume(1.0f, 1.0f)
                        it.start()
                    }
                    mp.setOnCompletionListener { done.complete(Unit) }
                    mp.setOnErrorListener { _, _, _ ->
                        postStatus("Audio decode retry")
                        done.complete(Unit)
                        true
                    }
                    mp.prepareAsync()
                    true
                }.getOrDefault(false)

                if (started) {
                    withTimeoutOrNull(3500L) { done.await() }
                }
                runCatching { mp.release() }
                activePlayer = null
            }
        }
    }

    fun setMuted(value: Boolean) {
        muted = value
    }

    fun setSpeaker(on: Boolean) {
        speakerOn = on
        runCatching {
            audioManager.mode = AudioManager.MODE_NORMAL
            audioManager.isSpeakerphoneOn = on
        }
    }

    fun release() {
        running = false
        runCatching { txJob?.cancel() }
        runCatching { rxJob?.cancel() }
        runCatching { playJob?.cancel() }
        runCatching { activeRecorder?.stop() }
        runCatching { activeRecorder?.release() }
        activeRecorder = null
        runCatching { activePlayer?.release() }
        activePlayer = null
        playQueue.clear()
        scope.cancel()
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            }
            audioManager.isSpeakerphoneOn = false
            audioManager.mode = prevAudioMode
        }
    }
}
