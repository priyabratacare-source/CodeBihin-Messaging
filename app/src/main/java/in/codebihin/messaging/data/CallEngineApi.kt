package `in`.codebihin.messaging.data

import `in`.codebihin.messaging.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * 100% Free Supabase-backed multi-engine Call Signaling & Live Duplex Audio Relay API.
 * Uses the exact same reliable HTTPS architecture as WalkieApi so calls work on every
 * Android device (including Infinix Smart 6 HD / Jio / Airtel CGNAT) with zero Firestore
 * permission failures.
 *
 * Supported engines:
 *  - "RELAY": Live two-way duplex AAC/M4A chunk relay over Supabase (zero NAT failure!)
 *  - "WEBRTC": Native WebRTC audio/video using Supabase call_signals for SDP/ICE
 *  - "HD_ROOM": Free Jitsi SFU room bridge (meet.ffmuc.net) for multi-party/HD video
 */
object CallEngineApi {
    private val baseUrl: String get() = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val apiKey: String get() = BuildConfig.SUPABASE_PUBLISHABLE_KEY

    const val ENGINE_VDO = "VDO"
    const val ENGINE_RELAY = "RELAY"
    const val ENGINE_WEBRTC = "WEBRTC"
    const val ENGINE_HD_ROOM = "HD_ROOM"

    data class CallSession(
        val callId: String,
        val callerUid: String,
        val callerName: String,
        val calleeUid: String,
        val calleeName: String,
        val isVideo: Boolean,
        val engine: String,
        val status: String,
        val roomUrl: String,
        val createdAtMs: Long,
        val updatedAtMs: Long
    )

    data class CallSignal(
        val id: Long,
        val callId: String,
        val senderUid: String,
        val signalType: String,
        val payloadJson: String,
        val createdAtMs: Long
    )

    data class CallAudioFrame(
        val id: Long,
        val callId: String,
        val senderUid: String,
        val seq: Long,
        val audioUrl: String,
        val durationMs: Int,
        val createdAtMs: Long
    )

    fun vdoRoomUrl(callId: String, isVideo: Boolean, label: String = "User"): String {
        val clean = callId.replace(Regex("[^a-zA-Z0-9]"), "").take(28).ifBlank { "room" }
        val safeLabel = URLEncoder.encode(label.trim().take(24).ifBlank { "User" }, "UTF-8")
        val mode = if (isVideo) "&quality=1&fps=24" else "&novideo&ad=1"
        return "https://vdo.ninja/?room=cb_$clean&autostart&cleanoutput&label=$safeLabel&meshcast=0&noap=0$mode"
    }

    fun hdRoomUrl(callId: String): String {
        val clean = callId.replace(Regex("[^a-zA-Z0-9]"), "").take(28).ifBlank { "room" }
        return "https://meet.ffmuc.net/CodeBihin_$clean"
    }

    suspend fun startCall(
        callerUid: String,
        callerName: String,
        calleeUid: String,
        calleeName: String,
        isVideo: Boolean,
        engine: String = ENGINE_VDO
    ): String = withContext(Dispatchers.IO) {
        val callId = "cb_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}"
        val now = System.currentTimeMillis()
        val roomUrl = vdoRoomUrl(callId, isVideo, callerName)
        val payload = JSONObject().apply {
            put("call_id", callId)
            put("caller_uid", callerUid)
            put("caller_name", callerName.ifBlank { "CodeBihin User" }.take(80))
            put("callee_uid", calleeUid)
            put("callee_name", calleeName.ifBlank { "CodeBihin User" }.take(80))
            put("is_video", isVideo)
            put("engine", engine)
            put("status", "RINGING")
            put("room_url", roomUrl)
            put("created_at_ms", now)
            put("updated_at_ms", now)
        }.toString()

        val conn = (URL("$baseUrl/rest/v1/call_sessions").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Prefer", "return=minimal")
        }
        try {
            conn.outputStream.bufferedWriter().use { it.write(payload) }
            if (conn.responseCode !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                throw IllegalStateException("Call start failed (HTTP ${conn.responseCode}): ${err.take(140)}")
            }
        } finally {
            conn.disconnect()
        }

        // Best-effort mirror to Firestore so legacy clients also see it (non-fatal)
        runCatching {
            com.google.firebase.firestore.FirebaseFirestore.getInstance()
                .collection("calls").document(callId).set(
                    mapOf(
                        "callId" to callId,
                        "callerUid" to callerUid,
                        "callerName" to callerName.ifBlank { "CodeBihin User" },
                        "calleeUid" to calleeUid,
                        "calleeName" to calleeName.ifBlank { "CodeBihin User" },
                        "isVideo" to isVideo,
                        "engine" to engine,
                        "status" to "RINGING",
                        "roomUrl" to roomUrl,
                        "createdAtMs" to now
                    )
                )
        }
        callId
    }

