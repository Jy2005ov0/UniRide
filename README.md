# UniRide

**A campus-verified peer-to-peer carpool app for UTAR Kampar.**

UTAR Kampar has no on-campus housing, so every student and staff member travels in from areas such as
Westlake, Unisuites, Meadow Park, Champs Elysees and Stanford. Campus buses fill up at peak hours, e-hailing
is expensive, and carpools are arranged informally through XiaoHongShu and WhatsApp screenshots. UniRide turns
this into a structured service. Verified drivers post trips to or from campus, and verified riders search,
compare the rate per seat and book a seat. Students without a car can also post *I need a ride*, and any
driver can accept it. Everyone shares one online database, so a ride posted on one phone shows on every phone.

The app is aligned with **UN SDG 11: Sustainable Cities and Communities**:

| SDG 11 target | How UniRide contributes |
|---|---|
| **11.2** Safe, affordable, sustainable transport | A low-cost option when buses are full. The fair cost-sharing rate keeps prices low, and only campus members with ratings can take part. |
| **11.6** Reduce cities' environmental impact | More people per car means fewer cars on the road. The Impact tab shows each user the CO₂ they avoided. |

---

## Download

<a href="https://github.com/Jy2005ov0/UniRide/releases/latest/download/UniRide.apk"><b>⬇ Download UniRide.apk</b></a>
(Android 8.0 or newer) · [All versions](https://github.com/Jy2005ov0/UniRide/releases)

To install it on your phone:

1. Open the link above on your Android phone. The APK file downloads.
2. Open the downloaded file. If Android asks, allow your browser or Files app to **install unknown apps**.
3. Tap **Install**, then **Open**.
4. Follow [How to use UniRide](#how-to-use-uniride) below, starting with creating your account.

You need internet to sign up, log in, book, post and accept requests. Your trips stay on the phone, so
**My Trips** still opens offline. Every account, ride and booking is shared online, so friends with the
app see the same rides as you.

The app is not on the Play Store, so Play Protect may say it does not recognise the developer. Tap
**More details → Install anyway** to continue.

---

## How to use UniRide

A step-by-step guide, from your first launch to your first shared ride. The pictures are from a Pixel 6
(Android 14); your phone may look slightly different.

### Step 1: Create your account

| ① Open the app | ② Fill in your details | ③ Use your UTAR email |
|:---:|:---:|:---:|
| <img src="docs/screenshots/01-login.png" width="240" alt="Login screen"> | <img src="docs/screenshots/02-register.png" width="240" alt="Register screen with password strength"> | <img src="docs/screenshots/03-register-error.png" width="240" alt="Register error for a non-UTAR email"> |
| On the welcome screen, tap **New here? Create an account**. Already registered? Type your email and password and tap **Log in**. | Type your full name, your UTAR email and a password (at least 8 characters), then type the password again. The bar under it shows how strong it is. Tap **Create account**. | Only `@1utar.my` and `@utar.edu.my` emails are accepted. Any other email, such as Gmail, shows a red message: change it and tap **Create account** again. |

> **Tip:** The 🌐 button on the welcome screen changes the language before you sign up.

### Step 2: Find a ride

| ① Look at the rides | ② Search for your place | ③ Narrow it down |
|:---:|:---:|:---:|
| <img src="docs/screenshots/04-find.png" width="240" alt="Find rides list"> | <img src="docs/screenshots/05-search.png" width="240" alt="Search with match scores"> | <img src="docs/screenshots/06-filters.png" width="240" alt="Filters sheet"> |
| The **Find** tab opens first. The ride leaving soonest is at the top with a countdown. Each card shows the driver, their ★ rating, seats left and the price per seat. | Tap **Leaving from** or **Going to** and type part of a place, such as *West*. Pick a suggestion. The best matches come first, with a **% match** score and how far the pick-up is from your place. | Tap **Filters** to choose when you leave, peak hours only, women passengers only, a price limit, seats left or driver rating. The button shows how many rides match; tap it to see them. |

### Step 3: Book a seat

| ① Check the ride | ② Get your ticket |
|:---:|:---:|
| <img src="docs/screenshots/07-ride-detail.png" width="240" alt="Ride detail with map"> | <img src="docs/screenshots/08-booked.png" width="240" alt="Seat booked pop-up"> |
| Tap a ride. You see the road route on a map, when it leaves and arrives, the driver's car and plate, and the price. Tap **Book seat**. | Your ticket appears. It is saved on your phone, so you can open it from **My Trips** even without internet. To change your mind, open the ride and tap **Cancel booking**. |

### Step 4: Check the driver and rate them after the ride

| ① See who is driving | ② Rate your ride |
|:---:|:---:|
| <img src="docs/screenshots/10-driver.png" width="240" alt="Driver profile with reviews"> | <img src="docs/screenshots/09-rate.png" width="240" alt="Rate the driver with tags and a comment"> |
| On the ride, tap the driver card. You see their car, how many rides they have given, their star breakdown, the tags riders gave most and recent reviews. | After the ride, tap **Rate the driver** (or the reminder under the 🔔 bell). Tap the stars, pick quick tags such as *On time* or *Safe driving*, add a comment if you like and tap **Submit rating**. |

### Step 5: Set up safety

| ① Open your profile | ② Add your details | ③ Use SOS if you need help |
|:---:|:---:|:---:|
| <img src="docs/screenshots/12-profile.png" width="240" alt="Profile pop-up"> | <img src="docs/screenshots/13-safety.png" width="240" alt="Safety and my info screen"> | <img src="docs/screenshots/11-sos.png" width="240" alt="SOS emergency pop-up"> |
| Tap your initials at the top of the **Find** tab. Here you also find **Language**, **Appearance**, **Ride reminders** and **Log out**. Tap **Safety & my info**. | Add your phone number and an **Emergency contact**, then tap **Save**. If you drive, add your car's model, colour and plate. Reports you sent and drivers you blocked are listed below. | On a ride you booked, tap **SOS · Emergency** to call or text your emergency contact with the trip details, or call 999. Nothing is sent until you confirm it in your phone app. |

### Step 6: Offer a ride (for drivers)

| ① Fill in the ride | ② Pick a later day | ③ Pick another time |
|:---:|:---:|:---:|
| <img src="docs/screenshots/15-post.png" width="240" alt="Offer a ride form"> | <img src="docs/screenshots/16-date-picker.png" width="240" alt="Date picker"> | <img src="docs/screenshots/17-time-picker.png" width="240" alt="Time picker"> |
| Open the **Post** tab and keep **I'm driving** selected. Type your pick-up point and destination, any place in Malaysia (for example *Westlake* or *Aeon Mall Ipoh*). A map shows both pins and the road between them: **press and hold a pin and drag it** to the exact spot, and pinch or tap **+ / −** to zoom. Pick a day, a time and how many seats you offer. The lime box shows the fair price per seat from the road distance. Tap **Post ride**. | To go further than the next five days, tap **More** and pick a day. Rides can be posted up to three weeks ahead. | If none of the usual times fits, tap **Other**. Pick the hour, the minutes and am or pm, then confirm. |

### Step 7: No car? Ask for a ride (and how drivers accept)

| ① Ask for a ride | ② Wait for a driver | ③ Drivers see requests | ④ A driver accepts |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/26-request-form.png" width="200" alt="Post tab in I need a ride mode"> | <img src="docs/screenshots/27-request-waiting.png" width="200" alt="Request waiting for a driver in My Trips"> | <img src="docs/screenshots/28-requests.png" width="200" alt="Requests list on the Find tab"> | <img src="docs/screenshots/29-accept.png" width="200" alt="Accept request pop-up asking for seats"> |
| On the **Post** tab, tap **I need a ride**. Type where to pick you up and where you are going (drag the pins on the map to the exact spot), choose the day and the time, then tap **Post request**. | Your request waits at the top of **My Trips** under *Waiting for a driver*. Tap **Cancel request** if your plans change. | Driving somewhere? On the **Find** tab, tap **Requests** to see who needs a ride, where and when. | Tap a request and choose how many seats you will offer. The ride is made with the passenger booked in; the other seats stay open for others. |

### Step 8: Follow your trips and your impact

| ① Your trips | ② Your impact | ③ Medals |
|:---:|:---:|:---:|
| <img src="docs/screenshots/18-trips.png" width="240" alt="My trips list"> | <img src="docs/screenshots/19-impact.png" width="240" alt="Impact dashboard with carpool tree"> | <img src="docs/screenshots/20-medals.png" width="240" alt="Medals and achievements"> |
| The **My Trips** tab lists your rides as tickets under **Upcoming** and **Past**, with a countdown. Rides you drive show how many riders joined. | The **Impact** tab shows the CO₂ you saved, a carpool tree that grows as you share rides, and how many rides, km and RM you saved. (The picture uses demo history.) | Scroll down for your day streak, medals and achievements. Tap **Share my impact** to send a picture card to friends. |

> **Tip:** The 🔔 bell on the **Find** tab lists rides leaving soon, drivers to rate, and new bookings.
> <img src="docs/screenshots/14-feed.png" width="240" alt="Activity feed">

### Step 9: Make it yours

| ① Dark mode | ② Choose a language | ③ The app in Chinese |
|:---:|:---:|:---:|
| <img src="docs/screenshots/21-dark-find.png" width="240" alt="Find tab in dark mode"> | <img src="docs/screenshots/23-language.png" width="240" alt="Choose language pop-up"> | <img src="docs/screenshots/24-find-chinese.png" width="240" alt="Find tab in Chinese"> |
| In your profile, tap **Appearance** and choose *Follow phone*, *Light* or *Dark*. Every screen and map turns dark. | In your profile, tap **Language** and choose English, 中文, Bahasa Melayu or தமிழ். | The app switches straight away. Place names stay in English to match the map. |

### Just looking?

| Guest mode |
|:---:|
| <img src="docs/screenshots/25-guest.png" width="240" alt="Guest mode pop-up"> |
| On the welcome screen, tap **Continue as guest** to browse rides and maps without an account. Booking, posting or rating asks you to log in. |

The screenshots are made by the `README screenshots` workflow (`scripts/ci/readme_shots.py`). To update them,
open the **Actions** tab, choose **README screenshots** and click **Run workflow**.

---

## Features

### Account and access
- **Campus-verified sign-up.** You can register only with a UTAR email (`@1utar.my` or `@utar.edu.my`). Your name must not be empty, your password must be at least 8 characters with a letter and a number, and both password fields must match. A three-step meter shows how strong the password is as you type.
- **Secure log-in.** Accounts live in Supabase Auth, which stores only a hash of each password. In a phone-only build (no Supabase), passwords are hashed with PBKDF2-HMAC-SHA256 (10,000 iterations) and a random 16-byte salt.
- **One account on any phone.** Log in on another phone and your name, trips, requests, ratings and blocked drivers come back from the online database.
- **Remembered session.** You stay logged in between launches until you tap **Log out**. The login refreshes itself in the background.
- **Guest mode.** Tap **Continue as guest** to browse rides without an account. Booking, posting and rating show a prompt to log in.
- **Profile.** Tap your initials at the top to see your name, email and verified status, and to change the language, appearance, ride reminders and safety details, or log out.
- **Dark mode.** **Appearance** offers *Follow phone*, *Light* or *Dark*. Every screen and pop-up has dark colours, and the route map is inverted so it is not a bright block at night. The Impact tab and welcome screen stay dark in both.
- **Four languages.** English, Chinese (Simplified), Malay and Tamil. The choice is saved and every screen, pop-up, date and time follows it.

### Find a ride (Find tab)
- **Smart search.** Type part of a place in **From** and **To** (with suggestions). Rides are ranked by a match score: how close the pickup and drop-off are to yours (rides within 3 km still match), the driver's rating, the price, free seats and how soon it leaves. Each card shows its match, e.g. *92% match* or *1.2 km from your pickup*.
- **Filters sheet:** when it leaves (any time, today, tomorrow, this week), peak hours only, women-only rides, a price cap, minimum free seats, minimum driver rating, and sort by best match, soonest or cheapest. The button counts how many rides your choices leave as you change them, and **Reset** clears them all.
- Chips for ride type: **All**, **Commute** (30 km or less) or **Long trip** (over 30 km).
- The next ride to leave is highlighted with a countdown. Each card shows the route, departure time, driver and rating (★), seat bars and the price per seat.
- The swap button flips **From** and **To**.
- **The bell** shows a red number for things that need you and news since your last look. It opens **Activity**: rides leaving within a day, past trips you have not rated yet (tap to rate), seats you booked, riders who joined your rides and ratings you received. Every item opens its ride.

### Ride details
- **Route map** on OpenStreetMap (osmdroid), showing the real road route drawn from the OSRM routing service, with start and end markers.
- **Book a seat** or **Cancel booking**. The seat count and seat bar update immediately. A **Seat booked!** pop-up with an animated tick and a ticket of the ride confirms the booking, with a shortcut to My Trips. Cancelling shows a **Booking cancelled** banner.
- Clear messages when a ride is full, already booked by you, or is your own ride.
- **Rate the driver** from 1 to 5 stars after booking. After a star, quick tags appear (*On time*, *Safe driving*, *Friendly*, *Clean car*, *Smooth ride*, *Good chat*) with an optional comment of up to 200 characters. Rating the same ride again updates your earlier review, which is filled in.
- **Driver profile.** Tap the driver card to see their car, rides offered, riders carried, the average score with a 5-to-1 star breakdown, the tags riders give most, and recent reviews with the rider's short name and when.
- **The driver's car** (colour, model and plate) shows as *Look for: White Perodua Myvi · AKN 4821*.
- **Safety:** an **SOS** button for the rider and driver of a booked trip (call or text your emergency contact with the trip details, or call 999), **Share trip** to send the trip details to anyone, **Report** the driver with a reason, and **Block** them so their rides no longer show. **Women-only** rides are marked in rose and ask the rider to confirm before booking.
- **Navigate with live traffic** opens the same trip in Google Maps.
- **Distance follows the roads.** The map draws the driving route between the two pins and the fare uses that road distance. If the main OSRM server does not answer, a second OSRM server is tried. Only when neither answers (no internet) does the app fall back to a straight-line guess, and it says so on the map.

### Post a ride (Post tab)
- **Type** the pick-up point and destination, any place in Malaysia. Places are found on OpenStreetMap (Nominatim search, nearest to Kampar first, remembered on the phone) and shown on a map with a green pick-up pin, a dark drop-off pin and the road between them, with its distance and time. **Press and hold a pin to drag it** to the exact spot; the distance and fare update. Pinch or use **+ / −** to zoom.
- Choose the day, time and number of seats (1–6). Tap a day in the strip and a common time, or use **More** and **Other** for UniRide's own pickers: a three-week day grid and quick hour/minute buttons.
- A **fair rate** is previewed live while you change the options:

  ```
  rate per seat (RM) = distance (km) × RM0.50 ÷ (seats offered + 1)
  ```

  The driver counts as one of the people sharing the cost. The rate is fixed when you post, using the real road distance from OSRM.
- Checks that the two places are different and the time is in the future.
- A **Women-only ride** switch, and a line that shows the car riders will look for (or a link to add it).

### Driver or passenger: ride requests
- Everyone can be both. The **I'm driving / I need a ride** switch at the top of the Post tab decides what you post.
- **I need a ride:** a passenger picks the route, day and time and taps **Post request**. The request waits at the top of **My Trips → Upcoming** under *Waiting for a driver*, with **Cancel request**.
- **Requests** chip on the Find tab: drivers see who needs a ride, where and when, with the fair rate for three seats. Tapping one asks how many seats to offer (1–4).
- **Accepting** turns the request into a normal ride driven by that driver, with the passenger already booked into one seat. The other seats stay open for anyone to book. Both see it in My Trips, with reminders, SOS and rating as usual.

### Ride reminders
- A notification before every ride you booked or drive: *Your ride to UTAR Kampar Campus leaves in 15 min*, with the route, driver and car. Tapping it opens the ride.
- Choose **Off**, **15 min**, **30 min** (the default) or **1 hour** before in the profile. Android 13 and later ask to allow notifications once, after your first booking or post.
- Reminders are local alarms (no server needed). They are cancelled when you cancel a booking or log out, and set again after the phone restarts.

### Safety & my info
- Your phone number, an emergency contact for SOS, and your car (model, colour, plate), each checked before saving. Only you can read your phone number and emergency contact; riders see just your name and car.
- How many reports you have sent, and the drivers you blocked, with **Unblock**.

### My Trips tab
- Tickets for the rides you booked and the rides you drive, split into **Upcoming** and **Past**, with a countdown to the next one.
- Your ride requests still *Waiting for a driver* sit at the top, with **Cancel request**.
- Read from the phone's SQLite copy, so it **works without internet**. It refreshes from the online database whenever the app comes back to the front.

### Impact tab
Your personal sustainability dashboard: a ring of CO₂ saved against a 5 kg goal, a chart of CO₂ saved per week over the last four weeks, and animated counters for:
- **Rides shared**
- **Kilometres shared**
- **CO₂ avoided (kg)**, estimated at 0.17 kg CO₂ per car-km avoided
- **Money saved vs driving alone (RM)**, estimated at RM0.50 per km

- **Streak:** days in a row with a shared trip, and your best streak.
- **Medals** in bronze, silver and gold for trips shared, CO₂ saved, streak days and rides driven, each with progress to the next tier.
- **Achievements** such as *Early bird*, *Peak-hour hero*, *Full car*, *Helpful reviewer* and *Safety first*.
- **Share my impact** makes a picture of your ring, tree and totals for the share sheet.

A **carpool tree** grows with the CO₂ you save, through six stages: Seed (0 kg), Sprout (0.5 kg), Sapling (2 kg), Young tree (5 kg), Big tree (10 kg) and In blossom (20 kg). A bar shows how many kg are left to the next stage, and tapping the tree replays its growth.

---

## Assignment requirements

| Requirement | Where in UniRide |
|---|---|
| Custom launcher icon | `res/mipmap-anydpi-v26/ic_launcher.xml`, `res/drawable/ic_launcher_fg.xml` |
| Stores, updates **and** retrieves data on the device | SQLite in `Db.kt`: users, rides, ride requests, bookings, reviews, reports and blocked drivers. Booking and cancelling update seat counts. The session is kept in SharedPreferences (`Session.kt`). With Supabase on, SQLite keeps the phone's copy, so the app still opens and shows your trips offline. |
| Connects to an external endpoint | Nominatim search API (`Geo.kt`) turns typed places into map points. OSRM REST API (`Osrm.kt`), which calls `router.project-osrm.org/route/v1/driving/…` (or `routing.openstreetmap.de/routed-car/…` as a backup) for the road distance, travel time and route shape. OpenStreetMap map tiles also load from the network. The Supabase REST API (`Cloud.kt`) stores accounts and shared rides online. |

---

## Design

UniRide uses one look throughout: deep forest ink `#0F1F1A`, emerald `#12A06E` and lime `#D4F26A` on a warm
cream `#F4F3EC`, with the [Plus Jakarta Sans](https://fonts.google.com/specimen/Plus+Jakarta+Sans) font
(SIL Open Font License, bundled in `res/font`, licence in `docs/licenses`). Cards have large rounded corners,
the tab bar floats above the content, and the selected tab becomes a lime pill.

All pop-ups use one UniRide style instead of the plain system dialogs (`Popup.kt`, `Pickers.kt`):
a rounded white card that pops in with a small bounce, an emerald icon badge, a centred title and message,
the app's own buttons, and a quieter text button for *Not now* / *Cancel*. Short confirmations
(**Ride posted**, **Thanks for rating**, **Booking cancelled**) slide in as a dark banner at the top instead
of the grey system toast. They stay on screen for 2 seconds even when the phone's animations are turned off.

## Tech stack

- **Language:** Kotlin
- **UI:** Android framework Views (XML layouts, `Activity` and `Fragment`)
- **Storage:** SQLite (`SQLiteOpenHelper`) and SharedPreferences on the phone; [Supabase](https://supabase.com) (PostgreSQL, Auth and REST) online
- **Networking:** `HttpURLConnection` and `org.json` on a background thread
- **Map:** [osmdroid](https://github.com/osmdroid/osmdroid) 6.1.18, OpenStreetMap tiles, no API key needed
- **Min SDK** 26 (Android 8.0) · **Target SDK** 34 (Android 14)

## Project structure

```
app/src/main/java/my/edu/utar/uniride/
├── LoginActivity.kt       Log in, guest mode, link to register
├── RegisterActivity.kt    Sign-up with campus email check
├── MainActivity.kt        Hosts the four tabs, greeting header and profile
├── SearchFragment.kt      Find tab: rides, filters and the Requests list
├── PostFragment.kt        Post tab: offer a ride or ask for one, live rate preview
├── PostMap.kt             Post tab map: draggable pick-up and drop-off pins, road line, zoom
├── Geo.kt                 Finds typed places on OpenStreetMap (Nominatim) and remembers them
├── TripsFragment.kt       My Trips tab: bookings, posted rides and waiting requests
├── ImpactFragment.kt      Impact tab: CO₂ and savings dashboard
├── RideDetailActivity.kt  Map, book or cancel, rate, navigate, SOS, share, report, block
├── DriverActivity.kt      Driver profile: score, star breakdown, tags, reviews
├── SafetyActivity.kt      Safety & my info: phone, emergency contact, car, blocked drivers
├── Reviews.kt             Review data, quick tags, short names, "3 days ago"
├── Feed.kt                The bell: Activity sheet and unread count
├── Reminders.kt           Ride reminder alarms and notifications
├── Theme.kt               Appearance: follow phone, light or dark
├── Match.kt               Match score for search, and the filter rules
├── FiltersSheet.kt        The Filters bottom sheet
├── Rewards.kt             Streaks, medals and achievements
├── ShareProvider.kt       Shares the Impact picture with other apps
├── RideAdapter.kt         Ride cards (Find) and trip tickets (My Trips)
├── RequestAdapter.kt      Ride request cards (Find → Requests)
├── Charts.kt              Impact ring, weekly bar chart and growing tree
├── Db.kt                  SQLite: users, rides, requests, bookings, reviews, reports, blocks, feed
├── Store.kt               Every change goes here: online first, then refresh the phone's copy
├── Cloud.kt               REST client for Supabase (Auth and database)
├── Osrm.kt                REST client for the OSRM routing API
├── Session.kt             Logged-in user and guest handling
├── Popup.kt               UniRide pop-ups: guest, profile, language, rating, booked, banner
├── Lang.kt                Language setting (English, Chinese, Malay, Tamil)
├── Pickers.kt             Day-grid date picker and quick time picker
├── Models.kt              Data classes, rate rules, campus places
└── Fx.kt                  Animations: press, shake, stagger, count-up, tick

supabase/
├── schema.sql             Tables, security rules, booking functions and demo data
├── keep_demo_rides.sql    Hourly job that keeps the demo rides in the future
└── add_map_spots.sql      Adds the exact pin spots to a project made before them

scripts/ci/                The automated tests (see below)
```

## Build and run

1. Open the project folder in **Android Studio** and let Gradle sync.
2. Start an emulator or connect a phone (Android 8.0 or newer).
3. Click **Run ▶**, or build from the command line:

   ```bash
   ./gradlew assembleDebug
   ```

   The APK is written to `app/build/outputs/apk/debug/app-debug.apk`.

The app comes with demo rides around Kampar from three demo drivers (Aiman, Mei Ling and Karthik). They
come from the online database (`schema.sql`), or, in a phone-only build, are added on first launch. You
can't log in as them. To try the app, **create your own account** with any `@1utar.my` email, or
**continue as guest**.

To build without the online database (everything stays on the phone), leave the Supabase settings empty:

```bash
./gradlew assembleDebug -Puniride.supabaseUrl=
```

## Online database (Supabase)

With a Supabase project connected, every phone shares one database: accounts, rides, ride requests,
bookings, ratings, reports and blocked drivers. You can see all users and their data in the Supabase
dashboard. Without it, the app keeps everything on each phone only.

**How it works:** sign-up and login use Supabase Auth, which stores passwords securely. Every change, such as
posting, booking, accepting a request or rating, is sent to Supabase first (`Store.kt` → `Cloud.kt`). The
phone's SQLite copy is then refreshed from it, and again each time the app comes back to the front. The
screens read from SQLite, so they stay fast and work offline with the last copy. Booking a seat and
accepting a request run inside the database (`book_seat`, `accept_request`), so two people can never take
the last seat. Row level security makes sure each user can only read and change what they should: others
see your name and car, never your email, phone or emergency contact.

**Set it up (about 5 minutes):**

1. Create a free project at [supabase.com](https://supabase.com) (**New project**). Pick the Singapore region.
2. Open **SQL Editor → New query**, paste all of [`supabase/schema.sql`](supabase/schema.sql) and click **Run**.
   It makes the tables `profiles`, `rides`, `requests`, `bookings`, `ratings`, `reports` and `blocks`, the
   security rules, and the demo drivers and rides. Then run
   [`supabase/keep_demo_rides.sql`](supabase/keep_demo_rides.sql) the same way: it moves the demo rides
   forward a week once they have left, so **Find** never runs out of rides. A project made before the
   draggable map pins also needs [`supabase/add_map_spots.sql`](supabase/add_map_spots.sql).
3. For easy testing, open **Authentication → Sign In / Providers → Email** and turn off **Confirm email**.
   With it on, new users must open the link Supabase emails them before they can log in.
4. Open **Project Settings → API Keys** and copy the **Project URL** and the **publishable** key
   (`sb_publishable_…`, or the older **anon public** key) into `gradle.properties`:

   ```properties
   uniride.supabaseUrl=https://your-project.supabase.co
   uniride.supabaseKey=your-anon-public-key
   ```

5. Build the app again. Users appear under **Authentication → Users** and in the **profiles** table.

The publishable key is meant to be inside the app; the security rules in `schema.sql` protect the data.
Never put the **secret** or **service_role** key in the app.

## Automated tests (GitHub Actions)

| Workflow | When | What it checks |
|---|---|---|
| Login screen smoke test | every push | The welcome, sign-up and log-in buttons on Android 8.0, 11 and 14 |
| User journey and UI test | every push | 144 checks through the whole app on Android 8.0 and 14, UI checks in four languages, 2,000 random taps |
| Code check | every push | Android lint, and that upgrading an older app database keeps everyone's data |
| Online database check | by hand | The live Supabase project, then the app talking to it on an emulator |
| README screenshots | by hand | Takes the pictures in this README |
| Release APK | by hand | Builds the app and publishes it on the Releases page |

The first three build the app **without** the online database, so tests never add fake users or rides to it.

### Login screen smoke test

Every push runs `.github/workflows/login-smoke.yml`. It builds the APK, boots Android emulators for
**Android 8.0, 11 and 14**, and uses `scripts/ci/tap-login-buttons.sh` to tap through the app like a user:

- **Continue as guest** opens the main screen.
- **New here? Create an account** opens the register screen.
- **Log in** with empty fields shows "Wrong email or password".
- Registering, logging out and logging back in with that account all work.

Crash lines from Logcat are printed in the job log. Results are on the repository's **Actions** tab.

### User journey and UI test

Every push also runs `.github/workflows/user-journey.yml` on **Android 8.0 and 14**. The script
`scripts/ci/user_journey.py` walks through the whole app the way a student would, with 144 checks:

1. **Sign-up:** every validation message (empty name, non-UTAR email, short password, mismatched passwords), then a successful sign-up.
2. **Find:** the list, the filter chips and the swap button.
3. **Book, rate and cancel:** the seat count drops by one when booking and comes back when cancelling, the five-star rating shows *Excellent!*, and the banners appear.
4. **Post:** the seat stepper stops at 1 and 6, the fare per seat drops as seats are added, a time in the past is rejected, and the new ride shows in My Trips as *You're driving* (with no Book button for the driver).
5. **Impact, profile and language:** Malay, Tamil and Chinese all translate the screens, and the choice is kept after closing the app.
6. **Log out and log in:** a wrong password is rejected and trips are still there afterwards.
7. **Ride requests:** a passenger posts, cancels and posts again; their own request is not offered to them; a second account sees it under **Requests**, accepts it with 3 seats, and both see the new ride in My Trips.
8. **Guest mode:** booking and posting ask the guest to log in.

It then checks every main screen in all four languages for touch targets under 40dp, buttons
without a label and text running off screen. Finally it runs Android's **monkey** tool for 2,000
random taps and swipes, and fails if Logcat shows any crash.

### Online database check

`.github/workflows/cloud-check.yml` (run by hand) tests the real Supabase project in two parts.
`scripts/ci/cloud_check.py` talks to it directly with 49 checks: guests can browse rides but not profiles
or bookings, only UTAR emails can sign up, booking twice or booking a blocked driver is refused, a request
can be accepted only once and becomes a ride with the passenger booked, ratings need a booking, and no one
can read or change another user's phone, bookings, requests or rides. Then `scripts/ci/cloud_app.py` runs
the real app on an emulator: sign up, see the online rides, book and cancel, post a request, see it from a
second account, and log in again on a wiped phone to check everything comes back.

Each run adds a few test accounts named `cloudtest-…` and `cloudapp-…@1utar.my`. You can delete them in
the Supabase dashboard under **Authentication → Users**.
