// A first script: it writes on the screen of the Flipper and blinks the LED.
let notify = require("notification");
let flipper = require("flipper");

print("Hello from", flipper.getName());
print("Battery:", flipper.getBatteryCharge(), "%");

for (let i = 0; i < 3; i++) {
    notify.blink("green", "long");
    delay(500);
}
print("Done. Press Back.");
