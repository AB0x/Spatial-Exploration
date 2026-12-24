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
| Find a partner | Bluetooth, Wi-Fi, speaker, microphones, compass | Points to another phone running the app, with distance |
| Movement | Speaker and microphone, or Bluetooth | A person moving within about 1 to 3 m, with speed and direction |
| Behind the wall | Bluetooth or Wi-Fi, magnetometer | A grid of what blocks radio and what is magnetic |
| Spectrum | Wi-Fi, Bluetooth, cellular, GNSS, microphone | Every transmitter heard, by frequency; true spectrum for sound |
| Software radio | Microphone, or an RTL-SDR on USB or the network | Waterfall, FM, AM and sideband |
| Live sensors | Everything | Rates, noise, ranges, CSV recording |

Exports: STL, GLB, OBJ, PLY, DXF, SVG, CSV, PNG.

**Safety:** the metal and wire tools must never be used to decide that a spot is safe to drill or that a wire is dead.

## Limits set by the phone

Android does not give apps the raw laser time-of-flight reading on Pixels without root, so the distance tool reads the lens position the laser leads to and combines it with depth from motion.

The Wi-Fi, Bluetooth and mobile chips report transmitters and strengths, never raw radio waves. So Spectrum lists transmitters rather than showing every wave, and movement sensing uses sound or signal strength rather than Wi-Fi channel data. For raw radio, connect an RTL-SDR: on USB through the free [SDR driver](https://play.google.com/store/apps/details?id=marto.rtl_tcp_andro) app, or on a computer running `rtl_tcp -a 0.0.0.0`.

## Privacy

Everything runs on the phone. The one internet request is the sea-level pressure button in Altitude, which sends your position rounded to about 10 km to open-meteo.com. Software radio connects only to a receiver address you type in. Find a partner and Behind the wall announce a random number and the name you choose over Bluetooth and Wi-Fi while their screen is open. Sound is analysed as it arrives and never stored. Distance, mapping and drawing use Google Play Services for AR.

## Layout

- `core/` pure Kotlin maths, geometry and file writers, covered by `CoreTest`
- `device/` sensors, GPS, microphone, ARCore, storage
- `ui/` screens, lessons and the design system

Every push to `main` is tested, opened screen by screen on an emulator, and released. To add a phone, open **Phone report** in the app and share the text. Barlow typeface: SIL Open Font License 1.1.
