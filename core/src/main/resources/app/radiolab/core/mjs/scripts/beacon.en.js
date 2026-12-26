// A Bluetooth beacon of your own for 60 seconds: look for it in the Scanner of RadioLab.
let beacon = require("blebeacon");
let notify = require("notification");

// Six bytes of our choice. 0xC0 at the beginning marks an address made up by hand.
let address = Uint8Array([0xC0, 0x52, 0x4C, 0x41, 0x42, 0x01]);

// The advertisement, part by part: length, type, content.
let data = [
    2, 0x01, 0x06, // Flags: findable, Bluetooth Low Energy only
    9, 0x09, 0x52, 0x61, 0x64, 0x69, 0x6F, 0x4C, 0x61, 0x62, // Name: "RadioLab"
    7, 0xFF, 0xFF, 0xFF, 0x52, 0x4C, 0x01, 0x00, // Manufacturer 0xFFFF, reserved for tests
];

let power = 0x19;   // Position in the table of the chip: 0x19 is nominally 0 dBm
let interval = 100; // Milliseconds, from 20 to 255

if (beacon.isActive()) beacon.stop();
beacon.setConfig(address, power, interval, interval + 20);
beacon.setData(Uint8Array(data));
beacon.start();
print("Transmitting for 60 s");

for (let second = 0; second < 60; second += 5) {
    notify.blink("blue", "short");
    delay(5000);
}
beacon.stop();
print("Finished");
