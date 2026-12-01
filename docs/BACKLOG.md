# Backlog

Feature ideas for Z150X that are not started yet. Nothing here is committed to a release.

Two constraints apply to every item:

- The dash is a non-touch TFT. It shows whatever video the app sends it, which today is Android Auto, so these features live on the phone unless an item says otherwise.
- The app has no server and no accounts today, and [PRIVACY.md](../PRIVACY.md) and the Play Data safety form say so. An item marked **needs privacy update** changes that, and both must be updated before it ships.

## Already in the app

Listed so they are not proposed again: trip recording with map, comparison and GPX sharing; maintenance schedule with fuel log and odometer; parking photo and widget; saved places; ride duas; the Zontes keyless box — battery read-out, lock / unlock / seat / fuel tank, and the five vehicle settings (`PkeBattery` + `PkeCommand` + `PkeParams`, RE notes in [RE-PKE-KEY.md](RE-PKE-KEY.md), built 2026-12-01).

## Planned

### 1. Weather

**Home card and ride weather built on 2026-11-29, not yet released** (`Weather.kt`).

Show the rider the weather that matters on a scooter before and during a ride.

- **Source:** Open-Meteo (no API key, no account), the service the rain alert already used.
- **Built:**
  - a card on the home screen: sky, temperature, feels-like, wind, chance of rain, and one caution for likely rain, gusts of 40 km/h or more, or heat that feels like 40° or more;
  - the temperature and sky are kept with each recorded ride and shown on its share picture;
  - its own switch in Settings, on by default.
- **Still to do:** on a group ride plan, the forecast at the meeting point for the ride's start time (needs item 2).
- **Privacy:** the position is rounded to about 1 km before it is sent. `PRIVACY.md` and the Data safety notes in `docs/PLAY-STORE.md` name the weather beside the rain alert.

### 2. Group rides (Firebase)

Plan a ride with other riders, share it, and see everyone on a map while riding.

**Firebase pieces**

- **Anonymous Auth:** a rider joins with a display name only, no sign-up.
- **Realtime Database**, not Firestore: Firestore bills per write and live location writes every few seconds; Realtime Database bills by size. The free plan allows 100 simultaneous connections.
- **Hosting:** a link such as `z150x.web.app/r/ABC123` that opens the ride in the app, or sends the visitor to Google Play when the app is not installed. (Firebase Dynamic Links has been shut down, so this replaces it.)

**Phase 1: ride plan**

- Name, meeting point, start time, stops, list of riders who joined.
- Share by link, QR code, or a 6-character code.
- "Open meeting point in Maps" button.

**Phase 2: live location**

- A map on the phone showing every rider, only while the ride is active.
- Show who has fallen behind the group.

**Phase 3: alerts during the ride**

Alerts are spoken in the headset and vibrate the phone. Each one goes to the rider concerned and to the leader.

- **Over the ride speed:** the leader sets a ride speed in the plan (for example 80 km/h). A rider above it for 10 seconds hears an alert and the leader is told. Legal road limits are not used: the map data for Egypt is incomplete.
- **Sudden stop:** when a rider's speed drops to zero and they stay stopped while the group moves on, the phone asks "Are you OK?" with large buttons: I am fine, I need help, Stopping for fuel, Taking a break. With no answer in 60 seconds the leader gets the rider's position.
  - Detected from GPS speed only. It means "stopped", not "crashed"; automatic crash detection stays removed.
- **Also:** fallen behind the group, left the route, no signal for 2 minutes.
- **Leader's quick messages:** Fuel stop, Regroup, Slow down. One tap, spoken to everyone.
- **Sweeper:** the leader picks a rider to close the group, who gets the same alerts as the leader.

**Phase 4: ride report**

Shown when the leader ends the ride.

- **For the group:** distance, total time, moving time, stops, average speed, route, who rode, weather. Shareable as an image card.
- **For each rider, privately:** top speed and how many times they went over the ride speed.
- **For the leader:** alert counts per rider.
- Speed and alert details are never on the shared card.

**Phase 5: on the dash (800×368)**

The dash shows whatever video the app sends. `VideoPipeline` already has an own-content mode (a `Presentation` on a private `VirtualDisplay`) that today shows a test screen, and `AaCompositor` already places the Android Auto picture inside margins. Three options, none chosen yet:

1. **Alert banner:** Android Auto stays full screen and a banner appears along the bottom for a few seconds when an alert arrives. Bottom, so it does not cover the next-turn instruction.
2. **Side panel:** Android Auto on about 540 px, and a 200 px ride panel beside it (distance to the next stop, riders, who is behind, weather).
3. **Full-screen ride screen:** our own screen takes the whole dash. A switch, not a replacement: Android Auto keeps running, and the rider toggles between the two with a handlebar button or from the phone; an alert can bring the ride screen up on its own. Two layouts: a board without a map (own speed against the ride speed, rider order, next stop) and a map with the riders on the route.

For the map layout:

- OpenStreetMap data drawn with MapLibre, with the "© OpenStreetMap contributors" credit on the map.
- Map source still to decide: a hosted tile provider with a free tier, or a map of Egypt downloaded to the phone once. The downloaded map keeps working where the signal is weak.
- No traffic and no turn-by-turn; navigation stays with Google Maps in Android Auto.

The dash is display only. To test on the bike before building on it:

