package `in`.codebihin.messaging.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import org.json.JSONArray
import org.json.JSONObject

/**
 * CB-DIB: CodeBihin Dynamic Interface Builder Engine.
 *
 * Schema-driven UI renderer models + strict allowlist validation + offline cache.
 * Zero remote code execution — only predefined Compose components and allowlisted actions.
 */
data class DibComponent(
    val id: String = "",
    val type: String = "text", // heading, text, rich_text, button, banner, card, image, divider, announcement, info_panel, web_link, expandable
    val title: String = "",
    val body: String = "",
    val imageUrl: String = "",
    val label: String = "",
    val bgHex: String = "",
    val textHex: String = "",
    val paddingDp: Int = 14,
    val radiusDp: Int = 16,
    val align: String = "start", // start | center | end
    val actionType: String = "none", // none | open_screen | open_url | open_settings | open_chats | open_contacts | show_dialog
    val actionTarget: String = ""
)

data class DibScreen(
    val screenId: String = "",
    val name: String = "",
    val description: String = "",
    val icon: String = "star", // star | info | bolt | services | help | heart | settings | bell | shield
    val navLocation: String = "bottom", // bottom | menu | hidden
    val bgHex: String = "#FFFFFF",
    val accentHex: String = "#19B5AF",
    val status: String = "PUBLISHED", // DRAFT | PUBLISHED | DISABLED
    val rolloutPercent: Int = 100,
    val components: List<DibComponent> = emptyList(),
    val version: Int = 1
)

object DynamicUiEngine {
    private const val PREFS = "codebihin_dib_cache"
    private const val KEY_SCREENS = "screens_json"
    private val HEX_RE = Regex("^#[0-9A-Fa-f]{6}$")
    private val ID_RE = Regex("^[a-z0-9_-]{2,48}$")
    private val ALLOWED_TYPES = setOf(
        "heading", "text", "rich_text", "button", "banner", "card", "image",
        "divider", "announcement", "info_panel", "web_link", "expandable", "progress"
    )
    private val ALLOWED_ACTIONS = setOf(
        "none", "open_screen", "open_url", "open_settings", "open_chats", "open_contacts", "show_dialog"
    )

    private fun safeHex(raw: String?, fb: String): String =
        if (raw != null && HEX_RE.matches(raw.trim())) raw.trim().uppercase() else fb

    fun parseScreenMap(map: Map<*, *>): DibScreen? {
        val id = (map["screenId"] as? String)?.trim()?.lowercase().orEmpty()
        if (!ID_RE.matches(id)) return null
        val name = (map["name"] as? String)?.trim().orEmpty().take(80)
        if (name.isEmpty()) return null
        val status = (map["status"] as? String)?.uppercase() ?: "PUBLISHED"
        if (status != "PUBLISHED") return null
        val rawComps = (map["components"] as? List<*>) ?: emptyList<Any>()
        val comps = rawComps.take(60).mapIndexedNotNull { idx, item ->
            val m = item as? Map<*, *> ?: return@mapIndexedNotNull null
            val type = ((m["type"] as? String) ?: "text").lowercase()
            if (type !in ALLOWED_TYPES) return@mapIndexedNotNull null
            val actType = ((m["actionType"] as? String) ?: "none").lowercase()
            DibComponent(
                id = (m["id"] as? String)?.take(48)?.ifBlank { "c_$idx" } ?: "c_$idx",
                type = type,
                title = (m["title"] as? String).orEmpty().take(140),
                body = (m["body"] as? String).orEmpty().take(2000),
                imageUrl = (m["imageUrl"] as? String).orEmpty().take(1000).let {
                    if (it.startsWith("https://") || it.startsWith("http://")) it else ""
                },
                label = (m["label"] as? String).orEmpty().take(80),
                bgHex = (m["bgHex"] as? String)?.takeIf { HEX_RE.matches(it.trim()) }?.trim().orEmpty(),
                textHex = (m["textHex"] as? String)?.takeIf { HEX_RE.matches(it.trim()) }?.trim().orEmpty(),
                paddingDp = ((m["paddingDp"] as? Number)?.toInt() ?: 14).coerceIn(4, 32),
                radiusDp = ((m["radiusDp"] as? Number)?.toInt() ?: 16).coerceIn(0, 32),
                align = (m["align"] as? String)?.takeIf { it in setOf("start", "center", "end") } ?: "start",
                actionType = if (actType in ALLOWED_ACTIONS) actType else "none",
                actionTarget = (m["actionTarget"] as? String).orEmpty().take(500)
            )
        }
        return DibScreen(
            screenId = id,
            name = name,
            description = (map["description"] as? String).orEmpty().take(300),
            icon = (map["icon"] as? String).orEmpty().ifBlank { "star" },
            navLocation = (map["navLocation"] as? String) ?: "bottom",
            bgHex = safeHex(map["bgHex"] as? String, "#FFFFFF"),
            accentHex = safeHex(map["accentHex"] as? String, "#19B5AF"),
            status = status,
            rolloutPercent = ((map["rolloutPercent"] as? Number)?.toInt() ?: 100).coerceIn(0, 100),
            components = comps,
            version = ((map["version"] as? Number)?.toInt() ?: 1).coerceAtLeast(1)
        )
    }

    fun listenPublishedScreens(context: Context, onScreens: (List<DibScreen>) -> Unit): ListenerRegistration {
        return FirebaseFirestore.getInstance()
            .collection("ui_screens")
            .whereEqualTo("status", "PUBLISHED")
            .addSnapshotListener { snap, _ ->
                if (snap == null) return@addSnapshotListener
                val parsed = snap.documents.mapNotNull { doc ->
                    doc.data?.let { parseScreenMap(it) }
                }.sortedBy { it.name.lowercase() }
                saveCache(context, parsed)
                onScreens(parsed)
            }
    }

