# RadioLab

A programmable radio lab for Android: Bluetooth Low Energy, signals, Sub-GHz and statistics, with Python on the phone and JavaScript on the Flipper Zero. Designed for studying alongside a Flipper Zero. It works offline, with no account and no root, on ordinary phones and on foldables.

The app and its course are in English and Italian: the language follows the phone and can be changed in the **Limits** page.

**[Download the APK](../../raw/apk/RadioLab.apk)** (about 100 MB, 64-bit ARM phones) · [Changelog](CHANGELOG.md) · [Roadmap](ROADMAP.md) · [Status](IMPLEMENTATION_STATUS.md) · [Architecture](ARCHITECTURE.md)

![RadioLab on a phone and on an unfolded device](docs/screenshots.png)

## What is inside

| Section | What it does |
|---|---|
| **Course** | 18 lessons in 4 chapters. Each has an intuitive explanation, the maths, an interactive plot, a practical experiment, expected observations, exercises with numeric checking, and solutions. |
| **BLE** | Scanning with search, sorting and per-device statistics, advertising metadata, a registry of your own devices, comparison of operating modes, packets explained byte by byte, diff between consecutive packets, GATT exploration, display and files of your Flipper, virtual peripheral (advertising and GATT server). |
| **Signals** | OOK, ASK, FSK, BPSK, QPSK, Manchester and PWM in complex baseband, from bits to decision: noise, matched filter, synchronisation, FFT, spectrogram, sampling and BER. |
| **Sub-GHz** | Imports Flipper RAW `.sub` files and studies durations, histograms, clusters, jitter and autocorrelation. Documented synthetic protocols with a virtual transmitter and receiver. |
| **Statistics** | RSSI and distance, regression, maximum likelihood, confidence intervals, hypothesis tests and ROC curve, Monte Carlo with a reproducible seed. |
| **Code** | Twenty learning notebooks, Python projects and notebooks with an editor, a console, interactive plots, sliders and a searchable guide, and scripts for the Flipper Zero. CPython with NumPy, SciPy, pandas, Matplotlib and SymPy is inside the app. |
| **Archive** | Experiments saved on the phone, exportable to CSV and JSON. |

Recognised BLE formats: unencrypted BTHome V1 and V2, Eddystone TLM, iBeacon and ATC1441.

## What is real and what is computed

Every value carries a label: **measured**, **declared** or **simulated**.

- The BLE section really uses the phone's Bluetooth radio.
- Signals, the virtual Sub-GHz transmitter and the statistics are numerical computations. None of those signals is ever transmitted.
- Android delivers BLE packets already decoded: no IQ samples and no spectrum of the real signal.
- A phone cannot receive or transmit at 433 or 868 MHz. A Flipper RAW file holds the durations of the pulses demodulated by the CC1101, not the radio wave.
- RSSI 127 means "not available" and is treated as missing data.
- Distance estimated from RSSI is very uncertain: the app shows by how much.

## Programming in Python

Open **Code**, create a project from the example *Spectrum of a signal* and tap **Run**:

```python
from radiolab import plot, signals

tone = signals.sine(frequency=350, sample_rate=10_000)
noisy = signals.awgn(tone, snr_db=0, seed=42)
plot.line(noisy[:500], title="Received")
plot.spectrum(noisy, title="Spectrum")
```

The plots answer to fingers: zoom, drag, cursors, full screen. Variables stay in memory, so you can go on from the console or run a part of the file. The `radiolab` library reads Flipper `.sub` recordings and BLE packets with the same parsers as the rest of the app.

### Notebooks

A notebook mixes text, formulas and code, and keeps every result under its cell. With `widgets.interact` the arguments of a function become controls, and the plot follows the finger:

```python
from radiolab import plot, signals, widgets

@widgets.interact(frequency=(1, 100), snr=widgets.Slider(-10, 30, value=10, unit="dB"))
def show(frequency, snr):
    tone = signals.sine(frequency=frequency, sample_rate=1000, duration=0.3)
    plot.line(signals.awgn(tone, snr_db=snr, seed=1), title="Received")
```

Start from the example *Interactive notebook*. The files are ordinary `.ipynb` and open in Jupyter with their results.

### Learning notebooks

Twenty notebooks are ready to run and change. Each starts from something you can observe, such as a received power that never stays put, and gets to the theory from there:

