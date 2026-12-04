package my.edu.utar.uniride

import android.app.Fragment
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.roundToInt

/** Impact dashboard: CO2 ring against a goal, a tree that grows with CO2 saved, counting tiles and a four-week bar chart. */
class ImpactFragment : Fragment() {

    private lateinit var root: View

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        root = inflater.inflate(R.layout.fragment_impact, container, false)
        Fx.crossfade(root)
        return root
    }

    override fun onResume() {
        super.onResume()
        val db = Db(activity)
        val uid = Session.userId(activity)
        val i = db.impact(uid)

        val fraction = (i.co2 / GOAL_KG).toFloat().coerceIn(0f, 1f)
        root.findViewById<RingView>(R.id.ring).setProgress(fraction)
        root.findViewById<TextView>(R.id.goal_pct).text = getString(R.string.goal_pct, (fraction * 100).roundToInt())
        root.findViewById<TextView>(R.id.goal_line).text = getString(R.string.goal_line, GOAL_KG.roundToInt().toString())

        showTree(previewKg() ?: i.co2)

        Fx.countUp(root.findViewById(R.id.v_co2), i.co2.toFloat(), 1)
        Fx.countUp(root.findViewById(R.id.v_rides), i.rides.toFloat(), 0)
        Fx.countUp(root.findViewById(R.id.v_km), i.km.toFloat(), 1)
        Fx.countUp(root.findViewById(R.id.v_money), i.saved.toFloat(), 2)

        val weeks = db.weeklyCo2(uid, 4)
        root.findViewById<BarsView>(R.id.chart).setData(weeks, listOf("W1", "W2", "W3", getString(R.string.week_now)))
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
        /** kg of CO2 saved where each tree stage starts: seed, sprout, sapling, young, big, in blossom. */
        val STAGES_KG = doubleArrayOf(0.0, 0.5, 2.0, 5.0, 10.0, 20.0)

        /** A term goal for CO2 saved, in kg. */
        const val GOAL_KG = 5.0
    }
}
