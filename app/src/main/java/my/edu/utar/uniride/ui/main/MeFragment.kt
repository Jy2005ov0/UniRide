package my.edu.utar.uniride.ui.main

import android.app.Fragment
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import my.edu.utar.uniride.BuildConfig
import my.edu.utar.uniride.R
import my.edu.utar.uniride.data.Store
import my.edu.utar.uniride.data.local.Db
import my.edu.utar.uniride.data.local.Session
import my.edu.utar.uniride.logic.Level
import my.edu.utar.uniride.logic.Levels
import my.edu.utar.uniride.model.User
import my.edu.utar.uniride.service.Reminders
import my.edu.utar.uniride.ui.ride.DriverActivity
import my.edu.utar.uniride.ui.ride.SafetyActivity
import my.edu.utar.uniride.ui.widget.Popup
import my.edu.utar.uniride.util.Fx
import my.edu.utar.uniride.util.Lang
import my.edu.utar.uniride.util.Theme
import my.edu.utar.uniride.util.dp
import java.util.Locale

/**
 * The Me tab: who you are (name, email, verified badge), a few numbers, your safety details and
 * reviews, the app settings and logging out. Replaces the profile pop-up that used to open from the avatar.
 */
class MeFragment : Fragment(), Refreshable {

    private lateinit var list: LinearLayout

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, s: Bundle?): View {
        val ctx = activity
        list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(ctx.dp(20), ctx.dp(14), ctx.dp(20), ctx.dp(120))  // room for the floating tab bar
        }
        val scroll = ScrollView(ctx).apply {
            id = R.id.me_scroll
            isVerticalScrollBarEnabled = false
            addView(list)
        }
        Fx.crossfade(scroll)
        return scroll
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun refresh() {
        val a = activity as? MainActivity ?: return
        list.removeAllViews()
        val guest = Session.isGuest(a)
        val db = Db(a)
        val uid = Session.userId(a)
        val user = if (guest) null else db.getUser(uid)

        list.addView(TextView(a).apply {
            setText(R.string.tab_me)
            textSize = 28f
            typeface = resources.getFont(R.font.jakarta_extrabold)
            setTextColor(a.getColor(R.color.ink))
        })
        list.addView(hero(user), lp(top = 12))

        if (user != null) {
            val impact = db.impact(uid)
            val p = db.driverProfile(uid)
            val stats = LinearLayout(a).apply { orientation = LinearLayout.HORIZONTAL }
            stats.addView(stat(impact.rides.toString(), R.string.me_rides), weight(0))
            stats.addView(stat(if (p.count == 0) "–" else String.format(Locale.US, "★ %.1f", p.average), R.string.me_rating), weight(10))
            stats.addView(stat(String.format(Locale.US, "%.1f kg", impact.co2), R.string.me_co2), weight(10))
            list.addView(stats, lp(top = 10))

            section(R.string.me_account)
            val car = db.getCar(uid)
            group(
                row(R.id.profile_safety, R.drawable.ic_shield, getString(R.string.safety_title), getString(R.string.me_safety_sub), null) {
                    startActivity(Intent(a, SafetyActivity::class.java))
                },
                row(R.id.me_car, R.drawable.ic_trips, getString(R.string.me_car),
                    null, if (car.isSet) car.describe() else getString(R.string.me_not_added)) {
                    startActivity(Intent(a, SafetyActivity::class.java))
                },
                row(R.id.me_reviews, R.drawable.ic_star, getString(R.string.me_reviews), null,
                    if (p.count == 0) getString(R.string.me_no_reviews)
                    else resources.getQuantityString(R.plurals.n_ratings, p.count, p.count)) {
                    startActivity(Intent(a, DriverActivity::class.java)
                        .putExtra(DriverActivity.EXTRA_ID, uid).putExtra(DriverActivity.EXTRA_NAME, user.name))
                }
            )
        }

        section(R.string.me_settings)
        val settings = mutableListOf(
            row(R.id.profile_lang, R.drawable.ic_language, getString(R.string.language), null, Lang.name(a)) { a.chooseLanguage() },
            row(R.id.profile_theme, R.drawable.ic_moon, getString(R.string.appearance), null,
                resources.getStringArray(R.array.theme_names)[Theme.mode(a)]) { a.chooseTheme() }
        )
        if (!guest) settings += row(R.id.profile_remind, R.drawable.ic_bell, getString(R.string.reminders), null,
            Popup.leadText(a, Reminders.leadMinutes(a))) { a.chooseReminders { refresh() } }
        group(*settings.toTypedArray())

        section(R.string.me_help)
        group(row(R.id.me_how, R.drawable.ic_navigation, getString(R.string.me_how), null, null) {
            Popup.show(a, icon = R.drawable.ic_trips, title = getString(R.string.me_how),
                message = getString(R.string.me_how_text), primary = R.string.close)
        })

        val out = Button(a, null, 0, R.style.BtnOutline).apply {
            id = R.id.me_logout
            setText(if (guest) R.string.login else R.string.logout)
            if (!guest) setTextColor(a.getColor(R.color.danger))
            setOnClickListener { a.logOut() }
        }
        Fx.pressable(out)
        list.addView(out, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, a.dp(54)).apply { topMargin = a.dp(20) })
        if (!guest) list.addView(TextView(a).apply {
            id = R.id.me_delete
            setText(R.string.me_delete)
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, a.dp(12), 0, a.dp(4))
            setTextColor(a.getColor(R.color.text_secondary))
            Fx.pressable(this)
            setOnClickListener { confirmDelete() }
        }, lp(top = 4))
        list.addView(TextView(a).apply {
            text = getString(R.string.me_version, BuildConfig.VERSION_NAME)
            textSize = 12f
            gravity = Gravity.CENTER
            setTextColor(a.getColor(R.color.text_secondary))
        }, lp(top = 10))
    }

    /** Asks first, then deletes the account and everything it made, and goes back to the welcome screen. */
    private fun confirmDelete() {
        val a = activity as MainActivity
        Popup.show(a, icon = R.drawable.ic_shield, title = getString(R.string.me_delete_title),
            message = getString(R.string.me_delete_text), primary = R.string.me_delete_yes, secondary = R.string.cancel,
            onPrimary = {
                Store.deleteAccount(a, Session.userId(a)) { ok ->
                    if (a.isFinishing || a.isDestroyed) return@deleteAccount
                    if (ok) a.logOut() else Popup.banner(a, R.string.err_cloud)
                }
            })
    }

    /** The four levels, which one the user is on and how many trips to the next. */
    private fun showLevels(trips: Int) {
        val a = activity
        val box = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(0, a.dp(12), 0, 0)
        }
        val now = Level.of(trips)
        for (level in Level.entries) {
            val row = LinearLayout(a).apply {
                gravity = Gravity.CENTER_VERTICAL
                setPadding(a.dp(12), a.dp(8), a.dp(12), a.dp(8))
                if (level == now) setBackgroundResource(R.drawable.bg_chip_off)
            }
            row.addView(TextView(a).apply { Levels.badge(this, level, big = true) },
                LinearLayout.LayoutParams(a.dp(110), ViewGroup.LayoutParams.WRAP_CONTENT))
            row.addView(TextView(a).apply {
                text = if (level.from == 0) getString(R.string.level_start)
                       else resources.getQuantityString(R.plurals.level_from, level.from, level.from)
                textSize = 13f
                setTextColor(a.getColor(if (level == now) R.color.ink else R.color.text_secondary))
                if (level == now) typeface = resources.getFont(R.font.jakarta_bold)
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = a.dp(10) })
            box.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = a.dp(4)
            })
        }
        Popup.show(a, icon = R.drawable.ic_level,
            title = getString(R.string.level_title, getString(now.title)),
            message = resources.getQuantityString(R.plurals.level_trips, trips, trips) + " · " +
                Levels.progressText(a, trips) + "\n\n" + Levels.howText(a),
            primary = R.string.close, content = box)
    }

    /** Avatar, name, email, level badge and the verified badge (or "Browsing as a guest"). */
    private fun hero(user: User?): View {
        val a = activity
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            setPadding(a.dp(16), a.dp(16), a.dp(16), a.dp(16))
        }
        val avatar = TextView(a).apply {
            setBackgroundResource(R.drawable.bg_avatar)
            gravity = Gravity.CENTER
            textSize = 20f
            typeface = resources.getFont(R.font.jakarta_extrabold)
            setTextColor(a.getColor(R.color.ink_fixed))
            if (user == null) setText(R.string.initial_guest) else Fx.avatar(this, user.name)
            backgroundTintList = ColorStateList.valueOf(a.getColor(R.color.lime))
        }
        card.addView(avatar, LinearLayout.LayoutParams(a.dp(60), a.dp(60)))
        val info = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        // The name, with the level badge beside it.
        val nameRow = LinearLayout(a).apply { gravity = Gravity.CENTER_VERTICAL }
        nameRow.addView(TextView(a).apply {
            id = R.id.profile_name
            text = user?.name ?: getString(R.string.guest_profile)
            textSize = 19f
            typeface = resources.getFont(R.font.jakarta_extrabold)
            setTextColor(a.getColor(R.color.ink))
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = a.dp(160)   // leaves room for the badge beside a long name
        })
        info.addView(nameRow)
        if (user != null) {
            val db = Db(a)
            val trips = Levels.trips(db, user.id)
            // The whole name row opens the levels, so it is an easy target to tap.
            nameRow.minimumHeight = a.dp(40)
            Fx.pressable(nameRow)
            nameRow.setOnClickListener { showLevels(trips) }
            nameRow.addView(TextView(a).apply {
                id = R.id.me_level
                Levels.badge(this, Level.of(trips), big = true)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = a.dp(8) })
            info.addView(TextView(a).apply {
                id = R.id.profile_email
                text = user.email
                textSize = 13f
                setTextColor(a.getColor(R.color.text_secondary))
            })
            info.addView(TextView(a).apply {
                setText(R.string.verified)
                textSize = 12f
                typeface = resources.getFont(R.font.jakarta_bold)
                setTextColor(a.getColor(R.color.emerald_dark))
                setBackgroundResource(R.drawable.bg_tag_mint)
                setPadding(a.dp(10), a.dp(4), a.dp(10), a.dp(4))
                setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_check, 0, 0, 0)
                compoundDrawablePadding = a.dp(4)
                compoundDrawableTintList = ColorStateList.valueOf(a.getColor(R.color.emerald_dark))
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = a.dp(8) })
        } else {
            info.addView(TextView(a).apply {
                setText(R.string.me_guest_text)
                textSize = 13f
                setTextColor(a.getColor(R.color.text_secondary))
            })
        }
        card.addView(info, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = a.dp(14) })
        return card
    }

    private fun stat(value: String, label: Int): View {
        val a = activity
        return LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundResource(R.drawable.bg_card)
            setPadding(a.dp(6), a.dp(12), a.dp(6), a.dp(12))
            addView(TextView(a).apply {
                text = value
                textSize = 18f
                maxLines = 1
                gravity = Gravity.CENTER
                typeface = resources.getFont(R.font.jakarta_extrabold)
                setTextColor(a.getColor(R.color.ink))
            })
            addView(TextView(a).apply {
                setText(label)
                textSize = 12f
                maxLines = 1
                gravity = Gravity.CENTER
                setTextColor(a.getColor(R.color.text_secondary))
            })
        }
    }

    private fun section(title: Int) {
        val a = activity
        list.addView(TextView(a).apply {
            text = getString(title).uppercase(Locale.getDefault())
            textSize = 12f
            letterSpacing = 0.08f
            typeface = resources.getFont(R.font.jakarta_bold)
            setTextColor(a.getColor(R.color.text_secondary))
            setPadding(a.dp(4), 0, 0, 0)
        }, lp(top = 22))
    }

    /** Rows on one white card, with thin lines between them. */
    private fun group(vararg rows: View) {
        val a = activity
        val card = LinearLayout(a).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundResource(R.drawable.bg_card)
            clipToOutline = true
        }
        rows.forEachIndexed { i, r ->
            if (i > 0) card.addView(View(a).apply { setBackgroundColor(a.getColor(R.color.line)) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1).apply { marginStart = a.dp(62) })
            card.addView(r)
        }
        list.addView(card, lp(top = 8))
    }

    /** One tappable row: an icon in a mint square, the name (and a line under it), a value and an arrow. */
    private fun row(id: Int, icon: Int, label: String, sub: String?, value: String?, onClick: () -> Unit): View {
        val a = activity
        val row = LinearLayout(a).apply {
            this.id = id
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = a.dp(60)
            setPadding(a.dp(14), a.dp(10), a.dp(14), a.dp(10))
            isClickable = true
            setOnClickListener { onClick() }
        }
        row.addView(ImageView(a).apply {
            setImageResource(icon)
            setColorFilter(a.getColor(R.color.emerald))
            setBackgroundResource(R.drawable.bg_tag_mint)
            setPadding(a.dp(8), a.dp(8), a.dp(8), a.dp(8))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(a.dp(36), a.dp(36)))
        val words = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        words.addView(TextView(a).apply {
            this.text = label
            textSize = 15f
            typeface = resources.getFont(R.font.jakarta_bold)
            setTextColor(a.getColor(R.color.ink))
        })
        if (sub != null) words.addView(TextView(a).apply {
            this.text = sub
            textSize = 12f
            setTextColor(a.getColor(R.color.text_secondary))
        })
        row.addView(words, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = a.dp(12) })
        if (value != null) row.addView(TextView(a).apply {
            this.text = value
            textSize = 13f
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            maxWidth = a.dp(150)
            setTextColor(a.getColor(R.color.text_secondary))
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = a.dp(8) })
        row.addView(ImageView(a).apply {
            setImageResource(R.drawable.ic_arrow_forward)
            setColorFilter(a.getColor(R.color.text_secondary))
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }, LinearLayout.LayoutParams(a.dp(16), a.dp(16)).apply { marginStart = a.dp(6) })
        Fx.pressable(row)
        return row
    }

    private fun lp(top: Int) = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        .apply { topMargin = activity.dp(top) }

    private fun weight(start: Int) = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        .apply { marginStart = activity.dp(start) }
}