1. My first Python program in RadioLab
2. Talking to the Flipper Zero
3. Reading the battery through GATT
4. Receiving BLE notifications in real time
5. Inside a BTHome packet
6. From bits to a radio signal
7. OOK, ASK and FSK modulations
8. BPSK, QPSK and IQ constellations
9. Phase and interference
10. Multipath propagation
11. Decibels, dBm and power
12. RSSI and distance
13. Noise and signal-to-noise ratio
14. Fourier, FFT and spectrograms
15. Digital filters
16. Statistical analysis of signals
17. Introduction to Sub-GHz protocols
18. Analysis of RAW recordings of the Flipper
19. My first embedded JavaScript script
20. Python and JavaScript in the same experiment

None needs a second device. Where one adds something, a cell is ready and off until you turn it on.

### Experiments you can repeat

```python
from radiolab import experiment, signals

with experiment.record("noise", seed=1, snr_db=5) as run:
    x = signals.awgn(signals.sine(100), run.parameters["snr_db"], seed=run.seed)
    run.data("received", "simulated", time_s=x.time, value=x.samples)
print(run.bundle())  # a ZIP with programs, data, seed, versions and checksums
```

### Devices

Programs listen to Bluetooth devices, connect to them and talk to a Flipper Zero, without a computer:

```python
from radiolab import ble, flipper, plot

recording = ble.record_rssi("My Flipper", duration=20)
plot.line(recording, title="Received power")

with flipper.connect("My Flipper") as device:
    print(device.info()["firmware_version"], device.battery().level, "%")
    for file in device.storage.list("/ext/apps/Scripts"):
        print(file.name, file.size)
```

`"My Flipper"` is the name you gave it in the registry of the app. Listening sends nothing. Before a program connects to a device you have not registered, writes to one, creates files or starts an app, the app asks you; before replacing or deleting a file it asks every time. The first connection to a Flipper shows a code to type on the phone. Start from the examples *Live RSSI* and *My Flipper*.

This part follows the sources of the firmware and is tested with simulated devices. It has not been tried on a real Flipper yet.

Programs run in a process of their own, so an endless loop or a crash does not take the app down. That is not a security barrier: a program can do whatever the app can do. Run only code you trust.

## Scripts for the Flipper

The Flipper runs small JavaScript programs by itself. In **Code** create a project from *Script for the Flipper*, or add a script to any project:

```js
let notify = require("notification");
let flipper = require("flipper");

print("Hello from", flipper.getName());
notify.blink("green", "long");
```

The interpreter of the Flipper, mJS, knows only a part of JavaScript: no `==`, no arrow functions, no `Math`, no `JSON`. The app checks the script while you write and explains what to use instead.

The **Flipper** tab has three separate buttons: save on the phone, upload to the Flipper, run on the Flipper. Below them is the display of the Flipper, live, with its keys. A script cannot send its output to the phone and the Flipper does not say how it ended, so the app never claims that it worked: look at the display, or copy the files the script has written. The same display and the files are also in **BLE → Flipper**.

This too follows the sources of the firmware and is tested with a simulated Flipper only.

### Phone and Flipper in the same experiment

Python can guide a script on the Flipper: set its parameters, start it, follow it and collect what it has measured.

```python
from radiolab import flipper, plot

with flipper.connect("My Flipper") as device:
    logger = device.script("noise_logger.js")
    logger.configure(duration=30, interval=0.2, frequency=433_920_000)
    logger.upload()
    logger.run()
    noise = logger.results()  # waits for the end
    logger.save()             # script, parameters, raw data, firmware
plot.line(noise.time, noise.rssi, xlabel="Time (s)", ylabel="RSSI (dBm)")
```

Two examples are ready. *Python guides the Flipper* listens to a Sub-GHz frequency. *From the Flipper to the phone* makes the Flipper transmit a small Bluetooth beacon at several powers and measures what arrives: does one decibel more at the transmitter give one decibel more at the receiver? It starts with simulated data, labelled as such, so it can be read without a Flipper.

## Installing

1. On the phone, download [RadioLab.apk](../../raw/apk/RadioLab.apk).
2. Android asks you to allow installs from this source: accept and install.
3. On the first BLE scan, grant the "Nearby devices" and "Location" permissions and keep location turned on. Android requires it because beacons can reveal where you are. The app does not read your location and has no network permission: everything stays on the phone.

Android 8.0 or later and a 64-bit ARM processor are required.

## First experiment with a Flipper Zero

