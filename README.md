# Pedal

An Android app that tracks bike rides with GPS. It shows your speed, distance, riding time and route while you ride, and works out the calories you burned from your body weight and speed.

![Pedal: riding, paused, ride summary and history](docs/cover.png)

## Features

- Live speed, distance, riding time, calories and route on a map
- Keeps recording with the screen off
- Pause and resume, with nothing counted while paused
- Ride summary with route, average speed, top speed and a speed chart
- Weekly totals and full ride history
- Opens any ride in Google Maps, or shares it as a GPX file
- Picks up an interrupted ride where it stopped
- Backup and restore
- Light and dark mode

Rides stay on the phone. There is no account, server or API key.

## Built with

- **Java** for GPS recording, storage and the Android side
- **JavaScript, HTML and CSS** for the screens, shown in a WebView
- **Leaflet** and **OpenStreetMap** for the map

## How it works

| File | Purpose |
| --- | --- |
| `src/app/pedal/Ride.java` | Turns GPS fixes into distance, time, speed and calories |
| `src/app/pedal/Tiles.java` | Downloads and caches map tiles |
| `src/app/pedal/Rec.java` | Saves the active recording and finished rides |
| `src/app/pedal/RideService.java` | Foreground service that keeps GPS on |
| `src/app/pedal/MainActivity.java` | WebView, map tile cache, permissions and exports |
| `web/` | The Ride, History and Me screens |

**Calories** = (MET − 1) × weight (kg) × hours. This counts only what the riding burns, not what the body burns at rest. The MET value depends on speed and comes from the 2011 Compendium of Physical Activities. It is an estimate: hills, wind and load are not included.

**Distance** ignores weak fixes, sudden GPS jumps and drift while standing still.

## Build

The app is built without Gradle. `build.sh` lists the tools it needs.

```bash
bash build.sh        # out/Pedal.apk
```

Requires Android 10 or newer.

## Test

```bash
# Ride calculations
javac -d out/t src/app/pedal/Ride.java test/RideTest.java && java -cp out/t RideTest

# Map tile cache
javac -d out/t src/app/pedal/Tiles.java test/TilesTest.java && java -cp out/t TilesTest

# Screens, in headless Chrome
node test/page.js
```

## Status

Version 1.0.1. Tested with simulated rides. The screenshots use sample data. Road testing is next.

## Credits

- Map data © [OpenStreetMap](https://www.openstreetmap.org/copyright) contributors
- [Leaflet](https://leafletjs.com), BSD 2-Clause
- [Overpass](https://github.com/RedHatOfficial/Overpass) font, SIL Open Font License

## License

MIT
