# Spatial Exploration

An Android app that turns a phone's sensors into measuring, finding and drawing tools, shows their live data, and explains how each one works.

**[Download the latest APK](https://github.com/AB0x/Spatial-Exploration/releases/download/latest/SpatialExploration.apk)** (Android 10 or later). First built around the Pixel 8.

| Tool | Sensors | What to expect |
|---|---|---|
| Distance | Laser-aided focus, camera depth, motion | 0.1 to about 5 m, shown with its own error |
| Point map | Depth, motion | Marked points with sides and area, or a swept cloud of dots |
| Altitude | Barometer, GPS optional | Stair-level changes; above sea level once given a reference |
| Air temperature | Chip and battery thermometers | An estimate, useful after calibration |
| Metal finder | Magnetometer, gyroscope | Iron and steel only, a few centimetres to about 20 cm |
| Live wire | Magnetometer | 50/60 Hz hum, estimated amps and watts |
| Material | Microphone, magnetometer | Compares a knock with samples you teach it |
| Air drawing | Camera, motion | 3D strokes, about 1 cm wobble |
| Live sensors | Everything | Rates, noise, ranges, CSV recording |

Exports: STL, GLB, OBJ, PLY, DXF, SVG, CSV, PNG.

**Safety:** the metal and wire tools must never be used to decide that a spot is safe to drill or that a wire is dead.

## Limits set by the phone

Android does not give apps the raw laser time-of-flight reading on Pixels without root, so the distance tool reads the lens position the laser leads to and combines it with depth from motion.

## Privacy

Everything runs on the phone. The one network request is the sea-level pressure button in Altitude, which sends your position rounded to about 10 km to open-meteo.com. Distance, mapping and drawing use Google Play Services for AR.

## Layout

- `core/` pure Kotlin maths, geometry and file writers, covered by `CoreTest`
- `device/` sensors, GPS, microphone, ARCore, storage
- `ui/` screens, lessons and the design system

Every push to `main` is tested, opened screen by screen on an emulator, and released. To add a phone, open **Phone report** in the app and share the text. Barlow typeface: SIL Open Font License 1.1.