    suspend fun updateCallStatus(
        callId: String,
        status: String,
        engine: String? = null
    ) = withContext(Dispatchers.IO) {
        val enc = URLEncoder.encode(callId, "UTF-8")
        val payload = JSONObject().apply {
            put("status", status)
            if (!engine.isNullOrBlank()) put("engine", engine)
            put("updated_at_ms", System.currentTimeMillis())
        }.toString()
        val conn = (URL("$baseUrl/rest/v1/call_sessions?call_id=eq.$enc").openConnection() as HttpURLConnection).apply {
            requestMethod = "PATCH"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Prefer", "return=minimal")
        }
        try {
            conn.outputStream.bufferedWriter().use { it.write(payload) }
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchSession(callId: String): CallSession? = withContext(Dispatchers.IO) {
        val enc = URLEncoder.encode(callId, "UTF-8")
        val conn = (URL("$baseUrl/rest/v1/call_sessions?call_id=eq.$enc&limit=1").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 7000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext null
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            if (arr.length() == 0) return@withContext null
            parseSession(arr.getJSONObject(0))
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchIncomingCalls(calleeUid: String): List<CallSession> = withContext(Dispatchers.IO) {
        val enc = URLEncoder.encode(calleeUid, "UTF-8")
        val sinceMs = System.currentTimeMillis() - 90_000L
        val url = "$baseUrl/rest/v1/call_sessions?callee_uid=eq.$enc&status=eq.RINGING&created_at_ms=gte.$sinceMs&order=created_at_ms.desc&limit=5"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 7000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext emptyList()
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            (0 until arr.length()).mapNotNull { i ->
                arr.optJSONObject(i)?.let { parseSession(it) }
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun sendSignal(
        callId: String,
        senderUid: String,
        signalType: String,
        payload: JSONObject
    ) = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("call_id", callId)
            put("sender_uid", senderUid)
            put("signal_type", signalType)
            put("payload", payload)
            put("created_at_ms", System.currentTimeMillis())
        }.toString()
        val conn = (URL("$baseUrl/rest/v1/call_signals").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Prefer", "return=minimal")
        }
        try {
            conn.outputStream.bufferedWriter().use { it.write(body) }
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchSignals(callId: String, afterId: Long): List<CallSignal> = withContext(Dispatchers.IO) {
        val enc = URLEncoder.encode(callId, "UTF-8")
        val url = "$baseUrl/rest/v1/call_signals?call_id=eq.$enc&id=gt.$afterId&order=id.asc&limit=80"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 7000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext emptyList()
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                CallSignal(
                    id = o.optLong("id", 0L),
                    callId = o.optString("call_id"),
                    senderUid = o.optString("sender_uid"),
                    signalType = o.optString("signal_type"),
                    payloadJson = o.optJSONObject("payload")?.toString().orEmpty(),
                    createdAtMs = o.optLong("created_at_ms", 0L)
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun insertAudioFrame(
        callId: String,
        senderUid: String,
        seq: Long,
        audioUrl: String,
        durationMs: Int
    ) = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("call_id", callId)
            put("sender_uid", senderUid)
            put("seq", seq)
            put("audio_url", audioUrl)
            put("duration_ms", durationMs.coerceAtLeast(300))
            put("created_at_ms", System.currentTimeMillis())
        }.toString()
        val conn = (URL("$baseUrl/rest/v1/call_audio_frames").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Prefer", "return=minimal")
        }
        try {
            conn.outputStream.bufferedWriter().use { it.write(body) }
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchAudioFrames(callId: String, afterId: Long): List<CallAudioFrame> = withContext(Dispatchers.IO) {
        val enc = URLEncoder.encode(callId, "UTF-8")
        val url = "$baseUrl/rest/v1/call_audio_frames?call_id=eq.$enc&id=gt.$afterId&order=id.asc&limit=40"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 7000
            readTimeout = 7000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext emptyList()
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                CallAudioFrame(
                    id = o.optLong("id", 0L),
                    callId = o.optString("call_id"),
                    senderUid = o.optString("sender_uid"),
                    seq = o.optLong("seq", 0L),
                    audioUrl = o.optString("audio_url"),
                    durationMs = o.optInt("duration_ms", 1500),
                    createdAtMs = o.optLong("created_at_ms", 0L)
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun parseSession(o: JSONObject): CallSession = CallSession(
        callId = o.optString("call_id"),
        callerUid = o.optString("caller_uid"),
        callerName = o.optString("caller_name", "CodeBihin User"),
        calleeUid = o.optString("callee_uid"),
        calleeName = o.optString("callee_name", "CodeBihin User"),
        isVideo = o.optBoolean("is_video", false),
        engine = o.optString("engine", ENGINE_RELAY),
        status = o.optString("status", "RINGING"),
        roomUrl = o.optString("room_url", hdRoomUrl(o.optString("call_id"))),
        createdAtMs = o.optLong("created_at_ms", 0L),
        updatedAtMs = o.optLong("updated_at_ms", 0L)
    )
}
