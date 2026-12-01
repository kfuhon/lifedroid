# Cloud setup

LifeDroid uploads directly from your phone to Dropbox. Users of a configured build just choose **Sign in to Dropbox**, then approve access. No file editing, authorization-code copying, or developer keys are needed by users.

## Dropbox developer setup (once per app, not per user)

The repository supplies LifeDroid's public Dropbox app key in `gradle.properties`, so ordinary builds already include sign-in. The steps below are for registering a separate app or maintaining the existing registration.

Dropbox requires an app registration before any build can offer sign-in. The app key is a public client identifier, not a secret. LifeDroid uses PKCE and never needs an app secret.

1. Open the [Dropbox App Console](https://www.dropbox.com/developers/apps) and create a scoped-access app.
2. Choose **App folder** (recommended) or **Full Dropbox** if logs should live at the root of Dropbox.
3. Enable `files.content.write` in the **Permissions** tab and submit.
4. Under **Settings → OAuth 2**, register exactly this redirect URI: `org.lifedroid://oauth/dropbox`. Allow public clients / PKCE.
5. Build with the public app key:

   ```sh
   ./gradlew assembleDebug -Plifedroid.dropboxAppKey=YOUR_APP_KEY
   ```

   CI and release builds should supply the same Gradle property. The resulting APK contains the key, so users never configure it.
6. Install the APK. In LifeDroid choose **Upload → Dropbox → Sign in to Dropbox** and approve access. The browser returns to LifeDroid automatically and uploads begin.

Pending sign-in state and the PKCE verifier are encrypted on the device, survive process restarts, expire after 15 minutes, and are consumed once. Denied or expired sign-ins can be retried with the same button. Builds without an app key clearly mark sign-in as unavailable.

## Where the files go

`<root folder>/<device name>/…`. Both parts can be changed: *Upload → Root folder* and *Configuration → Device name*. Changing either one makes LifeDroid upload everything again to the new location. Files at the old location are left as they are.
