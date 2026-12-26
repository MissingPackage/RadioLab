# Work plan

Every phase leaves a project that builds and passes its tests.

| Phase | Content | Status |
|---|---|---|
| 1 | Gradle project, `core` and `app` modules, build on GitHub Actions | done |
| 2 | Numerical core: modulations, filters, FFT, synchronisation, BER, statistics | done |
| 3 | BLE and `.sub` parsers, synthetic protocols, packet diff | done |
| 4 | BLE, signals, Sub-GHz, statistics and archive screens | done |
| 5 | Interactive course, 18 lessons | done |
| 6 | Real Bluetooth: scan, GATT client, advertising and GATT server | done; scan confirmed on a phone, GATT and advertising still to be tried |
| 7 | Emulator tests at phone and foldable sizes | done |
| 8 | Documentation and APK | done |
| 9 | 1.1: name sources, device registry, advertising metadata, scanner statistics, comparison of operating modes | done |

## Choices

- **Two modules.** Everything that can be verified with numbers lives in `core`, which does not depend on Android.
- **Interface separate from the radio.** Screens talk to interfaces (`ui/Services.kt`): Bluetooth, archive and files can be replaced.
- **Adaptive layout.** Two panes from 660 dp of usable width, navigation rail from 600 dp.
- **No fake data in place of real data.** If the radio is not available, the app says so. Sample packets are labelled.

## Hardware limits

- An emulator has no real BLE radio: scanning, advertising and GATT must be tried on phones.
- The virtual peripheral needs a second device. The Flipper cannot act as a generic central.
- Not every phone supports advertising. The app checks and reports it.
- Android limits how often scans can start and picks the actual advertising interval itself, close to the requested one.

## Next ideas

- Decrypting encrypted BTHome packets with a key supplied by the user.
- Comparing several `.sub` recordings.
- Guided RSSI calibration with measured distances.
