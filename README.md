# tv-panel-androidtv

A black home screen for an Android TV, with a live panel between the clock and the dock: high-contrast weather
maps, the forecast, news headlines and the next departures from a Swiss stop. Built for a 1080p Sony Android TV on
Android 9. The launcher is cleanyourtv's; the panel is its own app.

| Folder | What it is |
|---|---|
| [`panel/`](panel) | The Weather and news panel, an app widget that does all the fetching and drawing. Details in [panel/README.md](panel/README.md). |
| [`launcher/`](launcher) | The home screen: the launcher of [cleanyourtv](https://github.com/Gathin23/cleanyourtv) by Gathin, with the changes below. |
| [`launcher/theme/`](launcher/theme) | The theme it runs: pure black, a glass dock, the App library as an 8-column grid with a Recent row. |
| [`tools/`](tools) | One Docker build for both. |

## Launcher changes

The first commit is cleanyourtv's launcher as it was; each change since is its own commit.

- App library full screen: every app A to Z in a grid (`library_grid_columns`), under a Recent row from Android's
  usage history (`library_recent_apps`). Opened over an app, focus starts on the app before it, so Apps then OK
  switches back.
- Back from the App library returns to the top of Home.
- `home_widget` hosts one app widget, the panel, between the clock and the dock. The launcher only shows it and
  stays offline.
- Dock, black-and-white banners and hidden apps for a Sony Android TV.

## Build

Docker is all it needs:

```sh
tools/docker-build.sh panel       # unit tests, lint and the APK
tools/docker-build.sh launcher
```

The first run builds the image from `tools/docker/Dockerfile`. Its Gradle volume keeps the debug signing key, so
each new APK installs over the last.

## Install

With network debugging on in the TV's developer options:

```sh
adb connect <tv-ip>:5555
adb install -r panel/app/build/outputs/apk/release/app-release.apk
adb install -r launcher/app/build/outputs/apk/release/app-release.apk
adb shell appwidget grantbind --package com.gathin.tvhome      # lets Home show the panel
adb shell appops set com.gathin.tvhome GET_USAGE_STATS allow    # the Recent row
adb push launcher/theme/config.json /data/local/tmp/config.json
adb shell 'content write --uri content://com.gathin.tvhome.theme/config.json < /data/local/tmp/config.json'
adb shell am force-stop com.gathin.tvhome
```

Then press Home and pick the launcher. [cleanyourtv](https://github.com/Gathin23/cleanyourtv) covers the rest:
making it Home on TVs that do not offer a choice, its other switches and themes, and turning off the stock home.

On a Sony remote, the Apps button only reaches Settings once the stock home is off.
[apps-key-androidtv](https://github.com/darrendignam/apps-key-androidtv) makes it open the App library.

## Licences

Own code: MIT ([LICENSE](LICENSE)). `launcher/`: MIT, © Gathin ([launcher/LICENSE](launcher/LICENSE)), with its
font (OFL) and icons (MIT) as in its licence files; `tools/docker/Dockerfile` is cleanyourtv's too
([tools/docker/LICENSE.cleanyourtv](tools/docker/LICENSE.cleanyourtv)). The panel's data and map credits are in its
README.
