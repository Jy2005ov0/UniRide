package my.edu.utar.uniride

import android.content.Context
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Turns a place a user typed ("Westlake", "Aeon Mall Ipoh", "KL Sentral") into map coordinates.
 *
 * The app's own places ([Places.all]) are known straight away. Anything else is looked up once on
 * OpenStreetMap's Nominatim search (in Malaysia, nearest to Kampar first) and remembered on the phone,
 * so the same name never needs the network again. Every lookup blocks, so call it off the main thread.
 */
object Geo {
    private const val PREFS = "geo"
    private val memory = HashMap<String, Place>()
    @Volatile private var loaded = false
    private var lastCall = 0L

    private fun key(name: String) = name.trim().lowercase(Locale.ROOT)

    /** Loads the places remembered on this phone. Cheap after the first call. */
    fun init(ctx: Context) {
        if (loaded) return
        synchronized(memory) {
            if (loaded) return
            val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            for ((k, v) in p.all) {
                val parts = (v as? String)?.split(",") ?: continue
                val lat = parts.getOrNull(0)?.toDoubleOrNull() ?: continue
                val lon = parts.getOrNull(1)?.toDoubleOrNull() ?: continue
                memory[k] = Place(k, lat, lon)
            }
            loaded = true
        }
    }

    /** The app's own place with this name, ignoring case, or null. */
    fun known(name: String): Place? {
        val k = key(name)
        return Places.all.firstOrNull { it.name.lowercase(Locale.ROOT) == k }
    }

    /** The spelling to save: the app's own name when it is one of ours ("westlake" -> "Westlake"), else as typed. */
    fun tidy(name: String): String = known(name)?.name ?: name.trim().replace(Regex("\\s+"), " ")

    /** Coordinates already on this phone (no network), or null. */
    fun cached(name: String): Place? {
        known(name)?.let { return it }
        val hit = synchronized(memory) { memory[key(name)] } ?: return null
        return Place(name, hit.lat, hit.lon)
    }

    /** Coordinates for [name], looking it up online if needed. Null when nothing matches or there is no internet. */
    fun lookup(ctx: Context, name: String): Place? {
        init(ctx)
        if (name.isBlank()) return null
        cached(name)?.let { return it }
        val found = search(name) ?: return null
        synchronized(memory) { memory[key(name)] = found }
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(key(name), "${found.lat},${found.lon}").apply()
        return Place(name.trim(), found.lat, found.lon)
    }

    /** Nominatim search, limited to Malaysia and biased to the Kampar area. At most one call a second. */
    private fun search(name: String): Place? {
        synchronized(this) {
            val wait = lastCall + 1100 - System.currentTimeMillis()
            if (wait > 0) Thread.sleep(wait)
            lastCall = System.currentTimeMillis()
        }
        val q = URLEncoder.encode(name.trim(), "UTF-8")
        // viewbox around Perak, not bounded: nearer places rank first, the rest of Malaysia still matches.
        val url = "https://nominatim.openstreetmap.org/search?format=json&limit=1&countrycodes=my" +
            "&viewbox=100.6,4.9,101.6,3.9&q=$q"
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", "UniRide/1.1 (Android carpool app)")
        conn.setRequestProperty("Accept-Language", "en")
        return try {
            if (conn.responseCode != 200) return null
            val a = JSONArray(conn.inputStream.bufferedReader().use { it.readText() })
            if (a.length() == 0) return null
            val o = a.getJSONObject(0)
            Place(name.trim(), o.getString("lat").toDouble(), o.getString("lon").toDouble())
        } catch (e: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
