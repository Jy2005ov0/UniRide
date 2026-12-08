package my.edu.utar.uniride.ui.ride

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.logic.Levels
import my.edu.utar.uniride.logic.Reviews
import my.edu.utar.uniride.ui.BaseActivity
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.dp
import java.util.Locale

/** A driver's public profile: car, trips, score with a star breakdown, what riders say most, and recent reviews. */
class DriverActivity : BaseActivity() {

    companion object {
        const val EXTRA_ID = "driver_id"
        const val EXTRA_NAME = "driver_name"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_driver)
        val db = Db(this)
        val id = intent.getLongExtra(EXTRA_ID, -1L)
        val name = intent.getStringExtra(EXTRA_NAME) ?: db.getUser(id)?.name ?: ""

        val back = findViewById<View>(R.id.back)
        Fx.pressable(back)
        back.setOnClickListener { finish() }

        Fx.avatar(findViewById(R.id.avatar), name)
        findViewById<TextView>(R.id.name).text = name
        Levels.badge(findViewById(R.id.level), Levels.of(db, id), big = true)
        val car = db.getCar(id)
        if (car.isSet) findViewById<TextView>(R.id.car).apply {
            text = car.describe()
            visibility = View.VISIBLE
        }

        val p = db.driverProfile(id)
        findViewById<TextView>(R.id.stat_trips).text = p.tripsDriven.toString()
        findViewById<TextView>(R.id.stat_riders).text = p.ridersCarried.toString()
        findViewById<TextView>(R.id.stat_reviews).text = p.count.toString()

        // Score: the average and five bars, 5 stars at the top.
        findViewById<TextView>(R.id.avg).text = if (p.count == 0) "–" else String.format(Locale.US, "%.1f", p.average)
        findViewById<TextView>(R.id.avg_stars).text = starText(Math.round(p.average).toInt())
        findViewById<TextView>(R.id.avg_count).text = resources.getQuantityString(R.plurals.n_ratings, p.count, p.count)
        val bars = findViewById<LinearLayout>(R.id.bars)
        val most = maxOf(1, p.histogram.maxOrNull() ?: 0)
        for (s in 5 downTo 1) bars.addView(barRow(s, p.histogram[s - 1], most))

        // What riders say most often.
        val tagsBox = findViewById<LinearLayout>(R.id.tags)
        if (p.topTags.isEmpty()) {
            findViewById<View>(R.id.tags_title).visibility = View.GONE
            tagsBox.visibility = View.GONE
        } else {
            var row: LinearLayout? = null
            p.topTags.take(6).forEachIndexed { i, (tag, n) ->
                if (i % 2 == 0) {
                    row = LinearLayout(this).also {
                        tagsBox.addView(it, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            if (i > 0) topMargin = dp(6)
                        })
                    }
                }
                row!!.addView(TextView(this, null, 0, R.style.Chip).apply {
                    text = getString(R.string.tag_count, Reviews.label(this@DriverActivity, tag), n)
                    this.tag = "says_$tag"
                    setBackgroundResource(R.drawable.bg_tag_mint)
                    setTextColor(getColor(R.color.emerald_dark))
                    minHeight = dp(38)
                }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = if (i % 2 == 0) dp(6) else 0
                })
            }
            if (p.topTags.take(6).size % 2 == 1) row!!.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        }

        // Recent reviews with a tag or comment.
        val list = findViewById<LinearLayout>(R.id.reviews)
        if (p.recent.isEmpty()) findViewById<View>(R.id.no_reviews).visibility = View.VISIBLE
        val inflater = LayoutInflater.from(this)
        p.recent.forEachIndexed { i, r ->
            val v = inflater.inflate(R.layout.item_review, list, false)
            v.tag = "review_$i"
            val who = Reviews.shortName(r.raterName).ifBlank { getString(R.string.a_rider) }
            Fx.avatar(v.findViewById(R.id.r_avatar), who)
            v.findViewById<TextView>(R.id.r_name).text = who
            v.findViewById<TextView>(R.id.r_when).text = Reviews.ago(this, r.createdMs)
            v.findViewById<TextView>(R.id.r_stars).text = starText(r.stars)
            if (r.tags.isNotEmpty()) v.findViewById<TextView>(R.id.r_tags).apply {
                text = r.tags.joinToString("  ·  ") { Reviews.label(this@DriverActivity, it) }
                visibility = View.VISIBLE
            }
            if (r.comment.isNotBlank()) v.findViewById<TextView>(R.id.r_comment).apply {
                text = getString(R.string.quoted, r.comment)
                visibility = View.VISIBLE
            }
            list.addView(v)
            Fx.staggerIn(v, i)
        }
    }

    private fun starText(n: Int) = "★".repeat(n.coerceIn(0, 5)) + "☆".repeat(5 - n.coerceIn(0, 5))

    /** "5 ★ ▬▬▬▬▬▬▬ 3" */
    private fun barRow(stars: Int, n: Int, most: Int): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            tag = "bar_$stars"
            setPadding(0, dp(2), 0, dp(2))
        }
        row.addView(TextView(this).apply {
            text = "$stars★"
            textSize = 12f
            setTextColor(getColor(R.color.text_secondary))
            minWidth = dp(26)
        })
        val track = FrameLayout(this).apply { setBackgroundResource(R.drawable.bg_bar_track_light) }
        val fill = View(this).apply { setBackgroundResource(R.drawable.bg_bar_fill_amber) }
        track.addView(fill, FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT))
        row.addView(track, LinearLayout.LayoutParams(0, dp(8), 1f).apply { marginStart = dp(4); marginEnd = dp(8) })
        row.addView(TextView(this).apply {
            text = n.toString()
            textSize = 12f
            setTextColor(getColor(R.color.text_secondary))
            minWidth = dp(18)
            gravity = android.view.Gravity.END
        })
        // Grow the bar once the track has a width.
        track.post {
            val target = (track.width * n / most.toFloat()).toInt()
            val lp = fill.layoutParams
            android.animation.ValueAnimator.ofInt(0, target).apply {
                duration = 700
                startDelay = (5 - stars) * 60L
                interpolator = android.view.animation.DecelerateInterpolator()
                addUpdateListener { lp.width = it.animatedValue as Int; fill.layoutParams = lp }
                start()
            }
        }
        return row
    }
}
