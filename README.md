<p align="center">
  <img src="docs/images/lifedroid-long.png" width="700" alt="LifeDroid">
</p>

**Securely share your smartphone tracking info (like location and notifications) with your AI Agent.**

LifeDroid is a customizable app that tracks location, app usage, screen, notifications, battery, network and device state, and uploads the data to your Dropbox. Any AI Agent that has access to the LifeDroid directory in your Dropbox can then answer questions like:

- "How many times did I hit gym this month?" 
- "Where did I park my car?"
- "How much sleep am I probably getting this week?"
- "Which apps send lots of notifications that I never respond to?"

No server or account is necessary besides Dropbox.

Website: https://kfuhon.github.io/lifedroid/

<p align="center">
  <img src="docs/images/home.png" width="300" alt="LifeDroid home screen: a recording switch, a large Dropbox panel, and the list of streams with colored icons and record counts">
</p>

![One day of raw location fixes on an OpenStreetMap map of Tokyo, colored by time of day: clusters where the phone stayed, and a fix about every minute along the roads in between](docs/images/day-map.png)

<sub>Map © OpenStreetMap contributors.</sub>

With a "Write yesterday into my calendar" prompt, an agent turns each day's logs into calendar events: sleep, commutes, work, meals, workouts and errands. It is idempotent, so it can run every morning without creating duplicates.

![A week view calendar with events estimated by an AI agent: sleep, drives, work at the office or from home, lunches, gym sessions, errands and leisure](docs/images/calendar.png)

## How to install

LifeDroid is not on Google Play yet. Install the APK from GitHub:

