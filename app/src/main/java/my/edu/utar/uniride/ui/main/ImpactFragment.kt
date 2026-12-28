package my.edu.utar.uniride.ui.main

import android.app.Fragment
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.data.local.ShareProvider
import my.edu.utar.uniride.logic.Achievement
import my.edu.utar.uniride.logic.Medal
import my.edu.utar.uniride.logic.RewardRules
import my.edu.utar.uniride.logic.Rewards
import my.edu.utar.uniride.model.Impact
import my.edu.utar.uniride.ui.widget.BarsView
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.ui.widget.RingView
import my.edu.utar.uniride.ui.widget.TreeView
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.dp
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Impact dashboard: CO2 ring against a goal, a tree that grows with CO2 saved, counting tiles,
 * a four-week chart, the day streak, medals, achievements and a picture to share.
 */
class ImpactFragment : Fragment(), Refreshable {

    private lateinit var root: View

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        root = inflater.inflate(R.layout.fragment_impact, container, false)
        Fx.crossfade(root)
        return root
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun refresh() {
        val db = Db(activity)
        val uid = Session.userId(activity)
        val i = db.impact(uid)

        val fraction = (i.co2 / GOAL_KG).toFloat().coerceIn(0f, 1f)
        root.findViewById<RingView>(R.id.ring).setProgress(fraction)
        root.findViewById<TextView>(R.id.goal_pct).text = getString(R.string.goal_pct, (fraction * 100).roundToInt())
        root.findViewById<TextView>(R.id.goal_line).text = getString(R.string.goal_line, GOAL_KG.roundToInt().toString())

        showTree(previewKg() ?: i.co2)
        // A grown tree takes in about 21 kg of CO2 a year (about 1.75 kg a month); one phone charge is about 8 g.
        root.findViewById<TextView>(R.id.co2_compare).text = when {
            i.co2 <= 0.0 -> getString(R.string.co2_compare_none)
            i.co2 < 1.75 -> getString(R.string.co2_compare_phones, (i.co2 / 0.008).roundToInt())
            else -> getString(R.string.co2_compare_tree, String.format(Locale.US, "%.1f", i.co2 / 1.75))
        }

        Fx.countUp(root.findViewById(R.id.v_co2), i.co2.toFloat(), 1)
        Fx.countUp(root.findViewById(R.id.v_rides), i.rides.toFloat(), 0)
        Fx.countUp(root.findViewById(R.id.v_km), i.km.toFloat(), 1)
        Fx.countUp(root.findViewById(R.id.v_money), i.saved.toFloat(), 2)

        val weeks = db.weeklyCo2(uid, 4)
        root.findViewById<BarsView>(R.id.chart).setData(weeks, listOf("W1", "W2", "W3", getString(R.string.week_now)))

        val rewards = RewardRules.compute(db.sharedTrips(uid), i.co2, db.ratingsGiven(uid), db.getContact(uid).hasEmergency)
        showStreak(rewards)
        showMedals(rewards.medals)
        showAchievements(rewards.achievements)
        val share = root.findViewById<View>(R.id.btn_share_impact)
        Fx.pressable(share)
        share.setOnClickListener { shareImpact(i) }
        showDemoButton(db, uid)
    }

    private fun showStreak(r: Rewards) {
        root.findViewById<TextView>(R.id.streak_now).text =
            resources.getQuantityString(R.plurals.streak_now, r.currentStreak, r.currentStreak)
        root.findViewById<TextView>(R.id.streak_best).text =
            resources.getQuantityString(R.plurals.streak_best, r.bestStreak, r.bestStreak)
        root.findViewById<View>(R.id.streak_icon).alpha = if (r.currentStreak > 0) 1f else 0.35f
    }

