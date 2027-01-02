package `in`.codebihin.messaging.data

import `in`.codebihin.messaging.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class WalkieClip(
    val id: String,
    val roomId: String,
    val senderUid: String,
    val senderName: String,
    val senderRole: String,
    val targetType: String,
    val targetUid: String,
    val targetName: String,
    val audioUrl: String,
    val durationMs: Int,
    val createdAtMs: Long
)

data class WalkieStatus(
    val userId: String,
    val displayName: String,
    val role: String,
    val roomId: String,
    val targetType: String,
    val targetUid: String,
    val isSpeaking: Boolean,
    val pingTargetUid: String,
    val pingAtMs: Long,
    val updatedAtMs: Long
)

/**
 * Supabase-backed Walkie-Talkie / Push-to-Talk API (100% Free tier).
 * Uses ONLY the public publishable key.
 */
object WalkieApi {
    private val baseUrl: String get() = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val apiKey: String get() = BuildConfig.SUPABASE_PUBLISHABLE_KEY

    suspend fun fetchRecentClips(limit: Int = 30): List<WalkieClip> = withContext(Dispatchers.IO) {
        val url = "$baseUrl/rest/v1/walkie_clips?order=created_at_ms.desc&limit=$limit"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext emptyList()
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                WalkieClip(
                    id = o.optString("id"),
                    roomId = o.optString("room_id", "control_room"),
                    senderUid = o.optString("sender_uid"),
                    senderName = o.optString("sender_name", "User"),
                    senderRole = o.optString("sender_role", "USER"),
                    targetType = o.optString("target_type", "OWNER"),
                    targetUid = o.optString("target_uid", "OWNER"),
                    targetName = o.optString("target_name", "Owner"),
                    audioUrl = o.optString("audio_url"),
                    durationMs = o.optInt("duration_ms", 0),
                    createdAtMs = o.optLong("created_at_ms", 0L)
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun insertClip(
        roomId: String,
        senderUid: String,
        senderName: String,
        senderRole: String,
        targetType: String,
        targetUid: String,
        targetName: String,
        audioUrl: String,
        durationMs: Int
    ) = withContext(Dispatchers.IO) {
        val payload = JSONObject().apply {
            put("room_id", roomId)
            put("sender_uid", senderUid)
            put("sender_name", senderName.ifBlank { "User" }.take(80))
            put("sender_role", senderRole)
            put("target_type", targetType)
            put("target_uid", targetUid)
            put("target_name", targetName.ifBlank { targetUid }.take(80))
            put("audio_url", audioUrl)
            put("duration_ms", durationMs.coerceAtLeast(100))
            put("created_at_ms", System.currentTimeMillis())
        }.toString()

        val conn = (URL("$baseUrl/rest/v1/walkie_clips").openConnection() as HttpURLConnection).apply {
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
                throw IllegalStateException("Clip send failed (HTTP ${conn.responseCode}): ${err.take(140)}")
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun upsertStatus(
        userId: String,
        displayName: String,
        role: String,
        roomId: String,
        targetType: String,
        targetUid: String,
        isSpeaking: Boolean,
        pingTargetUid: String? = null,
        pingAtMs: Long? = null
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val payload = JSONObject().apply {
            put("user_id", userId)
            put("display_name", displayName.ifBlank { "User" }.take(80))
            put("role", role)
            put("room_id", roomId)
            put("target_type", targetType)
            put("target_uid", targetUid)
            put("is_speaking", isSpeaking)
            if (pingTargetUid != null) put("ping_target_uid", pingTargetUid)
            if (pingAtMs != null) put("ping_at_ms", pingAtMs)
            put("updated_at_ms", now)
        }.toString()

        val conn = (URL("$baseUrl/rest/v1/walkie_status?on_conflict=user_id").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Prefer", "resolution=merge-duplicates,return=minimal")
        }
        try {
            conn.outputStream.bufferedWriter().use { it.write(payload) }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchStatuses(): List<WalkieStatus> = withContext(Dispatchers.IO) {
        val conn = (URL("$baseUrl/rest/v1/walkie_status?order=updated_at_ms.desc&limit=40").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext emptyList()
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                WalkieStatus(
                    userId = o.optString("user_id"),
                    displayName = o.optString("display_name", "User"),
                    role = o.optString("role", "USER"),
                    roomId = o.optString("room_id", "control_room"),
                    targetType = o.optString("target_type", "OWNER"),
                    targetUid = o.optString("target_uid", "OWNER"),
                    isSpeaking = o.optBoolean("is_speaking", false),
                    pingTargetUid = o.optString("ping_target_uid", ""),
                    pingAtMs = o.optLong("ping_at_ms", 0L),
                    updatedAtMs = o.optLong("updated_at_ms", 0L)
                )
            }
        } finally {
            conn.disconnect()
        }
    }
}
