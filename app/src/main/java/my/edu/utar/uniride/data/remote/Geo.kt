package my.edu.utar.uniride.data.remote

import android.content.Context
import my.edu.utar.uniride.R
import my.edu.utar.uniride.logic.Places
import my.edu.utar.uniride.model.Place
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale

/**
 * Turns a place a user typed ("Westlake", "Aeon Mall Ipoh", "KL Sentral") into map coordinates.
 *
 * The places the app knows ([Places.everything]: its own list, places from open map data and places students
 * added) are found straight away, also when only part of the name is typed. Anything else is looked up on OpenStreetMap: Photon first (it finds buildings from part of a name and
 * ranks places near Kampar first), then Nominatim. A found place is remembered on the phone, so the same
 * name never needs the network again. Every lookup blocks, so call it off the main thread.
 */
object Geo {
    private const val PREFS = "geo"
    private val memory = HashMap<String, Place>()
    @Volatile private var loaded = false
    private var lastCall = 0L

    /** The middle of the UTAR Kampar campus, where its lake is. */
    private val LAKE = Place("UTAR lake", 4.33853, 101.13869)

    private fun key(name: String) = name.trim().lowercase(Locale.ROOT)

    /**
     * Loads the places remembered on this phone, the area list (assets/places.tsv) and the last copy of the places
     * students added, then fetches a fresh copy of those in the background. Cheap after the first call.
     */
    fun init(ctx: Context) {
        if (!loaded) synchronized(memory) {
            if (loaded) return@synchronized
            val app = ctx.applicationContext
            val p = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            for ((k, v) in p.all) {
                val parts = (v as? String)?.split(",") ?: continue
                val lat = parts.getOrNull(0)?.toDoubleOrNull() ?: continue
                val lon = parts.getOrNull(1)?.toDoubleOrNull() ?: continue
                memory[k] = Place(k, lat, lon)
            }
            Places.area = readArea(app)
            Places.shared = readPlaces(app.getSharedPreferences(SHARED, Context.MODE_PRIVATE).getString("list", null))
            loaded = true
        }
        refreshShared(ctx)
    }

    /** Places around Kampar from open map data, one per line: name, lat, lon (tab-separated). */
    private fun readArea(ctx: Context): List<Place> = try {
        ctx.assets.open("places.tsv").bufferedReader().useLines { lines ->
            lines.filter { it.isNotBlank() && !it.startsWith("#") }.mapNotNull { line ->
                val f = line.split("\t")
                val lat = f.getOrNull(1)?.toDoubleOrNull()
                val lon = f.getOrNull(2)?.toDoubleOrNull()
                if (lat == null || lon == null) null else Place(f[0], lat, lon)
            }.toList()
        }
    } catch (e: Exception) {
        emptyList()
    }

    // ---------- places students add, shared online ----------

    private const val SHARED = "geo_shared"
    private const val REFRESH_MS = 10 * 60 * 1000L
    @Volatile private var lastRefresh = 0L

    private fun readPlaces(text: String?): List<Place> = try {
        val a = JSONArray(text ?: "[]")
        (0 until a.length()).map { a.getJSONObject(it) }.map { Place(it.getString("name"), it.getDouble("lat"), it.getDouble("lon")) }
    } catch (e: Exception) {
        emptyList()
    }

    /** Fetches the places students added (at most every 10 minutes), in the background. */
    fun refreshShared(ctx: Context) {
        if (!Cloud.enabled || System.currentTimeMillis() - lastRefresh < REFRESH_MS) return
        lastRefresh = System.currentTimeMillis()
        val app = ctx.applicationContext
        Thread {
            try {
                val rows = Cloud.places(app)
                Places.shared = rows.map { Place(it.getString("name"), it.getDouble("lat"), it.getDouble("lon")) }
                app.getSharedPreferences(SHARED, Context.MODE_PRIVATE).edit().putString("list", JSONArray(rows).toString()).apply()
            } catch (e: Exception) {
                lastRefresh = 0L   // offline, or the places table is not set up yet: try again next time
            }
        }.start()
    }

    /**
     * Whether [name] should be offered to everyone: a real place the app does not know yet. Names that sound like
     * someone's home ("my house", "rumah Ali") stay private.
     */
    fun worthSharing(name: String): Boolean {
        val w = Places.words(name)
        if (w.isEmpty() || name.trim().length < 3 || Places.listed(name) != null) return false
        val personal = setOf("home", "house", "my", "rumah", "saya", "room", "bilik", "我家", "家")
        return w.none { it in personal }
    }

    /** Shares a place with everyone. Blocks; call it off the main thread. True when it was added. */
    fun share(ctx: Context, name: String, lat: Double, lon: Double): Boolean {
        val clean = name.trim().replace(Regex("\\s+"), " ")
        return try {
            val added = Cloud.addPlace(ctx, clean, lat, lon)
            if (added) Places.shared = Places.shared + Place(clean, lat, lon)
            added
        } catch (e: Exception) {
            false
        }
    }

    /** A place the app knows with this name (its own, open map data or added by students), ignoring case, or null. */
    fun known(name: String): Place? = Places.listed(name)

    /** The spelling to save: the app's own name when it is one of ours ("westlake" -> "Westlake"), else as typed. */
    fun tidy(name: String): String = known(name)?.name ?: name.trim().replace(Regex("\\s+"), " ")

    /** Coordinates already on this phone (no network), or null. */
    fun cached(name: String): Place? {
        known(name)?.let { return it }
        val hit = synchronized(memory) { memory[key(name)] } ?: return null
        return Place(name, hit.lat, hit.lon)
    }

