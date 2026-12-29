# UniRide

A carpool app for UTAR Kampar students and staff.

There's no hostel on the Kampar campus, so most of us travel in every day from Westlake, Unisuites, Meadow
Park, Champs Elysees, Stanford and other areas nearby. The campus bus is packed at peak hours, Grab adds up
fast, and carpools usually get sorted out in XiaoHongShu posts or WhatsApp groups. We built UniRide so
people can do that in one place: drivers post where and when they're going, and others book a seat and
split the petrol cost. If you don't have a car, you can post a ride request and any driver can pick it up.

Everyone signs up with a UTAR email, so you're only riding with people from campus.

The project is linked to **UN SDG 11 (Sustainable Cities and Communities)**, mainly target 11.2 (safe,
affordable transport) and 11.6 (less pollution from cars). The Impact tab shows how much CO₂ you've saved
by sharing rides.

## Download

[Download UniRide.apk](https://github.com/Jy2005ov0/UniRide/releases/latest/download/UniRide.apk)
(latest version: 1.6.0, Android 8.0 or newer)

1. Open the link on your Android phone.
2. Open the downloaded file. If Android asks, allow your browser or Files app to install unknown apps.
3. Tap Install, then Open.

Since it's not on the Play Store, Play Protect might warn you about it. Tap *More details → Install anyway*.
You'll need internet to sign up, book and post. My Trips still opens offline.

### What's new in 1.6.0

- Phone alerts when someone books your ride or a driver accepts your request, and for new rides on a route you saved on Find.
- Find: *Today* and *Tomorrow* chips, *Alert me about new rides*, first-time tips, and a one-tap way to clear filters.
- Post: *Repeat weekly* posts the same ride on the chosen weekdays for the next 4 weeks.
- Ride page: how long you can still cancel, *Calendar*, what *Verified* means, directions in Maps when there is no map, and Cancel buttons kept away from SOS.
- Live map: about how many minutes away the driver is before pick-up.
- Chat: quick replies, and drivers can send their DuitNow / Touch 'n Go details.
- Drivers can report a passenger who did not turn up.
- Sign-up warns straight away when the email is not a UTAR address.

## How to use it

### 1. Sign up

| Welcome screen | Sign up | Only UTAR emails |
|:---:|:---:|:---:|
| <img src="docs/screenshots/01-login.png" width="230" alt="Login screen"> | <img src="docs/screenshots/02-register.png" width="230" alt="Register screen"> | <img src="docs/screenshots/03-register-error.png" width="230" alt="Register error for a non-UTAR email"> |

Tap *New here? Create an account* and sign up with your `@1utar.my` or `@utar.edu.my` email. Other emails
(Gmail etc.) are rejected. You can also tap *Continue as guest* just to look around.

### 2. Find and book a ride

| Rides | Search | Filters |
|:---:|:---:|:---:|
| <img src="docs/screenshots/04-find.png" width="230" alt="Find rides list"> | <img src="docs/screenshots/05-search.png" width="230" alt="Search results"> | <img src="docs/screenshots/06-filters.png" width="230" alt="Filters"> |

The Find tab lists upcoming rides, soonest first. Type where you're leaving from or going to and the closest
matches come up first. Filters let you narrow it down by time, price, seats, rating or women-only rides.

| Ride details | Booked |
|:---:|:---:|
| <img src="docs/screenshots/07-ride-detail.png" width="230" alt="Ride detail with map"> | <img src="docs/screenshots/08-booked.png" width="230" alt="Seat booked"> |

Open a ride to see the route on the map, the driver's car and plate, and the price per seat. Tap
*Book seat*. To see the whole map, swipe the details panel down or tap the bar at its top; swipe up to
bring it back. You can cancel from the same page: pick why (an emergency, car trouble, plans changed or
something else) and the driver sees it. In the last 30 minutes before the ride leaves, nobody can cancel:
the driver and the passengers are already counting on each other.

### 3. Offer a ride

| Post a ride | Pick a day | Pick a time |
|:---:|:---:|:---:|
| <img src="docs/screenshots/15-post.png" width="230" alt="Offer a ride form"> | <img src="docs/screenshots/16-date-picker.png" width="230" alt="Date picker"> | <img src="docs/screenshots/17-time-picker.png" width="230" alt="Time picker"> |

On the Post tab, type your pick-up point and destination. Suggestions drop down as you type: *uni b* already
offers *Unisuites Block B*, and *block g* the UTAR Library. The app knows every UTAR Kampar block (A to P), the
Unisuites blocks and about 1,650 hostels, housing areas, shops and food places around Kampar, plus anything
other students have added; anything else is searched online. The map drops a pin on each and draws the road
between them. If a pin isn't quite right, press and hold it and drag it to the right spot (the tip under the
map says how). If the place is new to UniRide, leave *Add these places to UniRide* ticked and it shows up for
everyone after you post. Pick the day,
time and number of seats, then tap *Post ride*. Tap the price to see how it is worked out. For a time
that isn't in the quick list, tap *Other* and scroll the hour, minute (any minute, 00 to 59) and AM/PM
wheels. Times that have already passed are greyed out, and every day and time in the app is Malaysia time,
even on a phone set to another time zone.

