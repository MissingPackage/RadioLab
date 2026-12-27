# %% [it]
# # Analisi di registrazioni RAW del Flipper
#
# *Read RAW* salva un file `.sub`. Aprilo: non contiene suoni né onde, ma una fila di numeri come `512 -988
# 497 -1010`. I positivi sono microsecondi con la portante presente, i negativi senza. Bastano quelli per
# capire come parla un dispositivo sconosciuto.
#
# Partiamo da un file **sintetico**, scritto dalla prossima cella nello stesso formato. In fondo si usa il tuo.
# %% [en]
# # Analysis of RAW recordings of the Flipper
#
# *Read RAW* saves a `.sub` file. Open it: it contains neither sounds nor waves, but a row of numbers such as
# `512 -988 497 -1010`. Positive ones are microseconds with the carrier present, negative ones without. They are
# enough to understand how an unknown device speaks.
#
# We start from a **synthetic** file, written by the next cell in the same format. Yours comes at the end.

# %%
import numpy as np
from radiolab import dsp, plot, subghz, widgets

made = subghz.synthesize("soil", {"Temperature": 14.5}, jitter=18, seed=4)
lines = ["Filetype: Flipper SubGhz RAW File", "Version: 1", "Frequency: 433920000", "Preset: FuriHalSubGhzPresetOok650Async", "Protocol: RAW"]
numbers = [str(int(round(d))) for d in made.durations]
lines += ["RAW_Data: " + " ".join(numbers[i:i + 512]) for i in range(0, len(numbers), 512)]
with open("synthetic.sub", "w") as f:
    f.write("\n".join(lines) + "\n")

recording = subghz.load("synthetic.sub")
print(recording)
print(lines[-1][:90], "…")
plot.waveform(recording, title="«Portante presente o assente|Carrier present or absent»")

# %% [it]
# ## Primo passo: dove sono i messaggi?
#
# Senza segnale il ricevitore produce impulsi a caso. Un messaggio invece è regolare, e i messaggi sono separati
# da silenzi lunghi. `bursts` taglia ai silenzi.
#
# ## Secondo passo: quali durate tornano?
#
# È la domanda più utile. Un protocollo usa poche durate, multipli di un'unità $T$. Il rumore le usa tutte.
# %% [en]
# ## First step: where are the messages?
#
# Without a signal the receiver produces random pulses. A message, instead, is regular, and messages are separated
# by long silences. `bursts` cuts at the silences.
#
# ## Second step: which durations come back?
#
# It is the most useful question. A protocol uses few durations, multiples of a unit $T$. Noise uses them all.

# %%
@widgets.interact(
    gap=widgets.Slider(1000, 20000, value=5000, step=500, unit="µs", label="«Silenzio minimo|Shortest silence»"),
    width=widgets.Slider(5, 100, value=20, step=5, unit="µs", label="«Larghezza delle colonne|Width of the columns»"),
)
def durations(gap, width):
    pieces = recording.bursts(gap=gap)
    print(len(pieces), "«pezzi, di|pieces, of»", [len(p) for p in pieces], "«durate|durations»")
    piece = pieces[min(1, len(pieces) - 1)]
    with plot.figure(title="«Durate nel secondo pezzo|Durations in the second piece»", xlabel="µs", xlim=(0, 1500)) as f:
        for name, values in (("«impulsi|pulses»", piece.pulses), ("«pause|gaps»", piece.gaps)):
            counts, edges = np.histogram(values, np.arange(0, 1500 + width, width))
            f.step(edges[:-1], counts, label=name)

piece = recording.bursts()[1]   # «viene dopo un silenzio: davanti non ha rumore|it comes after a silence: no noise before it»
for c in subghz.cluster(np.abs(piece.durations)):
    print(f"{c.center:6.0f} µs ± {c.sd:3.0f}, {c.count} «volte|times»")

# %% [it]
# Ci sono due gruppi, attorno a 250 e 500 µs, **sia** negli impulsi **sia** nelle pause. È la firma della
# codifica Manchester, in cui ogni bit contiene un cambio a metà. In una PWM impulso e pausa si
# compenserebbero: lungo con corto.
#
# ## Terzo passo: il battito
#
# L'autocorrelazione trova un ritmo senza conoscere nulla del protocollo: confronta il segnale con una copia
# spostata. I minimi e i massimi cadono a multipli di mezzo bit.
# %% [en]
# There are two groups, around 250 and 500 µs, **both** in the pulses **and** in the gaps. It is the signature of
# Manchester coding, where every bit contains a change in the middle. In a PWM pulse and gap would compensate:
# long with short.
#
# ## Third step: the beat
#
# Autocorrelation finds a rhythm knowing nothing about the protocol: it compares the signal with a shifted copy.
# Minima and maxima fall at multiples of half a bit.