- which handlebar buttons reach the phone (the media buttons do; ▲/▼ are unverified);
- that Android Auto's voice guidance keeps playing while the ride screen is shown;
- that Android Auto lays itself out correctly on the narrower width (side panel);
- that MapLibre draws correctly inside the virtual display;
- whether the own-content mode works with no Android Auto session at all.

**Requirements**

- Only members of a ride can read its locations.
- Sharing stops on its own when the ride ends, and the ride's location data is deleted afterwards.
- Speeding records are not stored on the server. The report is computed and kept on the phones.
- The join screen tells riders plainly that the leader will see their speed and stop alerts.
- **Needs privacy update:** location is sent to a server and seen by other riders.
- **Test on the bike:** while riding, the phone is on the dash's Wi-Fi, which has no internet. Confirm Firebase goes out over mobile data. Alerts depend on it and will arrive a few seconds late.

**Blocked on the owner**

1. Create a Firebase project.
2. Add an Android app with the package `com.z150x.app`.
3. Put the downloaded `google-services.json` in `app/`.

### 3. Trip share card

**Built on 2026-11-29, not yet released** (`TripShareActivity`, `TripShareCard`, `TripShare`).

Share a recorded trip as an image instead of a GPX file: route drawing, distance, time, average speed and the Z150X mark, for WhatsApp and Facebook groups.

- Two shapes: a 4:5 post and a 9:16 story.
- The rider can put one of their own photos behind the route.
- "Hide start and end" is on by default: nothing within 300 m of either end of the ride is drawn.
- Top speed is left out unless the rider turns it on.
- No server and no new permission; the picture is made on the phone.

### 4. Service centres

**Built on 2026-11-29, not yet released** (`ServiceCentresActivity`, `ServiceCentres.kt`), opened from the Maintenance screen.

A page of the service centres and shops riders use, nearest first when the phone knows where it is.

- **Data:** `app/src/main/assets/service-centres.json`. It ships in the app, and the app also reads the same file from this repository's `main` branch (at most once a day), so a centre added there reaches riders without a new release. Raise `version` when the list changes.
- **Per centre:** name, area and governorate, distance, whether it is open and when that changes, address, and buttons for its place on Google Maps, a call, and WhatsApp when a number is listed.
- **In the list now:** Abu Youssef Zontes (Maadi), iRide Bike Store (Nasr City, New Cairo, 6th of October, Alexandria) and Cashback Motors (Alexandria). Names, positions, phones and hours were read from Google Maps on 2026-11-29.
- **Labels:** each centre is marked Workshop or Shop. "Authorised" is shown only for an entry with `"authorised": true`, and none has it yet: there is no official dealer list to check against.
- A service that is due or nearly due is shown at the top of the page.
- **Still to do:** WhatsApp numbers and the services each centre offers (not on Google Maps), more centres, and filters by governorate once the list is long.

### 5. Routes library

Tested routes (Ain Sokhna, Fayoum, the North Coast) with their stops, fuel stations and road condition.

- One tap turns a route into a group ride.
- **Data:** a JSON file in this repository, the same way as the service centres.

### 6. Community average fuel consumption

Tell the rider how their scooter compares: "Yours does 38 km/L, the average is 41". A gap points to a problem with the bike.

- Uses the fuel log already in the app; figures are sent without a name.
- Needs Firebase, and enough riders logging fuel for the average to mean something.
- **Needs privacy update.**

## Ideas

### 7. Scooter data card

An offline reference: oil type and quantity, spark plug, belt, tyre sizes and pressures, part numbers and compatible alternatives.

### 8. Dash warning lights and fault codes

What each warning light and fault code means and what to do about it.

What each warning light and fault code means and what to do about it.

### 9. Documents wallet

Driving licence, vehicle licence and insurance, each with a photo and a reminder before it expires.

### 10. Manual SOS button

Send the current position to a chosen contact by WhatsApp or SMS, plus tow-truck numbers. Manual only; automatic crash detection was removed on purpose.

### 11. Monthly summary

Distance, fuel spend in EGP, and cost per kilometre for the month, with a shareable card.

### 12. Public group rides

A group ride that any rider in the governorate can see and ask to join, so a new rider can find people to ride with. Builds on item 2. The owner wants changes to the first version of this idea; the ones below are proposed and not yet agreed:

- At first only known group and club admins can publish a public ride.
- Joining needs the organiser's approval, and the exact meeting point stays hidden until then.
- A simple organiser profile (name, rides led) and a button to report a ride.
- Publishing a public ride needs a Google sign-in; private rides by link stay sign-up free.

### 13. Scooter ambient light

Paint the bike's RGB strip from the app: `AT+SET_RGB=<mode>,<r>,<g>,<b>` over the same keyless
link — breath / flow / flicker / rainbow / off plus a custom colour. Needs no token, so it is a
small addition to the Scooter key screen (see [RE-PKE-KEY.md](RE-PKE-KEY.md) §9); first step is
checking whether the Z150X model has the strip at all.

## Not planned

- **Road hazard alerts by voice** (speed bumps, potholes, oil or sand reported by riders): dropped by the owner on 2026-11-27.
- **Fuel stations:** Google Maps on the dash already covers this.
- **In-app chat or community:** needs a server and content moderation, and riders already use WhatsApp and Facebook.
