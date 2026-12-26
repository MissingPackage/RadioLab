// Un menu con i tasti del Flipper: scegli un colore per il LED.
let eventLoop = require("event_loop");
let gui = require("gui");
let submenu = require("gui/submenu");
let notify = require("notification");

let colors = ["red", "green", "blue"];
let menu = submenu.makeWith({ header: "Colore del LED" }, ["Rosso", "Verde", "Blu", "Esci"]);

// Una funzione chiamata da un evento vede solo i suoi argomenti: quello che le serve va passato in fondo.
eventLoop.subscribe(menu.chosen, function (_subscription, index, notify, colors, eventLoop) {
    if (index === colors.length) {
        eventLoop.stop();
    } else {
        notify.blink(colors[index], "long");
    }
}, notify, colors, eventLoop);

// Il tasto Indietro.
eventLoop.subscribe(gui.viewDispatcher.navigation, function (_subscription, _item, eventLoop) {
    eventLoop.stop();
}, eventLoop);

gui.viewDispatcher.switchTo(menu);
eventLoop.run();
