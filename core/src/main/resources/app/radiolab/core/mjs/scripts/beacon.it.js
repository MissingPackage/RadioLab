// Un beacon Bluetooth tutto tuo per 60 secondi: cercalo nello Scanner di RadioLab.
let beacon = require("blebeacon");
let notify = require("notification");

// Sei byte a scelta nostra. 0x02 ai due estremi dice che l'indirizzo è inventato.
let address = Uint8Array([0x02, 0x52, 0x4C, 0x41, 0x42, 0x02]);

// L'annuncio, una parte per volta: lunghezza, tipo, contenuto.
let data = [
    2, 0x01, 0x06, // Flags: rintracciabile, solo Bluetooth Low Energy
    9, 0x09, 0x52, 0x61, 0x64, 0x69, 0x6F, 0x4C, 0x61, 0x62, // Nome: "RadioLab"
    7, 0xFF, 0xFF, 0xFF, 0x52, 0x4C, 0x01, 0x00, // Produttore 0xFFFF, riservato alle prove
];

let power = 0x19;   // Posizione nella tabella del chip: 0x19 vale nominalmente 0 dBm
let interval = 100; // Millisecondi, da 20 a 255

if (beacon.isActive()) beacon.stop();
beacon.setConfig(address, power, interval, interval + 20);
beacon.setData(Uint8Array(data));
beacon.start();
print("Trasmetto per 60 s");

for (let second = 0; second < 60; second += 5) {
    notify.blink("blue", "short");
    delay(5000);
}
beacon.stop();
print("Finito");
