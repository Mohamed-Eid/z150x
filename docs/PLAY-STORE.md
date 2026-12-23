# Z150X on Google Play — checklist

Status on 24 November 2026: the code side is ready (the bundle builds, lint has no errors, the
permissions are down to what the app uses), the source repository is public, the app exists in Play
Console as `com.z150x.app`, and the store listing and most App content forms are filled in. See
"Decided on 24 November 2026" below.

## Build the bundle

```bash
./gradlew :app:bundlePlayRelease -PappVersion=1.7 -PversionSuffix=
```

Output: `app/build/outputs/bundle/playRelease/app-play-release.aab`, signed with the Z150X key from
`keystore.properties`. `versionCode` comes from the version (1.7 → 10700); raise the version for
every upload.

**The key must be in place first.** `keystore.properties` and `keystore/z150x-release.jks` are
git-ignored, so a fresh clone has neither and the bundle comes out **unsigned**; Play refuses an
unsigned bundle. Copy both files into the checkout before building, and confirm with
`jarsigner -verify app/build/outputs/bundle/playRelease/app-play-release.aab`.

Checked on the 1.7 bundle:

| Play requirement | State |
|---|---|
| Target API level 35 or newer | targetSdk 36 |
| App bundle (AAB), not APK | yes |
| 64-bit code | arm64-v8a and x86_64 included |
| 16 KB memory page support (64-bit libraries) | all four 64-bit libraries aligned to 16 KB |
| Signed with a release key | Z150X key (it becomes the *upload key*) |
| No restricted permissions | no SMS, call log, background location, all-files, install-packages, accessibility or query-all-packages |

## Decided on 24 November 2026

**The application ID is `com.z150x.app`** for Google Play too (the `play` flavor no longer overrides
it), and the app was created in Play Console under that ID. Google Play never lets an app change its
ID. A phone that has the sideloaded APK must uninstall it once before installing from Play, because
the two are signed with different keys.

**Signing.** The original release key was lost, so a new upload key was generated on 24 Nov 2026
(`keystore/z150x-release.jks`, alias `z150x-upload`, SHA-256
`FC:59:D7:47:5C:C3:41:05:28:A8:0B:9A:A7:4F:FE:1E:E8:AA:9E:75:B8:AF:A3:1C:F7:B7:E6:C6:4D:3A:CF:1C`).
Google holds the app signing key (Play App Signing). Back up `keystore/` and `keystore.properties`
outside the repo; if they are lost, ask Play support to reset the upload key.

**Store images** are in `docs/store-assets/` (icon, feature graphic, four phone screenshots each in
English and Arabic).

## Before submitting

1. **Source and privacy policy reachable — done.** The app's About screen links to
   `github.com/Mohamed-Eid/z150x` (licence and source, required by the AGPL) and to `PRIVACY.md` in
   it. The repository was made public on 24 Nov 2026 and both links open without signing in. Use
   `https://github.com/Mohamed-Eid/z150x/blob/main/PRIVACY.md` as the privacy policy URL in the
   store listing. If the repository ever goes private again, both links break.
2. **Play Console developer account** (25 USD, identity check). A personal account opened after
   November 2023 must run a **closed test with at least 12 testers for 14 days** before it can apply
   for production.
3. **Store listing**: texts below; icon 512×512; feature graphic 1024×500; at least 2 phone
   screenshots (4–8 is better) in Arabic and English. Done: see `docs/store-assets/`.
4. **App content** forms: see the answers below.
5. **App access**: the reviewer cannot connect without a Zontes Z150X. Say so in "App access →
   instructions" and attach a short video of the app connecting on the bike, so the review does not
   stop at "the app does nothing".

## Risks to know about

- **How the app talks to Android Auto.** It acts as an Android Auto head unit using the widely
  shared head-unit key that this whole family of apps uses (`res/raw/aa_privkey`), and it needs
  Android Auto's developer option "Start head unit server". Other head-unit apps have been on Google
  Play for years, but Google has not approved this, and it can reject or later remove the app for it.
  Keep the sideloaded APK as a second channel.
- **The TLS check on that link.** Google Play blocks apps whose `X509TrustManager` accepts every
  certificate. The app's one (`aa/AaPeerTrustManager.kt`) now refuses a peer with no certificate or
  with the head unit's own, and lint's `TrustAllX509TrustManager` check passes. It still cannot
  validate Android Auto's chain (Google's Automotive Link root is not public), so identity rests on
  the key pinned on first use (`aa/AaPeerTrust.kt`). Whether Play's own scanner accepts this shows
  only in the pre-launch report of the first internal-test upload: read it before going further.
