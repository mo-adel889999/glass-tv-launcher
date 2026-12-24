# Glass TV

شاشة رئيسية لتلفزيون أندرويد: ساعة كبيرة واقفة ورا الجبال، مواقيت الصلاة والأذان، وريموت كامل من الموبايل.

An Android TV home screen built around one idea: a landscape fills the screen and a huge glass clock stands *behind* its peaks and trees. Made for a Xiaomi Mi Box 4 (Android 9, 2 GB RAM).

![The clock standing behind a mountain](docs/images/scene-1.jpg)

| | |
|---|---|
| ![Scene](docs/images/scene-2.jpg) | ![Scene](docs/images/scene-3.jpg) |

## What it does

**Home**
- 70 built-in landscapes, each with its own cut-out so the clock sits inside the picture. You can add your own photos from the phone.
- Weather, date, app shelf with folders, several profiles (including a Kids profile), app locks and hidden apps.
- "Keep watching": what you were watching and where you stopped. Browsers are never tracked.
- StandBy faces, and a screensaver with the same scenes and no icons, changing every five minutes. It cannot start while "Stay awake" is on in the developer options.

**Prayer times**
- Calculated on the TV, without internet: Egyptian General Authority of Survey by default, with Umm al-Qura, Muslim World League and Karachi as options.
- Adhan alert over whatever is on screen, with an optional reminder before it. It is a small banner with a chime until you upload an adhan recording from the phone page; then it can be a full page with the recording.
- Hijri date, imsak and iftar in Ramadan, and Jumu'ah on Friday.
- Quran radio channels.

**Control**
- A web page for your phone (port 8765): buttons, trackpad, typing, opening apps, uploading photos, and a live view of the TV screen.
- Control Center and power menu that open over any app, sleep timer, glass volume bar.
- A press and a hold action for remote buttons you choose.
- Optional assistant using the Claude API with your own key. The key is encrypted with the Android Keystore.

**For small boxes**
- Automatic RAM cleaner and storage clean-up.
- Partner apps, each optional: [GLASS Media Player](https://github.com/mo-adel889999/glass-media-player), [AirPlay Glass Tv](https://github.com/mo-adel889999/airplay-glass-tv), [Game TV](https://github.com/mo-adel889999/game-tv).

Settings are in English; the prayer and adhan screens are in Arabic.

## Speed

The Mi Box's Mali-450 graphics chip struggled with the first version of this screen. Drawing each scene as one ready-made picture, and moving shadow work into cached layers, changed this:

| Moving around the home screen | Before | After |
|---|---|---|
| Late frames | 100% | 1.7% to 5% |
| Typical frame | 36 to 38 ms | 5 to 6 ms |

Measured on one Mi Box 4 with Android's `dumpsys gfxinfo`, two runs each, on version 1.3.0. To measure yours:

```bash
tools/bench-home.sh <tv-ip>:5555
```

## Requirements

Android 9 (API 28) or later. It has been tested on the Xiaomi Mi Box 4 only.

## Install

Download `glass-tv.apk` from [Releases](../../releases), then:

```bash
adb connect <tv-ip>:5555
adb install -r glass-tv.apk
adb shell am start -n com.mo.glasstv/.MainActivity
```

The first run walks you through setup. Or set it as the home screen directly:

```bash
adb shell cmd package set-home-activity --user 0 com.mo.glasstv/.MainActivity
```

To go back, choose your previous launcher the same way, or uninstall:

```bash
adb uninstall com.mo.glasstv
```

`tools/backup.sh`, `tools/install.sh` and `tools/uninstall.sh` do the same with a backup of the previous launcher and settings first.

### Extra permissions, all optional

| Command | What it turns on |
|---|---|
| `adb shell pm grant com.mo.glasstv android.permission.READ_LOGS` | Faster volume bar and power menu |
| `adb shell appops set com.mo.glasstv GET_USAGE_STATS allow` | Better choice of which apps the RAM cleaner closes |
| Notification access: `adb shell cmd notification allow_listener com.mo.glasstv/com.mo.glasstv.NotifListener` | Exact position for "Keep watching" and playback control |
| Accessibility service, in Android's settings | Home key, Control Center, volume bar and adhan banner over other apps |
| Network debugging, in developer options | Phone remote buttons inside other apps |

## Privacy

There are no analytics and no accounts. The app contacts:

| Service | For | When |
|---|---|---|
| Open-Meteo | Weather | Weather is shown; sends the location set in Settings |
| BigDataCloud | Name of your town | With the weather |
| radiojar.com, qurango.net | Quran radio | While it plays |
| Anthropic | Assistant | Only if you add a key and ask it something |
| YouTube | Opening a search or link | When you ask for it |

The phone page works on the home network only and uses plain HTTP. A new install asks for a one-time code shown on the TV. "Open" mode, in Settings, removes the code and lets anyone on your Wi-Fi control the TV.

## Build

Needs JDK 17 or later and an Android SDK with platform 36.

```bash
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties
./build.sh        # out/glass-tv.apk
```

The APK is signed with your debug keystore. A build signed with a different key cannot update an installed copy; uninstall that first.

## Source map

| Files in `app/java/com/mo/glasstv` | Role |
|---|---|
| `MainActivity`, `Scene`, `Tile`, `Orb`, `Glass` | Home screen and its look |
| `HomeKeyService`, `Keys`, `KeyWatch`, `ControlCenter`, `PowerMenu`, `VolumeHud` | Remote buttons and overlays |
| `PhoneServer`, `ScreenCast`, `AdbBridge`, `Injector` | Phone page |
| `Prayer`, `Adhan`, `Hijri`, `EgyptTime`, `QuranRadio` | Prayer times and radio |
| `Resume`, `Media` | Keep watching, playback control |
| `Weather`, `Assistant`, `RamCleaner`, `Storage` | Side features |

## Credits and licence

The depth-scene idea and the script used for the newer cut-outs come from [couch-tv](https://github.com/Seagey/couch-tv). [NOTICE.md](NOTICE.md) lists every project, font and photo source used here.

This project's own code is under the [MIT License](LICENSE). The fonts, photos and adapted parts listed in NOTICE.md keep their own licences.
