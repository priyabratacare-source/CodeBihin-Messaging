package `in`.codebihin.messaging.data

import `in`.codebihin.messaging.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID

/**
 * Lightweight zero-dependency Supabase REST client (no bloated SDK) for:
 * - Uploading profile pics (`profile-pics`), chat images (`chat-media`), and files (`chat-files`)
 * - Recording & querying real-time live locations (`public.live_locations`)
 * Uses ONLY the public publishable key (never service_role secrets).
 */
object SupabaseHelper {
    private val baseUrl: String get() = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val apiKey: String get() = BuildConfig.SUPABASE_PUBLISHABLE_KEY

    data class UploadResult(val publicUrl: String, val path: String, val sizeBytes: Long)
    data class LiveLocationPoint(
        val roomId: String,
        val userId: String,
        val displayName: String,
        val latitude: Double,
        val longitude: Double,
        val active: Boolean,
        val expiresAtMs: Long,
        val updatedAtMs: Long
    )

    suspend fun uploadBytes(
        bucket: String,
        folder: String,
        fileName: String,
        mimeType: String,
        bytes: ByteArray
    ): UploadResult = withContext(Dispatchers.IO) {
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80).ifBlank { "file.bin" }
        val objectPath = "${folder.trim('/')}/${UUID.randomUUID().toString().take(8)}_$safeName"
        val endpoint = "$baseUrl/storage/v1/object/$bucket/$objectPath"

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", mimeType.ifBlank { "application/octet-stream" })
            setRequestProperty("x-upsert", "true")
            setFixedLengthStreamingMode(bytes.size)
        }
        try {
            BufferedOutputStream(conn.outputStream).use { out ->
                out.write(bytes)
                out.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                val errBody = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                throw IllegalStateException("Supabase upload failed (HTTP $code): ${errBody.take(200)}")
            }
            val publicUrl = "$baseUrl/storage/v1/object/public/$bucket/$objectPath"
            // Register file name & metadata in Firestore mediaFiles registry (non-blocking)
            runCatching {
                val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid.orEmpty()
                if (uid.isNotBlank()) {
                    com.google.firebase.firestore.FirebaseFirestore.getInstance()
                        .collection("mediaFiles")
                        .add(
                            mapOf(
                                "ownerUid" to uid,
                                "roomId" to folder.take(180),
                                "fileName" to safeName,
                                "supabaseBucket" to bucket,
                                "objectPath" to objectPath,
                                "publicUrl" to publicUrl,
                                "mimeType" to mimeType.ifBlank { "application/octet-stream" },
                                "sizeBytes" to bytes.size.toLong(),
                                "createdAtMs" to System.currentTimeMillis()
                            )
                        )
                }
            }
            UploadResult(publicUrl = publicUrl, path = objectPath, sizeBytes = bytes.size.toLong())
        } finally {
            conn.disconnect()
        }
    }

    /**
     * Lightweight audio frame uploader for LiveRelayCallEngine (skips Firestore mediaFiles logging).
     */
    suspend fun uploadCallAudioBytes(
        folder: String,
        fileName: String,
        bytes: ByteArray
    ): UploadResult = withContext(Dispatchers.IO) {
        val safeName = fileName.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80).ifBlank { "frame.m4a" }
        val objectPath = "${folder.trim('/')}/$safeName"
        val endpoint = "$baseUrl/storage/v1/object/chat-media/$objectPath"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 10000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "audio/mp4")
            setRequestProperty("x-upsert", "true")
            setFixedLengthStreamingMode(bytes.size)
        }
        try {
            BufferedOutputStream(conn.outputStream).use { out ->
                out.write(bytes)
                out.flush()
            }
            val code = conn.responseCode
            if (code !in 200..299) {
                throw IllegalStateException("Call frame upload HTTP $code")
            }
            UploadResult(
                publicUrl = "$baseUrl/storage/v1/object/public/chat-media/$objectPath",
                path = objectPath,
                sizeBytes = bytes.size.toLong()
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun upsertLiveLocation(
        roomId: String,
        userId: String,
        displayName: String,
        latitude: Double,
        longitude: Double,
        durationMinutes: Int = 30,
        active: Boolean = true
    ) = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val expires = now + durationMinutes * 60_000L
        val payload = JSONObject().apply {
            put("room_id", roomId)
            put("user_id", userId)
            put("display_name", displayName.take(80))
            put("latitude", latitude)
            put("longitude", longitude)
            put("is_active", active)
            put("expires_at_ms", expires)
            put("updated_at_ms", now)
        }.toString()

        val endpoint = "$baseUrl/rest/v1/live_locations?on_conflict=room_id,user_id"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Prefer", "resolution=merge-duplicates,return=minimal")
        }
        try {
            conn.outputStream.bufferedWriter().use { it.write(payload) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.readText().orEmpty()
                throw IllegalStateException("Location sync failed (HTTP $code): ${err.take(180)}")
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchLiveLocations(roomId: String): List<LiveLocationPoint> = withContext(Dispatchers.IO) {
        val encoded = URLEncoder.encode(roomId, "UTF-8")
        val now = System.currentTimeMillis()
        val endpoint = "$baseUrl/rest/v1/live_locations?room_id=eq.$encoded&is_active=eq.true&expires_at_ms=gt.$now"
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10000
            readTimeout = 10000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext emptyList()
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                LiveLocationPoint(
                    roomId = o.optString("room_id"),
                    userId = o.optString("user_id"),
                    displayName = o.optString("display_name"),
                    latitude = o.optDouble("latitude"),
                    longitude = o.optDouble("longitude"),
                    active = o.optBoolean("is_active", false),
                    expiresAtMs = o.optLong("expires_at_ms", 0L),
                    updatedAtMs = o.optLong("updated_at_ms", 0L)
                )
            }
        } finally {
            conn.disconnect()
        }
    }
}
