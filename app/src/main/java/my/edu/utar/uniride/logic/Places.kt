package my.edu.utar.uniride.logic

import my.edu.utar.uniride.data.remote.Geo
import my.edu.utar.uniride.model.Place
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Places around UTAR Kampar that the app knows without going online. */
object Places {
    /** The main places students travel between. Matching a part of a name ("west") prefers these. */
    val main = listOf(
        // At the Library, not the middle of the campus: the middle is the lake.
        Place("UTAR Kampar Campus", 4.33972, 101.14303),
        Place("Westlake", 4.3313, 101.1348),
        Place("Unisuites", 4.32784, 101.14782),
        Place("Meadow Park", 4.31582, 101.12403),
        Place("Champs Elysees", 4.32234, 101.12492),
        Place("Stanford", 4.3355, 101.1470),
        Place("Taman Mahsuri Impian", 4.32808, 101.15182),
        Place("Kampar Town", 4.3070, 101.1500),
        Place("Gopeng", 4.4710, 101.1660),
        Place("Tapah", 4.1980, 101.2610)
    )

    /** Exact spots on and around campus, taken from OpenStreetMap, so a pin lands on the right building. */
    val spots = listOf(
        // Block letters from UTAR's Department of Estates & Facilities; spots from OpenStreetMap.
        Place("UTAR Block A (Heritage Hall)", 4.33517, 101.14118),
        Place("UTAR Block B (Learning Complex I)", 4.33626, 101.14119),
        Place("UTAR Block C (Student Pavilion I)", 4.33723, 101.14235),
        Place("UTAR Block D (FSc)", 4.33795, 101.14375),
        Place("UTAR Block E (FEGT)", 4.33863, 101.14355),
        Place("UTAR Block F (Administration)", 4.33963, 101.14358),
        Place("UTAR Block G (Library)", 4.33972, 101.14303),
        Place("UTAR Block H (FBF)", 4.34095, 101.14300),
        Place("UTAR Block I (Lecture Complex I)", 4.34078, 101.14262),
        Place("UTAR Block K (Student Pavilion II)", 4.34200, 101.14125),
        Place("UTAR Block L (Lecture Complex II)", 4.34175, 101.14005),
        Place("UTAR Block M (Grand Hall)", 4.34029, 101.13768),
        Place("UTAR Block N (FICT)", 4.33874, 101.13671),
        Place("UTAR Block P (FAS)", 4.33849, 101.13719),
        Place("Hospital UTAR", 4.33575, 101.13371),
        Place("Unisuites Block A", 4.32712, 101.14766),
        Place("Unisuites Block B", 4.32765, 101.14767),
        Place("Unisuites Block C", 4.32825, 101.14779),
        Place("Unisuites Block D", 4.32906, 101.14800),
        Place("Kampar Lake Campus Condominium", 4.33194, 101.14552),
        Place("Westlake Villas", 4.32717, 101.13251),
        Place("Kampus West City Condo", 4.32467, 101.12983),
        Place("The Trails of Kampar", 4.31992, 101.12363),
        Place("Kampar Putra", 4.32128, 101.12992),
        Place("Kampar Putra Sentral", 4.31736, 101.13153),
        Place("Kampar Bus Terminal", 4.31586, 101.14914),
        Place("Grand Kampar Hotel", 4.32754, 101.14528),
        Place("Lotus's Kampar", 4.33489, 101.15403),
        Place("Econsave Kampar", 4.32737, 101.14701),
        Place("McDonald's Kampar", 4.32631, 101.14472),
        Place("Hospital Kampar", 4.31222, 101.15694),
        Place("MH UniLodge", 4.32963, 101.15449)
    )

    val all = main + spots

    /** More places around Kampar from open map data (OpenStreetMap and Overture Maps), read from assets/places.tsv by [Geo.init]. */
    @Volatile var area: List<Place> = emptyList()

    /** Places students added for everyone (supabase/add_shared_places.sql), kept up to date by [Geo]. */
    @Volatile var shared: List<Place> = emptyList()

    /** Every place the app knows without searching online, most trusted first. */
    fun everything(): List<Place> = all + shared + area

