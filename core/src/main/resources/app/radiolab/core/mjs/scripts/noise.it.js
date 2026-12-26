// Ascolta il fondo di una frequenza Sub-GHz e scrive la potenza ricevuta in un file CSV.
// Mentre va, premi un tasto di un tuo telecomando, poi guarda i picchi.
let subghz = require("subghz");
let storage = require("storage");

let folder = "/ext/apps_data/radiolab";
let path = folder + "/noise.csv";
let frequency = 433920000; // Hertz
let count = 400;
let interval = 25; // Millisecondi

if (!storage.directoryExists(folder)) storage.makeDirectory(folder);
let file = storage.openFile(path, "w", "create_always");
if (file === undefined) die("Non riesco a scrivere " + path);

subghz.setup();
let tuned = subghz.setFrequency(frequency);
subghz.setRx();
print("In ascolto a", tuned, "Hz");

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
print("Massimo:", highest, "dBm");
print("Salvato in", path);
