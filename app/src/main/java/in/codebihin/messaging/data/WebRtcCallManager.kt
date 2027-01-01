package `in`.codebihin.messaging.data

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.*
import org.json.JSONObject
import org.webrtc.*

/**
 * Hardened Native WebRTC Audio + Video Engine backed by Supabase `call_signals`.
 * Fixes:
 *  - Separate attachLocalRenderer / attachRemoteRenderer (never wipes the other!)
 *  - Main-thread UI & SurfaceViewRenderer dispatch
 *  - Camera1Enumerator fallback for Infinix Smart 6 HD / Android Go
 *  - AudioFocus + MODE_IN_COMMUNICATION + speakerphone routing
 *  - Free Google STUN + OpenRelay STUN/TURN fallback entries
 *  - Zero Firestore permission errors (signaling runs over Supabase HTTPS)
 */
class WebRtcCallManager(
    private val context: Context,
    private val callId: String,
    private val myUid: String,
    private val isVideo: Boolean,
    private val isCaller: Boolean,
    private val onStateText: (String) -> Unit,
    private val onRemoteVideoReady: () -> Unit,
    private val onIceFailed: () -> Unit = {}
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var prevAudioMode: Int = AudioManager.MODE_NORMAL
    private var focusRequest: AudioFocusRequest? = null

    val eglBase: EglBase = EglBase.create()
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var localAudioTrack: AudioTrack? = null
    private var localVideoTrack: VideoTrack? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null
    private var localInited = false
    private var remoteInited = false
    private var signalPollJob: Job? = null
    private var remoteSdpSet = false
    private var released = false
    private var lastSignalId = 0L
    private var offerSent = false
    private val pendingIce = mutableListOf<IceCandidate>()

    private fun postMain(block: () -> Unit) {
        if (released) return
        mainHandler.post { if (!released) block() }
    }

    fun attachLocalRenderer(local: SurfaceViewRenderer) {
        localRenderer = local
        runCatching {
            if (!localInited) {
                local.init(eglBase.eglBaseContext, null)
                localInited = true
            }
            local.setMirror(true)
            local.setEnableHardwareScaler(true)
            localVideoTrack?.addSink(local)
        }
    }

    fun attachRemoteRenderer(remote: SurfaceViewRenderer) {
        remoteRenderer = remote
        runCatching {
            if (!remoteInited) {
                remote.init(eglBase.eglBaseContext, null)
                remoteInited = true
            }
            remote.setEnableHardwareScaler(true)
            remoteVideoTrack?.addSink(remote)
        }
    }

    fun start(startMuted: Boolean, speakerOn: Boolean) {
        requestAudioFocusSafe(speakerOn)
        postMain { onStateText("Initializing media…") }

        runCatching {
            PeerConnectionFactory.initialize(
                PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                    .setEnableInternalTracer(false)
                    .createInitializationOptions()
            )
            factory = PeerConnectionFactory.builder()
                .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
                .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
                .createPeerConnectionFactory()
        }.onFailure { err ->
            postMain {
                onStateText("WebRTC init failed — switch to Live Relay")
                onIceFailed()
            }
            return
        }

        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun.relay.metered.ca:80").createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443?transport=tcp")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer()
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
            iceCandidatePoolSize = 4
        }

        peerConnection = factory?.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {
                when (s) {
                    PeerConnection.IceConnectionState.CHECKING -> postMain { onStateText("Connecting WebRTC…") }
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> postMain { onStateText("WebRTC Connected") }
                    PeerConnection.IceConnectionState.DISCONNECTED -> postMain { onStateText("Reconnecting media…") }
                    PeerConnection.IceConnectionState.FAILED -> postMain {
                        onStateText("P2P blocked by network — tap Live Relay")
                        onIceFailed()
                    }
                    else -> Unit
                }
            }
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(cand: IceCandidate?) {
                if (cand == null || released) return
                ioScope.launch {
                    runCatching {
                        val payload = JSONObject().apply {
                            put("candidate", cand.sdp)
                            put("sdpMid", cand.sdpMid ?: "")
                            put("sdpMLineIndex", cand.sdpMLineIndex)
                        }
                        CallEngineApi.sendSignal(callId, myUid, "ICE", payload)
                    }
                }
            }
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {
                val vt = stream?.videoTracks?.firstOrNull() ?: return
                attachRemoteVideoTrack(vt)
            }
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(dc: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) {
                    attachRemoteVideoTrack(track)
                }
            }
        })

        // Audio Track
        val audioConstraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("googEchoCancellation", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googNoiseSuppression", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("googAutoGainControl", "true"))
        }
        val audioSource = factory?.createAudioSource(audioConstraints)
        localAudioTrack = factory?.createAudioTrack("ARDAMSa0", audioSource)?.apply {
            setEnabled(!startMuted)
            peerConnection?.addTrack(this, listOf("ARDAMS"))
        }

        // Video Track with Camera2 -> Camera1 fallback for Infinix Smart 6 HD / Android Go
        if (isVideo) {
            setupVideoCapturer()
        }

        // Poll Supabase call_signals for peer SDP OFFER / ANSWER / ICE
        signalPollJob = ioScope.launch {
            while (isActive && !released) {
                runCatching {
                    val signals = CallEngineApi.fetchSignals(callId, lastSignalId)
                    signals.forEach { sig ->
                        if (sig.id > lastSignalId) lastSignalId = sig.id
                        if (sig.senderUid == myUid) return@forEach
                        val obj = runCatching { JSONObject(sig.payloadJson) }.getOrNull() ?: return@forEach
                        when (sig.signalType) {
                            "OFFER" -> if (!isCaller) {
                                handleRemoteOffer(obj.optString("type", "offer"), obj.optString("sdp"))
                            }
                            "ANSWER" -> if (isCaller) {
                                handleRemoteAnswer(obj.optString("type", "answer"), obj.optString("sdp"))
                            }
                            "ICE" -> {
                                val sdp = obj.optString("candidate")
                                if (sdp.isNotBlank()) {
                                    val cand = IceCandidate(
                                        obj.optString("sdpMid", ""),
                                        obj.optInt("sdpMLineIndex", 0),
                                        sdp
                                    )
                                    synchronized(pendingIce) {
                                        if (remoteSdpSet) peerConnection?.addIceCandidate(cand)
                                        else pendingIce.add(cand)
                                    }
                                }
                            }
                        }
                    }
                }
                delay(750L)
            }
        }

        if (isCaller && !offerSent) {
            offerSent = true
            createAndSendOffer()
        }
    }

    private fun attachRemoteVideoTrack(vt: VideoTrack) {
        remoteVideoTrack = vt
        postMain {
            remoteRenderer?.let { r -> runCatching { vt.addSink(r) } }
            onRemoteVideoReady()
        }
    }

    private fun setupVideoCapturer() {
        val capturer: CameraVideoCapturer? = runCatching {
            val c2 = Camera2Enumerator(context)
            val d2 = c2.deviceNames.firstOrNull { c2.isFrontFacing(it) } ?: c2.deviceNames.firstOrNull()
            if (d2 != null) c2.createCapturer(d2, null) else null
        }.getOrNull() ?: runCatching {
            val c1 = Camera1Enumerator(true)
            val d1 = c1.deviceNames.firstOrNull { c1.isFrontFacing(it) } ?: c1.deviceNames.firstOrNull()
            if (d1 != null) c1.createCapturer(d1, null) else null
        }.getOrNull()

        if (capturer != null) {
            videoCapturer = capturer
            runCatching {
                surfaceTextureHelper = SurfaceTextureHelper.create("CaptureThread", eglBase.eglBaseContext)
                val videoSource = factory?.createVideoSource(capturer.isScreencast)
                capturer.initialize(surfaceTextureHelper, context, videoSource?.capturerObserver)
                // Low-end friendly resolution & fps (smooth on Infinix Smart 6 HD)
                capturer.startCapture(480, 360, 20)
                localVideoTrack = factory?.createVideoTrack("ARDAMSv0", videoSource)?.apply {
                    setEnabled(true)
                    postMain { localRenderer?.let { addSink(it) } }
                    peerConnection?.addTrack(this, listOf("ARDAMS"))
                }
            }.onFailure {
                postMain { onStateText("Camera busy — voice only active") }
            }
        } else {
            postMain { onStateText("No camera found — voice only") }
        }
    }

    private fun createAndSendOffer() {
        val pc = peerConnection ?: return
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
        }
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                if (sdp == null || released) return
                pc.setLocalDescription(simpleSdpObserver(), sdp)
                ioScope.launch {
                    runCatching {
                        val payload = JSONObject().apply {
                            put("type", sdp.type.canonicalForm())
                            put("sdp", sdp.description)
                        }
                        CallEngineApi.sendSignal(callId, myUid, "OFFER", payload)
                    }
                }
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(e: String?) {
                postMain { onStateText("Offer failed: ${e ?: "error"}"); onIceFailed() }
            }
            override fun onSetFailure(e: String?) {}
        }, constraints)
    }

    private fun handleRemoteOffer(type: String, sdpText: String) {
        val pc = peerConnection ?: return
        if (remoteSdpSet || sdpText.isBlank()) return
        val sdp = SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdpText)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                synchronized(pendingIce) {
                    remoteSdpSet = true
                    pendingIce.forEach { pc.addIceCandidate(it) }
                    pendingIce.clear()
                }
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
                }
                pc.createAnswer(object : SdpObserver {
                    override fun onCreateSuccess(ans: SessionDescription?) {
                        if (ans == null || released) return
                        pc.setLocalDescription(simpleSdpObserver(), ans)
                        ioScope.launch {
                            runCatching {
                                val payload = JSONObject().apply {
                                    put("type", ans.type.canonicalForm())
                                    put("sdp", ans.description)
                                }
                                CallEngineApi.sendSignal(callId, myUid, "ANSWER", payload)
                                CallEngineApi.updateCallStatus(callId, "CONNECTED", CallEngineApi.ENGINE_WEBRTC)
                            }
                        }
                    }
                    override fun onSetSuccess() {}
                    override fun onCreateFailure(e: String?) {
                        postMain { onStateText("Answer failed"); onIceFailed() }
                    }
                    override fun onSetFailure(e: String?) {}
                }, constraints)
            }
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(p0: String?) {}
        }, sdp)
    }

    private fun handleRemoteAnswer(type: String, sdpText: String) {
        val pc = peerConnection ?: return
        if (remoteSdpSet || sdpText.isBlank()) return
        val sdp = SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdpText)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                synchronized(pendingIce) {
                    remoteSdpSet = true
                    pendingIce.forEach { pc.addIceCandidate(it) }
                    pendingIce.clear()
                }
            }
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(p0: String?) {}
        }, sdp)
    }

    private fun requestAudioFocusSafe(speakerOn: Boolean) {
        runCatching {
            prevAudioMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isSpeakerphoneOn = speakerOn
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build()
                    )
                    .build()
                focusRequest = req
                audioManager.requestAudioFocus(req)
            } else {
                @Suppress("DEPRECATION")
                audioManager.requestAudioFocus(null, AudioManager.STREAM_VOICE_CALL, AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            }
        }
    }

    fun setMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
    }

    fun setCameraOff(off: Boolean) {
        localVideoTrack?.setEnabled(!off)
    }

    fun setSpeaker(on: Boolean) {
        runCatching { audioManager.isSpeakerphoneOn = on }
    }

    fun switchCamera() {
        runCatching { videoCapturer?.switchCamera(null) }
    }

    fun release() {
        if (released) return
        released = true
        runCatching { signalPollJob?.cancel() }
        ioScope.cancel()
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        runCatching { surfaceTextureHelper?.dispose() }
        runCatching { localRenderer?.release() }
        runCatching { remoteRenderer?.release() }
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { eglBase.release() }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                focusRequest?.let { audioManager.abandonAudioFocusRequest(it) }
            }
            audioManager.isSpeakerphoneOn = false
            audioManager.mode = prevAudioMode
        }
    }

    private fun simpleSdpObserver() = object : SdpObserver {
        override fun onCreateSuccess(p0: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(p0: String?) {}
        override fun onSetFailure(p0: String?) {}
    }
}
