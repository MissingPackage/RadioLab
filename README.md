# RadioLab

A radio lab for Android: Bluetooth Low Energy, signals, Sub-GHz and statistics, designed for studying alongside a Flipper Zero. It works offline, with no account and no root.

**The app interface and its course are in Italian.** Code and documentation are in English.

**[Download the APK](../../raw/apk/RadioLab.apk)** · [Work plan](PLAN.md)

![RadioLab on a phone and on an unfolded device](docs/screenshots.png)

## What is inside

| Section | What it does |
|---|---|
| **Course** (Corso) | 18 lessons in 4 chapters. Each has an intuitive explanation, the maths, an interactive plot, a practical experiment, expected observations, exercises with numeric checking, and solutions. |
| **BLE** | Scanning, RSSI over time, packets explained byte by byte, diff between consecutive packets, GATT exploration, virtual peripheral (advertising and GATT server). |
| **Signals** (Segnali) | OOK, ASK, FSK, BPSK, QPSK, Manchester and PWM in complex baseband, from bits to decision: noise, matched filter, synchronisation, FFT, spectrogram, sampling and BER. |
| **Sub-GHz** | Imports Flipper RAW `.sub` files and studies durations, histograms, clusters, jitter and autocorrelation. Documented synthetic protocols with a virtual transmitter and receiver. |
| **Statistics** (Statistica) | RSSI and distance, regression, maximum likelihood, confidence intervals, hypothesis tests and ROC curve, Monte Carlo with a reproducible seed. |
| **Archive** (Archivio) | Experiments saved on the phone, exportable to CSV and JSON. |

Recognised BLE formats: unencrypted BTHome V1 and V2, Eddystone TLM, iBeacon and ATC1441.

## What is real and what is computed

Every value carries a label: **measured** (misurato), **declared** (dichiarato) or **simulated** (simulato).

- The BLE section really uses the phone's Bluetooth radio.
- Signals, the virtual Sub-GHz transmitter and the statistics are numerical computations. None of those signals is ever transmitted.
- Android delivers BLE packets already decoded: no IQ samples and no spectrum of the real signal.
- A phone cannot receive or transmit at 433 or 868 MHz. A Flipper RAW file holds the durations of the pulses demodulated by the CC1101, not the radio wave.
- RSSI 127 means "not available" and is treated as missing data.
- Distance estimated from RSSI is very uncertain: the app shows by how much.

## Installing

1. On the phone, download [RadioLab.apk](../../raw/apk/RadioLab.apk).
2. Android asks you to allow installs from this source: accept and install.
3. On the first BLE scan, grant the "Nearby devices" and "Location" permissions and keep location turned on. Android requires it because beacons can reveal where you are. The app does not read your location.

Android 8.0 or later is required.

## First experiment with a Flipper Zero

1. On the Flipper open the **BLE Beacon** app and choose BTHome V2. The device advertises as `FZ BTH2`.
2. In RadioLab open **BLE**, start the scan and tap `FZ BTH2`.
3. Look at the explained bytes and at the diff with the previous packet: changed bytes are highlighted.

Quirks checked against the [BLE Beacon source code](https://github.com/steanlab/BLE-Beacon):

- BTHome V2 sends two measurements with the same identifier, `0x02`: the first is the battery temperature, the second the charging circuit's. RadioLab keeps both, in the order received.
- The current is an absolute value, so it does not tell whether the battery is charging or discharging.
- Voltage, current and temperatures are measured. Humidity, addresses and counters in some formats are made up, and RadioLab says so.

### When a second device is needed

The Flipper is not a generic BLE central, so it cannot connect to RadioLab's virtual peripheral. Reading, writing and receiving notifications takes another phone running RadioLab or an app such as nRF Connect. Even a plain beacon needs another device to listen, because a phone does not receive its own advertising.

## Building

You need JDK 17 or later and the Android SDK. With Android Studio, just open the folder. From a terminal:

```bash
./gradlew :core:test                 # parsers and maths, no Android SDK needed
./gradlew :app:testDebugUnitTest     # checks on the lessons
./gradlew :app:assembleDebug         # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:connectedDebugAndroidTest   # tests on a device or emulator
```

GitHub Actions builds the APK on every change and publishes it on the `apk` branch. The same code is tested on an emulator at three screen sizes: phone, unfolded and folded. The screenshots taken there are on the `screenshots` branch.

The APK is signed with the public test key in `signing/`, so each version installs over the previous one. Anyone can use that key: to distribute the app for real, create your own and do not publish it.

## Layout

- `core`: pure Kotlin, no Android. Signal processing, statistics, BLE parsers, `.sub` analysis, export.
- `app`: Compose interface. The `radio` and `data` packages hold the Android-specific parts: Bluetooth, Room and files.

## Responsible use

RadioLab is a teaching tool. Use it with your own or lab devices, documented protocols and synthetic data. It does not decrypt, clone or retransmit signals.

## Credits

- [BLE Beacon for Flipper Zero](https://github.com/steanlab/BLE-Beacon), used as the reference to verify the parsers.
- Public specifications of BTHome, Eddystone and iBeacon.
- JetBrains Mono, [SIL Open Font License 1.1](licenses/JetBrainsMono-OFL.txt).
