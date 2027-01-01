package `in`.codebihin.messaging.data

import android.content.Context
import `in`.codebihin.messaging.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class AppReleaseInfo(
    val id: String,
    val versionLabel: String,
    val releaseSeq: Long,
    val changesCount: Int,
    val changeSummary: String,
    val changedParts: List<String>,
    val configSnapshotJson: String,
    val screensSnapshotJson: String,
    val apkUrl: String,
    val apkVersionCode: Int,
    val mandatory: Boolean,
    val publishedAtMs: Long,
    val fileSizeBytes: Long = 0L,
    val sha256: String = "",
    val changedFiles: List<String> = emptyList(),
    val unchangedEntriesCount: Int = 0,
    val totalEntriesCount: Int = 0,
    val patches: List<DeltaPatchInfo> = emptyList()
)

/**
 * Supabase REST client for Owner-sent notifications and live OTA App Releases.
 * Uses the EXACT same zero-dependency HTTPS polling architecture as WalkieApi,
 * ensuring closed-app delivery on all Android devices (including Infinix Smart 6 HD).
 */
object OwnerUpdatesApi {
    private val baseUrl: String get() = BuildConfig.SUPABASE_URL.trimEnd('/')
    private val apiKey: String get() = BuildConfig.SUPABASE_PUBLISHABLE_KEY
    private const val PREFS = "codebihin_ota_release"
    private const val KEY_LATEST = "latest_release_json"

    private val _latestReleaseFlow = MutableStateFlow<AppReleaseInfo?>(null)
    val latestReleaseFlow: StateFlow<AppReleaseInfo?> = _latestReleaseFlow

    private val _ownerNotificationsFlow = MutableStateFlow<List<OwnerNotification>>(emptyList())
    val ownerNotificationsFlow: StateFlow<List<OwnerNotification>> = _ownerNotificationsFlow

    fun emitNotifications(list: List<OwnerNotification>) {
        _ownerNotificationsFlow.value = list
    }

