// Cerca i dispositivi sul bus I2C: SCL sul piedino 16 (C0), SDA sul 15 (C1), 3,3 V e GND.
let i2c = require("i2c");

let found = 0;
for (let address = 0x08; address < 0x78; address++) {
    // Il Flipper vuole l'indirizzo su 8 bit, le schede tecniche lo danno su 7.
    if (i2c.isDeviceReady(address << 1, 5)) {
        print("Trovato: 0x" + address.toString(16));
        found++;
    }
}
print(found, "dispositivi");