If something comes up, such as an emergency, open your ride and tap *Cancel this ride*. Pick the reason
and confirm: the ride leaves Find, and everyone booked on it sees it marked *Cancelled* with the reason in
My Trips, on the ride page and under the bell. They also get a phone notification, even with the app
closed: within seconds through a push message, or at the latest at the app's next 15-minute check. A
reminder is never shown for a cancelled ride, because the app checks online first. Drivers are told the same
way when a passenger leaves. The notification looks like a ride in My Trips: a coloured tag with the reason,
the route, the time the ride was leaving and who cancelled, with buttons to *Find another ride* or *View ride*.
It uses the app's own font and follows the phone's light or dark mode. Cancelling works up to 30 minutes before the ride leaves; after that, use the
ride chat, or SOS in an emergency.

| Place suggestions | Why are you cancelling? | The passenger is told |
|:---:|:---:|:---:|
| <img src="docs/screenshots/35-suggestions.png" width="230" alt="Place suggestions while typing"> | <img src="docs/screenshots/33-cancel-reasons.png" width="230" alt="Choosing a reason for cancelling"> | <img src="docs/screenshots/36-cancel-notification.png" width="230" alt="Phone notification that the driver cancelled"> |

### 4. No car? Ask for a ride

| Ask for a ride | Waiting | Driver sees requests | Driver accepts |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/26-request-form.png" width="190" alt="Ask for a ride"> | <img src="docs/screenshots/27-request-waiting.png" width="190" alt="Request waiting"> | <img src="docs/screenshots/28-requests.png" width="190" alt="Requests list"> | <img src="docs/screenshots/29-accept.png" width="190" alt="Accept request"> |

Switch to *I need a ride* on the Post tab and post where and when you need to go. Drivers see it under
*Requests* on the Find tab. When one accepts, it becomes a normal ride with you already booked in.

### Rules before you commit

| Before you book | Before you ask for a ride | Before you accept |
|:---:|:---:|:---:|
| <img src="docs/screenshots/41-rules-book.png" width="230" alt="Rules before booking"> | <img src="docs/screenshots/42-rules-request.png" width="230" alt="Rules before asking for a ride"> | <img src="docs/screenshots/43-rules-accept.png" width="230" alt="Rules before accepting a request"> |

Before you book a seat, post a ride, ask for a ride or accept a request, a short reminder pops up with the
rules that matter to you: no cancelling in the last 30 minutes, be at the pick-up on time, what you pay the
driver, sharing your live location as a driver, and where SOS is. Nothing happens until you tap the button to agree.

### 5. On the day: chat and live location

| Ride chat | Driver shares location | Rider sees the car |
|:---:|:---:|:---:|
| <img src="docs/screenshots/30-chat.png" width="230" alt="Ride chat"> | <img src="docs/screenshots/31-live-share.png" width="230" alt="Driver sharing live location"> | <img src="docs/screenshots/32-live-rider.png" width="230" alt="Rider sees the driver's car on the map"> |

