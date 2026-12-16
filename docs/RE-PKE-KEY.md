# RE notes: the Zontes keyless (PKE 3.0) box — reading it, and acting as the bike's key

> Field notes from porting the four key actions — **lock / unlock / fuel tank / seat** — from the
> decompiled Zontes Smart EU 1.12 (`tayo.com.ZontesIntelligence`: `MotorCtrlFragment`,
> `BlueToothOperateActivity`, the obfuscated `a.vf9` / `a.x44` / `a.jc9` / `a.lz0`).
> Short answer: the box speaks a small ASCII protocol over the Nordic UART service; every key
> command is one frame authenticated by an AES challenge-answer built from three per-bike values
> (PKE code, MCU ID, optional Bluetooth password). Z150X reproduces it byte-for-byte —
> golden-vector tested against a faithful transcription of the official crypto — and deliberately
> stops at those four commands. Mechanism only is documented here; per-bike values are the rider's.

## 1. The box and how to find it

The keyless ("PKE 3.0") box is the bike's BLE key receiver. It advertises; its advert **hex
contains the bike's PKE code** (`x44` matches `hex + contains`), or it is named `PKE-<last 4>`.
`PkeBattery.matches` accepts both shapes and the phone caches the MAC (`pke_box` prefs, key
`mac`). One GATT link at a time — the official app holding it is the usual reason a connect fails.

```
service  6E400001-B5A3-F393-E0A9-E50E24DCCA9E     Nordic UART
  write   6E400002-…    phone → box   (WRITE, else WRITE_NO_RESPONSE; ≤200 bytes)
  notify  6E400003-…    box → phone   (CCCD 2902)
```

## 2. The wire protocol

ASCII frames, comma-separated, `#`-terminated:

```
phone → box:  *BT,<pkeCode>,10,<sub>[,<id>[,<token>]]#
box → phone:  *AT,<pkeCode>,10,<sub>[,<id>[,<value…>]]#
```

| Frame | Meaning | Reply |
|---|---|---|
| `*BT,pke,10,008#` | challenge request (the "handshake") | `*AT,…,008,<8-hex challenge>,<volts×10>#` |
| `*BT,pke,10,001,7#` | lock status query (unauthenticated) | `*AT,…,001,7,<1 locked | 2 unlocked>#` |
| `*BT,pke,10,001,{1\|2\|5\|6},<token>#` | **lock / unlock / fuel tank / seat** | `*AT,…,001,<same id>,<1 ok | 0 refused>#` |
| `*BT,pke,10,001,10,<token>#` | version / password check | (not ported) |
| `*BT,pke,10,001,11,<token>,<pwd>#` | set Bluetooth password | (not ported) |
| `*BT,pke,10,001,{8\|9},…#` | OTA auth / temp-key access | (not ported) |
| `AT+SET_RGB=<mode>,<r>,<g>,<b>\r\n` | ambient light (no token!) | see §7 |
| `AT+READ_PARAM` / `AT+SET_PARAM=5,…` | box tunables — the five "vehicle settings" | see §8 |
| `AT+RESET` / `AT+RESTPASS` | MCU reboot / password reset | (not ported, never) |

Commands `1|2|5|6` ride the same sub-command `001` as the status query, so reply routing must
match the id, not just `001` (the battery code did this from day one: action `1` ≠ status `7`).

## 3. The challenge answer (token derivation, byte-exact)

After `008` the box offers an 8-hex-char challenge (4 bytes). The official app answers with a
32-hex-char AES token:

```
key16   = AES-ECB-Enc(key = "TAYOBTa1YCWc2gTS", data = hexDecode(McuID))     // 16 bytes, static key from vf9.h
block   = key16[0..11] || (challenge[0..3] XOR key16[12..15])               // vf9.K
[psw]    block[0..2] XOR= hexDecode(blueToothPsw)[0..2]                     // vf9.j — MotorCtrl variant only
token   = hex( AES-ECB-Enc(key = block, data = UTF8(pkeCode) zero-padded to 16) )   // vf9.i — the block is the KEY
```

Two details the decompile makes obvious only if you read it twice:

- **The block is the AES key and the PKE code is the plaintext.** `vf9.i(data, key)` is called as
  `i(pkeCode16, block)` — easy to port backwards (a first transcription was, caught by golden
  vectors).
- **Two token variants ship in the same official app.** The older `BlueToothOperateActivity`
  path does **not** XOR the password in; the newer `MotorCtrlFragment` path (`vf9.a`) does.
  Z150X reproduces both: empty password field = old variant, typed password = new variant. On a
  fresh bind without a custom key, `BindMotorActivity` sets the box's initial key to the **last
  6 digits of the PKE code** — that is the documented fallback in the "refused" message.
- Quirk kept on purpose: the password hex-decodes via `Character.digit`, where non-hex letters
  yield `-1` → byte `0xEF`, and an odd trailing char crashes the original (dropped in Kotlin).

## 4. Where the three values come from

| Value | What it is | Where the rider gets it |
|---|---|---|
| PKE code | 15-digit keyless code, also the box's advert | bind QR field 2; Zontes Smart → vehicle management |
| MCU ID | factory serial of the box's microcontroller (32 hex) — the per-bike crypto secret | bind QR field 7; same screen in the official app |
| BT password | pairing password set in the official app (≥6 chars) | the rider's own; empty = old token variant |

No card ships with the scooter: the bind QR is shown on the dash itself. Press SET (upper button, left handlebar) →
main menu → Information → second page, beside «PKE Error». The QR that pairs the dash with Android
Auto is a different one: main menu → Interface → style 3 (the map). Both seen on the owner's videos,
2026-12-16. That second screen says to scan with the Zontes Smart app, so riders mix the two up.

