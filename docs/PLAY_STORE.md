# Publishing on Google Play

This is what the app already does for Google Play's policies, and what has to be done by hand in Play Console. The answers below match the app as it is; update them when collectors or permissions change.

## Already in the app

- **Target API:** `targetSdk = 36` (Android 16), which Google Play requires for new apps and updates from 31 August 2026.
- **Agreement before recording:** recording starts only after the user has agreed to a dialog listing what the enabled streams record and where the data goes. Until then, nothing starts, not even from an imported configuration or after a reboot.
- **Disclosure before sensitive access:** location, background location, usage access, notification access and physical activity each show an explanation before Android's permission dialog or settings screen. Each explanation says what is collected, that it continues when the app is closed or not in use, and that it only goes to the user's own Dropbox.
- **No restricted permissions:** no `REQUEST_IGNORE_BATTERY_OPTIMIZATIONS` (the app opens the battery optimisation list instead), no `USE_EXACT_ALARM` (exact alarms use the user-granted `SCHEDULE_EXACT_ALARM`), and no `QUERY_ALL_PACKAGES` (`<queries>` covers launcher apps).
- **Visible while recording:** a permanent foreground service notification, and the launcher icon is never hidden.
- **Privacy policy link** in About, from the build property `lifedroid.privacyPolicyUrl`.

## Before the first upload

1. **Privacy policy.** The website workflow publishes `docs/PRIVACY.md` at https://kfuhon.github.io/lifedroid/privacy.html, and `gradle.properties` sets that address as `lifedroid.privacyPolicyUrl`. Check that the page is live before submitting.

2. **Create an upload key** and keep it out of the repository:

   ```sh
   keytool -genkeypair -keystore ~/keys/lifedroid-upload.jks -alias upload -keyalg RSA -keysize 4096 -validity 10000
   ```

   ```properties
   # ~/.gradle/gradle.properties (or LIFEDROID_SIGNING_* environment variables)
   lifedroid.signing.storeFile=/home/you/keys/lifedroid-upload.jks
   lifedroid.signing.storePassword=…
   lifedroid.signing.keyAlias=upload
   lifedroid.signing.keyPassword=…
   ```

   Enrol in Play App Signing. Google keeps the app signing key, and this key only signs uploads.

3. **Build the bundle:** `./gradlew bundleRelease` writes `app/build/outputs/bundle/release/app-release.aab`. Raise `versionCode` in `app/build.gradle.kts` for every upload.

4. **Get Dropbox production approval.** A Dropbox app in development status only accepts a small number of users. Apply for production in the Dropbox App Console before release, or sign-in will stop working for new users.

## Play Console declarations

### Store listing

The text and images are in `fastlane/metadata/android/en-US/`: title, short description, full description, a 512 × 512 icon, a 1024 × 500 feature graphic and phone screenshots. Category: Productivity or Tools.

### App content

- **Privacy policy:** https://kfuhon.github.io/lifedroid/privacy.html
- **Ads:** no ads.
- **App access:** all functionality is available without an account. Dropbox sign-in is optional; give reviewers a test Dropbox account, or explain that uploads need the reviewer's own Dropbox.
- **Target audience:** 18 and over. The app is not designed for children.
- **Content rating:** complete the questionnaire. There is no user-generated content shared with others and no communication between users.
- **Health apps:** declare that the app records steps (activity tracking) and is not a medical app.

### Sensitive permissions

**Location permissions (background location).** Play requires a declaration form and a short video.

- Feature: "Location history log. LifeDroid records the user's own location at a configurable interval into a daily log, which the user's AI agent reads to answer questions about their days and to write a calendar of places visited."
- Why background access is needed: the log is recorded continuously while the phone is in a pocket. With foreground access only, nothing would be recorded most of the day.
- Video (30 seconds or less) showing these steps:
  1. Turn on Recording and agree to the recording dialog.
  2. Open Permissions, tap Grant on Location and show the disclosure, then Continue to Android's dialog.
  3. Do the same for "Location all the time".
  4. Show the permanent notification.
  5. Open Data on this device and show the recorded location log.

**Foreground service types.** Declare both types.

- `location`: continuous recording of the user's location log, started by the user and shown with a permanent notification.
- `specialUse`: continuous, user-enabled recording of the user's own screen, app usage, battery and network activity into a personal log, when location recording is off. Explain that no other foreground service type fits continuous personal logging. This is the same text as `PROPERTY_SPECIAL_USE_FGS_SUBTYPE` in the manifest.

**Exact alarms:** `SCHEDULE_EXACT_ALARM` is only used if the user turns on exact alarms, and needs no declaration. Do not change it to `USE_EXACT_ALARM`.

**Usage access and notification access** are granted by the user in system settings. There is no Play declaration form, but they are covered by the disclosures and the Data safety answers.

### Data safety

Google counts any data an app sends off the device as collected, including to the user's own Dropbox. These answers follow that definition.

- **Does the app collect or share user data?** Yes, collected.
- **Is all data encrypted in transit?** Yes (HTTPS to Dropbox and OpenStreetMap).
- **Can users request deletion?** Yes. The in-app Delete deletes local data, and users delete uploaded files in their Dropbox.
- **Shared with third parties:** No. Uploading to the user's own Dropbox is a transfer the user starts and expects, which Google does not count as sharing. Re-check this against the current Data safety help before submitting.
- **Map tiles:** the location map loads OpenStreetMap tiles while it is open, which tells OpenStreetMap the area being viewed. No recorded data is sent. Consider whether this counts as sharing approximate location under the current Data safety help, and declare it if so.

Data types: purpose is App functionality for every type, and none of them is processed ephemerally.

| Data type | Collected | Required or optional |
|---|---|---|
| Location: precise and approximate | Yes | Optional (Location stream) |
| App activity: app interactions (foreground apps, screen and unlocks) | Yes | Optional |
| App activity: other actions (steps) | Yes | Optional |
| Messages: other in-app messages (notification title and text) | Yes | Optional |
| Device or other IDs | No | |
| App info and performance (battery, storage, memory, network type) | Yes | Optional |
| Personal info, financial, health, contacts, photos, audio, files, calendar, web browsing | No | |

Wi-Fi network names are recorded only if enabled. Declare them under Location if the network stream with Wi-Fi names is offered on by default in a future version.