Once you've booked a seat, tap *Message the driver* on the ride page to agree on the exact pick-up spot or
say you're running late. The driver sees *Chat with riders* and talks to everyone booked on the ride.
Nobody else can read the chat, and if you cancel your booking you leave it.

From 30 minutes before the ride, the driver can tap *Share my live location*. The app asks for location
permission and shows a notification with a *Stop* button while sharing, so it keeps working with the
screen off or with Google Maps open. Booked riders see the driver's car move on the ride's map, with how
long ago it was updated. If the driver's phone cannot find where it is yet (location turned off, or no
GPS indoors) or cannot send it, the driver's ride page says so. Sharing stops when the driver taps *Stop*,
logs out, or 4 hours after the ride leaves.

Before the pick-up, the ride's map shows the driver and the booked riders only the pick-up pin and the
driver's car, so riders can watch the car come to them. Once everyone is in, the driver taps *Passengers
picked up · Start trip*, and everyone's map switches to the whole route with the pick-up and destination
pins, with the car still moving along it.

If the driver's phone has Location switched off, the ride page says riders can't see them, and tapping
that line opens the phone's Location settings. Sharing carries on by itself once Location is back on.

### 6. End of the trip

| Driver: End trip | Confirm | Rider: Trip completed | Rate with 5 stars |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/37-end-trip.png" width="190" alt="End trip button"> | <img src="docs/screenshots/38-end-trip-confirm.png" width="190" alt="End this trip confirm"> | <img src="docs/screenshots/39-trip-completed.png" width="190" alt="Trip completed page"> | <img src="docs/screenshots/40-rate-stars.png" width="190" alt="Five stars and quick tags"> |

When everyone has arrived, the driver taps *Everyone arrived · End trip* and confirms. Live location stops
and is removed, and both sides see *Trip completed at* with the time; the ride moves to Past in My Trips,
and it can no longer be booked or cancelled. On the rider's phone a *Trip completed* page opens by itself
(within a few seconds if the ride is open, or the next time they open it), with the trip, the driver and five stars to rate them, plus quick tags and a comment. You can skip it and
rate later from the ride page.

### 7. After the ride

| Rate the driver | My Trips | Impact |
|:---:|:---:|:---:|
| <img src="docs/screenshots/09-rate.png" width="230" alt="Rate the driver"> | <img src="docs/screenshots/18-trips.png" width="230" alt="My trips"> | <img src="docs/screenshots/19-impact.png" width="230" alt="Impact tab"> |

Rate your driver with stars and a few tags. My Trips keeps your upcoming and past rides. The Impact tab
shows the CO₂ and money you've saved, plus a little tree that grows the more you share.

### Safety

| Me tab | Safety & my info | SOS |
|:---:|:---:|:---:|
| <img src="docs/screenshots/12-profile.png" width="230" alt="Me tab"> | <img src="docs/screenshots/13-safety.png" width="230" alt="Safety settings"> | <img src="docs/screenshots/11-sos.png" width="230" alt="SOS"> |

The *Me* tab (or tap your initials) holds your profile, stats, car, reviews and settings. Add your phone number and an emergency contact under *Safety & my info*. Only you can see these. On a
booked ride there's an SOS button to call or text your contact, or 999. You can also share the trip,
report a driver or block them.

Next to every name there's a level badge for the trips shared: Bronze to start, Silver from 5 trips, Gold
from 15 and Platinum from 30. Tap yours on the Me tab to see all four and how far the next one is.
On a ride page the driver's badge sits on its own line under their name, so a long name never hides it.

<img src="docs/screenshots/34-levels.png" width="230" alt="Level badges">

The app also has dark mode and comes in English, 中文, Bahasa Melayu and தமிழ் (change it on the Me tab).

## How the price works

Every seat starts at RM1.00, plus a share of the trip's road distance:

```
price per seat = RM1.00 + road distance (km) × RM0.60 ÷ (seats offered + 1)
```

The price is rounded to the nearest 10 sen. The RM1.00 base covers the driver's detour and time, so a
short ride round Kampar is never just a few sen. The driver counts as one of the people sharing the
distance cost, since they're making the trip anyway.

