# UniRide

**A campus-verified peer-to-peer carpool app for UTAR Kampar.**

UTAR Kampar has no on-campus housing, so every student and staff member travels in from areas such as
Westlake, Unisuites, Meadow Park, Champs Elysees and Stanford. Campus buses fill up at peak hours, e-hailing
is expensive, and carpools are arranged informally through XiaoHongShu and WhatsApp screenshots. UniRide turns
this into a structured service. Verified drivers post trips to or from campus, and verified riders search,
compare the rate per seat and book a seat.

The app is aligned with **UN SDG 11: Sustainable Cities and Communities**:

| SDG 11 target | How UniRide contributes |
|---|---|
| **11.2** Safe, affordable, sustainable transport | A low-cost option when buses are full. The fair cost-sharing rate keeps prices low, and only campus members with ratings can take part. |
| **11.6** Reduce cities' environmental impact | More people per car means fewer cars on the road. The Impact tab shows each user the CO₂ they avoided. |

---

## Features

### Account and access
- **Campus-verified sign-up.** You can register only with a UTAR email (`@1utar.my` or `@utar.edu.my`). Your name must not be empty, your password must be at least 6 characters, and both password fields must match.
- **Secure log-in.** Passwords are never stored in plain text. Each one is hashed with PBKDF2-HMAC-SHA256 (10,000 iterations) and a random 16-byte salt.
- **Remembered session.** You stay logged in between launches (SharedPreferences) until you tap **Log out**.
- **Guest mode.** Tap **Continue as guest** to browse rides without an account. Booking, posting and rating show a prompt to log in.
- **Profile.** Tap the greeting at the top to see your name, email and verified status.

### Find a ride (Find tab)
- See all upcoming rides from other users, soonest first.
- Filter by **From** and **To** place, and by ride type: **All**, **Commute** (30 km or less) or **Long trip** (over 30 km).
- Each card shows the route, departure time, driver name and rating (★), seats left and the price per seat.

### Ride details
- **Route map** on OpenStreetMap (osmdroid), showing the real road route drawn from the OSRM routing service, with start and end markers.
- **Book a seat** or **Cancel booking**. The seat count and seat bar update immediately, and an animated tick confirms the booking.
- Clear messages when a ride is full, already booked by you, or is your own ride.
- **Rate the driver** from 1 to 5 stars after booking. Rating the same ride again updates your earlier rating.
- **Navigate with live traffic** opens the same trip in Google Maps.
- **Works offline.** Without internet, the app shows a straight-line estimate instead of the OSRM route.

### Post a ride (Post tab)
- Choose the start, destination, date, time and number of seats (1–6).
- A **fair rate** is previewed live while you change the options:

  ```
  rate per seat (RM) = distance (km) × RM0.50 ÷ (seats offered + 1)
  ```

  The driver counts as one of the people sharing the cost. The rate is fixed when you post, using the real road distance from OSRM.
- Checks that the two places are different and the time is in the future.

### My Trips tab
- Lists the rides you booked and the rides you posted, labelled **Booked** or **You are driving**.
- Read from the phone's SQLite database, so it **works without internet**.

### Impact tab
Your personal sustainability dashboard, with animated counters for:
- **Rides shared**
- **Kilometres shared**
- **CO₂ avoided (kg)**, estimated at 0.17 kg CO₂ per car-km avoided
- **Money saved vs driving alone (RM)**, estimated at RM0.50 per km

---

## Assignment requirements

| Requirement | Where in UniRide |
|---|---|
| Custom launcher icon | `res/mipmap-anydpi-v26/ic_launcher.xml`, `res/drawable/ic_launcher_fg.xml` |
| Stores, updates **and** retrieves data on the device | SQLite in `Db.kt`: users, rides, bookings and ratings. Booking and cancelling update seat counts. The session is kept in SharedPreferences (`Session.kt`). |
| Connects to an external endpoint | OSRM REST API (`Osrm.kt`), which calls `router.project-osrm.org/route/v1/driving/…` for the road distance, travel time and route shape. OpenStreetMap map tiles also load from the network. |

---

## Tech stack

- **Language:** Kotlin
- **UI:** Android framework Views (XML layouts, `Activity` and `Fragment`)
- **Storage:** SQLite (`SQLiteOpenHelper`) and SharedPreferences
- **Networking:** `HttpURLConnection` and `org.json` on a background thread
- **Map:** [osmdroid](https://github.com/osmdroid/osmdroid) 6.1.18, OpenStreetMap tiles, no API key needed
- **Min SDK** 26 (Android 8.0) · **Target SDK** 34 (Android 14)

## Project structure

```
app/src/main/java/my/edu/utar/uniride/
├── LoginActivity.kt       Log in, guest mode, link to register
├── RegisterActivity.kt    Sign-up with campus email check
├── MainActivity.kt        Hosts the four tabs, plus log out
├── SearchFragment.kt      Find tab: list of rides and filters
├── PostFragment.kt        Post tab: offer a ride, live rate preview
├── TripsFragment.kt       My Trips tab: bookings and posted rides
├── ImpactFragment.kt      Impact tab: CO₂ and savings dashboard
├── RideDetailActivity.kt  Map, book or cancel, rate, navigate
├── RideAdapter.kt         Ride cards in the lists
├── Db.kt                  SQLite: users, rides, bookings, ratings, demo data
├── Osrm.kt                REST client for the OSRM routing API
├── Session.kt             Logged-in user and guest handling
├── Models.kt              Data classes, rate rules, campus places
└── Fx.kt                  Animations: press, shake, stagger, count-up, tick
```

## Build and run

1. Open the project folder in **Android Studio** and let Gradle sync.
2. Start an emulator or connect a phone (Android 8.0 or newer).
3. Click **Run ▶**, or build from the command line:

   ```bash
   ./gradlew assembleDebug
   ```

   The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

On first launch, the app fills the database with demo rides around Kampar from three demo drivers (Aiman,
Mei Ling and Karthik). Their passwords are random, so you can't log in as them. To try the app, **create
your own account** with any `@1utar.my` email, or **continue as guest**.

## Automated test (GitHub Actions)

Every push runs `.github/workflows/login-smoke.yml`. It builds the APK, boots Android emulators for
**Android 8.0, 11 and 14**, and uses `scripts/ci/tap-login-buttons.sh` to tap through the app like a user:

- **Continue as guest** opens the main screen.
- **New here? Create an account** opens the register screen.
- **Log in** with empty fields shows "Wrong email or password".
- Registering, logging out and logging back in with that account all work.

Crash lines from Logcat are printed in the job log. Results are on the repository's **Actions** tab.

---

## Team

UCCD3223 Mobile Applications Development (October 2026 trimester), Group 9.
Universiti Tunku Abdul Rahman, Faculty of Information and Communication Technology.

- Chew Wei Jiun
- Hong Chee Ren
- Loke Jien Yiek
- Moo Jing Xuan
