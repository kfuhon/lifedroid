# Privacy

LifeDroid records data about your life. This document describes what it records, why, and exactly where that data goes.

LifeDroid is meant for recording your own phone. It shows a permanent notification while it records, and it records nothing until you have agreed to what it collects.

## Why data is recorded

The only purpose is to give you, and AI agents you choose, a log of your own phone's activity: where you went, which apps you used, how you slept and so on. LifeDroid does not use the data for advertising, analytics, profiling or anything else, and does not sell or share it.

## What leaves the device

- **Your logs** are uploaded to the Dropbox account you connect, and nowhere else. If you choose no destination, nothing is uploaded.
- **Authorization requests** go to Dropbox when you connect an account and when access tokens are refreshed.
- **Map tiles** are downloaded from OpenStreetMap (`tile.openstreetmap.org`) while you look at the location map in the app. These requests reveal the area shown on the map and your IP address to OpenStreetMap, as with any web map. Your recorded fixes are not sent. See the [OpenStreetMap Foundation privacy policy](https://osmfoundation.org/wiki/Privacy_Policy).

That is everything. LifeDroid has no server. It contains no analytics, crash reporting or advertising SDK, and it makes no other network requests.

## What stays on the device

- The logs, until they are uploaded and the retention period has passed (default: 30 days after upload).
- The configuration (`config.json`), which never contains credentials.
- Account credentials (the Dropbox refresh token), encrypted with a key in the Android Keystore that cannot be exported.

All of this is in app-private storage and is excluded from Android cloud backups and device-to-device transfer.

## What is recorded

Only enabled streams are recorded, and every field that is not essential can be turned off. In particular:

- Location coordinates can be rounded (`coordinateDecimals`), down to about 1 km.
- App usage can exclude specific apps (`excludedPackages`).
- Wi-Fi names are off by default.
- Notifications are recorded with their title and text by default. You can record only the app and category instead, or turn the stream off.

## Your AI agent

The prompts in the app tell an agent to treat the folder as private. An agent you give access to your cloud storage can still read everything in it. Choose agents and connectors you trust, and prefer ones that respect the folder's privacy instructions.

## Retention

- On the phone: logs are kept until they are uploaded and the retention period has passed (default 30 days after upload). Logs that were never uploaded are only deleted if you allow it.
- In Dropbox: uploaded files stay until you delete them. LifeDroid never deletes files there.

## Deleting data

- *Data on this device → Delete all* removes every local log.
- Uploaded files are ordinary files in your cloud storage. Delete them there.
- Uninstalling LifeDroid removes all local data and credentials.

## Contact

Questions about this policy: use the developer contact in LifeDroid's Google Play listing, or the project's issue tracker.
