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

    fun route(a: Place, b: Place, done: (RouteResult) -> Unit) {
        Thread {
            val result = try {
                fetch(a, b)
            } catch (e: Exception) {
                fallback(a, b)
            }
            main.post { done(result) }
        }.start()
    }

    private fun fetch(a: Place, b: Place): RouteResult {
        val url = String.format(
            Locale.US,
            "https://router.project-osrm.org/route/v1/driving/%f,%f;%f,%f?overview=full&geometries=geojson",
            a.lon, a.lat, b.lon, b.lat
        )
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.requestMethod = "GET"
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