The **bind QR** the official app scans at add-vehicle time is semicolon-separated
(`BindMotorActivity` "scandata", split on `BaseHolder.SEPARATOR`):

```
softwareCode ; hardwareCode ; pkeCode ; keyVal1..4 ; McuID ; ImsiStr
```

`PkeCommand.bindQr` accepts exactly this and the pairing card's «Scan the bike's QR» button fills
everything from it — a new user never has to know what a "PKE" or "MCU" is.

## 5. What ships in Z150X

- `PkeBattery` stays the read-only half (`008`, `001,7`; volts + lock state) and now shares its
  transport: `connect` → `Link` → `write`, cached MAC first.
- `PkeCommand` answers the challenge and sends `001,1|2|5|6`; on a confirmed lock/unlock it
  refreshes the stored reading (volts came for free with the challenge).
- `KeylessActivity` (Home → Scooter key): scan-the-QR pairing, the four actions, battery
  read-out. English + Arabic.
- Logging masks the PKE code, the challenge and the token (`PkeBattery.masked` / `PkeCommand.masked`);
  the `pke_box` prefs (code, MCU, password, MAC) are excluded from Android backup/transfer.
- `PkeCommandTest` pins the crypto with golden vectors generated from a line-faithful Java
  transcription of `vf9` — so the port is provably identical to the official app, quirks included.

## 6. What is deliberately not ported

Firmware/OTA transfer (`10,011`/`10,012`), MCU reboot (`AT+RESET`), password set/reset
(`001,11` / `AT+RESTPASS`), temp-key access (`001,9`) and version query (`001,10`).
There is no code path in Z150X that changes the bike's configuration beyond the five settings
of §8. The commands we do send are the same four momentary actions the official app's own
buttons trigger; a wrong token is simply refused (ack `0`) — no lockout, no state change.

Ride stats, meanwhile, are **not reachable over this link at all** — the box carries no
odometer/speed data. Zontes Smart gets them from its cloud via the bike's cellular module (the
bind QR's `ImsiStr` field is a SIM identity). See the Trips system for GPS-based stats instead.

## 8. The five box settings (ported)

The official app's "Vehicle Settings" screen (`BlueToothSetParamActivity`) reads and writes five
values kept in the box, group 5 — plain AT lines, no challenge, no token:

```
read:   AT+READ_PARAM\r\n                      → READ_PARAM=5,<mode>,<min>,<ess>,<seat>,<brake>
write:  AT+SET_PARAM=5,<mode>,<min>,<ess>,<seat>,<brake>\r\n   → SET_PARAM_OK | SET_PARAM_FAIL
```

| Field | Range | Meaning |
|---|---|---|
| mode | 0 / 1 / 2 | key detection: 0 powers off the moment the fob leaves range; 1 locks only and powers off after the idle timeout; 2 checks the fob once at start, powers off after the idle timeout |
| min | 1–30 | idle auto power-off (minutes; official default 15) |
| ess | 0 / 1 | ESS emergency-brake alarm (brake light flashes on hard braking) |
| seat | 0 / 1 | double-click on the bike's own seat control (handlebar/dash switch) opens the seat — the PKE fob is passive, with no buttons |
| brake | 0 / 1 | hand-brake (parking brake) alarm |

These replies are `\r\n`-ended lines, not `*…#` frames, so the link's splitter accepts both
shapes (`PkeBattery.takeFrames`, unit-tested). `PkeParams` validates every value against the
ranges above before anything is sent, the card explains each setting in plain words (EN + AR)
and warns that the two alarms are safety features — Z150X keeps them on unless the rider
chooses otherwise, and every value stays reversible by setting it back. «Reset to defaults»
paints the official factory values on the card — mode 0, 15 min, ESS off, double-click seat
on, brake alarm on (`BlueToothSetParamActivity`'s own initial values, pinned by test) — and
nothing is written until the rider presses Apply.

## 9. For the future: the ambient light

The official app also paints the bike's RGB strip with `AT+SET_RGB=<mode>,<r>,<g>,<b>\r\n` —
**no auth token needed** — with modes breath / flow / flicker / rainbow / off (`0`) and a custom
color picker (`BlueToothOperateActivity.S` holds the mode tag). Whether the Z150X model has the
strip at all is per-bike (`isShowAmbience` in the official app's vehicle record). This is the
natural next feature on this link and needs no RE beyond the mode codes for a given model.

## Pairing finds the Bluetooth password by itself (refine branch)

Most riders never set a Bluetooth password, or don't know the one their box has. So pairing no
longer asks for it. After the bind QR (or the two typed codes) `PkeCommand.findPassword` connects
and tries, in order:

1. no password — the pre-password token;
2. the last 6 digits of the PKE code — what the official app sets at bind time;
3. a password saved on the phone earlier, if it is neither of those.

The first one the box acknowledges is saved. Only when all are refused does the screen ask for a
password, with a way forward for a rider who doesn't know it.

The command used as the test is the one that changes nothing: the lock state is read first
(`001,7`, no token needed) and the box is told to do what it already did — lock a locked bike,
unlock an unlocked one; an unreadable state falls back to lock, the safe direction.

Assumed from the decompiled app, **not yet seen on a real bike**:

- a refused token has no lockout and no side effect, so trying two or three is harmless;
- repeating the current state does nothing a rider would notice (it may beep or flash);
- a box may answer a wrong token with silence instead of `…,0#`: a command that is challenged
  twice and never acknowledged counts as refused, but silence from every candidate is reported as
  a bad link rather than a password problem.
