// Listens to the background of a Sub-GHz frequency and writes the received power to a CSV file.
// Press a button of your own remote control while it runs, then look at the peaks.
let subghz = require("subghz");
let storage = require("storage");

let folder = "/ext/apps_data/radiolab";
let path = folder + "/noise.csv";
let frequency = 433920000; // Hertz
let count = 400;
let interval = 25; // Milliseconds

if (!storage.directoryExists(folder)) storage.makeDirectory(folder);
let file = storage.openFile(path, "w", "create_always");
if (file === undefined) die("Cannot write " + path);

subghz.setup();
let tuned = subghz.setFrequency(frequency);
subghz.setRx();
print("Listening at", tuned, "Hz");

file.write("time_ms,rssi_dbm\n");
let highest = -200;
for (let i = 0; i < count; i++) {
    delay(interval);
    let rssi = subghz.getRssi();
    if (rssi === undefined) continue;
    if (rssi > highest) highest = rssi;
    file.write((i * interval).toString() + "," + rssi.toString() + "\n");
}
subghz.setIdle();
subghz.end();
file.close();
print("Highest:", highest, "dBm");
print("Saved in", path);