# %%
STEP = 25   # µs
a = dsp.autocorrelation(piece.sampled(STEP), max_lag=100)
with plot.figure(title="«Il segnale contro se stesso|The signal against itself»", xlabel="«Spostamento (µs)|Shift (µs)»", ylim=(-1, 1.05)) as f:
    f.line(np.arange(len(a)) * STEP, a)
    f.vline(250, label="T")
    f.vline(500, label="2T")

# %% [it]
# ## Quarto passo: leggere i bit
#
# Con $T$ noto, ogni durata diventa un numero intero di mezzi bit. Poi le coppie: alto-basso vale 0,
# basso-alto vale 1. Le coppie uguali sono impossibili, e segnalano un errore o una partenza sfasata.
# %% [en]
# ## Fourth step: reading the bits
#
# With $T$ known, each duration becomes a whole number of half bits. Then the pairs: high-low is 0, low-high is 1.
# Equal pairs are impossible, and reveal an error or a start off by one.

# %%
from radiolab import signals

@widgets.interact(
    unit=widgets.Slider(150, 400, value=250, step=5, unit="µs", label="T"),
    shift=widgets.Checkbox(False, label="«Parti mezzo bit dopo|Start half a bit later»"),
)
def halves(unit, shift):
    chips = [int(d > 0) for d in piece.durations for _ in range(int(round(abs(d) / unit)))]
    chips = [0] + chips if shift else chips
    bits, violations = signals.manchester_decode(chips[:len(chips) // 2 * 2])
    print("".join(map(str, bits)))
    print(f"{len(bits)} bit, {violations} «coppie impossibili|impossible pairs»")

# %% [it]
# Le coppie impossibili sono tante: si è partiti a metà di un bit. Accendi «Parti mezzo bit dopo» e quasi
# spariscono; con un $T$ sbagliato tornano. Il protocollo si controlla da solo. La fila di 1 iniziale è il preambolo, poi viene una parola fissa di
# sincronismo, poi i dati. Il lettore dell'app, che conosce le regole, conferma:
# %% [en]
# The impossible pairs are many: the start was in the middle of a bit. Turn on "Start half a bit later" and they
# nearly vanish; with a wrong $T$ they come back. The protocol checks itself. The initial row of 1 is the preamble, then comes a fixed sync word, then the
# data. The reader of the app, which knows the rules, confirms:

# %%
for m in subghz.decode(recording, "soil"):
    print("«valido|valid»" if m.valid else "«CRC sbagliato|wrong CRC»", {k: round(v, 1) for k, v in m.values.items()})

# %% [it]
# ## Con una registrazione tua
#
# Copia il file dalla microSD (`subghz`) con la sezione Flipper dell'app, importalo in questo progetto e scrivi il
# nome qui sotto. Poi rileggi i passi usando le sue durate.
# %% [en]
# ## With a recording of yours
#
# Copy the file from the microSD (`subghz`) with the Flipper section of the app, import it into this project and
# write its name below. Then repeat the steps with its durations.

# %%
FILE = ""   # «per esempio "stazione.sub"|for example "station.sub"»

if FILE:
    mine = subghz.load(FILE)
    print(mine, *mine.warnings)
    longest = max(mine.bursts(), key=len)
    for c in subghz.cluster(np.abs(longest.durations)):
        print(f"{c.center:6.0f} µs ± {c.sd:3.0f}, {c.count} «volte|times»")
    plot.waveform(longest, title=FILE)
    plot.histogram(np.abs(longest.durations), bins=80, title="«Durate|Durations»", xlabel="µs")

# %% [it]
# ## Limiti
#
# * Il file non dice nulla su potenza, frequenza esatta o modulazione usata: il chip ha già deciso «acceso» o «spento» con il suo filtro e la sua soglia.
# * Un preset sbagliato produce comunque un file, pieno di numeri senza senso. Se non emergono poche durate ricorrenti, prova l'altro.
# * Le durate hanno un errore di qualche microsecondo, e gli impulsi si allungano o accorciano con la forza del segnale.
# * Capire le durate non è capire i dati: un messaggio cifrato resta illeggibile anche quando ogni bit è giusto.
# %% [en]
# ## Limits
#
# * The file says nothing about power, exact frequency or modulation: the chip has already decided "on" or "off" with its filter and its threshold.
# * A wrong preset still produces a file, full of meaningless numbers. If no few recurring durations emerge, try the other one.
# * Durations have an error of some microseconds, and pulses get longer or shorter with the strength of the signal.
# * Understanding durations is not understanding data: an encrypted message stays unreadable even when every bit is right.