| Trip (3 seats offered) | Road km | Price per seat |
|---|---|---|
| Westlake → UTAR | 2 | RM1.30 |
| Kampar town → UTAR | 5 | RM1.80 |
| Gopeng → UTAR | 18 | RM3.70 |
| Tapah → UTAR | 25 | RM4.80 |

UniRide is for trips around the Kampar campus, so a ride or request can be at most 30 km. A longer trip,
such as to Ipoh or KL, shows *Too far* and cannot be posted. The road distance comes from OSRM (a free routing service on OpenStreetMap). If the phone is offline it
falls back to a straight-line estimate and the map says so.

If your Supabase project was set up before this price, run `supabase/campus_trips_and_price.sql` once in the SQL
Editor. It removes trips over 30 km and reprices the rides already posted.

## Building it yourself

Open the folder in Android Studio and press Run, or:

```bash
./gradlew assembleDebug
```

The APK ends up in `app/build/outputs/apk/debug/`. It needs Android 8.0 (API 26) or newer.

It's written in Kotlin with normal Android Views. The map is [osmdroid](https://github.com/osmdroid/osmdroid)
with OpenStreetMap tiles, so no Google Maps key is needed.

The online database holds only real students' accounts and rides; there are no made-up demo drivers.
Make your own account (with a @1utar.my or @utar.edu.my email) to try things out. The phone-only build below
still fills itself with a few sample rides, so it isn't empty when you try it without internet.

To build a version that keeps everything on the phone only (no online database):

```bash
./gradlew assembleDebug -Puniride.supabaseUrl=
```

## How the code is organised

The app's Kotlin code is in `app/src/main/java/my/edu/utar/uniride/`, sorted into folders by what each part does:

| Folder | What is in it |
|---|---|
| `model/` | The data the app works with, one class per file: `Ride`, `RideRequest`, `User`, `Place`, `Car`, `Contact`, `Message`, `DriverSpot`, `Impact` |
| `data/` | `Store`: the one place screens save and load through; it keeps the phone and the online database in step |
| `data/local/` | Storage on the phone: the SQLite database (`Db`), the logged-in user (`Session`) and the share-a-trip file provider |
| `data/remote/` | Online services: Supabase (`Cloud`), live location (`Live`), road routes (`Osrm`) and place search (`Geo`) |
| `logic/` | Rules with no screen of their own: prices (`Rules`), known places (`Places`), ride matching, the activity feed, reviews, rewards and levels |
| `service/` | Work that runs in the background: live location sharing, ride reminders, cancel alerts and push messages |
| `ui/auth/` | Log in and sign up screens |
| `ui/main/` | The main screen and its tabs: Find, Post, Trips, Impact and Me |
| `ui/ride/` | Ride details, the Trip completed (rating) page, chat, driver profile and safety screens |
| `ui/adapter/` | List adapters for rides, ride requests and place suggestions |
| `ui/widget/` | Custom views and pop-ups: charts, the map, the swipe-up panel, date and time pickers |
| `util/` | Small helpers used everywhere: animations, language and light/dark appearance |

Screen layouts, texts in the four languages, icons and colours are in `app/src/main/res/`.

## Online database

Accounts, rides, bookings, ratings, ride chats and the driver's live location are stored in [Supabase](https://supabase.com), so a ride posted on
one phone shows up on everyone's. The phone keeps a copy in SQLite, which is why My Trips works offline.
Security rules in the database stop users from seeing each other's email, phone number or emergency
contact, and only the driver and booked riders can see a ride's chat and the driver's location.

Places that students add (a hostel or shop the map does not know, with the pin dragged to the right building)
are shared in the same database, so they show up in everyone's suggestions. A student can only change or remove
places they added themselves.

