// «Scrive una parola in Morse con il LED blu.|Writes a word in Morse with the blue LED.»
let notify = require("notification");

let text = "CIAO";
let unit = 120; // «Millisecondi, almeno 100|Milliseconds, at least 100»

let code = {
    A: ".-", B: "-...", C: "-.-.", D: "-..", E: ".", F: "..-.", G: "--.", H: "....", I: "..",
    J: ".---", K: "-.-", L: ".-..", M: "--", N: "-.", O: "---", P: ".--.", Q: "--.-", R: ".-.",
    S: "...", T: "-", U: "..-", V: "...-", W: ".--", X: "-..-", Y: "-.--", Z: "--..",
};

// «Un lampo "long" dura un decimo di secondo: una linea ne mette tre di seguito.|A "long" flash lasts a tenth of a second: a dash puts three in a row.»
function light(units) {
    for (let i = 0; i < units; i++) {
        notify.blink("blue", "long");
        delay(unit);
    }
    delay(unit);
}

for (let i = 0; i < text.length; i++) {
    let letter = text.slice(i, i + 1);
    let signs = code[letter];
    if (signs === undefined) {
        delay(unit * 4); // «Uno spazio fra due parole|A space between two words»
        continue;
    }
    print(letter, signs);
    for (let j = 0; j < signs.length; j++) {
        light(signs.slice(j, j + 1) === "-" ? 3 : 1);
    }
    delay(unit * 2);
}
print("«Fatto. Premi Indietro.|Done. Press Back.»");