- **Names.** "Zontes" and "Android Auto" are other companies' trademarks. Do not put either in the
  app *title* or the icon. The app's own name, Z150X, is also the maker's model name: if the maker
  objects, the name and the store title have to change. In the description, describe compatibility ("for the Zontes Z150X dash",
  "works with Android Auto") and keep the "not affiliated" line.
- **The scooter drawing** in the icon and the splash is traced from a photo of the Z150X. It is your
  own drawing, but a trademark complaint from the maker is possible.

## Store listing

**Title (30):** `Z150X — Dash Link`

**Short description (80)**
- EN: `Wireless Android Auto on the Zontes Z150X dash. Arabic and English.`
- AR: `أندرويد أوتو لاسلكي على شاشة Zontes Z150X. عربي وإنجليزي.`

**Full description — EN**

```
Z150X puts Android Auto from your phone on the dash of the Zontes Z150X scooter: Google Maps, Waze,
music and calls on the scooter's screen, over Wi‑Fi, with no cable.

• One-tap Connect, and automatic connect when you switch the bike on
• Works with the phone in your pocket and the screen off
• Control Android Auto from a Bluetooth handlebar remote or the on-screen pad (the dash is not a
  touch screen)
• Screen fit and safe area for the Z150X panel
• Ride log with a map, maintenance reminders, fuel log in EGP
• Find your parked bike, with an optional photo
• Ride duas (أدعية الركوب)
• Arabic (Egyptian) and English
• No account, no ads, no tracking

What keeps running while you ride, with the phone in your pocket:
• Dash link: after you tap Connect, Z150X keeps the wireless link to the dash (Wi‑Fi and Bluetooth)
  open and keeps sending Android Auto to it, even with the screen off. A notification with a Stop
  button stays up the whole time, and Stop ends it at once.
• Ride log: while the dash is connected, Z150X uses the phone's GPS to record your ride (route,
  distance, time and speed) and to raise the media volume as you go faster. It stops when you
  disconnect, and you can switch it off in Settings ("Log my rides").

You need: a Zontes Z150X with the factory dash, Android 10 or newer, and the Android Auto app. Setup
takes a few minutes and is explained step by step in the app; it includes switching on a developer
option inside Android Auto.

Z150X is an independent project. It is not affiliated with, endorsed by or sponsored by Zontes or
Google. Android Auto is a trademark of Google LLC. Set your route before you ride.

Free and open source (AGPL-3.0): github.com/Mohamed-Eid/z150x
```

**Full description — AR**

```
Z150X بيعرض أندرويد أوتو من موبايلك على شاشة سكوتر Zontes Z150X: خرايط جوجل وWaze والأغاني والمكالمات
على شاشة السكوتر، عن طريق الـWi‑Fi ومن غير سلك.

• توصيل بضغطة واحدة، وتوصيل تلقائي لما تشغّل السكوتر
• بيشتغل والموبايل في جيبك والشاشة مقفولة
• اتحكم في أندرويد أوتو بريموت بلوتوث على المقود أو من لوحة التحكم في التطبيق (الشاشة مش تاتش)
• ضبط الصورة على مقاس شاشة الـZ150X
• سجل المشاوير بالخريطة، تنبيهات الصيانة، وسجل البنزين بالجنيه
• اعرف ركنت فين، ومعاها صورة لو حبيت
• أدعية الركوب
• عربي (مصري) وإنجليزي
• من غير حساب، من غير إعلانات، من غير تتبّع

اللي بيفضل شغال وإنت سايق والموبايل في جيبك:
• الربط بالشاشة: بعد ما تدوس «وصّل»، Z150X بيفضل ماسك الاتصال اللاسلكي بشاشة السكوتر (Wi‑Fi وبلوتوث)
  وبيبعتلها أندرويد أوتو حتى والشاشة مقفولة. فيه إشعار ثابت فيه زرار «وقّف» طول ما هو شغال، ولما
  تدوسه كل حاجة بتقف في ساعتها.
• سجل المشاوير: طول ما الشاشة متوصلة، Z150X بيستخدم GPS الموبايل عشان يسجّل مشوارك (الطريق والمسافة
  والوقت والسرعة) ويعلّي صوت الميديا كل ما سرعتك تزيد. بيقف لما تفصل، وتقدر تقفله من الإعدادات
  («سجّل مشاويري»).

محتاج: Zontes Z150X بشاشته الأصلية، أندرويد 10 أو أحدث، وتطبيق Android Auto. الإعداد بياخد دقايق
ومشروح خطوة بخطوة جوه التطبيق، ومن ضمنه تفعيل خيار للمطورين جوه Android Auto.

Z150X مشروع مستقل، مالوش علاقة بـZontes ولا Google ومش معتمد منهم. Android Auto علامة تجارية لـGoogle
LLC. حدد طريقك قبل ما تتحرك.

مجاني ومفتوح المصدر (AGPL-3.0): github.com/Mohamed-Eid/z150x
```

