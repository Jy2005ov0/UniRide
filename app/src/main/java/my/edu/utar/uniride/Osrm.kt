package my.edu.utar.uniride

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

class RouteResult(val km: Double, val minutes: Int, val points: List<DoubleArray>, val live: Boolean)

/**
 * REST client for the public OSRM routing service (the app's external endpoint).
 * GET /route/v1/driving/{lon,lat;lon,lat}?overview=full&geometries=geojson
 */
object Osrm {
    private val main = Handler(Looper.getMainLooper())

    /** Two public OSRM servers with the same API: if the first is busy or down, the second answers. */
    private val SERVERS = listOf(
        "https://router.project-osrm.org/route/v1/driving/",
        "https://routing.openstreetmap.de/routed-car/route/v1/driving/"
    )

    /** Road routes already fetched, so posting uses the same distance the map showed. */
    private val known = HashMap<String, RouteResult>()

    private fun key(a: Place, b: Place) =
        String.format(Locale.US, "%.5f,%.5f;%.5f,%.5f", a.lat, a.lon, b.lat, b.lon)

    /** The road route from [a] to [b], following the roads. Falls back to a straight-line estimate only when no server answers. */
    fun route(a: Place, b: Place, done: (RouteResult) -> Unit) {
        synchronized(known) { known[key(a, b)] }?.let { hit -> main.post { done(hit) }; return }
        Thread {
            var result: RouteResult? = null
            for (attempt in 0 until 2) {
                for (server in SERVERS) {
                    result = try { fetch(server, a, b) } catch (e: Exception) { null }
                    if (result != null) break
                }
                if (result != null) break
                Thread.sleep(1500)
            }
            val r = result?.also { synchronized(known) { known[key(a, b)] = it } } ?: fallback(a, b)
            main.post { done(r) }
        }.start()
    }

    private fun fetch(server: String, a: Place, b: Place): RouteResult {
        val url = server + String.format(
            Locale.US,
            "%f,%f;%f,%f?overview=full&geometries=geojson",
            a.lon, a.lat, b.lon, b.lat
        )
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 10000
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", "UniRide/1.1 (Android carpool app)")
        try {
            if (conn.responseCode != 200) throw IllegalStateException("HTTP " + conn.responseCode)
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val json = JSONObject(text)
            val route = json.getJSONArray("routes").getJSONObject(0)
            val coords = route.getJSONObject("geometry").getJSONArray("coordinates")
            val pts = ArrayList<DoubleArray>(coords.length())
            for (i in 0 until coords.length()) {
                val p = coords.getJSONArray(i)
                pts.add(doubleArrayOf(p.getDouble(1), p.getDouble(0)))
            }
            return RouteResult(
                route.getDouble("distance") / 1000.0,
                (route.getDouble("duration") / 60.0).toInt(),
                pts,
                true
            )
        } finally {
            conn.disconnect()
        }
    }

    /** Used when there is no network: straight line and an average speed of 60 km/h. */
    private fun fallback(a: Place, b: Place): RouteResult {
        val km = Places.estimateRoadKm(a, b)
        return RouteResult(
            km,
            (km).toInt(),
            listOf(doubleArrayOf(a.lat, a.lon), doubleArrayOf(b.lat, b.lon)),
            false
        )
    }
}
