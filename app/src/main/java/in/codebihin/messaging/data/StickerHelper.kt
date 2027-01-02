package `in`.codebihin.messaging.data

import android.content.Context
import org.json.JSONArray

/**
 * Web-loaded Free Sticker Library powered by Google Noto Emoji 512px PNG CDN
 * (HTTP 200, zero API key, zero billing, works inside Android + Web Messaging).
 * Favourites are persisted locally in SharedPreferences.
 */
object StickerHelper {
    data class StickerItem(
        val id: String,
        val label: String,
        val category: String,
        val url: String
    )

    private fun noto(code: String) = "https://fonts.gstatic.com/s/e/notoemoji/latest/$code/512.png"

    val CATEGORIES = listOf("Favourites", "Popular", "Love", "Fun", "Greetings", "Reactions")

    val ALL_STICKERS: List<StickerItem> = listOf(
        // Popular
        StickerItem("pop_joy", "Laugh", "Popular", noto("1f602")),
        StickerItem("pop_fire", "Fire", "Popular", noto("1f525")),
        StickerItem("pop_100", "100%", "Popular", noto("1f4af")),
        StickerItem("pop_party", "Party", "Popular", noto("1f973")),
        StickerItem("pop_cool", "Cool", "Popular", noto("1f60e")),
        StickerItem("pop_rocket", "Rocket", "Popular", noto("1f680")),
        StickerItem("pop_star", "Star Eyes", "Popular", noto("1f929")),
        StickerItem("pop_clap", "Clap", "Popular", noto("1f44f")),
        // Love
        StickerItem("love_heart", "Heart", "Love", noto("2764_fe0f")),
        StickerItem("love_eyes", "Heart Eyes", "Love", noto("1f60d")),
        StickerItem("love_kiss", "Blow Kiss", "Love", noto("1f618")),
        StickerItem("love_hug", "Hug", "Love", noto("1f917")),
        StickerItem("love_spark", "Sparkling Heart", "Love", noto("1f496")),
        StickerItem("love_rose", "Rose", "Love", noto("1f339")),
        StickerItem("love_faces", "In Love", "Love", noto("1f970")),
        StickerItem("love_two", "Two Hearts", "Love", noto("1f495")),
        // Fun
        StickerItem("fun_rofl", "ROFL", "Fun", noto("1f923")),
        StickerItem("fun_wink", "Wink", "Fun", noto("1f609")),
        StickerItem("fun_mind", "Mind Blown", "Fun", noto("1f92f")),
        StickerItem("fun_ghost", "Ghost", "Fun", noto("1f47b")),
        StickerItem("fun_poop", "Silly", "Fun", noto("1f4a9")),
        StickerItem("fun_monkey", "Oops", "Fun", noto("1f648")),
        StickerItem("fun_nerd", "Genius", "Fun", noto("1f913")),
        StickerItem("fun_popper", "Congrats", "Fun", noto("1f389")),
        // Greetings
        StickerItem("hi_wave", "Hello", "Greetings", noto("1f44b")),
        StickerItem("hi_namaste", "Namaste", "Greetings", noto("1f64f")),
        StickerItem("hi_sun", "Good Morning", "Greetings", noto("1f31e")),
        StickerItem("hi_moon", "Good Night", "Greetings", noto("1f31b")),
        StickerItem("hi_coffee", "Chai / Coffee", "Greetings", noto("2615")),
        StickerItem("hi_smile", "Warm Smile", "Greetings", noto("1f60a")),
        StickerItem("hi_handshake", "Deal", "Greetings", noto("1f91d")),
        StickerItem("hi_trophy", "Winner", "Greetings", noto("1f3c6")),
        // Reactions
        StickerItem("rx_up", "Thumbs Up", "Reactions", noto("1f44d")),
        StickerItem("rx_down", "Thumbs Down", "Reactions", noto("1f44e")),
        StickerItem("rx_ok", "OK", "Reactions", noto("1f44c")),
        StickerItem("rx_cry", "Crying", "Reactions", noto("1f62d")),
        StickerItem("rx_think", "Thinking", "Reactions", noto("1f914")),
        StickerItem("rx_wow", "Shocked", "Reactions", noto("1f631")),
        StickerItem("rx_angry", "Angry", "Reactions", noto("1f621")),
        StickerItem("rx_check", "Done", "Reactions", noto("2705"))
    )

    private const val PREFS_NAME = "codebihin_stickers"
    private const val KEY_FAVS = "favourite_urls"

    fun loadFavourites(context: Context): Set<String> {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_FAVS, "[]") ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { s -> s.startsWith("https://") } }.toSet()
        }.getOrDefault(emptySet())
    }

    fun toggleFavourite(context: Context, url: String): Set<String> {
        val current = loadFavourites(context).toMutableSet()
        if (!current.add(url)) current.remove(url)
        val arr = JSONArray()
        current.forEach { arr.put(it) }
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_FAVS, arr.toString())
            .apply()
        return current
    }
}
