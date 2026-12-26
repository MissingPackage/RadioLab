// Misura a intervalli regolari la potenza ricevuta su una frequenza Sub-GHz. Ascolta soltanto.
let lab = load(__dirname + "/radiolab.js", {});
if (!doesSdkSupport(["subghz"])) lab.fail("Questo firmware non ha il modulo subghz");
let subghz = require("subghz");

// I valori usati quando il telefono non ne sceglie altri.
let config = lab.begin({ duration: 30, interval: 0.2, frequency: 433920000 }, ["time_s", "rssi_dbm"]);

subghz.setup();
let actual = subghz.setFrequency(config.frequency);
if (actual === undefined) lab.fail("Il Flipper non riceve su questa frequenza");
subghz.setRx();
print("Ascolto su", actual / 1000000, "MHz");

while (lab.running()) {
    lab.record([lab.time, subghz.getRssi()]);
    lab.wait(config.interval);
}

subghz.setIdle();
subghz.end();
lab.end();
