# Contributing

Thanks for your interest in LifeDroid.

## Principles

- **Privacy first.** No new network destinations, analytics or telemetry. Data only goes to the user's chosen storage.
- **Minimal UI.** Functional lists and controls; no decoration, illustrations or animations.
- **Configurable, with good defaults.** Every new setting gets metadata in `core/config/Settings.kt`, a default, and a place in the relevant presets.
- **Documented format.** The log format is an interface for other programs and for AI agents. Any new field or stream is added to `core/log/Streams.kt`, which generates the documentation.

## Development

```sh
./gradlew test          # core and app unit tests
./gradlew lintDebug     # Android lint
./gradlew assembleDebug
```

Logic that does not need Android belongs in `:core`, with tests.

If you change streams, fields or configuration defaults, regenerate the docs and commit them:

```sh
./gradlew :core:test -Plifedroid.updateDocs=true
```

## Changing the configuration schema

Adding a field with a default is backwards compatible. For renames, removals or changed meanings, bump `LifeDroidConfig.CURRENT_SCHEMA_VERSION` and add a migration step in `ConfigMigrations` with a test.

## Commits and pull requests

- Keep commits small and focused, with a message that says what changed and why.
- Make sure `./gradlew test lintDebug` passes.
- Describe how you tested on a device, including Android version and vendor, when the change affects collection or uploads.

## Website

Run `python3 -m pip install markdown==3.5.2` and `python3 site/build.py` to build the website into `_site/`. It includes the landing page, branding, screenshots, and privacy policy.

The Website workflow deploys GitHub Pages from GitHub Actions. It is disabled while the repository is private, and runs when the repository becomes public, on relevant pushes to `main`, or manually. Enable **Settings → Pages → Source → GitHub Actions** before deployment; if the first public-visibility run happens before this setting is enabled, rerun Website from the Actions tab.

## Releases

The Release workflow builds a signed APK and publishes it on GitHub when a version tag is pushed:

```sh
git tag v0.2.0 && git push origin v0.2.0
```

The version name comes from the tag, and the version code is `major * 10000 + minor * 100 + patch`. Every release must be signed with the same key, or Android refuses to install it over an earlier version. The key is kept outside the repository and given to the workflow as repository secrets:

| Secret | Value |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | `base64 -w0 release.jks` |
| `SIGNING_STORE_PASSWORD` | Keystore password |
| `SIGNING_KEY_ALIAS` | Key alias |
| `SIGNING_KEY_PASSWORD` | Key password |

Keep a backup of the keystore. If it is lost, existing users cannot update and must uninstall first.