1. On your Android phone (Android 8 or newer), open the [latest release](https://github.com/kfuhon/lifedroid/releases/latest) and download `LifeDroid-<version>.apk`.
2. Open the downloaded file. If Android asks, allow your browser or file manager to **install unknown apps**, then tap **Install**.
3. Open LifeDroid, turn on **Recording** and read what it records before tapping **Agree and start**.
4. Open **Permissions** and grant what your streams need. For location, choose **Allow all the time** so recording continues in the background.
5. Tap **Connect Dropbox** in the blue panel and approve LifeDroid in the browser. The browser returns to the app on its own.
6. Open **Prompts for AI agents**, copy a prompt and give it to an assistant that can read your Dropbox.

To update, download and install a newer APK the same way; your data and settings are kept. Each release lists a SHA-256 checksum if you want to verify the download.

## What is recorded

| Stream | What | Needs |
|---|---|---|
| `location` | Latitude/longitude, accuracy, altitude, speed, bearing. Configurable interval and accuracy, optional motion-based intervals and coordinate rounding | Location (all the time) |
| `app_usage` | Foreground app sessions (app, start, end, duration) or raw transitions | Usage access |
| `screen` | Screen on/off and unlocks | — |
| `battery` | Level, charging state, power source, temperature, voltage, current, health | — |
| `network` | Connection type, metered, Wi-Fi name and signal, traffic | Location for Wi-Fi name |
| `steps` | Steps per interval from the hardware step counter | Physical activity |
| `device` | Ringer mode, do-not-disturb, battery saver, airplane mode, headphones, music, brightness | — |
| `system` | Free storage, available memory, uptime | — |
| `notifications` | Which app notified, category, title and text | Notification access |
| `lifedroid` | The app's own events (start/stop, missing permissions, errors, uploads), used to explain gaps | — |

Field-level documentation is in [docs/DATA_FORMAT.md](docs/DATA_FORMAT.md). LifeDroid uploads the same README into your folder.

## Folder layout

```
Dropbox/…/LifeDroid/
  README.md          what every file and field means
  schema.json        JSON Schema of every record
  <device>/
    device.json      the device and the settings that shape the data
    2026/2026-11-23/
      summary.md     a readable overview of the day
      location.jsonl
      app_usage.jsonl
      screen.jsonl
      ...
```

Each line of a `.jsonl` file is one JSON object, with an ISO 8601 timestamp that includes the UTC offset:

```json
{"t":"2026-11-23T08:15:30.123+09:00","lat":35.68124,"lon":139.76712,"acc":12.0,"provider":"fused"}
{"t":"2026-11-23T08:20:05.000+09:00","pkg":"com.android.chrome","app":"Chrome","end":"2026-11-23T08:32:41.000+09:00","dur":756}
```

Daily files are overwritten in place as the day grows, so the folder always holds one complete file per stream and day.

## Configuration

Everything is configured in the app. Each stream has presets, and every individual setting can be changed after you choose one:

- **Location:** `coarse`, `low_power`, `balanced`, `precise` and `track`.
- **App usage:** sessions, long sessions only, or raw events.
- **Notifications:** metadata only, with titles, or full content.
- **Upload:** hourly, every 15 minutes, Wi-Fi every 3 hours, or nightly while charging.

Profiles (Minimal, Balanced, Detailed, Location only, Screen time) set every stream and the upload policy at once.

Location uses one **Interval** by default. Turn on **Motion-based intervals** to configure separate **Moving interval** and **Stationary interval** settings. Only the **Coarse** and **Low power** presets enable this automatically; Balanced, Precise, Track and Passive leave it off. When enabled, significant motion switches to the moving interval and a **Motion quiet period** switches back to the stationary interval. Physical activity access is needed for motion detection; without the sensor or permission, the normal/moving interval is used.

The configuration is one JSON document ([defaults](docs/default-config.json)). You can export it, edit it, import it on another phone, or edit it as text inside the app. Imports are validated: out-of-range values, unknown enum values and invalid package names are rejected with an explanation, and unknown keys are reported. Exports never contain credentials.

The upload policy has these settings:

- interval (15 minutes or more)
- Wi-Fi only
- only while charging
- not on low battery
- only while idle

Local retention deletes uploaded logs after N days. Logs that were never uploaded are only deleted if you allow it.

## Prompts for AI agents

The app includes ready-made instructions for an assistant that can read your Dropbox. They are filled in with your folder, your device and the streams you have enabled. They cover:

- remembering where the life log is, and consulting it whenever context about your life helps;
- writing yesterday into a calendar as a life log (places, trips, sleep), idempotently;
- drafting a daily journal entry or a weekly review;
- building a `places.md` that names your frequent places;
- answering "where was I / what was I doing" questions;
- analysing screen time, and auditing the logs for gaps.

## Reliability and battery

LifeDroid runs a foreground service with a permanent notification while it records. Android may still delay or stop background work, especially on phones with aggressive vendor battery management. To keep recording reliable:

- grant "Location: allow all the time" if you record location;
- allow unrestricted battery use (the Permissions screen links to it);
- enable "Exact alarms" in the configuration if samples must be on time while the phone is idle (this costs battery).

Gaps are recorded in the `lifedroid` stream, so an agent can tell missing data apart from nothing happening.

Battery use depends mostly on the location settings. `balanced` (every 2 minutes) is modest; `precise` and `track` use GPS and cost noticeably more.

## Privacy

Your logs never pass through any server other than Dropbox. Dropbox tokens are encrypted with a key in the Android Keystore. Notification titles and text can be turned off, and coordinates can be rounded. Details: [docs/PRIVACY.md](docs/PRIVACY.md).

## Building

Requirements: JDK 17 or newer and the Android SDK (compileSdk 37.2).

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew test lintDebug       # unit tests and lint
python3 docs/images/render.py  # regenerate the README illustrations (needs Chrome and ImageMagick)
```

The public LifeDroid Dropbox app key is included in ordinary builds. Forks can use a separately registered Dropbox app. See [docs/CLOUD_SETUP.md](docs/CLOUD_SETUP.md).

## Documentation

- [Data format](docs/DATA_FORMAT.md) and [JSON Schema](docs/schema.json)
- [Cloud setup](docs/CLOUD_SETUP.md)
- [Privacy](docs/PRIVACY.md)
- [Publishing on Google Play](docs/PLAY_STORE.md)
- [Architecture](docs/ARCHITECTURE.md)
- [Contributing](CONTRIBUTING.md)

## Branding assets

`lifedroid.png` and `lifedroid_long.png` are the original source images. Keep them at their original resolution. Run `python3 tools/generate_branding.py` (requires Pillow) to regenerate the launcher densities, Play Store images, documentation logos, and website favicon. Generated files are written separately from the originals.


## License

[Apache License 2.0](LICENSE)
