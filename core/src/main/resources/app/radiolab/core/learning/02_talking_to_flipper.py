# %% [it]
# # Comunicare con il Flipper Zero
#
# Tieni il Flipper acceso accanto al telefono e chiedigli chi è. Risponde in qualche centesimo di
# secondo, senza cavi: fra i due viaggiano piccoli pacchetti di byte.
#
# Le celle con il Flipper sono spente finché non metti `FLIPPER = True`. Serve il Bluetooth attivo sul
# Flipper, e nessun'altra app collegata. La prima volta il Flipper mostra un codice da scrivere sul telefono.
# %% [en]
# # Talking to the Flipper Zero
#
# Keep the Flipper on next to the phone and ask it who it is. It answers in a few hundredths of a
# second, with no cables: small packets of bytes travel between the two.
#
# The cells that use the Flipper are off until you set `FLIPPER = True`. Bluetooth must be on in the
# Flipper, with no other app connected. The first time the Flipper shows a code to type on the phone.

# %%
FLIPPER = False   # «True quando il Flipper è vicino|True when the Flipper is near»

from radiolab import flipper, plot, widgets
import numpy as np

if FLIPPER:
    device = flipper.connect()
    info = device.info()
    print(device.name, "·", info.get("firmware_origin_fork", "?"), info.get("firmware_version", "?"))
    print("«protocollo RPC|RPC protocol»", ".".join(map(str, device.rpc_version())))
else:
    print("«Il Flipper non viene usato|The Flipper is not used»")

# %% [it]
# ## Che cosa è passato nell'aria
#
# Una richiesta è un messaggio *Protocol Buffers*: campi numerati, ciascuno con un'etichetta e un
# valore, tutto preceduto dalla lunghezza. I numeri sono *varint*: ogni byte porta sette bit, e il bit
# più alto dice se ne segue un altro. Così i numeri piccoli occupano un solo byte.
#
# Prova a cambiare il numero e guarda i byte.
# %% [en]
# ## What went through the air
#
# A request is a *Protocol Buffers* message: numbered fields, each with a tag and a value, all
# preceded by the length. Numbers are *varints*: each byte carries seven bits, and the top bit says
# whether another one follows. Small numbers take a single byte.
#
# Change the number and look at the bytes.

# %%
def varint(n):
    out = []
    while True:
        out.append(n & 0x7F | (0x80 if n > 0x7F else 0))
        n >>= 7
        if not n:
            return bytes(out)

@widgets.interact(number=widgets.Number(300, low=0, high=2 ** 32, label="«Numero|Number»"))
def encode(number):
    number = int(number)
    code = varint(number)
    print(number, "→", code.hex(" ").upper(), f"({len(code)} «byte|bytes»)")
    for b in code:
        print(f"  {b:08b}  «continua|goes on» = {b >> 7}  «valore|value» = {b & 0x7F}")

# %% [it]
# Questa è la richiesta più semplice, un *ping* con due byte dentro, scritta a mano. Il Flipper la
# rimanda indietro uguale: serve a sapere se è vivo e quanto ci mette.
# %% [en]
# This is the simplest request, a *ping* with two bytes inside, written by hand. The Flipper sends
# it back unchanged: it tells whether it is alive and how long it takes.

# %%
content = b"\x0a\x02hi"                                      # «campo 1, due byte|field 1, two bytes»
body = b"\x08\x01" + b"\x2a" + varint(len(content)) + content  # «campo 1: numero della richiesta; campo 5: ping|field 1: number of the request; field 5: ping»
message = varint(len(body)) + body
print(message.hex(" ").upper())

if FLIPPER:
    print("«risposta|answer»:", device.ping(b"hi"))

# %% [it]
# ## Quanto dura uno scambio?
#
# Due dispositivi BLE collegati non parlano quando vogliono: si incontrano a istanti fissi, gli
# *eventi di connessione*, distanti $T_c$. Una richiesta pronta in un momento qualunque aspetta il
# prossimo incontro, e la risposta aspetta quello dopo. Se il Flipper impiega $p$ per preparare la
# risposta:
#
# $$t \approx U + T_c \left\lceil \frac{p}{T_c} \right\rceil, \qquad U \sim \text{uniforme}(0, T_c)$$
#
# Sotto c'è una simulazione. Aumenta $T_c$ e l'attesa cresce anche se il Flipper è altrettanto veloce;
# supera con $p$ un multiplo di $T_c$ e tutto salta di un intervallo.
# %% [en]
# ## How long does an exchange take?
#
# Two connected BLE devices do not talk whenever they like: they meet at fixed instants, the
# *connection events*, $T_c$ apart. A request that is ready at any moment waits for the next meeting,
# and the answer waits for the one after. If the Flipper takes $p$ to prepare the answer:
#
# $$t \approx U + T_c \left\lceil \frac{p}{T_c} \right\rceil, \qquad U \sim \text{uniform}(0, T_c)$$
#
# Below is a simulation. Raise $T_c$ and the wait grows although the Flipper is just as fast; push $p$
# past a multiple of $T_c$ and everything jumps by one interval.

# %%
def exchange(interval, preparation, count=2000, seed=0):
    rng = np.random.default_rng(seed)
    return rng.uniform(0, interval, count) + interval * np.ceil(preparation / interval)

@widgets.interact(
    interval=widgets.Slider(7.5, 100, value=30, step=2.5, unit="ms", label="«Intervallo di connessione|Connection interval»"),
    preparation=widgets.Slider(1, 100, value=12, unit="ms", label="«Preparazione|Preparation»"),
)
def simulate(interval, preparation):
    t = exchange(interval, preparation)
    print(f"«mediana|median» {np.median(t):.0f} ms")
    plot.histogram(t, bins=np.arange(0, 305, 5), title="«Durata di uno scambio (simulata)|Time of an exchange (simulated)»", xlabel="ms", xlim=(0, 300))

# %%
if FLIPPER:
    import time
    delays = []
    for _ in range(60):
        start = time.perf_counter()
        device.ping()
        delays.append((time.perf_counter() - start) * 1000)
    print(f"«mediana|median» {np.median(delays):.0f} ms, «peggiore|worst» {max(delays):.0f} ms")
    plot.histogram(delays, bins=20, title="«Durata di uno scambio (misurata)|Time of an exchange (measured)»", xlabel="ms")
    device.disconnect()

# %% [it]
# ## Come leggere la misura, e i limiti del modello
#
# Se i tempi veri si raccolgono attorno a multipli di uno stesso valore, stai vedendo l'intervallo di
# connessione che telefono e Flipper hanno concordato. Le code lunghe hanno altre cause: pacchetti
# persi e ripetuti, Android occupato, lo schermo del Flipper da ridisegnare. Il modello non le contiene.
#
# Per finire, tre cose utili di `device`: `device.battery()`, `device.storage.list("/ext")`,
# `device.screen()`. Scrivere un file o avviare un'app chiede sempre il tuo permesso.
# %% [en]
# ## Reading the measurement, and the limits of the model
#
# If the real times gather around multiples of one value, you are seeing the connection interval that
# the phone and the Flipper agreed on. Long tails have other causes: packets lost and repeated, a busy
# Android, the screen of the Flipper to redraw. The model does not contain them.
#
# Three more useful things of `device`: `device.battery()`, `device.storage.list("/ext")` and
# `device.screen()`. Writing a file or starting an app always asks for your permission.
