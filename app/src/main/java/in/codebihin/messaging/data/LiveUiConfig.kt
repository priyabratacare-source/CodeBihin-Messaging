package `in`.codebihin.messaging.data

import android.content.Context
import androidx.compose.ui.graphics.Color
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/**
 * CB-LUCS: CodeBihin Live UI Configuration System (Server-Driven UI Engine).
 *
 * Security & Stability:
 * - Strict allowlist validation (never executes remote code/scripts/APKs).
 * - Rejects malformed hex colors, out-of-range dimensions, or unknown values.
 * - Persists the last known valid configuration locally for offline continuity.
 * - Supports percentage rollout (10%, 25%, 50%, 100%) and targeted UIDs deterministically.
 */
data class LiveUiConfig(
    val configId: String = "default",
    val version: Int = 1,
    val status: String = "PUBLISHED",
    val primaryColorHex: String = "#1565D8",
    val secondaryColorHex: String = "#0B4447",
    val fontScale: Float = 1.0f,
    val cardRadiusDp: Int = 16,
    val homeLayout: String = "standard", // standard | compact | cards
    val appNotice: String = "",
    val bannerEnabled: Boolean = false,
    val maintenanceMode: Boolean = false,
    val maintenanceMessage: String = "CodeBihin is currently undergoing scheduled maintenance. Please check back shortly.",
    val navShowChats: Boolean = true,
    val navShowGroups: Boolean = true,
    val navShowContacts: Boolean = true,
    val navShowAlerts: Boolean = true,
    val navShowSettings: Boolean = true,
    val featureCalling: Boolean = true,
    val featureLiveLocation: Boolean = true,
    val featureMediaSharing: Boolean = true,
    val featureGroups: Boolean = true,
    val featureBackup: Boolean = true,
    val featureContacts: Boolean = true,
    val rolloutPercent: Int = 100,
    val targetUids: List<String> = emptyList(),
    val publishedAtMs: Long = 0L
) {
    val primaryColor: Color get() = parseHexColor(primaryColorHex, Color(0xFF1565D8))
    val secondaryColor: Color get() = parseHexColor(secondaryColorHex, Color(0xFF0B4447))

    fun appliesToUser(uid: String): Boolean {
        if (rolloutPercent >= 100) return true
        if (uid.isNotBlank() && uid in targetUids) return true
        if (rolloutPercent <= 0 || uid.isBlank()) return false
        val bucket = abs(uid.hashCode()) % 100
        return bucket < rolloutPercent
    }

    companion object {
        private val HEX_REGEX = Regex("^#[0-9A-Fa-f]{6}$")
        private val ALLOWED_LAYOUTS = setOf("standard", "compact", "cards")
        private const val PREFS = "codebihin_lucs_cache"
        private const val KEY_JSON = "last_valid_json"

        fun parseHexColor(hex: String, fallback: Color): Color {
            if (!HEX_REGEX.matches(hex)) return fallback
            return runCatching { Color(android.graphics.Color.parseColor(hex)) }.getOrDefault(fallback)
        }

        private fun safeHex(raw: String?, fallback: String): String =
            if (raw != null && HEX_REGEX.matches(raw.trim())) raw.trim().uppercase() else fallback

        fun fromSnapshot(snap: DocumentSnapshot): LiveUiConfig? {
            if (!snap.exists()) return null
            val version = (snap.getLong("version") ?: 1L).toInt().coerceAtLeast(1)
            val status = snap.getString("status") ?: "PUBLISHED"
            if (status !in setOf("PUBLISHED", "ROLLED_BACK")) return null
            val layout = snap.getString("homeLayout")?.lowercase().orEmpty()
            val targets = (snap.get("targetUids") as? List<*>)?.filterIsInstance<String>()?.take(200) ?: emptyList()
            return LiveUiConfig(
                configId = snap.getString("configId") ?: "v$version",
                version = version,
                status = status,
                primaryColorHex = safeHex(snap.getString("primaryColorHex"), "#1565D8"),
                secondaryColorHex = safeHex(snap.getString("secondaryColorHex"), "#0B4447"),
                fontScale = ((snap.getDouble("fontScale") ?: 1.0).toFloat()).coerceIn(0.85f, 1.25f),
                cardRadiusDp = (snap.getLong("cardRadiusDp") ?: 16L).toInt().coerceIn(6, 28),
                homeLayout = if (layout in ALLOWED_LAYOUTS) layout else "standard",
                appNotice = (snap.getString("appNotice") ?: "").take(500),
                bannerEnabled = snap.getBoolean("bannerEnabled") ?: false,
                maintenanceMode = snap.getBoolean("maintenanceMode") ?: false,
                maintenanceMessage = (snap.getString("maintenanceMessage") ?: "").take(500)
                    .ifBlank { "CodeBihin is currently undergoing scheduled maintenance. Please check back shortly." },
                navShowChats = snap.getBoolean("navShowChats") ?: true,
                navShowGroups = snap.getBoolean("navShowGroups") ?: true,
                navShowContacts = snap.getBoolean("navShowContacts") ?: true,
                navShowAlerts = snap.getBoolean("navShowAlerts") ?: true,
                navShowSettings = snap.getBoolean("navShowSettings") ?: true,
                featureCalling = snap.getBoolean("featureCalling") ?: true,
                featureLiveLocation = snap.getBoolean("featureLiveLocation") ?: true,
                featureMediaSharing = snap.getBoolean("featureMediaSharing") ?: true,
                featureGroups = snap.getBoolean("featureGroups") ?: true,
                featureBackup = snap.getBoolean("featureBackup") ?: true,
                featureContacts = snap.getBoolean("featureContacts") ?: true,
                rolloutPercent = (snap.getLong("rolloutPercent") ?: 100L).toInt().coerceIn(0, 100),
                targetUids = targets,
                publishedAtMs = snap.getLong("publishedAtMs") ?: 0L
            )
        }

        fun saveCache(context: Context, cfg: LiveUiConfig) {
            runCatching {
                val json = JSONObject().apply {
                    put("configId", cfg.configId)
                    put("version", cfg.version)
                    put("primaryColorHex", cfg.primaryColorHex)
                    put("secondaryColorHex", cfg.secondaryColorHex)
                    put("fontScale", cfg.fontScale.toDouble())
                    put("cardRadiusDp", cfg.cardRadiusDp)
                    put("homeLayout", cfg.homeLayout)
                    put("appNotice", cfg.appNotice)
                    put("bannerEnabled", cfg.bannerEnabled)
                    put("maintenanceMode", cfg.maintenanceMode)
                    put("maintenanceMessage", cfg.maintenanceMessage)
                    put("navShowChats", cfg.navShowChats)
                    put("navShowGroups", cfg.navShowGroups)
                    put("navShowContacts", cfg.navShowContacts)
                    put("navShowAlerts", cfg.navShowAlerts)
                    put("navShowSettings", cfg.navShowSettings)
                    put("featureCalling", cfg.featureCalling)
                    put("featureLiveLocation", cfg.featureLiveLocation)
                    put("featureMediaSharing", cfg.featureMediaSharing)
                    put("featureGroups", cfg.featureGroups)
                    put("featureBackup", cfg.featureBackup)
                    put("featureContacts", cfg.featureContacts)
                    put("rolloutPercent", cfg.rolloutPercent)
                    put("targetUids", JSONArray(cfg.targetUids))
                    put("publishedAtMs", cfg.publishedAtMs)
                }.toString()
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_JSON, json).apply()
            }
        }

        fun loadCache(context: Context): LiveUiConfig {
            return runCatching {
                val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_JSON, null)
                    ?: return LiveUiConfig()
                val o = JSONObject(raw)
                val arr = o.optJSONArray("targetUids")
                val targets = if (arr != null) (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) } else emptyList()
                LiveUiConfig(
                    configId = o.optString("configId", "default"),
                    version = o.optInt("version", 1).coerceAtLeast(1),
                    primaryColorHex = safeHex(o.optString("primaryColorHex"), "#1565D8"),
                    secondaryColorHex = safeHex(o.optString("secondaryColorHex"), "#0B4447"),
                    fontScale = o.optDouble("fontScale", 1.0).toFloat().coerceIn(0.85f, 1.25f),
                    cardRadiusDp = o.optInt("cardRadiusDp", 16).coerceIn(6, 28),
                    homeLayout = o.optString("homeLayout", "standard").takeIf { it in ALLOWED_LAYOUTS } ?: "standard",
                    appNotice = o.optString("appNotice", "").take(500),
                    bannerEnabled = o.optBoolean("bannerEnabled", false),
                    maintenanceMode = o.optBoolean("maintenanceMode", false),
                    maintenanceMessage = o.optString("maintenanceMessage", "").take(500),
                    navShowChats = o.optBoolean("navShowChats", true),
                    navShowGroups = o.optBoolean("navShowGroups", true),
                    navShowContacts = o.optBoolean("navShowContacts", true),
                    navShowAlerts = o.optBoolean("navShowAlerts", true),
                    navShowSettings = o.optBoolean("navShowSettings", true),
                    featureCalling = o.optBoolean("featureCalling", true),
                    featureLiveLocation = o.optBoolean("featureLiveLocation", true),
                    featureMediaSharing = o.optBoolean("featureMediaSharing", true),
                    featureGroups = o.optBoolean("featureGroups", true),
                    featureBackup = o.optBoolean("featureBackup", true),
                    featureContacts = o.optBoolean("featureContacts", true),
                    rolloutPercent = o.optInt("rolloutPercent", 100).coerceIn(0, 100),
                    targetUids = targets,
                    publishedAtMs = o.optLong("publishedAtMs", 0L)
                )
            }.getOrDefault(LiveUiConfig())
        }

        private val _liveConfigFlow = kotlinx.coroutines.flow.MutableStateFlow<LiveUiConfig?>(null)
        val liveConfigFlow: kotlinx.coroutines.flow.StateFlow<LiveUiConfig?> = _liveConfigFlow

        fun fromJsonObject(o: JSONObject): LiveUiConfig? {
            val version = o.optInt("version", 1).coerceAtLeast(1)
            val status = o.optString("status", "PUBLISHED")
            if (status !in setOf("PUBLISHED", "ROLLED_BACK")) return null
            val arr = o.optJSONArray("targetUids")
            val targets = if (arr != null) (0 until arr.length()).mapNotNull { arr.optString(it).takeIf(String::isNotBlank) }.take(200) else emptyList()
            val layout = o.optString("homeLayout", "standard").lowercase()
            return LiveUiConfig(
                configId = o.optString("configId", "v$version"),
                version = version,
                status = status,
                primaryColorHex = safeHex(o.optString("primaryColorHex"), "#1565D8"),
                secondaryColorHex = safeHex(o.optString("secondaryColorHex"), "#0B4447"),
                fontScale = o.optDouble("fontScale", 1.0).toFloat().coerceIn(0.85f, 1.25f),
                cardRadiusDp = o.optInt("cardRadiusDp", 16).coerceIn(6, 28),
                homeLayout = if (layout in ALLOWED_LAYOUTS) layout else "standard",
                appNotice = o.optString("appNotice", "").take(500),
                bannerEnabled = o.optBoolean("bannerEnabled", false),
                maintenanceMode = o.optBoolean("maintenanceMode", false),
                maintenanceMessage = o.optString("maintenanceMessage", "").take(500)
                    .ifBlank { "CodeBihin is currently undergoing scheduled maintenance. Please check back shortly." },
                navShowChats = o.optBoolean("navShowChats", true),
                navShowGroups = o.optBoolean("navShowGroups", true),
                navShowContacts = o.optBoolean("navShowContacts", true),
                navShowAlerts = o.optBoolean("navShowAlerts", true),
                navShowSettings = o.optBoolean("navShowSettings", true),
                featureCalling = o.optBoolean("featureCalling", true),
                featureLiveLocation = o.optBoolean("featureLiveLocation", true),
                featureMediaSharing = o.optBoolean("featureMediaSharing", true),
                featureGroups = o.optBoolean("featureGroups", true),
                featureBackup = o.optBoolean("featureBackup", true),
                featureContacts = o.optBoolean("featureContacts", true),
                rolloutPercent = o.optInt("rolloutPercent", 100).coerceIn(0, 100),
                targetUids = targets,
                publishedAtMs = o.optLong("publishedAtMs", 0L)
            )
        }

        fun applyJsonSnapshot(context: Context, jsonStr: String, uid: String = ""): LiveUiConfig? {
            if (jsonStr.isBlank() || jsonStr == "{}") return null
            val parsed = runCatching { fromJsonObject(JSONObject(jsonStr)) }.getOrNull() ?: return null
            if (!parsed.appliesToUser(uid)) return null
            saveCache(context, parsed)
            _liveConfigFlow.value = parsed
            return parsed
        }

        fun listenActive(
            context: Context,
            currentUidProvider: () -> String,
            onConfig: (LiveUiConfig) -> Unit
        ): ListenerRegistration {
            return FirebaseFirestore.getInstance()
                .collection("uiConfigs")
                .document("active")
                .addSnapshotListener { snap, _ ->
                    if (snap == null || !snap.exists()) return@addSnapshotListener
                    val parsed = runCatching { fromSnapshot(snap) }.getOrNull() ?: return@addSnapshotListener
                    if (parsed.appliesToUser(currentUidProvider())) {
                        saveCache(context, parsed)
                        _liveConfigFlow.value = parsed
                        onConfig(parsed)
                    }
                }
        }
    }
}
