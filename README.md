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

## Screenshots

Captured on a Pixel 6 emulator (Android 14) by the `README screenshots` workflow. To update them, open the
**Actions** tab, choose **README screenshots** and click **Run workflow**.

### 1. Getting in: log in, register, campus email check

| Log in | Create account | Campus email check |
|:---:|:---:|:---:|
| <img src="docs/screenshots/01-login.png" width="240" alt="Login screen"> | <img src="docs/screenshots/02-register.png" width="240" alt="Register screen"> | <img src="docs/screenshots/03-register-error.png" width="240" alt="Register error for non-UTAR email"> |
| The app logo and name sit at the top, with email and password fields below. **Log in** is the filled button, **Continue as guest** the outlined one, and the link at the bottom opens sign-up. | Four fields: full name, UTAR email, password and confirm password. **Already registered? Log in** goes back. | A non-UTAR email such as `@gmail.com` is rejected with a red message under the fields, and the button shakes. Only `@1utar.my` and `@utar.edu.my` are accepted. |

### 2. Finding, booking and rating a ride

| Find tab | Filter: Commute | Ride details and map |
|:---:|:---:|:---:|
| <img src="docs/screenshots/04-find.png" width="240" alt="Find rides list"> | <img src="docs/screenshots/05-find-commute.png" width="240" alt="Find rides filtered to commute"> | <img src="docs/screenshots/06-ride-detail.png" width="240" alt="Ride detail with map"> |
| The header shows **UniRide**, a greeting and **Log out**. Below are the **From** and **To** dropdowns and the **All / Commute / Long trip** chips. Each ride card shows the route, time, driver and ★ rating, and seats left, with the price per seat on the right. The bottom bar switches between the four tabs. | Tapping a chip filters the list straight away. Commute rides are 30 km or less, and long trips are over 30 km. | The top half is an OpenStreetMap map with the route and start/end markers. Below are the route, time, driver, distance and time, price per seat, a seat bar, **Book this seat** and **Navigate with live traffic** (opens Google Maps). Here the OSRM request failed, so the app shows its offline straight-line estimate. |

| Seat booked | Rate the driver | Rating saved |
|:---:|:---:|:---:|
| <img src="docs/screenshots/07-booked.png" width="240" alt="Seat booked pop-up with ticket"> | <img src="docs/screenshots/10-rate.png" width="240" alt="Rate the driver pop-up with stars"> | <img src="docs/screenshots/10b-rated.png" width="240" alt="Thanks for rating banner"> |
| The **Seat booked!** pop-up: the tick draws itself in the badge, and a ticket card shows the route, time, driver and price per seat. **View my trips** jumps to the My Trips tab; **Done** stays on the ride, which now shows **Cancel booking**. | Once a seat is booked, **Rate the driver** opens a pop-up with five big stars. The stars bounce when tapped, a label says *Poor* to *Excellent!*, and **Submit rating** stays faded until a star is picked. | After submitting, a teal **Thanks for rating** banner slides in from the top and leaves by itself. The driver's average rating updates straight away (here ★4.3). Cancelling a booking shows the same banner style. |

| Guest mode | Profile |
|:---:|:---:|
| <img src="docs/screenshots/13-guest-prompt.png" width="240" alt="Guest mode pop-up"> | <img src="docs/screenshots/12-profile.png" width="240" alt="Profile pop-up"> |
| Guests can browse rides and maps. Booking, posting or rating opens the **Guest mode** pop-up with a lock badge, **Log in** and **Not now**. | Tapping **Hi, &lt;name&gt;** opens **My profile**: name, email card and a **Verified UTAR student** badge. |

### 3. Offering a ride, trips and impact

| Post tab | Pick a day | Departure time |
|:---:|:---:|:---:|
| <img src="docs/screenshots/08-post.png" width="240" alt="Offer a ride form"> | <img src="docs/screenshots/08b-date-picker.png" width="240" alt="Date picker pop-up"> | <img src="docs/screenshots/08c-time-picker.png" width="240" alt="Time picker pop-up"> |
| **Offer a ride:** From and To dropdowns, date and time buttons and a seat slider. The box below previews the distance and fair rate live, with the formula underneath. **Post ride** saves it using the real road distance from OSRM, then a **Ride posted** banner slides in. | The date button opens a three-week grid starting today. Each cell shows the weekday and date, **Today** has a light outline, the chosen day fills teal and the full date shows above the grid. | The time button opens a big live time display with hour buttons 1–12, minutes in steps of 15 and an AM/PM switch. |

| My Trips tab | Impact tab |
|:---:|:---:|
| <img src="docs/screenshots/09-trips.png" width="240" alt="My trips list"> | <img src="docs/screenshots/11-impact.png" width="240" alt="Impact dashboard"> |
| Your booked rides (tagged **Booked**) and the rides you post (tagged **You are driving**) in one list, read from the phone so it works offline. | Four cards with numbers that count up: rides shared, kilometres shared, CO₂ avoided (kg) and money saved vs driving alone (RM), with the SDG 11 note at the bottom. |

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
- **Book a seat** or **Cancel booking**. The seat count and seat bar update immediately. A **Seat booked!** pop-up with an animated tick and a ticket of the ride confirms the booking, with a shortcut to My Trips. Cancelling shows a **Booking cancelled** banner.
- Clear messages when a ride is full, already booked by you, or is your own ride.
- **Rate the driver** from 1 to 5 stars after booking, using a star picker pop-up. Rating the same ride again updates your earlier rating, which is pre-selected.
- **Navigate with live traffic** opens the same trip in Google Maps.
- **Works offline.** Without internet, the app shows a straight-line estimate instead of the OSRM route.

### Post a ride (Post tab)
- Choose the start, destination, date, time and number of seats (1–6). Date and time use UniRide's own pickers: a three-week day grid and quick hour/minute buttons.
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

## Design

All pop-ups use one UniRide style instead of the plain system dialogs (`Popup.kt`, `Pickers.kt`):
a rounded white card that pops in with a small bounce, a teal icon badge, a centred title and message,
the app's own teal buttons, and a quieter text button for *Not now* / *Cancel*. Short confirmations
(**Ride posted**, **Thanks for rating**, **Booking cancelled**) slide in as a teal banner at the top instead
of the grey system toast. They stay on screen for 2 seconds even when the phone's animations are turned off.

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
├── Popup.kt               UniRide pop-ups: guest, profile, rating, booked, banner
├── Pickers.kt             Day-grid date picker and quick time picker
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
