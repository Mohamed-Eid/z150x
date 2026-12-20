# Z150X on Wear OS: the scooter key on the wrist

Lock, unlock, seat and fuel tank from a Wear OS watch (Galaxy Watch 4 and later, any Wear OS 3+
watch). Prototype built 2026-12-21 in the `:wear` module. It runs on a real Galaxy Watch4 Classic and the
phone hands it the key; **no lock or unlock has been tried on a real scooter yet.**

![Prototype screens](wear/prototype-screens.png)

## Can it be done

Yes. The keyless box speaks Bluetooth LE (Nordic UART) and a Wear OS watch can scan and connect
like a phone, so the watch runs the phone app's own key code and talks to the box directly. The
phone is only needed once, to hand the key over; after that the watch works with the phone in a
pocket or at home.

## How it works

| Piece | Where | What it does |
| --- | --- | --- |
| Key protocol | `PkeBattery.kt`, `PkeCommand.kt` in `:app` | Unchanged. `wear/build.gradle.kts` copies these files into the watch build, so both apps compile the same source. |
| Watch stand-ins | `wear/src/main/java/com/z150x/app/` | `LogBus` (logcat only) and `KeyWidget` (redraws the key screen), the two names the shared code expects. |
| Key screen | `KeyActivity`, `KeyFaceLayout`, `HoldButton`, `Spinner` | One round screen: state and battery (tap to read again), Lock (tap), Unlock / Seat / Fuel (hold 0.6 s). Arabic and English, mirrored for Arabic. |
| Handover, phone side | `WatchKeySync.kt`, `WatchKeyAskService` in `:app` | Puts PKE code, MCU ID, Bluetooth password and app language on the Wear OS Data Layer, only when a watch with the Z150X watch app exists. Follows every later change; removing the key on the phone removes it from the watch. |
| Handover, watch side | `KeySyncService`, `WatchKey` | Stores what arrives; a watch with no key asks the phone when the app is opened. |
| Shared names | `WatchKeyWire.kt` (in `:app`, copied to `:wear`) | Paths and field names, unit-tested in `WatchKeyWireTest`. |

Both apps use the application ID `com.z150x.app` and must be signed with the same key: Wear OS
delivers Data Layer items only between such a pair, and Google Play lists the watch app on the
phone app's page.

## What the prototype covers

Checked on emulators (Wear OS 5, 192 dp round; phone API 35):

- every screen in both languages (picture above);
- the real path with a made-up key: Bluetooth permission prompt, refusal message, scan with the
  shared code, "bike not found";
- a watch with no phone says so; the phone app starts normally on a phone with no Wear OS and
  leaves the key where it is;
- `:app` unit tests (197) and lint, `:wear` lint, debug and release builds (release APK 0.6 MB).

Checked on a real watch (Galaxy Watch4 Classic SM-R890, Android 16, 450 px) with a Galaxy S23
Ultra, both apps signed with the upload key, 2026-12-21:

- the app installs, fits the screen and shows the key face in Arabic;
- the Bluetooth scan runs (23 adverts seen in 12 s, none of them the keyless box: the scooter was
  not nearby);
- handover: with the key cleared on the watch, it came back from the phone by itself in 3 s.

Not checked yet:

- an actual lock or unlock from the watch (needs the scooter);
- the watch following a password change or the key being removed on the phone;
- how fast the first connection is (the watch has to scan once, up to 12 s; later ones use the
  remembered address).

## Trying it on a Galaxy Watch 4

1. On the watch: Settings → About watch → Software information → tap "Software version" until
   it says developer mode is on, then Settings → Developer options → ADB debugging and Wireless debugging → Pair new device.
2. On the Mac: `adb pair <ip>:<port>` with the code shown, then `adb connect <ip>:<port>`.
3. `./gradlew :wear:assembleDebug` and `adb install -r wear/build/outputs/apk/debug/wear-debug.apk`.
4. Give the watch the key, one of:
   - **Without the phone app (quickest):** scan the key QR on the dash (Information, page 2) with
     any QR reader and pass its text to the debug build:
     `adb shell "am start -n com.z150x.app/com.z150x.wear.KeyActivity --es bind '<QR text>' --es psw <Bluetooth password>"`
     (leave `--es psw` out if the scooter has no password; the official app's default is the last
     six digits of the PKE code).
   - **From the phone app:** the phone needs a build signed with the same key as the watch build.
     A Play install is signed by Google, so either install both from one Play internal-testing
     release, or sideload both debug builds (which means removing the Play install first).
5. Stand next to the scooter, close Zontes Smart, hold Unlock.

Debug builds also take `--es demo setup|locked|unlocked|holding|working|done|failed` and
`--es lang ar|en` to look at a screen without a scooter. Release builds ignore all of these.

## Plan

1. **Hardware trial.** Steps above on the real watch and scooter. Measure time to unlock from a
   cold start and with the address remembered; note anything Samsung's Bluetooth does differently.
2. **Handover trial.** The watch receiving the key is done (sideloaded builds, same signing key).
   Still to do: change the password and remove the key on the phone and check the watch follows;
   then the same through Play internal testing.
3. **Phone UI.** A row on the pairing screen: whether a watch has the key, and a switch to keep
   the key off the watch.
4. **Watch polish.** A Tile (lock and unlock one swipe from the watch face), a complication,
   "forget this scooter" on the watch, age of the last reading, a TalkBack pass.
5. **Shared code as a library.** Move the key protocol into a `:pke` module both apps depend on,
   replacing the copy step.
6. **Play.** Add the Wear OS form factor and its own track, Wear screenshots, one line in
   `PRIVACY.md` (the key is copied to the rider's own watch; nothing leaves their devices), then
   Wear OS review. Watch builds take the phone's versionCode plus 1 000 000.

## Decisions still open

- **Handover without asking.** Today the phone hands the key to any watch of the rider's that has
  the Z150X watch app. The alternative is a confirmation on the phone the first time.
- **Watch lock.** A watch with a screen lock locks itself when taken off the wrist. The app could
  refuse to unlock the scooter on a watch that has no screen lock set.
- **Tile behaviour.** Whether a tap on the Tile's Unlock acts at once or opens the app for the hold.

## Known limits

- The box takes one Bluetooth connection at a time: while Zontes Smart or the phone app is
  talking to it, the watch gets "bike not found".
- Bluetooth runs only while the key screen is open. There is no walk-up unlock.
- Wear OS 3 (Android 11) needs the Location permission for a Bluetooth scan; later versions ask
  for Nearby devices only.
