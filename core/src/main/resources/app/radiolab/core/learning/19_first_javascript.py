# %% [it]
# # Il mio primo script JavaScript embedded
#
# Il LED del Flipper può scrivere una parola in Morse. Per farlo non serve il telefono: il programma gira
# **dentro** il Flipper, scritto in JavaScript, e continua anche se spegni il Bluetooth.
#
# Il programma è già in questo progetto, si chiama `morse.js`. Per provarlo:
#
# 1. apri `morse.js` dall'elenco dei file;
# 2. passa alla scheda **Flipper** e tocca *Carica sul Flipper*;
# 3. tocca *Esegui sul Flipper* e guarda il LED.
#
# L'app chiede il permesso prima di scrivere e prima di avviare.
# %% [en]
# # My first embedded JavaScript script
#
# The LED of the Flipper can write a word in Morse. It does not need the phone: the program runs **inside** the
# Flipper, written in JavaScript, and goes on even if you turn Bluetooth off.
#
# The program is already in this project and is called `morse.js`. To try it:
#
# 1. open `morse.js` from the list of files;
# 2. go to the **Flipper** tab and tap *Upload to the Flipper*;
# 3. tap *Run on the Flipper* and look at the LED.
#
# The app asks before writing and before starting.

# %%
script = open("morse.js").read()
print(script)

# %% [it]
# ## Leggerlo
#
# * `require("notification")` chiede al firmware il modulo che comanda LED e vibrazione. Ogni modulo si carica una volta sola.
# * `let` crea una variabile, `{ A: ".-" }` un oggetto, cioè un dizionario.
# * `delay(ms)` ferma lo script: è così che nasce il ritmo.
# * `print` scrive sullo schermo del Flipper, non sul telefono.
#
# ## Il ritmo del Morse
#
# Un punto dura un'unità, una linea tre. Fra i segni c'è un'unità di buio, fra le lettere tre, fra le parole
# sette. Qui Python calcola ciò che il LED farà, senza Flipper. Cambia la parola.
# %% [en]
# ## Reading it
#
# * `require("notification")` asks the firmware for the module that drives LED and vibration. Each module can be loaded only once.
# * `let` creates a variable, `{ A: ".-" }` an object, that is a dictionary.
# * `delay(ms)` stops the script: that is where the rhythm comes from.
# * `print` writes on the screen of the Flipper, not on the phone.
#
# ## The rhythm of Morse
#
# A dot lasts one unit, a dash three. There is one unit of darkness between signs, three between letters, seven
# between words. Here Python computes what the LED will do, without a Flipper. Change the word.

# %%
import re
import numpy as np
from radiolab import plot, widgets

CODE = dict(re.findall(r'(\w): "([.-]+)"', script))   # «la stessa tabella dello script|the same table as the script»

def timeline(text, unit):
    """«Durate in ms: positive con il LED acceso, negative spento.|Durations in ms: positive with the LED on, negative off.»"""
    out = []
    for word in text.upper().split():
        for letter in word:
            for sign in CODE.get(letter, ""):
                out += [unit * (3 if sign == "-" else 1), -unit]
            if out:
                out[-1] = -3 * unit
        if out:
            out[-1] = -7 * unit
    return out[:-1]

@widgets.interact(text=widgets.Text("CIAO", label="«Parola|Word»"), unit=widgets.Slider(100, 400, value=120, step=10, unit="ms", label="«Unità|Unit»"))
def preview(text, unit):
    d = timeline(text, unit)
    print(" ".join(CODE.get(c, "/" if c == " " else "?") for c in text.upper()))
    if d:
        t = np.concatenate([[0], np.cumsum(np.abs(d))]) / 1000
        plot.step(t, [*(x > 0 for x in d), 0], title="LED", xlabel="«Tempo (s)|Time (s)»", ylim=(-0.2, 1.3))
        print(f"{t[-1]:.1f} s")

# %% [it]
# È lo stesso disegno di un telecomando a 433 MHz: acceso, spento, durate multiple di un'unità. Cambiano solo il
# mezzo, luce invece di radio, e la velocità.
#
# ## Cambiare lo script
#
# Puoi modificarlo a mano nell'editor, che segnala gli errori prima del caricamento. Oppure lo riscrive Python:
# questa cella crea `my_morse.js`, da caricare come il primo.
# %% [en]
# It is the same drawing as a 433 MHz remote control: on, off, durations that are multiples of a unit. Only the
# medium, light instead of radio, and the speed change.
#
# ## Changing the script
#
# You can edit it by hand in the editor, which reports errors before the upload. Or Python can rewrite it: this
# cell creates `my_morse.js`, to be uploaded like the first.

# %%
WORD = "RADIO LAB"
UNIT = 150

mine = re.sub(r'let text = ".*?";', f'let text = "{WORD.upper()}";', script)
mine = re.sub(r"let unit = \d+;", f"let unit = {UNIT};", mine)
with open("my_morse.js", "w") as f:
    f.write(mine)
print([line for line in mine.splitlines() if line.startswith(("let text", "let unit"))])

# %% [it]
# ## Non è il JavaScript del browser
#
# Il Flipper usa mJS, una versione minuscola pensata per poca memoria. Le differenze che si incontrano subito:
#
# | Abitudine | Con mJS |
# |---|---|
# | `==` | ferma lo script: si scrive `===` |
# | `"n = " + 5` | errore: serve `(5).toString()` |
# | `x => x + 1` | non esiste: `function (x) { return x + 1; }` |
# | `JSON.parse`, classi, `try` | non esistono |
# | funzioni dentro funzioni | non vedono le variabili di fuori |
#
# Dati e statistiche si lasciano a Python sul telefono; al Flipper si affida ciò che deve stare **vicino
# all'hardware**: accendere, misurare, aspettare. Il prossimo notebook li fa lavorare insieme.
#
# ## Limiti
#
# `delay` garantisce un'attesa **minima**: il LED può tardare di qualche millisecondo. Per il Morse non conta, per
# imitare un telecomando sì, e infatti a quello pensano moduli apposta. Se lo script si ferma con un errore, il
# messaggio appare sullo schermo del Flipper, che l'app sa mostrare.
# %% [en]
# ## It is not the JavaScript of browsers
#
# The Flipper uses mJS, a tiny version meant for little memory. The differences you meet at once:
#
# | Habit | With mJS |
# |---|---|
# | `==` | stops the script: write `===` |
# | `"n = " + 5` | error: it takes `(5).toString()` |
# | `x => x + 1` | does not exist: `function (x) { return x + 1; }` |
# | `JSON.parse`, classes, `try` | do not exist |
# | functions inside functions | do not see the variables outside |
#
# Data and statistics are left to Python on the phone; the Flipper gets what must be **close to the hardware**:
# turning on, measuring, waiting. The next notebook makes them work together.
#
# ## Limits
#
# `delay` guarantees a **minimum** wait: the LED may be late by some milliseconds. It does not matter for Morse; it
# does for imitating a remote control, which is why special modules take care of that. If the script stops with an
# error, the message appears on the screen of the Flipper, which the app can show.
