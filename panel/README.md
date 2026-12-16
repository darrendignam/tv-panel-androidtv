# Weather and news panel

An Android TV app widget for the band between Home's clock and its dock: a high-contrast weather map in the
middle, the forecast on the left, and on the right news headlines sliding past, with the next departures from a
stop of your choice after every page. The launcher hosts it with its `home_widget` key and stays offline; this app
does all the fetching and drawing, and hands the launcher finished pictures.

## What it shows

The map steps through five levels, each for the map time set in the app (30 s by default):

| Level | Shows |
|---|---|
| Basel | MeteoSwiss rain radar (every 5 minutes) over the city's streets and quarters, Basel's measured temperature |
| Greater Basel | Measured weather at MeteoSwiss and DWD stations, model values (marked ~) for towns without one |
| Three countries | Black Forest, Jura and Vosges; in winter (November to April) snow depths on Feldberg, Belchen, Chasseral, Grand Ballon and Klewenalp |
| Switzerland | MeteoSwiss stations; in winter snow depths at the ski resorts (SLF stations) |
| Europe | Capitals, measured by DWD's station reports where there is one |

The forecast column gives the next 8 hours for the first half of each level's time and the next 5 days for the
second half. It follows the map: Basel on the first two levels, then a landmark the level shows, in that place's
own time. The settings can fix it to Basel or to any place found by name.

The news column mixes the newest three items of each feed, at most two days old: bz Basel and Basler Zeitung in
German, BBC Europe, UK and World, Kyiv Independent and Al Jazeera in English, each with how long ago it came out.

After each news page comes the departures page for the stop picked in the settings (Basel SBB until then): a row
per line and direction (a direction is the stop the line calls at next, so short turns and branches share their
line's row), soonest first, with the next departure's countdown, its time, platform and any delay, and the one
after; a time on a later day says "tomorrow" or the weekday. Under each line's badge a symbol tells bus, tram,
train, boat or cableway apart; a train with only a train number shows its category ("ICE"), others read as on
the station's displays ("S3", "IR 36"). Rows come from the live data, so a line that serves the stop one way only, at
its terminus or on diversion, has one row. The settings switch the page off or pick another stop by its name or its seven-digit
ID; the page says where to look an ID up (`transport.opendata.ch/v1/locations?query=<name>` lists each stop with
its `"id"`). A main station's main hall and the tram stop outside are separate stops: Basel SBB (8500010) has the
trains, Basel, Bahnhof SBB (8578143) the trams and buses.

A list longer than the column (up to 15 rows) is drawn on a taller page: the widget shows its top for 2 s, pans
down to the end in quarter-page steps, then the column turns to the next news page. Each column page stays 12 s.

## How it works

- A refresh fetches each source at its own pace through a disk cache (stations and news 10 min, forecasts 1 h,
  each new 5-minute radar image), keeps the last good copy when a source fails, and draws ten map frames and the
  news pages as PNGs.
- Refreshes follow viewing: each picture the launcher loads asks for one, and only a panel older than 5 minutes
  gets it. While Home is hidden nothing is fetched.
- Between those, the departures page alone is redrawn every minute, so its countdown stays right: one small
  request to the Transport API and one picture, while the maps flip on undisturbed.
- The launcher's AdapterViewFlippers cycle the pictures, so between refreshes this app does nothing. Android 9
  cannot set a flipper's interval remotely, so each map time has its own layout.
- The pan is a layoutAnimation in the departures item's layout (`panel_pan_1` to `panel_pan_8`, one per quarter
  page), so it runs in the launcher's process each time the page comes round. The flipper builds a fresh view for
  each item, so the minute redraw is picked up the next time round without telling the launcher; only a change
  in the column's order or the page's length does.

## Install

```sh
tools/docker-build.sh panel                       # tests, lint and the APK
adb install -r panel/app/build/outputs/apk/release/app-release.apk
adb shell appwidget grantbind --package com.gathin.tvhome
```

Then install the launcher (`../launcher`), whose `config.xml` sets `home_widget` to
`home.tv.panel/.widget.PanelWidget`. The settings page is "Weather and news" in the App library: map time, the forecast's place, the departures' stop, a
refresh and the last refresh's failures.

## Base maps and catalogue

`tools/` renders what the app ships in `app/src/main/assets`: `basemaps.py` the five grey maps (OpenStreetMap for
Basel, Natural Earth beyond), `catalogue.py` the places and their stations, `icons.py` the icons and font. Their
downloads are cached in `tools/cache/`.

## Credits

Weather: MeteoSwiss (CC BY 4.0), Deutscher Wetterdienst, WSL Institute for Snow and Avalanche Research SLF,
Open-Meteo.com. Departures: opendata.ch Transport API, from SBB open data. Maps: © OpenStreetMap contributors (ODbL), Natural Earth. Icons: Meteocons by Bas Milius (MIT).
Font: Outfit (OFL).
