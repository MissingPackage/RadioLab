// Measures the voltage on pin 7 (PC3) ten times a second and writes it to a CSV file.
// Never connect more than 3.3 V to the pins.
let eventLoop = require("event_loop");
let gpio = require("gpio");
let storage = require("storage");

let folder = "/ext/apps_data/radiolab";
let path = folder + "/voltage.csv";
let count = 100;
let interval = 100; // Milliseconds

if (!storage.directoryExists(folder)) storage.makeDirectory(folder);
let file = storage.openFile(path, "w", "create_always");
if (file === undefined) die("Cannot write " + path);

let pin = gpio.get("pc3");
pin.init({ direction: "in", inMode: "analog" });

file.write("time_ms,voltage_mv\n");
for (let i = 0; i < count; i++) {
    let voltage = pin.readAnalog();
    // Numbers become text only with toString().
    file.write((i * interval).toString() + "," + voltage.toString() + "\n");
    if (i % 10 === 0) print(voltage, "mV");
    delay(interval);
}
file.close();
print("Saved in", path);