Push messages use [Firebase Cloud Messaging](https://firebase.google.com/docs/cloud-messaging). When someone
cancels, the app calls the Supabase function [`notify-change`](supabase/functions/notify-change/index.ts), which
sends a short "this ride changed" message to the other people on the ride. The message carries no details; the
phone fetches the latest data from Supabase and shows the alert itself. Without Firebase (or on a phone
without Google Play) the app still finds the change within about 15 minutes.

## Map data

Maps and place search use free, open data: [OpenStreetMap](https://www.openstreetmap.org/copyright)
(© OpenStreetMap contributors) and [Overture Maps](https://overturemaps.org) places. The app's built-in list of
places around Kampar (`app/src/main/assets/places.tsv`, about 1,650 hostels, housing areas, shops, food places
and more) is made from both: [`scripts/tools/campus_places.py`](scripts/tools/campus_places.py) downloads them and
[`scripts/tools/make_places_tsv.py`](scripts/tools/make_places_tsv.py) removes duplicates and things nobody
travels to (toilets, parking spaces, bare addresses). UTAR's block letters come from the
university's Department of Estates & Facilities.

The app is already connected to our Supabase project (the URL and key are in `gradle.properties`), so you
don't need to do anything to build it. The steps below are only if you want to use your own Supabase project
instead, for example to test without touching our data:

1. Create a free project on supabase.com (Singapore region).
2. In the SQL Editor, run [`supabase/schema.sql`](supabase/schema.sql). It starts empty, with no demo data.
   If your project was made before the map pins were added, also run
   [`supabase/add_map_spots.sql`](supabase/add_map_spots.sql). If it was made before chat and live
   location were added, also run [`supabase/add_chat_and_location.sql`](supabase/add_chat_and_location.sql).
   If it was made before rides could be cancelled with a reason, also run
   [`supabase/add_emergency_cancel.sql`](supabase/add_emergency_cancel.sql). If it was made before students
   could add places, also run [`supabase/add_shared_places.sql`](supabase/add_shared_places.sql). If it was
   made before the 30-minute cancel rule, also run [`supabase/add_cancel_cutoff.sql`](supabase/add_cancel_cutoff.sql), and if
   it was made before *Start trip*, [`supabase/add_start_trip.sql`](supabase/add_start_trip.sql). If it was
   made before push messages, also run [`supabase/add_push.sql`](supabase/add_push.sql), and if it was made
   before *End trip*, [`supabase/add_end_trip.sql`](supabase/add_end_trip.sql) (after `add_start_trip.sql`).
3. Under Authentication → Sign In / Providers → Email, turn off *Confirm email* to make testing easier.
4. Replace the two lines in `gradle.properties` with your own Project URL and publishable key:

   ```properties
   uniride.supabaseUrl=https://abcdefghijklmnop.supabase.co
   uniride.supabaseKey=sb_publishable_abc123xyz
   ```

The publishable key is fine to keep in the app. Never put the secret / service_role key in it.

For push messages on your own project: create a Firebase project, add an Android app with the package name
`my.edu.utar.uniride` and put its `google-services.json` in `app/` (that file is fine to keep in the app). In
Supabase, under Edge Functions, create a function named `notify-change` with the code from
[`supabase/functions/notify-change/index.ts`](supabase/functions/notify-change/index.ts), with *Verify JWT* off
(the function checks the login itself). Then add the secret `FCM_SERVICE_ACCOUNT` with the whole private key
file from Firebase (Project settings → Service accounts → Generate new private key). Never put that key in the app.

## Testing

We use GitHub Actions to test the app on Android emulators. Results are on the Actions tab.

- **Login smoke test** (every push): the welcome, sign-up and log-in screens on Android 8, 11 and 14.
- **User journey test** (every push): goes through the whole app like a user would (sign up, book, cancel with a reason, a driver cancelling a ride
  and the passenger's notification in light and dark mode, post, requests, the rules reminders, ride chat, sharing the driver's location (also with Location switched off), Start trip and End trip, languages, log out and back in) on Android 8 and 14, then does 2,000 random taps to
  look for crashes.
- **Code check** (every push): Android lint, and that updating from an older version keeps the data.
- **Online database check** (run by hand): checks the Supabase security rules (including who can read a
  ride's chat and see the driver's location) and runs the app against the real database, including ending a trip and rating the driver on the Trip completed page. It only books rides its own test accounts post, and the test accounts delete
  themselves at the end, so no test data is left behind.
- **Compile check** (run by hand): only builds the APK, a quick check that the code still compiles.
- **README screenshots** and **Release APK** (run by hand): retake the pictures above and publish the APK.

The tests on every push build the app without the online database, so they don't fill it with test data.
