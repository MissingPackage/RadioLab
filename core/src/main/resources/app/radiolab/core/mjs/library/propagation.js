// Transmits a beacon at several nominal powers, one after the other, so that the phone can compare
// what it receives. Every advertisement says which step it belongs to: the phone needs no common
// clock, nor a connection while it listens.
let lab = load(__dirname + "/radiolab.js", {});
if (!doesSdkSupport(["blebeacon"])) lab.fail("This firmware has no blebeacon module");
let beacon = require("blebeacon");

let config = lab.begin({
    // Positions in the table of the chip, not dBm: 0x00 is nominally -40 dBm, 0x19 is 0, 0x1F is +6.
    powers: [0x1F, 0x19, 0x10, 0x05, 0x00],
    seconds: 10,   // For each power
    pause: 1,      // Without transmitting, between one power and the next
    interval: 100, // Milliseconds between advertisements, from 20 to 235
    probe: 4,      // Seconds at the highest power before the first step, to check that the phone hears
    address: [0x02, 0x52, 0x4C, 0x00, 0x00, 0x02],
    tag: [0, 0],   // Tells this run from others nearby
}, ["step", "power_code", "start_s", "end_s", "updates"]);

let PROBE = 255;

// Length, type and content of each part, as in every Bluetooth advertisement.
let payload = function (step, power, update) {
    return Uint8Array([
        2, 0x01, 0x06, // Flags: Bluetooth Low Energy only
        9, 0x09, 0x52, 0x61, 0x64, 0x69, 0x6F, 0x4C, 0x61, 0x62, // Name: "RadioLab"
        11, 0xFF, 0xFF, 0xFF, // Manufacturer 0xFFFF, reserved for tests
        0x52, 0x4C, 1, config.tag[0], config.tag[1], step, power, update,
    ]);
};

let transmit = function (step, power, seconds) {
    if (beacon.isActive()) beacon.stop();
    beacon.setConfig(Uint8Array(config.address), power, config.interval, config.interval + 20);
    beacon.setData(payload(step, power, 0));
    beacon.start();
    let start = lab.time;
    let update = 1;
    // The last byte changes every second: it shows how many of these changes reach the phone.
    while (lab.time - start < seconds && !lab.stopping) {
        lab.wait(1);
        if (lab.time - start < seconds) {
            beacon.setData(payload(step, power, update % 256));
            update++;
        }
    }
    beacon.stop();
    if (step !== PROBE) lab.record([step, power, start, lab.time, update]);
};

let strongest = 0;
for (let i = 0; i < config.powers.length; i++) {
    if (config.powers[i] > strongest) strongest = config.powers[i];
}
if (config.probe > 0) {
    transmit(PROBE, strongest, config.probe);
    lab.wait(config.pause);
}
for (let step = 0; step < config.powers.length && lab.running(); step++) {
    print("Step", step + 1, "of", config.powers.length);
    transmit(step, config.powers[step], config.seconds);
    lab.wait(config.pause);
}
lab.end();