    private fun saveCache(context: Context, list: List<DibScreen>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { s ->
                val comps = JSONArray()
                s.components.forEach { c ->
                    comps.put(JSONObject().apply {
                        put("id", c.id); put("type", c.type); put("title", c.title); put("body", c.body)
                        put("imageUrl", c.imageUrl); put("label", c.label); put("bgHex", c.bgHex); put("textHex", c.textHex)
                        put("paddingDp", c.paddingDp); put("radiusDp", c.radiusDp); put("align", c.align)
                        put("actionType", c.actionType); put("actionTarget", c.actionTarget)
                    })
                }
                arr.put(JSONObject().apply {
                    put("screenId", s.screenId); put("name", s.name); put("description", s.description)
                    put("icon", s.icon); put("navLocation", s.navLocation); put("bgHex", s.bgHex); put("accentHex", s.accentHex)
                    put("status", s.status); put("rolloutPercent", s.rolloutPercent); put("version", s.version)
                    put("components", comps)
                })
            }
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY_SCREENS, arr.toString()).apply()
        }
    }

    fun loadCache(context: Context): List<DibScreen> {
        return runCatching {
            val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_SCREENS, null)
                ?: return emptyList()
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val cArr = o.optJSONArray("components") ?: JSONArray()
                val comps = (0 until cArr.length()).mapNotNull { j ->
                    val co = cArr.optJSONObject(j) ?: return@mapNotNull null
                    mapOf(
                        "id" to co.optString("id"), "type" to co.optString("type"), "title" to co.optString("title"),
                        "body" to co.optString("body"), "imageUrl" to co.optString("imageUrl"), "label" to co.optString("label"),
                        "bgHex" to co.optString("bgHex"), "textHex" to co.optString("textHex"),
                        "paddingDp" to co.optInt("paddingDp", 14), "radiusDp" to co.optInt("radiusDp", 16),
                        "align" to co.optString("align", "start"), "actionType" to co.optString("actionType", "none"),
                        "actionTarget" to co.optString("actionTarget")
                    )
                }
                parseScreenMap(
                    mapOf(
                        "screenId" to o.optString("screenId"), "name" to o.optString("name"),
                        "description" to o.optString("description"), "icon" to o.optString("icon"),
                        "navLocation" to o.optString("navLocation"), "bgHex" to o.optString("bgHex"),
                        "accentHex" to o.optString("accentHex"), "status" to o.optString("status"),
                        "rolloutPercent" to o.optInt("rolloutPercent", 100), "version" to o.optInt("version", 1),
                        "components" to comps
                    )
                )
            }
        }.getOrDefault(emptyList())
    }

    private val _liveScreensFlow = kotlinx.coroutines.flow.MutableStateFlow<List<DibScreen>?>(null)
    val liveScreensFlow: kotlinx.coroutines.flow.StateFlow<List<DibScreen>?> = _liveScreensFlow

    fun applyJsonArraySnapshot(context: Context, jsonArrStr: String): List<DibScreen> {
        if (jsonArrStr.isBlank() || jsonArrStr == "[]") return emptyList()
        val parsed = runCatching {
            val arr = JSONArray(jsonArrStr)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val cArr = o.optJSONArray("components") ?: JSONArray()
                val comps = (0 until cArr.length()).mapNotNull { j ->
                    val co = cArr.optJSONObject(j) ?: return@mapNotNull null
                    mapOf(
                        "id" to co.optString("id"), "type" to co.optString("type"), "title" to co.optString("title"),
                        "body" to co.optString("body"), "imageUrl" to co.optString("imageUrl"), "label" to co.optString("label"),
                        "bgHex" to co.optString("bgHex"), "textHex" to co.optString("textHex"),
                        "paddingDp" to co.optInt("paddingDp", 14), "radiusDp" to co.optInt("radiusDp", 16),
                        "align" to co.optString("align", "start"), "actionType" to co.optString("actionType", "none"),
                        "actionTarget" to co.optString("actionTarget")
                    )
                }
                parseScreenMap(
                    mapOf(
                        "screenId" to o.optString("screenId"), "name" to o.optString("name"),
                        "description" to o.optString("description"), "icon" to o.optString("icon"),
                        "navLocation" to o.optString("navLocation"), "bgHex" to o.optString("bgHex"),
                        "accentHex" to o.optString("accentHex"), "status" to o.optString("status"),
                        "rolloutPercent" to o.optInt("rolloutPercent", 100), "version" to o.optInt("version", 1),
                        "components" to comps
                    )
                )
            }.sortedBy { it.name.lowercase() }
        }.getOrDefault(emptyList())
        if (parsed.isNotEmpty()) {
            saveCache(context, parsed)
            _liveScreensFlow.value = parsed
        }
        return parsed
    }
}

/**
 * High-speed real-time connectivity monitor for instant offline banner & auto-reconnect.
 */
object NetworkMonitor {
    fun observeOnline(context: Context): Flow<Boolean> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        fun isNowOnline(): Boolean {
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }
        trySend(isNowOnline())
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { trySend(true) }
            override fun onLost(network: Network) { trySend(isNowOnline()) }
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                trySend(caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET))
            }
        }
        val req = NetworkRequest.Builder().addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).build()
        runCatching { cm.registerNetworkCallback(req, callback) }
        awaitClose { runCatching { cm.unregisterNetworkCallback(callback) } }
    }
}
