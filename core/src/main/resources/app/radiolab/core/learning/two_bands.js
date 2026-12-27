// «Misura il fondo radio su due frequenze, alternandole. Ascolta soltanto.|Measures the radio background on two frequencies, alternating them. It only listens.»
let lab = load(__dirname + "/radiolab.js", {});
if (!doesSdkSupport(["subghz"])) lab.fail("«Questo firmware non ha il modulo subghz|This firmware has no subghz module»");
let subghz = require("subghz");

// «Valori usati quando il telefono non ne sceglie altri.|The values used when the phone does not choose others.»
let config = lab.begin({ duration: 30, interval: 0.2, first: 433920000, second: 434500000 }, ["time_s", "first_dbm", "second_dbm"]);

subghz.setup();

function listen(frequency) {
    subghz.setIdle();
    if (subghz.setFrequency(frequency) === undefined) lab.fail("«Il Flipper non può ricevere su questa frequenza|The Flipper cannot receive on this frequency»");
    subghz.setRx();
    lab.wait(0.02); // «Il tempo di assestarsi|Time to settle»
    return subghz.getRssi();
}

while (lab.running()) {
    let first = listen(config.first);
    lab.record([lab.time, first, listen(config.second)]);
    lab.wait(config.interval);
}

subghz.setIdle();
subghz.end();
lab.end();
