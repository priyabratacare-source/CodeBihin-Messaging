package `in`.codebihin.messaging.data

import android.content.Context
import android.media.AudioManager
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import org.webrtc.*

/**
 * Real WebRTC Audio + Video Engine backed by Firestore SDP & ICE signaling (`calls/{callId}`).
 * Compatible with `web-chat.js` WebRTC calls.
 */
class WebRtcCallManager(
    private val context: Context,
    private val callId: String,
    private val isVideo: Boolean,
    private val isCaller: Boolean,
    private val onStateText: (String) -> Unit,
    private val onRemoteVideoReady: () -> Unit
) {
    private val db = FirebaseFirestore.getInstance()
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var prevAudioMode: Int = AudioManager.MODE_NORMAL

    val eglBase: EglBase = EglBase.create()
    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var localAudioTrack: AudioTrack? = null
    private var localVideoTrack: VideoTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null
    private var iceListener: ListenerRegistration? = null
    private var remoteSdpSet = false
    private val pendingIce = mutableListOf<IceCandidate>()

    fun attachRenderers(local: SurfaceViewRenderer?, remote: SurfaceViewRenderer?) {
        localRenderer = local
        remoteRenderer = remote
        runCatching {
            local?.init(eglBase.eglBaseContext, null)
            local?.setMirror(true)
            local?.setEnableHardwareScaler(true)
            localVideoTrack?.addSink(local)
        }
        runCatching {
            remote?.init(eglBase.eglBaseContext, null)
            remote?.setEnableHardwareScaler(true)
        }
    }

    fun start(startMuted: Boolean, speakerOn: Boolean) {
        runCatching {
            prevAudioMode = audioManager.mode
            audioManager.mode = AudioManager.MODE_IN_COMMUNICATION
            audioManager.isSpeakerphoneOn = speakerOn
        }

        PeerConnectionFactory.initialize(
            PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
        )
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true))
            .setVideoDecoderFactory(DefaultVideoDecoderFactory(eglBase.eglBaseContext))
            .createPeerConnectionFactory()

        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun2.l.google.com:19302").createIceServer()
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        val outCol = db.collection("calls").document(callId)
            .collection(if (isCaller) "offerCandidates" else "answerCandidates")
        val inCol = db.collection("calls").document(callId)
            .collection(if (isCaller) "answerCandidates" else "offerCandidates")

        peerConnection = factory?.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {
                when (s) {
                    PeerConnection.IceConnectionState.CONNECTED,
                    PeerConnection.IceConnectionState.COMPLETED -> onStateText("Connected (Audio/Video Live)")
                    PeerConnection.IceConnectionState.DISCONNECTED -> onStateText("Reconnecting media…")
                    PeerConnection.IceConnectionState.FAILED -> onStateText("Connection lost — retrying…")
                    else -> Unit
                }
            }
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(cand: IceCandidate?) {
                if (cand == null) return
                outCol.add(
                    mapOf(
                        "candidate" to cand.sdp,
                        "sdpMid" to (cand.sdpMid ?: ""),
                        "sdpMLineIndex" to cand.sdpMLineIndex
                    )
                )
            }
            override fun onIceCandidatesRemoved(c: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {
                stream?.videoTracks?.firstOrNull()?.let { vt ->
                    remoteRenderer?.let { vt.addSink(it) }
                    onRemoteVideoReady()
                }
            }
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(dc: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) {
                    remoteRenderer?.let { track.addSink(it) }
                    onRemoteVideoReady()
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

        // Video Track
        if (isVideo) {
            val enumerator = Camera2Enumerator(context)
            val deviceName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
                ?: enumerator.deviceNames.firstOrNull()
            if (deviceName != null) {
                videoCapturer = enumerator.createCapturer(deviceName, null)
                surfaceTextureHelper = SurfaceTextureHelper.create("CaptureThread", eglBase.eglBaseContext)
                val videoSource = factory?.createVideoSource(videoCapturer!!.isScreencast)
                videoCapturer?.initialize(surfaceTextureHelper, context, videoSource?.capturerObserver)
                runCatching { videoCapturer?.startCapture(640, 480, 24) }
                localVideoTrack = factory?.createVideoTrack("ARDAMSv0", videoSource)?.apply {
                    setEnabled(true)
                    localRenderer?.let { addSink(it) }
                    peerConnection?.addTrack(this, listOf("ARDAMS"))
                }
            }
        }

        iceListener = inCol.addSnapshotListener { snap, _ ->
            snap?.documentChanges?.forEach { chg ->
                val d = chg.document.data
                val sdp = d["candidate"] as? String ?: return@forEach
                val mid = d["sdpMid"] as? String ?: ""
                val idx = (d["sdpMLineIndex"] as? Number)?.toInt() ?: 0
                val cand = IceCandidate(mid, idx, sdp)
                if (remoteSdpSet) {
                    peerConnection?.addIceCandidate(cand)
                } else {
                    pendingIce.add(cand)
                }
            }
        }

        if (isCaller) {
            createAndSendOffer()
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
                if (sdp == null) return
                pc.setLocalDescription(simpleSdpObserver(), sdp)
                db.collection("calls").document(callId).update(
                    "offer", mapOf("type" to sdp.type.canonicalForm(), "sdp" to sdp.description)
                )
            }
            override fun onSetSuccess() {}
            override fun onCreateFailure(e: String?) {}
            override fun onSetFailure(e: String?) {}
        }, constraints)
    }

    fun onRemoteOfferReceived(type: String, sdpText: String) {
        val pc = peerConnection ?: return
        if (remoteSdpSet) return
        val sdp = SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdpText)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                remoteSdpSet = true
                pendingIce.forEach { pc.addIceCandidate(it) }
                pendingIce.clear()
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
                }
                pc.createAnswer(object : SdpObserver {
                    override fun onCreateSuccess(ans: SessionDescription?) {
                        if (ans == null) return
                        pc.setLocalDescription(simpleSdpObserver(), ans)
                        db.collection("calls").document(callId).update(
                            mapOf(
                                "answer" to mapOf("type" to ans.type.canonicalForm(), "sdp" to ans.description),
                                "status" to "CONNECTED",
                                "updatedAtMs" to System.currentTimeMillis()
                            )
                        )
                    }
                    override fun onSetSuccess() {}
                    override fun onCreateFailure(e: String?) {}
                    override fun onSetFailure(e: String?) {}
                }, constraints)
            }
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(p0: String?) {}
        }, sdp)
    }

    fun onRemoteAnswerReceived(type: String, sdpText: String) {
        val pc = peerConnection ?: return
        if (remoteSdpSet) return
        val sdp = SessionDescription(SessionDescription.Type.fromCanonicalForm(type), sdpText)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onSetSuccess() {
                remoteSdpSet = true
                pendingIce.forEach { pc.addIceCandidate(it) }
                pendingIce.clear()
            }
            override fun onCreateSuccess(p0: SessionDescription?) {}
            override fun onCreateFailure(p0: String?) {}
            override fun onSetFailure(p0: String?) {}
        }, sdp)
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
        runCatching { iceListener?.remove() }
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
