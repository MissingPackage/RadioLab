# %% [it]
# # Introduzione ai protocolli Sub-GHz
#
# Premi un telecomando accanto al Flipper: *Read* mostra un nome, un codice e un conteggio di bit. Eppure
# nell'aria c'era solo una portante che si accendeva e si spegneva. Qualcuno ha deciso che un impulso corto
# vuol dire 0 e uno lungo 1, dove comincia il messaggio e come si riconosce un errore. Quell'accordo è il
# **protocollo**.
#
# Qui se ne usa uno inventato per RadioLab, un sensore meteo che nessuno vende. I segnali sono calcolati:
# nulla viene trasmesso.
# %% [en]
# # Introduction to Sub-GHz protocols
#
# Press a remote control next to the Flipper: *Read* shows a name, a code and a number of bits. Yet all there
# was in the air was a carrier turning on and off. Someone decided that a short pulse means 0 and a long one 1,
# where the message begins and how an error is recognised. That agreement is the **protocol**.
#
# Here we use one invented for RadioLab, a weather sensor that nobody sells. The signals are computed: nothing
# is transmitted.

# %%
import numpy as np
from radiolab import plot, subghz, widgets

@widgets.interact(
    temperature=widgets.Slider(-20, 45, value=21.4, step=0.1, unit="°C", label="«Temperatura|Temperature»"),
    humidity=widgets.Slider(0, 100, value=48, step=0.5, unit="%", label="«Umidità|Humidity»"),
)
def sensor(temperature, humidity):
    r = subghz.synthesize("weather", {"Temperature": temperature, "Humidity": humidity}, noise=False, jitter=0)
    first = r.bursts()[0]
    t, level = first.levels()
    plot.step(t / 1000, level, title="«Portante presente o assente|Carrier present or absent»", xlabel="ms", ylim=(-0.2, 1.3))
    m = subghz.decode(r, "weather")[0]
    print("".join(map(str, m.bits)))

# %% [it]
# Muovi la temperatura: cambiano solo pochi impulsi al centro, e gli **ultimi**. I primi restano fermi. Si
# può scoprire la struttura di un messaggio così, cambiando una cosa alla volta.
#
# ## I pezzi di un messaggio
#
# 1. **Sincronismo**: un impulso lunghissimo che non può essere un bit. Dice «comincia qui».
# 2. **Identificativo**: quale sensore parla.
# 3. **Dati**: la temperatura è un intero, $T = 0{,}1 \cdot k - 100$, così non servono virgole né segni.
# 4. **Controllo**: un numero calcolato da tutto il resto, il CRC.
# 5. **Ripetizione**: lo stesso messaggio tre volte, perché nessuno risponde «ho capito».
#
# Lo zero è un impulso corto e una pausa lunga, l'uno il contrario: si chiama PWM. Ecco il lettore completo.
# %% [en]
# Move the temperature: only a few pulses in the middle change, and the **last** ones. The first stay put. This
# is how the structure of a message can be discovered, changing one thing at a time.
#
# ## The parts of a message
#
# 1. **Sync**: a very long pulse that cannot be a bit. It says "start here".
# 2. **Identifier**: which sensor is speaking.
# 3. **Data**: the temperature is an integer, $T = 0.1 \cdot k - 100$, so neither points nor signs are needed.
# 4. **Check**: a number computed from all the rest, the CRC.
# 5. **Repetition**: the same message three times, because nobody answers "got it".
#
# Zero is a short pulse and a long gap, one is the opposite: this is called PWM. Here is the complete reader.

# %%
T = 400   # «unità di tempo in µs|time unit in µs»

def crc8(bits, polynomial=0x31):
    c = 0
    for i in range(0, len(bits), 8):
        c ^= int("".join(map(str, bits[i:i + 8])), 2)
        for _ in range(8):
            c = (c << 1 ^ polynomial if c & 0x80 else c << 1) & 0xFF
    return c

def read(durations):
    d = np.asarray(durations)
    for i in np.flatnonzero(d > 6 * T):                       # «il sincronismo|the sync»
        pulses = d[i + 2:i + 2 + 96:2]
        if len(pulses) < 48:
            continue
        bits = [int(p > 1.5 * T) for p in pulses]             # «lungo = 1, corto = 0|long = 1, short = 0»
        number = lambda a, b: int("".join(map(str, bits[a:b])), 2)
        yield number(16, 28) * 0.1 - 100, number(28, 36) * 0.5, crc8(bits[:40]) == number(40, 48)

