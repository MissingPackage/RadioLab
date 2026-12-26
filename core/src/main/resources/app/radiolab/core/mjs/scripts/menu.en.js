// A menu with the keys of the Flipper: choose a colour for the LED.
let eventLoop = require("event_loop");
let gui = require("gui");
let submenu = require("gui/submenu");
let notify = require("notification");

let colors = ["red", "green", "blue"];
let menu = submenu.makeWith({ header: "Colour of the LED" }, ["Red", "Green", "Blue", "Exit"]);

// A function called by an event sees only its arguments: everything it needs is passed at the end.
eventLoop.subscribe(menu.chosen, function (_subscription, index, notify, colors, eventLoop) {
    if (index === colors.length) {
        eventLoop.stop();
    } else {
        notify.blink(colors[index], "long");
    }
}, notify, colors, eventLoop);

// The Back key.
eventLoop.subscribe(gui.viewDispatcher.navigation, function (_subscription, _item, eventLoop) {
    eventLoop.stop();
}, eventLoop);

gui.viewDispatcher.switchTo(menu);
eventLoop.run();