**Category:** Auto & Vehicles · **Tags:** navigation, motorcycle · **Contains ads:** no ·
**In-app purchases:** no

## App content answers

**Privacy policy:** the public URL of `PRIVACY.md`.

**Ads:** no. **Target audience:** 18 and over. **News app / COVID / government / financial:** no.

**Content rating questionnaire:** utility app, no user-generated content, no sharing of location
with other users, no violence, no purchases → the lowest rating.

**Data safety** (what leaves the phone; see `PRIVACY.md`):

| Question | Answer |
|---|---|
| Does the app collect or share user data? | Yes (location only) |
| Is data encrypted in transit? | Yes (HTTPS) |
| Can users ask for data to be deleted? | Nothing is kept by the developer; uninstalling removes everything |
| Location → Precise location | Collected: yes. Shared: yes (OpenStreetMap Nominatim gets a ride's start and end rounded to about 100 m, for ride names; Open-Meteo gets the position rounded to about 1 km, for the rain alert and the weather card). Processed ephemerally: yes. Required: no (both can be switched off). Purpose: app functionality |
| Location → Approximate location | Not collected separately (nothing coarser than the two requests above is sent) |
| Audio (microphone) | Not collected (passed to Android Auto on the phone; never stored or sent by the app) |
| Photos | Not collected (the parked-bike photo stays on the phone) |
| App info and performance → Diagnostics | Collected: yes (by Google's ML Kit barcode scanner, which the QR scan uses: device and app info, performance figures, error codes). Shared: no. Ephemeral: no. Required. Purpose: analytics |
| Device or other IDs | Collected: yes (ML Kit's per-installation identifier). Shared: no. Ephemeral: no. Required. Purpose: analytics |
| App activity, contacts, messages, files, financial, health | Not collected |

Why "precise": Google counts a position as approximate only when it is no finer than an area of
3 km². Both requests are finer than that (about 100 m, and a square of about 1 km), so they go under
Precise location even though they are rounded. The full GPS track of a ride never leaves the phone.

The support log leaves the phone only when the rider shares it by hand, so it is not "collected".

**Foreground service types** (Play asks for a description and a short video of each):

| Type | What to write |
|---|---|
| `connectedDevice` | "Keeps the wireless link to the scooter's dashboard (Wi‑Fi and Bluetooth) while the rider is riding with the phone in a pocket and the screen off." |
| `location` | "Records the ride the rider started (distance, route) and adjusts media volume with speed, while projecting to the dashboard. Starts only after the rider connects; shows a notification with a Stop button." |
| `microphone` | Not declared since 1.9.4 (see below). To bring it back, use: "The rider starts a voice command (the handlebar voice button, or the Voice button in the app) and the app passes the phone or helmet microphone to Android Auto's Google Assistant, so a destination can be set hands-free while the phone is in a pocket. It is off until the rider switches on \"Google Assistant (voice commands)\" (asked at the first Connect, and in Settings), and only then does the app ask for the microphone; it runs only after the rider taps Connect. While the Assistant is listening the app's notification reads \"Z150X — microphone on\" and it goes back to the usual text when the Assistant closes. Audio is not recorded, stored or sent anywhere by the app." |

**1.9.4 has no microphone type.** On the owner's request (22 December 2026) the permission
`FOREGROUND_SERVICE_MICROPHONE` and the service's `microphone` type were removed so the release needs
no microphone video; only `connectedDevice` and `location` are left to declare, and Google did not
object to either. `RECORD_AUDIO` stays, behind the "Google Assistant (voice commands)" setting. The
cost: Android passes the mic to Android Auto only while Z150X is open on the phone's screen, so voice
does not work with the phone locked or in a pocket. To bring it back: restore the permission and the
type in the manifest, set `AndroidAutoService.MICROPHONE_SERVICE_TYPE` to true, and file the
declaration with the video described below.

Sent on 22 December 2026: 10904 (1.9.4) replaced 10902 on Internal testing (live at once), Closed
testing - Alpha and Production (both sent for review, full rollout). Once no draft or active bundle
asked for the microphone, the Console's declaration form dropped its Microphone section by itself,
and the declaration was saved with `connectedDevice` and `location` only.

**Second rejection, 22 December 2026.** Google rejected 10904 (1.9.4) with one issue: "Play Console
declaration and/or app description in Google Play Store does not sufficiently demonstrate the use of
permission" (the video link and/or the description judged insufficient; Google does not say for which
type). The microphone issues were gone. The declaration still pointed both types at the 1.9.2 video
(`dKrvDrZZvgY`, 0:54), whose last third is a "3 · Microphone" chapter that 1.9.4 no longer declares
and whose Location chapter is a few seconds of the home screen. Taking the microphone type out did
not take away the need for a video: every declared type needs one.

Decided with the owner on 23 December 2026, in two stages: first get 1.9.4 approved with
`connectedDevice` and `location` only, then bring the microphone type back in a later update with its
own video. For stage one the store description above gained the "What keeps running while you ride"
paragraph, and the declaration needs a new video filmed on 1.9.4, app language set to English, with
no voice command in it:

1. **Connected device.** The app's home screen → tap **Connect** → it shows connected → open the
   notification shade (the "Z150X — Android Auto" notification with **Stop**) → leave the app and
   point the phone's camera at the dash, which keeps showing Android Auto → notification → **Stop**.
2. **Location.** Settings → **Log my rides** is on → **Connect** → leave the app, phone in the pocket,
   ride a few minutes → open the notification shade (still running) → open the app: the ride's
   distance and time → **Stop** → the saved ride with its route on the map.

Sent again on 23 December 2026. The owner filmed both parts on 1.9.4 and they were cut into one
video, "Z150X 1.9.4 foreground services demo" (1:42, unlisted,
`https://www.youtube.com/watch?v=R5roXuRh9is`): the phone's screen on the left, an English caption
and a zoomed detail on the right. Part 1 is as planned. Part 2 shows "No rides yet" before the ride,
the "Log my rides" switch, Connect, the notification, the whole 3.7 km ride at 50× speed, the
notification still up afterwards, Stop, and the saved ride with its route. One gap against the plan:
during the ride Z150X stayed open on the phone's screen, so only part 1 shows the app in the
background. The declaration now points both types at this video, the English and Arabic full
descriptions above are live in the listing editor, and six changes went for review together
(Production 10904 with its countries, Closed testing 10904, and the two descriptions).

**Microphone rejection, 19 December 2026.** Google rejected 10902 (1.9.2) on the microphone type
only: the video did not show the declared use ("Background audio input"), and nothing on screen told
the rider the microphone was on. From 1.9.3 the session notification changes to "Z150X — microphone
on" for as long as the Assistant is listening (`AndroidAutoService.onMicrophoneState`), and voice is
a setting the rider turns on (`AppSettings.voiceAssistant`): while it is off the app never asks for
the microphone and the service does not claim the microphone type. The
declaration needs its own video for the microphone type, showing in this order:

0. Settings → **Google Assistant (voice commands)** is switched on and Android's microphone question
   is answered (the rider chooses the feature).
1. The rider taps **Connect** in the app (the feature is started by the rider), and the app's
   notification appears.
2. The app is left (home screen or screen off), with Android Auto on the dash.
3. The rider starts a voice command with the handlebar voice button and speaks a destination.
4. The notification shade is opened while the Assistant listens: "Z150X — microphone on", plus
   Android's own green microphone dot.
5. The Assistant answers on the dash, and the notification is back to its usual text.

The rejection lists 10902 on Production, Closed testing and Internal testing, so the fixed bundle has
to replace it on all three tracks before the changes are sent for review again.

**Sensitive permissions**

| Permission | Declaration |
|---|---|
| Location (foreground only; no background location permission) | Core feature: ride log and parked-bike spot. The onboarding permissions step says what it is used for and what leaves the phone, before the system dialog |
| `SYSTEM_ALERT_WINDOW` (display over other apps) | Optional. Lets the app open Android Auto when the scooter is switched on while the phone is locked in a pocket. Asked for with an explanation of what it is for; the app works without it |
| `RECORD_AUDIO` | See the microphone row above |
| `CAMERA` | Scanning the dashboard's pairing QR code and the parked-bike photo |

## After the first upload

- Enrol in **Play App Signing** (see the application-ID decision above for which key).
- Internal test first (instant), then the closed test, then production.
- Every later upload needs a higher version (`-PappVersion=`).
