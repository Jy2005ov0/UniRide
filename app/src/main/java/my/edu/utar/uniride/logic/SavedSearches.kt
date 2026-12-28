package my.edu.utar.uniride.logic

import android.content.Context
import my.edu.utar.uniride.data.local.Db
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/**
 * "Tell me about new rides" for a route the user searched. Kept on this phone (up to [MAX] routes);
 * the background check that already runs for cancel alerts looks for new rides that match each one.
 */
object SavedSearches {
    private const val PREFS = "saved_searches"
    const val MAX = 3

    class Saved(val from: String, val to: String, val afterId: Long)

    private fun key(uid: Long) = "list_$uid"
    private fun norm(s: String) = s.trim().lowercase(Locale.ROOT)

    fun list(ctx: Context, uid: Long): List<Saved> {
        val raw = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(key(uid), null) ?: return emptyList()
        return runCatching {
            val a = JSONArray(raw)
            (0 until a.length()).map { a.getJSONObject(it) }.map { Saved(it.getString("from"), it.getString("to"), it.getLong("after")) }
        }.getOrDefault(emptyList())
    }

    private fun write(ctx: Context, uid: Long, items: List<Saved>) {
        val a = JSONArray()
        for (s in items) a.put(JSONObject().put("from", s.from).put("to", s.to).put("after", s.afterId))
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(key(uid), a.toString()).apply()
    }

    fun isSaved(ctx: Context, uid: Long, from: String, to: String) =
        list(ctx, uid).any { norm(it.from) == norm(from) && norm(it.to) == norm(to) }

    /** Saves or removes the route; returns true when it is now saved. The oldest goes when there are more than [MAX]. */
    fun toggle(ctx: Context, uid: Long, from: String, to: String): Boolean {
        val now = list(ctx, uid)
        if (isSaved(ctx, uid, from, to)) {
            write(ctx, uid, now.filterNot { norm(it.from) == norm(from) && norm(it.to) == norm(to) })
            return false
        }
        // Only rides posted after this moment count as new.
        val newest = Db(ctx).upcomingRides(uid).maxOfOrNull { it.id } ?: 0L
        write(ctx, uid, (now + Saved(from.trim(), to.trim(), newest)).takeLast(MAX))
        return true
    }

    /** New rides for each saved route since the last check, and moves each route's mark past them. */
    fun newMatches(ctx: Context, uid: Long): List<Pair<Saved, List<my.edu.utar.uniride.model.Ride>>> {
        val saved = list(ctx, uid)
        if (saved.isEmpty()) return emptyList()
        val rides = Db(ctx).upcomingRides(uid)
        val out = ArrayList<Pair<Saved, List<my.edu.utar.uniride.model.Ride>>>()
        val moved = saved.map { s ->
            val fresh = Matcher.search(rides.filter { it.id > s.afterId }, s.from, s.to, Filters()).map { it.ride }
            if (fresh.isNotEmpty()) out.add(s to fresh)
            Saved(s.from, s.to, maxOf(s.afterId, rides.maxOfOrNull { it.id } ?: 0L))
        }
        write(ctx, uid, moved)
        return out
    }
}