for temperature, humidity, good in read(subghz.synthesize("weather", {"Temperature": 21.4, "Humidity": 48}).durations):
    print(f"{temperature:.1f} °C, {humidity:.0f} %, CRC", "«giusto|right»" if good else "«sbagliato|wrong»")

# %% [it]
# ## Quando l'aria è disturbata
#
# Aumenta il jitter, cioè l'incertezza sui bordi, e i *glitch*, buchi brevissimi dentro gli impulsi. Il CRC
# non corregge nulla, ma smaschera quasi tutti i messaggi rovinati: un messaggio a caso passa con
# probabilità $1/256$. Le ripetizioni danno altre due possibilità.
# %% [en]
# ## When the air is disturbed
#
# Raise the jitter, the uncertainty of the edges, and the *glitches*, tiny holes inside pulses. The CRC corrects
# nothing, but it exposes nearly all the damaged messages: a random message passes with probability $1/256$.
# Repetitions give two more chances.

# %%
@widgets.interact(
    jitter=widgets.Slider(0, 200, value=60, unit="µs", label="Jitter"),
    glitches=widgets.Slider(0, 0.05, value=0.005, label="Glitch"),
)
def disturbed(jitter, glitches):
    trials, single, any_of_three = 60, 0, 0
    for seed in range(trials):
        r = subghz.synthesize("weather", jitter=jitter, glitches=glitches, noise=False, seed=seed)
        good = [m.valid for m in subghz.decode(r, "weather")]
        single += sum(good) / 3
        any_of_three += any(good)
    print(f"«un messaggio arriva|one message gets through» {single / trials:.0%}, «almeno uno dei tre|at least one of three» {any_of_three / trials:.0%}")
    r = subghz.synthesize("weather", jitter=jitter, glitches=glitches, noise=False, seed=1)
    plot.histogram(r.pulses, bins=np.arange(0, 1300, 20), title="«Durata degli impulsi|Duration of the pulses»", xlabel="µs")

# %% [it]
# Finché le due colonne attorno a 400 e 800 µs restano separate, la soglia a 600 le distingue. Quando si
# toccano cominciano gli errori.
#
# ## Codici fissi e codici variabili
#
# Un sensore ripete dati pubblici. Un cancello non può: se il codice fosse sempre uguale basterebbe
# registrarlo. I telecomandi seri includono un **contatore** cifrato, che cambia a ogni pressione: il
# ricevitore scarta i codici già visti. È un'idea che si vede bene anche con un codice giocattolo.
# %% [en]
# As long as the two columns around 400 and 800 µs stay apart, the threshold at 600 tells them. When they touch,
# errors begin.
#
# ## Fixed codes and rolling codes
#
# A sensor repeats public data. A gate cannot: if the code were always the same, recording it would be enough.
# Serious remote controls include an encrypted **counter**, which changes at every press: the receiver discards
# codes already seen. The idea is clear even with a toy code.

# %%
import hashlib

KEY = b"toy key"

def press(counter):
    return hashlib.sha256(KEY + counter.to_bytes(4, "big")).hexdigest()[:8]

expected = 0
heard = []
for n in (0, 1, 2):
    heard.append(press(n))
for code in [*heard, heard[1]]:                 # «l'ultimo è una copia registrata|the last one is a recorded copy»
    match = next((n for n in range(expected, expected + 16) if press(n) == code), None)
    print(code, "«accettato|accepted»" if match is not None else "«rifiutato: già usato|refused: already used»")
    expected = expected if match is None else match + 1

# %% [it]
# ## Limiti, e che cosa fare con il Flipper
#
# Il protocollo è inventato e il ricevitore conosce già le sue regole. Con un dispositivo ignoto si parte dalle
# durate, come nel notebook 18.
#
# Studia **solo dispositivi tuoi**. Un buon soggetto è una stazione meteo da pochi euro: trasmette da sola,
# non apre nulla e i suoi dati si controllano sul display. Ascoltare è sufficiente: per capire un protocollo
# non serve trasmettere.
# %% [en]
# ## Limits, and what to do with the Flipper
#
# The protocol is invented and the receiver already knows its rules. With an unknown device one starts from the
# durations, as in notebook 18.
#
# Study **only devices you own**. A good subject is a cheap weather station: it transmits by itself, opens
# nothing, and its data can be checked on the display. Listening is enough: understanding a protocol takes no
# transmission.