    /** Known places by their name in plain words, rebuilt when the area or shared list changes. */
    @Volatile private var index: Triple<List<Place>, List<Place>, Map<String, Place>>? = null

    private fun byName(): Map<String, Place> {
        val a = area
        val s = shared
        index?.let { if (it.first === a && it.second === s) return it.third }
        val map = HashMap<String, Place>()
        // The first place with a name wins, so the app's own list comes before open map data.
        for (p in all + s + a) map.putIfAbsent(words(p.name).joinToString(" "), p)
        index = Triple(a, s, map)
        return map
    }

    /** The known place with exactly this name (ignoring capitals, punctuation and extra spaces), or null. */
    fun listed(name: String): Place? {
        val t = words(name).joinToString(" ")
        return if (t.isEmpty()) null else byName()[t]
    }

    /** Words of a name, lower case, without punctuation: "Lotus's Kampar" -> [lotuss, kampar]. */
    fun words(text: String): List<String> =
        text.lowercase(Locale.ROOT).replace(Regex("[^\\p{L}\\p{N}\\s]"), "").split(Regex("\\s+")).filter { it.isNotEmpty() }

    /**
     * Whether every typed word starts a different word of [name]: "uni b" fits "Unisuites Block B",
     * "utar block b" does not fit "UTAR Block N", and "lib" fits "UTAR Library".
     */
    fun fits(name: String, typed: String): Boolean {
        val want = words(typed)
        if (want.isEmpty()) return false
        val left = words(name).toMutableList()
        // Longer typed words first, so a short one ("b") cannot take the word a long one needs.
        for (w in want.sortedByDescending { it.length }) {
            val i = left.indexOfFirst { it.startsWith(w) }
            if (i < 0) return false
            left.removeAt(i)
        }
        return true
    }

    /**
     * Known places that fit [typed], best first: the exact name, then names with more of the typed words as whole
     * words, then names that start with it, then the main
     * places, campus spots, places students added and the rest of the area, and shorter names before longer ones.
     */
    fun matching(typed: String): List<Place> {
        val t = words(typed).joinToString(" ")
        val shared = shared.toSet()
        fun source(p: Place) = when (p) {
            in main -> 0
            in spots -> 1
            in shared -> 2
            else -> 3
        }
        val want = words(typed)
        // Typed words that are whole words of the name: "unisuites b" is Block B, not Block A ("b" only starts "block").
        fun whole(p: Place) = words(p.name).let { have -> want.count { it in have } }
        return everything().filter { fits(it.name, typed) }.distinctBy { words(it.name).joinToString(" ") }.sortedWith(compareBy(
            { words(it.name).joinToString(" ") != t },
            { -whole(it) },
            { !words(it.name).joinToString(" ").startsWith(t) },
            { source(it) },
            { it.name.length }))
    }

    /**
     * Whether [typed] is enough to mean [p] without the user picking it: always for our own places, and for a
     * place from the area list or from other students only when the typed words cover at least half of its name.
     */
    fun isSure(p: Place, typed: String): Boolean {
        if (p in main || p in spots) return true
        return words(typed).size * 2 >= words(p.name).size
    }

    /** Where a known place came from, for the line under a suggestion. */
    fun isShared(p: Place) = p in shared

    /** Our own place, or one this phone has already looked up on the map ([Geo]); null if neither. */
    fun find(name: String): Place? = Geo.cached(name)

    /** For the app's own demo places, which are always known. */
    fun get(name: String): Place = all.first { it.name == name }

    fun names(): List<String> = all.map { it.name }

    fun haversineKm(a: Place, b: Place): Double {
        val r = 6371.0
        val dLat = Math.toRadians(b.lat - a.lat)
        val dLon = Math.toRadians(b.lon - a.lon)
        val h = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(a.lat)) * cos(Math.toRadians(b.lat)) * sin(dLon / 2) * sin(dLon / 2)
        return r * 2 * atan2(sqrt(h), sqrt(1 - h))
    }

    /** Road distance is usually longer than the straight line; 1.3 is a rough factor. */
    fun estimateRoadKm(a: Place, b: Place): Double = haversineKm(a, b) * 1.3
}
