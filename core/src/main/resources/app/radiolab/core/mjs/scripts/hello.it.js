// Un primo script: scrive sullo schermo del Flipper e fa lampeggiare il LED.
let notify = require("notification");
let flipper = require("flipper");

print("Ciao da", flipper.getName());
print("Batteria:", flipper.getBatteryCharge(), "%");

for (let i = 0; i < 3; i++) {
    notify.blink("green", "long");
    delay(500);
}
print("Fatto. Premi Indietro.");
