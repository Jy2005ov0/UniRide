package my.edu.utar.uniride

import android.app.Application
import java.util.TimeZone

/**
 * Every ride is around UTAR Kampar, so the app shows and picks every date and time in Malaysia time,
 * whatever time zone the phone is set to. Otherwise a phone (or emulator) left on another zone would call
 * yesterday "Today" and let a ride be posted for it.
 */
class UniRideApp : Application() {
    override fun onCreate() {
        TimeZone.setDefault(TimeZone.getTimeZone(ZONE))
        super.onCreate()
    }

    companion object {
        const val ZONE = "Asia/Kuala_Lumpur"
    }
}
