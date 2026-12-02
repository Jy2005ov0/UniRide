package my.edu.utar.uniride

import android.app.Fragment
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView

/** Dashboard with the numbers counting up. */
class ImpactFragment : Fragment() {

    private lateinit var root: View

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        root = inflater.inflate(R.layout.fragment_impact, container, false)
        Fx.crossfade(root)
        return root
    }

    override fun onResume() {
        super.onResume()
        val i = Db(activity).impact(Session.userId(activity))
        Fx.countUp(root.findViewById<TextView>(R.id.v_rides), i.rides.toFloat(), 0)
        Fx.countUp(root.findViewById<TextView>(R.id.v_km), i.km.toFloat(), 1)
        Fx.countUp(root.findViewById<TextView>(R.id.v_co2), i.co2.toFloat(), 1)
        Fx.countUp(root.findViewById<TextView>(R.id.v_money), i.saved.toFloat(), 2)
    }
}
