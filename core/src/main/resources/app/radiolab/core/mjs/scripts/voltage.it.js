// Misura la tensione sul piedino 7 (PC3) dieci volte al secondo e la scrive in un file CSV.
// Non collegare mai più di 3,3 V ai piedini.
let eventLoop = require("event_loop");
let gpio = require("gpio");
let storage = require("storage");

let folder = "/ext/apps_data/radiolab";
let path = folder + "/voltage.csv";
let count = 100;
let interval = 100; // Millisecondi

if (!storage.directoryExists(folder)) storage.makeDirectory(folder);
let file = storage.openFile(path, "w", "create_always");
if (file === undefined) die("Non riesco a scrivere " + path);

let pin = gpio.get("pc3");
pin.init({ direction: "in", inMode: "analog" });

file.write("time_ms,voltage_mv\n");
for (let i = 0; i < count; i++) {
    let voltage = pin.readAnalog();
    // I numeri diventano testo solo con toString().
    file.write((i * interval).toString() + "," + voltage.toString() + "\n");
    if (i % 10 === 0) print(voltage, "mV");
    delay(interval);
}
file.close();
print("Salvato in", path);
