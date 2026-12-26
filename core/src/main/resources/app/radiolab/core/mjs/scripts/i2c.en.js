// Looks for devices on the I2C bus: SCL on pin 16 (C0), SDA on pin 15 (C1), 3.3 V and GND.
let i2c = require("i2c");

let found = 0;
for (let address = 0x08; address < 0x78; address++) {
    // The Flipper wants the address on 8 bits, data sheets give it on 7.
    if (i2c.isDeviceReady(address << 1, 5)) {
        print("Found: 0x" + address.toString(16));
        found++;
    }
}
print(found, "devices");
