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
    val publishedAtMs: Long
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

    suspend fun fetchLatestRelease(): AppReleaseInfo? = withContext(Dispatchers.IO) {
        val url = "$baseUrl/rest/v1/app_releases?order=release_seq.desc&limit=1"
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
            apkUrl = o.optString("apk_url", "").takeIf { it.startsWith("https://") }.orEmpty(),
            apkVersionCode = o.optInt("apk_version_code", 0),
            mandatory = o.optBoolean("mandatory", false),
            publishedAtMs = o.optLong("published_at_ms", 0L)
        )
    }
}