    fun loadCachedRelease(context: Context): AppReleaseInfo? {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_LATEST, null)
            ?: return null
        val parsed = runCatching { parseRelease(JSONObject(raw)) }.getOrNull()
        if (parsed != null) _latestReleaseFlow.value = parsed
        return parsed
    }

    fun saveCachedRelease(context: Context, info: AppReleaseInfo) {
        _latestReleaseFlow.value = info
        runCatching {
            val patchArr = JSONArray()
            info.patches.forEach { p ->
                patchArr.put(
                    JSONObject().apply {
                        put("base_version_code", p.baseVersionCode)
                        put("base_version_label", p.baseVersionLabel)
                        put("base_sha256", p.baseSha256)
                        put("patch_url", p.patchUrl)
                        put("patch_size_bytes", p.patchSizeBytes)
                        put("saved_pct", p.savedPct)
                    }
                )
            }
            val o = JSONObject().apply {
                put("id", info.id)
                put("version_label", info.versionLabel)
                put("release_seq", info.releaseSeq)
                put("changes_count", info.changesCount)
                put("change_summary", info.changeSummary)
                put("changed_parts", JSONArray(info.changedParts))
                put("config_snapshot", runCatching { JSONObject(info.configSnapshotJson) }.getOrDefault(JSONObject()))
                put("screens_snapshot", runCatching { JSONArray(info.screensSnapshotJson) }.getOrDefault(JSONArray()))
                put("apk_url", info.apkUrl)
                put("apk_version_code", info.apkVersionCode)
                put("mandatory", info.mandatory)
                put("published_at_ms", info.publishedAtMs)
                put("file_size_bytes", info.fileSizeBytes)
                put("sha256", info.sha256)
                put("changed_files", JSONArray(info.changedFiles))
                put("unchanged_entries_count", info.unchangedEntriesCount)
                put("total_entries_count", info.totalEntriesCount)
                put("patches", patchArr)
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_LATEST, o.toString())
                .apply()
        }
    }

    suspend fun fetchOwnerNotifications(limit: Int = 40): List<OwnerNotification> = withContext(Dispatchers.IO) {
        val url = "$baseUrl/rest/v1/owner_notifications?order=sent_at_ms.desc&limit=$limit"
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
                val id = o.optString("id")
                if (id.isBlank()) return@mapNotNull null
                OwnerNotification(
                    id = id,
                    title = o.optString("title", "CodeBihin Alert"),
                    body = o.optString("body", ""),
                    targetType = o.optString("target_type", "ALL"),
                    targetUid = o.optString("target_uid", ""),
                    priority = o.optString("priority", "normal"),
                    sentAtMs = o.optLong("sent_at_ms", 0L),
                    kind = o.optString("kind", "ALERT"),
                    releaseVersion = o.optString("release_version", ""),
                    changesCount = o.optInt("changes_count", 0),
                    apkUrl = o.optString("apk_url", "").takeIf { it.startsWith("https://") }.orEmpty(),
                    apkVersionCode = o.optInt("apk_version_code", 0)
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    private val _platformFlagsFlow = MutableStateFlow<PlatformFlags?>(null)
    val platformFlagsFlow: StateFlow<PlatformFlags?> = _platformFlagsFlow

    fun emitPlatformFlags(flags: PlatformFlags) {
        _platformFlagsFlow.value = flags
    }

    suspend fun fetchLatestRelease(): AppReleaseInfo? = withContext(Dispatchers.IO) {
        val url = "$baseUrl/rest/v1/app_releases?status=eq.PUBLISHED&order=release_seq.desc&limit=1"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext null
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            if (arr.length() == 0) return@withContext null
            val o = arr.optJSONObject(0) ?: return@withContext null
            parseRelease(o)
        } finally {
            conn.disconnect()
        }
    }

    private fun parseRelease(o: JSONObject): AppReleaseInfo? {
        val id = o.optString("id")
        if (id.isBlank()) return null
        val partsArr = o.optJSONArray("changed_parts") ?: JSONArray()
        val parts = (0 until partsArr.length()).mapNotNull { partsArr.optString(it).takeIf(String::isNotBlank) }
        val filesArr = o.optJSONArray("changed_files") ?: JSONArray()
        val files = (0 until filesArr.length()).mapNotNull { filesArr.optString(it).takeIf(String::isNotBlank) }
        val patchesArr = o.optJSONArray("patches") ?: JSONArray()
        val patches = (0 until patchesArr.length()).mapNotNull { idx ->
            val po = patchesArr.optJSONObject(idx) ?: return@mapNotNull null
            val pUrl = normalizeApkUrl(po.optString("patch_url", ""))
            if (pUrl.isBlank()) return@mapNotNull null
            DeltaPatchInfo(
                baseVersionCode = po.optInt("base_version_code", 0),
                baseVersionLabel = po.optString("base_version_label", ""),
                baseSha256 = po.optString("base_sha256", ""),
                patchUrl = pUrl,
                patchSizeBytes = po.optLong("patch_size_bytes", 0L),
                savedPct = po.optDouble("saved_pct", 0.0)
            )
        }
        val cfgObj = o.optJSONObject("config_snapshot")
        val scrArr = o.optJSONArray("screens_snapshot")
        return AppReleaseInfo(
            id = id,
            versionLabel = o.optString("version_label", "v2.8-live"),
            releaseSeq = o.optLong("release_seq", 0L),
            changesCount = o.optInt("changes_count", 1).coerceAtLeast(1),
            changeSummary = o.optString("change_summary", ""),
            changedParts = parts,
            configSnapshotJson = cfgObj?.toString().orEmpty(),
            screensSnapshotJson = scrArr?.toString().orEmpty(),
            apkUrl = normalizeApkUrl(o.optString("apk_url", "")),
            apkVersionCode = o.optInt("apk_version_code", 0),
            mandatory = o.optBoolean("mandatory", false),
            publishedAtMs = o.optLong("published_at_ms", 0L),
            fileSizeBytes = o.optLong("file_size_bytes", 0L),
            sha256 = o.optString("sha256", ""),
            changedFiles = files,
            unchangedEntriesCount = o.optInt("unchanged_entries_count", 0),
            totalEntriesCount = o.optInt("total_entries_count", 0),
            patches = patches
        )
    }

    data class PlatformFlags(
        val internalLocationTracking: Boolean = false,
        val screenshotProtection: Boolean = false,
        val walkieEnabled: Boolean = true
    )

    fun normalizeApkUrl(raw: String): String {
        val s = raw.trim()
        if (!s.startsWith("https://")) return ""
        val r1 = Regex("drive\\.google\\.com/file/d/([a-zA-Z0-9_-]+)").find(s)
        if (r1 != null) return "https://drive.google.com/uc?export=download&id=${r1.groupValues[1]}"
        val r2 = Regex("drive\\.google\\.com/open\\?id=([a-zA-Z0-9_-]+)").find(s)
        if (r2 != null) return "https://drive.google.com/uc?export=download&id=${r2.groupValues[1]}"
        return s
    }

    suspend fun reportDeviceHeartbeat(
        userId: String,
        displayName: String,
        email: String,
        online: Boolean = true,
        locationStatus: String = "UNKNOWN",
        locationError: String = ""
    ) = withContext(Dispatchers.IO) {
        if (userId.isBlank()) return@withContext
        val now = System.currentTimeMillis()
        val payload = JSONObject().apply {
            put("user_id", userId)
            put("display_name", displayName.ifBlank { email }.ifBlank { userId }.take(100))
            put("email", email.take(160))
            put("app_version_name", BuildConfig.VERSION_NAME.take(40))
            put("app_version_code", BuildConfig.VERSION_CODE)
            put("device_manufacturer", android.os.Build.MANUFACTURER.orEmpty().take(80))
            put("device_model", android.os.Build.MODEL.orEmpty().take(100))
            put("android_sdk", android.os.Build.VERSION.SDK_INT)
            put("online", online)
            put("location_status", locationStatus.take(30))
            put("location_error", locationError.take(180))
            put("last_seen_ms", now)
            put("updated_at_ms", now)
        }.toString()

        val conn = (URL("$baseUrl/rest/v1/app_devices?on_conflict=user_id").openConnection() as HttpURLConnection).apply {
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
            conn.responseCode
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchPlatformFlags(): PlatformFlags? = withContext(Dispatchers.IO) {
        val conn = (URL("$baseUrl/rest/v1/platform_flags?id=eq.global&limit=1").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext null
            val arr = JSONArray(conn.inputStream.bufferedReader().readText())
            if (arr.length() == 0) return@withContext null
            val o = arr.optJSONObject(0) ?: return@withContext null
            PlatformFlags(
                internalLocationTracking = o.optBoolean("internal_location_tracking", false),
                screenshotProtection = o.optBoolean("screenshot_protection", false),
                walkieEnabled = o.optBoolean("walkie_enabled", true)
            )
        } finally {
            conn.disconnect()
        }
    }

    suspend fun pushPlatformFlags(
        internalLocationTracking: Boolean,
        screenshotProtection: Boolean,
        walkieEnabled: Boolean,
        maintenanceMode: Boolean,
        maintenanceMessage: String
    ): Boolean = withContext(Dispatchers.IO) {
        val body = JSONObject().apply {
            put("id", "global")
            put("internal_location_tracking", internalLocationTracking)
            put("screenshot_protection", screenshotProtection)
            put("walkie_enabled", walkieEnabled)
            put("maintenance_mode", maintenanceMode)
            put("maintenance_message", maintenanceMessage.take(500))
            put("updated_at_ms", System.currentTimeMillis())
        }.toString()
        val conn = (URL("$baseUrl/rest/v1/platform_flags?on_conflict=id").openConnection() as HttpURLConnection).apply {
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
            conn.outputStream.bufferedWriter().use { it.write(body) }
            val ok = conn.responseCode in 200..299
            if (ok) {
                emitPlatformFlags(
                    PlatformFlags(
                        internalLocationTracking = internalLocationTracking,
                        screenshotProtection = screenshotProtection,
                        walkieEnabled = walkieEnabled
                    )
                )
            }
            ok
        } finally {
            conn.disconnect()
        }
    }

    suspend fun deleteOwnerNotificationGlobally(id: String): Boolean = withContext(Dispatchers.IO) {
        if (id.isBlank()) return@withContext false
        val enc = java.net.URLEncoder.encode(id, "UTF-8")
        val conn = (URL("$baseUrl/rest/v1/owner_notifications?id=eq.$enc").openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            conn.responseCode in 200..299
        } finally {
            conn.disconnect()
        }
    }

    data class EmergencyAlert(
        val id: String,
        val senderUid: String,
        val senderName: String,
        val message: String,
        val latitude: Double?,
        val longitude: Double?,
        val createdAtMs: Long,
        val resolved: Boolean
    )

    suspend fun triggerEmergencyAlert(
        senderUid: String,
        senderName: String,
        latitude: Double?,
        longitude: Double?,
        message: String = "Emergency SOS triggered via Walkie-Talkie!"
    ): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val locNote = if (latitude != null && longitude != null) {
            " Location: https://maps.google.com/?q=$latitude,$longitude"
        } else ""
        val bodyJson = JSONObject().apply {
            put("sender_uid", senderUid)
            put("sender_name", senderName.ifBlank { senderUid }.take(100))
            put("message", (message + locNote).take(400))
            if (latitude != null) put("latitude", latitude)
            if (longitude != null) put("longitude", longitude)
            put("created_at_ms", now)
            put("resolved", false)
        }.toString()
        val conn = (URL("$baseUrl/rest/v1/emergency_alerts").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
            setRequestProperty("Content-Type", "application/json")
            setRequestProperty("Prefer", "return=minimal")
        }
        val ok = try {
            conn.outputStream.bufferedWriter().use { it.write(bodyJson) }
            conn.responseCode in 200..299
        } finally {
            conn.disconnect()
        }
        // Mirror into owner_notifications so closed devices get an instant heads-up alert too
        val notifBody = JSONObject().apply {
            put("id", "emg_${now}_${senderUid.take(6)}")
            put("title", "🚨 EMERGENCY ALERT • ${senderName.ifBlank { "User" }}")
            put("body", "Emergency triggered by ${senderName.ifBlank { senderUid }}.$locNote".take(500))
            put("target_type", "ALL")
            put("target_uid", "")
            put("priority", "high")
            put("kind", "EMERGENCY")
            put("sent_at_ms", now)
        }.toString()
        runCatching {
            val nConn = (URL("$baseUrl/rest/v1/owner_notifications?on_conflict=id").openConnection() as HttpURLConnection).apply {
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
                nConn.outputStream.bufferedWriter().use { it.write(notifBody) }
                nConn.responseCode
            } finally {
                nConn.disconnect()
            }
        }
        ok
    }

    suspend fun fetchEmergencyAlerts(limit: Int = 20): List<EmergencyAlert> = withContext(Dispatchers.IO) {
        val conn = (URL("$baseUrl/rest/v1/emergency_alerts?order=created_at_ms.desc&limit=$limit").openConnection() as HttpURLConnection).apply {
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
                EmergencyAlert(
                    id = o.optString("id"),
                    senderUid = o.optString("sender_uid"),
                    senderName = o.optString("sender_name"),
                    message = o.optString("message"),
                    latitude = if (o.isNull("latitude")) null else o.optDouble("latitude"),
                    longitude = if (o.isNull("longitude")) null else o.optDouble("longitude"),
                    createdAtMs = o.optLong("created_at_ms", 0L),
                    resolved = o.optBoolean("resolved", false)
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    data class LocationShareRule(
        val id: String,
        val subjectUid: String,
        val subjectName: String,
        val viewerScope: String,
        val viewerUid: String,
        val viewerName: String,
        val enabled: Boolean,
        val updatedAtMs: Long
    )

    suspend fun fetchLocationShares(): List<LocationShareRule> = withContext(Dispatchers.IO) {
        val conn = (URL("$baseUrl/rest/v1/location_shares?enabled=eq.true&order=updated_at_ms.desc&limit=100").openConnection() as HttpURLConnection).apply {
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
                LocationShareRule(
                    id = o.optString("id"),
                    subjectUid = o.optString("subject_uid"),
                    subjectName = o.optString("subject_name"),
                    viewerScope = o.optString("viewer_scope", "USER"),
                    viewerUid = o.optString("viewer_uid"),
                    viewerName = o.optString("viewer_name"),
                    enabled = o.optBoolean("enabled", true),
                    updatedAtMs = o.optLong("updated_at_ms", 0L)
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    suspend fun upsertLocationShare(
        subjectUid: String,
        subjectName: String,
        viewerScope: String,
        viewerUid: String,
        viewerName: String,
        sharedByUid: String
    ): Boolean = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val id = if (viewerScope == "ALL") "${subjectUid}_ALL" else "${subjectUid}_${viewerUid}"
        val payload = JSONObject().apply {
            put("id", id)
            put("subject_uid", subjectUid)
            put("subject_name", subjectName.take(100))
            put("viewer_scope", if (viewerScope == "ALL") "ALL" else "USER")
            put("viewer_uid", if (viewerScope == "ALL") "" else viewerUid)
            put("viewer_name", if (viewerScope == "ALL") "All Users" else viewerName.take(100))
            put("enabled", true)
            put("shared_by_uid", sharedByUid)
            put("created_at_ms", now)
            put("updated_at_ms", now)
        }.toString()
        val conn = (URL("$baseUrl/rest/v1/location_shares?on_conflict=id").openConnection() as HttpURLConnection).apply {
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
            conn.responseCode in 200..299
        } finally {
            conn.disconnect()
        }
    }

    suspend fun deleteLocationShare(id: String): Boolean = withContext(Dispatchers.IO) {
        val enc = java.net.URLEncoder.encode(id, "UTF-8")
        val conn = (URL("$baseUrl/rest/v1/location_shares?id=eq.$enc").openConnection() as HttpURLConnection).apply {
            requestMethod = "DELETE"
            connectTimeout = 8000
            readTimeout = 8000
            setRequestProperty("apikey", apiKey)
            setRequestProperty("Authorization", "Bearer $apiKey")
        }
        try {
            conn.responseCode in 200..299
        } finally {
            conn.disconnect()
        }
    }

    suspend fun fetchAllActiveLocations(): List<SupabaseHelper.LiveLocationPoint> = withContext(Dispatchers.IO) {
        val conn = (URL("$baseUrl/rest/v1/live_locations?is_active=eq.true&order=updated_at_ms.desc&limit=200").openConnection() as HttpURLConnection).apply {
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
                SupabaseHelper.LiveLocationPoint(
                    roomId = o.optString("room_id"),
                    userId = o.optString("user_id"),
                    displayName = o.optString("display_name"),
                    latitude = o.optDouble("latitude", 0.0),
                    longitude = o.optDouble("longitude", 0.0),
                    active = o.optBoolean("is_active", true),
                    expiresAtMs = o.optLong("expires_at_ms", 0L),
                    updatedAtMs = o.optLong("updated_at_ms", 0L)
                )
            }
        } finally {
            conn.disconnect()
        }
    }

    data class MusicTrack(
        val id: String,
        val title: String,
        val artist: String,
        val artworkUrl: String,
        val previewUrl: String
    )

    /** Free, zero-API-key internet song search using the public iTunes Search API (30s HTTPS previews). */
    suspend fun searchMusicItunes(query: String): List<MusicTrack> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.length < 2) return@withContext emptyList()
        val enc = java.net.URLEncoder.encode(q, "UTF-8")
        val conn = (URL("https://itunes.apple.com/search?term=$enc&media=music&entity=song&limit=12").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 8000
            readTimeout = 8000
        }
        try {
            if (conn.responseCode !in 200..299) return@withContext emptyList()
            val root = JSONObject(conn.inputStream.bufferedReader().readText())
            val results = root.optJSONArray("results") ?: return@withContext emptyList()
            (0 until results.length()).mapNotNull { i ->
                val o = results.optJSONObject(i) ?: return@mapNotNull null
                val preview = o.optString("previewUrl", "")
                if (!preview.startsWith("https://")) return@mapNotNull null
                MusicTrack(
                    id = o.optString("trackId", "$i"),
                    title = o.optString("trackName", "Song"),
                    artist = o.optString("artistName", "Artist"),
                    artworkUrl = o.optString("artworkUrl60", ""),
                    previewUrl = preview
                )
            }
        } finally {
            conn.disconnect()
        }
    }
}

