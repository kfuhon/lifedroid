# Architecture

```
core/   Pure Kotlin (JVM). No Android dependencies; fully unit tested.
app/    Android app: collectors, service, uploads, UI.
docs/   Documentation. DATA_FORMAT.md, schema.json and default-config.json are generated.
```

## core

| Package | Responsibility |
|---|---|
| `config` | The configuration schema (`LifeDroidConfig`), JSON codec with migrations and validation, setting metadata (`Settings`: label, bounds, options), presets and profiles. |
| `log` | Stream registry with field documentation (`Streams`), record encoding (`LogFormat`), file layout (`LogLayout`), the folder README/schema/device info (`FolderDocs`). |
| `usage` | Turns Android usage events into per-app foreground sessions. |
| `summary` | Daily Markdown summary: stays, distance, screen time, top apps, steps, charging. |
| `upload` | Upload manifest, which files to upload, local retention. |
| `prompts` | Prompt templates for AI agents. |
| `schedule` | Idempotent due-task tracking for collection ticks. |

Single sources of truth:

- **Settings metadata** drives both the settings UI and validation bounds. A test ensures that every configuration field has metadata.
- **The stream registry** drives the uploaded README, `schema.json` and `docs/DATA_FORMAT.md`. A test ensures the docs in the repository match.

## app

- `AppGraph`: the singletons (repositories, engine, uploads), created by `LifeDroidApp`.
- `data`: `ConfigRepository` (atomic `config.json`), `LogStore` (append-only JSONL, single writer), `StateStore` (collector checkpoints, upload manifest), `SecretStore` (Keystore-encrypted credentials).
- `collect`: `Collector` implementations, `CollectionEngine` and `CollectionService`.
  - A collector can poll (`intervalSeconds` and `poll`), listen (`start`/`stop`), or both.
  - The engine ticks from a coroutine timer while the process is awake, and from an alarm (`TickReceiver`) that wakes the device from Doze. `DueTracker` makes ticks idempotent.
  - On every configuration change, all collectors are stopped and started again. Anything that must survive a restart (checkpoints, last values) lives in `StateStore`.
  - Collectors whose requirements are not met are not started. This is recorded in the `lifedroid` stream and shown in the UI.
- `upload`: `CloudStorage` with `DropboxStorage` (REST over OkHttp), account handling, and `Uploads` (summaries → upload of changed files → retention), run by WorkManager.
- `permissions`: `Requirement`, which describes each permission or system setting, how to check it and where to grant it.
- `ui`: Jetpack Compose, plain Material 3, a string-based back stack.

## Design decisions

- **Daily files, overwritten on upload.** Logs grow during the day and are re-uploaded whenever they change. Dropbox does not support appending, and one file per stream and day is far easier for agents to use than many small segments. Files are small (typically under 1 MB per day).
- **Platform APIs over vendor SDKs.** Location uses `LocationManager`, not Google Play services. Dropbox is used through its REST API directly. The app has no Google Play services dependency.
- **No backend.** Dropbox authorization is a public-client PKCE flow, so builds carry no secrets.
- **Gaps are data.** The `lifedroid` stream records start, stop, missing permissions and errors, so an agent can tell "nothing happened" from "nothing was recorded".