1. On the Flipper open the **BLE Beacon** app and choose BTHome V2. The device advertises as `FZ BTH2`.
2. In RadioLab open **BLE**, start the scan and tap `FZ BTH2`.
3. Look at the explained bytes and at the diff with the previous packet: changed bytes are highlighted.

### Telling your Flipper apart

The Flipper looks like two different devices: the BLE Beacon app uses names starting with `FZ` and its own address, while ordinary Bluetooth advertises the Flipper's name from another address. Open each one in the scanner and tap **It is my Flipper** the first time, then link the second address to the same device. Both then show up under **My Flippers**.

RadioLab never links addresses by itself. A name, a company identifier or a service UUID can be copied by anyone, and many devices change address on purpose so they cannot be followed. The app shows where each name comes from: complete or shortened name in the packet, Android's memory, your alias.

### Comparing two modes

**BLE → Experiments** records labelled sessions at a known distance and compares the received power of two groups, in dB and as a power ratio, with confidence intervals.

- Consecutive RSSI values are correlated, so intervals use the effective sample size.
- With at least two sessions per group the comparison runs on session means, which also accounts for the change from one placement to the next.
- The app warns when distance, declared power or type of advertising differ between the groups.

Quirks checked against the [BLE Beacon source code](https://github.com/steanlab/BLE-Beacon):

- BTHome V2 sends two measurements with the same identifier, `0x02`: the first is the battery temperature, the second the charging circuit's. RadioLab keeps both, in the order received.
- The current is an absolute value, so it does not tell whether the battery is charging or discharging.
- Voltage, current and temperatures are measured. Humidity, addresses and counters in some formats are made up, and RadioLab says so.

### When a second device is needed

The Flipper is not a generic BLE central, so it cannot connect to RadioLab's virtual peripheral. Reading, writing and receiving notifications takes another phone running RadioLab or an app such as nRF Connect. Even a plain beacon needs another device to listen, because a phone does not receive its own advertising.

## Building

You need JDK 17 or later, the Android SDK and Python 3.10, which compiles the scripts packed in the app. With Android Studio, just open the folder. From a terminal:

```bash
./gradlew :core:test                 # parsers and maths, no Android SDK needed
./gradlew :app:testReleaseUnitTest   # checks on the lessons
./gradlew :app:assembleRelease       # app/build/outputs/apk/release/app-release.apk
./gradlew :app:connectedReleaseAndroidTest -PuiTests   # tests on a device or emulator

pip install -r python/requirements.txt pytest
python -m pytest python/tests        # Python library and interpreter host
```

With `RADIOLAB_PYTHON` set to that Python and `RADIOLAB_PYTHON_SOURCE` to `python/src`, `:core:test` also runs the example programs through the real protocol. `-Pabi=arm64-v8a` builds an APK for phones only.

GitHub Actions builds the APK on every change and publishes it on the `apk` branch. The same code is tested on an emulator at three screen sizes: phone, unfolded and folded. The screenshots taken there are on the `screenshots` branch.

The APK is signed with the public test key in `signing/`, so each version installs over the previous one. Anyone can use that key: to distribute the app for real, create your own and do not publish it.

## Layout

- `core`: pure Kotlin, no Android. Signal processing, statistics, parsers, Python session.
- `app`: Compose interface and the Android-specific parts.
- `python`: the `radiolab` library and the program that runs user code.

More in [ARCHITECTURE.md](ARCHITECTURE.md).

## Responsible use

RadioLab is a teaching tool. Use it with your own or lab devices, documented protocols and synthetic data. It does not decrypt, clone or retransmit signals.

## Credits

- [BLE Beacon for Flipper Zero](https://github.com/steanlab/BLE-Beacon), used as the reference to verify the parsers.
- Public specifications of BTHome, Eddystone and iBeacon.
- [Flipper Zero firmware](https://github.com/flipperdevices/flipperzero-firmware), for the service advertised in ordinary Bluetooth mode, the remote control protocol and the JavaScript modules. The descriptions in the app are its own.
- Bluetooth company and service names from [bluetooth-numbers](https://github.com/koenvervloesem/bluetooth-numbers) and [bleak](https://github.com/hbldh/bleak), MIT licences in `licenses/`.
- [Chaquopy](https://chaquo.com/chaquopy/) and [sora-editor](https://github.com/Rosemoe/sora-editor), which make Python and the editor possible, and the authors of the scientific libraries.

Licences of everything in the APK: [licenses](licenses/README.md).