    /** Medals in a 2 x 2 grid: the medal in its tier colour, its name, and a bar to the next tier. */
    private fun showMedals(medals: List<Medal>) {
        val grid = root.findViewById<LinearLayout>(R.id.medals)
        grid.removeAllViews()
        val tierNames = resources.getStringArray(R.array.medal_tiers)
        for (pair in medals.chunked(2)) {
            val row = LinearLayout(activity)
            for ((j, m) in pair.withIndex()) {
                val tile = LayoutInflater.from(activity).inflate(R.layout.item_medal, row, false)
                val colour = activity.getColor(TIER_COLOURS[m.tier])
                tile.findViewById<ImageView>(R.id.medal_icon).setColorFilter(colour)
                tile.findViewById<TextView>(R.id.medal_title).setText(m.title)
                tile.findViewById<TextView>(R.id.medal_tier).apply {
                    text = tierNames[m.tier]
                    setTextColor(if (m.tier == 0) activity.getColor(R.color.ink_muted) else colour)
                }
                val unit = getString(m.unit)
                val value = if (m.key == "co2") String.format(Locale.US, "%.1f", m.value) else m.value.roundToInt().toString()
                tile.findViewById<TextView>(R.id.medal_progress).text = m.next?.let {
                    getString(R.string.medal_next, value, (if (m.key == "co2") String.format(Locale.US, "%.0f", it) else it.roundToInt().toString()), unit)
                } ?: getString(R.string.medal_done, value, unit)
                val fill = tile.findViewById<View>(R.id.medal_fill)
                (fill.layoutParams as LinearLayout.LayoutParams).weight = m.progress.coerceAtLeast(0.02f)
                (tile.findViewById<View>(R.id.medal_rest).layoutParams as LinearLayout.LayoutParams).weight = 1f - m.progress
                tile.contentDescription = getString(m.title) + ", " + tierNames[m.tier]
                row.addView(tile, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (j == 1) marginStart = activity.dp(10)
                })
            }
            grid.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (grid.childCount > 0) topMargin = activity.dp(10)
            })
        }
    }

    /** Unlocked achievements first, with a lime tick; locked ones are faded with a lock. */
    private fun showAchievements(list: List<Achievement>) {
        val done = list.count { it.done }
        root.findViewById<TextView>(R.id.ach_title).text = getString(R.string.achievements_n, done, list.size)
        val box = root.findViewById<LinearLayout>(R.id.achievements)
        box.removeAllViews()
        for (a in list.sortedByDescending { it.done }) {
            val row = LayoutInflater.from(activity).inflate(R.layout.item_achievement, box, false)
            val icon = row.findViewById<ImageView>(R.id.ach_icon)
            icon.setImageResource(if (a.done) R.drawable.ic_check else R.drawable.ic_lock)
            icon.setColorFilter(activity.getColor(if (a.done) R.color.ink_fixed else R.color.ink_muted))
            icon.setBackgroundResource(if (a.done) R.drawable.bg_circle_lime else R.drawable.bg_circle_dim)
            row.findViewById<TextView>(R.id.ach_name).setText(a.title)
            row.findViewById<TextView>(R.id.ach_desc).setText(a.desc)
            row.alpha = if (a.done) 1f else 0.55f
            row.tag = "ach_" + a.key + (if (a.done) "_done" else "")
            box.addView(row)
        }
    }

    /**
     * Shares a picture of the user's impact (CO2 ring, tree and totals) with a short caption,
     * through any app they choose.
     */
    private fun shareImpact(i: Impact) {
        val parts = listOf(
            root.findViewById<View>(R.id.ring).parent.parent as View,
            root.findViewById<View>(R.id.tree).parent as View,
            root.findViewById<View>(R.id.v_rides).parent.parent as View
        )
        val pad = activity.dp(20)
        val gap = activity.dp(12)
        val width = parts.maxOf { it.width } + 2 * pad
        val footer = activity.dp(40)
        val height = parts.sumOf { it.height } + gap * (parts.size - 1) + 2 * pad + footer
        if (width <= 2 * pad || height <= 0) return
        val bmp = android.graphics.Bitmap.createBitmap(width, height, android.graphics.Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bmp)
        c.drawColor(activity.getColor(R.color.ink_fixed))
        var y = pad.toFloat()
        for (v in parts) {
            c.save()
            c.translate(pad.toFloat(), y)
            v.draw(c)
            c.restore()
            y += v.height + gap
        }
        val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = activity.getColor(R.color.lime)
            textSize = activity.dp(14).toFloat()
            typeface = activity.resources.getFont(R.font.jakarta_bold)
        }
        c.drawText(getString(R.string.share_footer), pad.toFloat(), height - pad.toFloat() + activity.dp(4), text)

        val file = java.io.File(ShareProvider.folder(activity), "uniride-impact.png")
        file.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
        val caption = resources.getQuantityString(R.plurals.share_impact_text, i.rides, i.rides, String.format(Locale.US, "%.1f", i.co2),
            root.findViewById<TextView>(R.id.tree_stage).text)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, ShareProvider.uri(activity, file.name))
            putExtra(Intent.EXTRA_TEXT, caption)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(Intent.createChooser(send, getString(R.string.share_impact)))
        } catch (e: android.content.ActivityNotFoundException) {
            Popup.banner(activity, R.string.no_app)
        }
    }

    /**
     * Debug builds only: fill the tab with four weeks of demo trips for a presentation, or take them out
     * again. Release builds never show this.
     */
    private fun showDemoButton(db: Db, uid: Long) {
        val btn = root.findViewById<TextView>(R.id.btn_demo)
        val debuggable = activity.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        if (!debuggable || uid < 0) { btn.visibility = View.GONE; return }
        val prefs = activity.getSharedPreferences("demo", android.content.Context.MODE_PRIVATE)
        val key = "rides_$uid"
        val ids = prefs.getStringSet(key, emptySet())!!.mapNotNull { it.toLongOrNull() }
        btn.visibility = View.VISIBLE
        btn.setText(if (ids.isEmpty()) R.string.demo_load else R.string.demo_remove)
        Fx.pressable(btn)
        btn.setOnClickListener {
            if (ids.isEmpty()) {
                val made = db.loadDemo(uid)
                prefs.edit().putStringSet(key, made.map { it.toString() }.toSet()).apply()
            } else {
                db.removeDemo(ids)
                prefs.edit().remove(key).apply()
            }
            refresh()
        }
    }

    /** Tree card: stage name, the tree itself, and a bar to the next stage. */
    private fun showTree(co2: Double) {
        val names = resources.getStringArray(R.array.tree_stages)
        val stage = STAGES_KG.indexOfLast { co2 >= it }
        val last = STAGES_KG.size - 1
        val within = if (stage == last) 1.0
            else (co2 - STAGES_KG[stage]) / (STAGES_KG[stage + 1] - STAGES_KG[stage])
        // Each stage is an equal step of growth, so early trips already change the tree.
        val growth = ((stage + within) / last).toFloat()
        root.findViewById<TreeView>(R.id.tree).apply {
            setGrowth(growth)
            contentDescription = names[stage]
            setOnClickListener { replay() }  // tap to watch it grow again from a seed
        }
        root.findViewById<TextView>(R.id.tree_stage).text = names[stage]
        root.findViewById<TextView>(R.id.tree_level).text = getString(R.string.tree_level, stage + 1, last + 1)
        root.findViewById<TextView>(R.id.tree_next).text = if (stage == last) getString(R.string.tree_full)
            else getString(R.string.tree_next, String.format(java.util.Locale.US, "%.1f", STAGES_KG[stage + 1] - co2), names[stage + 1])
        val fill = within.toFloat().coerceIn(0.02f, 1f)
        (root.findViewById<View>(R.id.tree_bar_fill).layoutParams as android.widget.LinearLayout.LayoutParams).weight = fill
        (root.findViewById<View>(R.id.tree_bar_rest).layoutParams as android.widget.LinearLayout.LayoutParams).weight = 1f - fill
        root.findViewById<View>(R.id.tree_bar).requestLayout()
    }

    /** Debug builds only: "tree_kg" in the launch intent shows the tree at that CO2, for screenshots of each stage. */
    private fun previewKg(): Double? {
        val debuggable = activity.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE != 0
        val extras = activity.intent?.extras ?: return null
        return if (debuggable && extras.containsKey("tree_kg")) extras.getFloat("tree_kg").toDouble() else null
    }

    companion object {
        /** No medal yet, bronze, silver, gold. */
        val TIER_COLOURS = intArrayOf(R.color.ink_3, R.color.bronze, R.color.silver, R.color.gold)

        /** kg of CO2 saved where each tree stage starts: seed, sprout, sapling, young, big, in blossom. */
        val STAGES_KG = doubleArrayOf(0.0, 0.5, 2.0, 5.0, 10.0, 20.0)

        /** A term goal for CO2 saved, in kg. */
        const val GOAL_KG = 5.0
    }
}
