package `in`.codebihin.messaging.data

import android.content.Context
import android.media.AudioAttributes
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
 * Alternative Zero-Fail Calling Engine: Hands-free Two-Way Duplex Audio Relay over Supabase.
 * Uses the exact same HTTPS transport that already works reliably on Infinix Smart 6 HD & Indian
 * mobile CGNAT (Jio/Airtel/Vi) where direct WebRTC P2P gets blocked.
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

    fun start(startMuted: Boolean, defaultSpeaker: Boolean) {
        if (running) return
        running = true
        muted = startMuted
        speakerOn = defaultSpeaker
        runCatching {
            prevAudioMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isSpeakerphoneOn = defaultSpeaker
        }
        postStatus("Live Relay Connected (HD Duplex)")

        // TX Loop: continuous 1.6s lightweight AAC/M4A voice frames (~5 KB each)
        txJob = scope.launch {
            while (isActive && running) {
                if (muted) {
                    delay(250L)
                    continue
                }
                val file = File(context.cacheDir, "calltx_${System.currentTimeMillis()}.m4a")
                val recOk = runCatching {
                    val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context)
                    else @Suppress("DEPRECATION") MediaRecorder()
                    mr.setAudioSource(MediaRecorder.AudioSource.VOICE_COMMUNICATION)
                    mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                    mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                    mr.setAudioSamplingRate(16000)
                    mr.setAudioEncodingBitRate(24000)
                    mr.setOutputFile(file.absolutePath)
                    mr.prepare()
                    mr.start()
                    activeRecorder = mr
                    true
                }.getOrDefault(false)

                if (!recOk) {
                    runCatching { activeRecorder?.release() }
                    activeRecorder = null
                    delay(500L)
                    continue
                }

                delay(1600L)
                runCatching { activeRecorder?.stop() }
                runCatching { activeRecorder?.release() }
                activeRecorder = null

                if (running && !muted && file.exists() && file.length() > 400L) {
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
                                    durationMs = 1600
                                )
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
                        }
                    }
                }
                delay(550L)
            }
        }

        // Playback Loop: seamless sequential audio output
        playJob = scope.launch {
            while (isActive && running) {
                val url = playQueue.poll()
                if (url == null) {
                    delay(120L)
                    continue
                }
                val done = CompletableDeferred<Unit>()
                val mp = MediaPlayer()
                activePlayer = mp
                val started = runCatching {
                    mp.setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    mp.setDataSource(url)
                    mp.setOnPreparedListener { it.start() }
                    mp.setOnCompletionListener { done.complete(Unit) }
                    mp.setOnErrorListener { _, _, _ -> done.complete(Unit); true }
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
        runCatching { audioManager.isSpeakerphoneOn = on }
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
            audioManager.isSpeakerphoneOn = false
            audioManager.mode = prevAudioMode
        }
    }
}
