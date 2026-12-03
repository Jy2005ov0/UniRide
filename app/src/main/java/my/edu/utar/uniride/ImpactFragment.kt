package my.edu.utar.uniride

import android.app.Fragment
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import kotlin.math.roundToInt

/** Impact dashboard: CO2 ring against a goal, counting tiles and a four-week bar chart. */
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

        Fx.countUp(root.findViewById(R.id.v_co2), i.co2.toFloat(), 1)
        Fx.countUp(root.findViewById(R.id.v_rides), i.rides.toFloat(), 0)
        Fx.countUp(root.findViewById(R.id.v_km), i.km.toFloat(), 1)
        Fx.countUp(root.findViewById(R.id.v_money), i.saved.toFloat(), 2)

        val weeks = db.weeklyCo2(uid, 4)
        root.findViewById<BarsView>(R.id.chart).setData(weeks, listOf("W1", "W2", "W3", getString(R.string.week_now)))
    }

    companion object {
        /** A term goal for CO2 saved, in kg. */
        const val GOAL_KG = 5.0
    }
}