    /** Remembers that [name] is at this spot, e.g. after the user picked it from the suggestions. */
    fun remember(ctx: Context, name: String, lat: Double, lon: Double) {
        init(ctx)
        if (name.isBlank() || known(name) != null) return
        synchronized(memory) { memory[key(name)] = Place(key(name), lat, lon) }
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(key(name), "$lat,$lon").apply()
    }

    /** Coordinates for [name], looking it up online if needed. Null when nothing matches or there is no internet. */
    fun lookup(ctx: Context, name: String): Place? {
        init(ctx)
        if (name.isBlank()) return null
        cached(name)?.let { return it }
        // Part of one of our names ("lib", "unisuites b") is enough, but one word of a long name in the area list is
        // not: "Ipoh" is the town, not "Ipoh Eye Specialist Centre" in Kampar.
        Places.matching(name).firstOrNull { Places.isSure(it, name) }?.let { return Place(name.trim(), it.lat, it.lon) }
        // Photon guesses freely, so keep only a place that shares a word with what was typed.
        val typed = Places.words(name).filter { it.length >= 3 }
        val sure = photon(name, 5).firstOrNull { h ->
            val have = Places.words(h.name + " " + h.area)
            typed.any { w -> have.any { it.startsWith(w) } }
        }
        var found = sure?.let { Place(name, it.lat, it.lon) } ?: search(name) ?: return null
        // OpenStreetMap puts "UTAR" in the middle of the campus, which is the lake: use our campus pin instead.
        if (Places.haversineKm(found, LAKE) < 0.3) Places.get("UTAR Kampar Campus").let { found = Place(name, it.lat, it.lon) }
        remember(ctx, name, found.lat, found.lon)
        return Place(name.trim(), found.lat, found.lon)
    }

    /** One suggestion under the From / To box: a name, where it is ([area], may be empty) and its spot. */
    data class Hit(val name: String, val area: String, val lat: Double, val lon: Double) {
        override fun toString() = name
    }

    /**
     * Places to suggest while [typed] is being typed: known places that fit first, then places that this
     * phone looked up before, then Photon's when [online] (that part can take seconds). Blocks; call it off the main thread.
     */
    fun suggest(ctx: Context, typed: String, max: Int = 8, online: Boolean = true): List<Hit> {
        init(ctx)
        val t = typed.trim()
        if (t.length < 2) return emptyList()
        val out = ArrayList<Hit>()
        val nearby = ctx.getString(R.string.place_near_campus)
        val byStudents = ctx.getString(R.string.place_by_students)
        for (p in Places.matching(t)) out.add(Hit(p.name, if (Places.isShared(p)) byStudents else nearby, p.lat, p.lon))
        synchronized(memory) {
            for ((k, p) in memory) if (Places.fits(k, t)) out.add(Hit(tidyCase(k), ctx.getString(R.string.place_used_before), p.lat, p.lon))
        }
        if (online && out.size < max) out.addAll(photon(t, max))
        // One line per name, and no two pins on (almost) the same spot.
        val seen = HashSet<String>()
        val kept = ArrayList<Hit>()
        for (h in out) {
            if (!seen.add(key(h.name))) continue
            if (kept.any { Places.haversineKm(Place("", it.lat, it.lon), Place("", h.lat, h.lon)) < 0.03 && key(it.name).contains(key(h.name)) }) continue
            kept.add(h)
            if (kept.size >= max) break
        }
        return kept
    }

    /** "kampar putra" -> "Kampar Putra", for names remembered in lower case. */
    private fun tidyCase(k: String) = k.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.titlecase(Locale.ROOT) } }

    /** Photon (OpenStreetMap search that matches part of a name), places in Malaysia, nearest to UTAR first. */
    private fun photon(name: String, max: Int): List<Hit> {
        val q = URLEncoder.encode(name.trim(), "UTF-8")
        val url = "https://photon.komoot.io/api/?q=$q&limit=${max + 6}&lat=4.3385&lon=101.1387&lang=en"
        val conn = try { URL(url).openConnection() as HttpURLConnection } catch (e: Exception) { return emptyList() }
        conn.connectTimeout = 6000
        conn.readTimeout = 6000
        conn.setRequestProperty("User-Agent", "UniRide/1.3 (Android carpool app)")
        return try {
            if (conn.responseCode != 200) return emptyList()
            val features = org.json.JSONObject(conn.inputStream.bufferedReader().use { it.readText() }).getJSONArray("features")
            val out = ArrayList<Hit>()
            for (i in 0 until features.length()) {
                val f = features.getJSONObject(i)
                val p = f.getJSONObject("properties")
                if (p.optString("countrycode").uppercase(Locale.ROOT) != "MY") continue
                val c = f.getJSONObject("geometry").getJSONArray("coordinates")
                val title = p.optString("name").ifEmpty {
                    listOf(p.optString("housenumber"), p.optString("street")).filter { it.isNotEmpty() }.joinToString(" ")
                }
                if (title.isEmpty()) continue
                val area = listOf("street", "district", "city", "state").map { p.optString(it) }
                    .filter { it.isNotEmpty() && it != title }.distinct().take(2).joinToString(", ")
                out.add(Hit(title, area, c.getDouble(1), c.getDouble(0)))
                if (out.size >= max) break
            }
            out
        } catch (e: Exception) {
            emptyList()
        } finally {
            conn.disconnect()
        }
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
        conn.setRequestProperty("User-Agent", "UniRide/1.3 (Android carpool app)")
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
