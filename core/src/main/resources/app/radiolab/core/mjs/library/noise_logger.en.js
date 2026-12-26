// Measures the power received on a Sub-GHz frequency at regular intervals. It only listens.
let lab = load(__dirname + "/radiolab.js", {});
if (!doesSdkSupport(["subghz"])) lab.fail("This firmware has no subghz module");
let subghz = require("subghz");

// The values used when the phone does not choose others.
let config = lab.begin({ duration: 30, interval: 0.2, frequency: 433920000 }, ["time_s", "rssi_dbm"]);

subghz.setup();
let actual = subghz.setFrequency(config.frequency);
if (actual === undefined) lab.fail("The Flipper cannot receive on this frequency");
subghz.setRx();
print("Listening on", actual / 1000000, "MHz");

while (lab.running()) {
    lab.record([lab.time, subghz.getRssi()]);
    lab.wait(config.interval);
}

subghz.setIdle();
subghz.end();
lab.end();
