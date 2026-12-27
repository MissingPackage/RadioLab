# %% [it]
# # Dentro un pacchetto BTHome
#
# Con l'app BLE Beacon del Flipper puoi trasmettere temperatura e batteria, e lo scanner di RadioLab
# le mostra senza collegarsi. Tutto quello che serve sta in quindici byte ripetuti nell'aria:
#
# `40 01 62 0C BC 0E 43 18 00 02 0C 08 02 36 06`
#
# Sono byte ricevuti davvero da un Flipper. Leggiamoli.
# %% [en]
# # Inside a BTHome packet
#
# With the BLE Beacon app of the Flipper you can transmit temperature and battery, and the scanner of
# RadioLab shows them without connecting. All it takes is fifteen bytes repeated in the air:
#
# `40 01 62 0C BC 0E 43 18 00 02 0C 08 02 36 06`
#
# These bytes were really received from a Flipper. Let us read them.

# %%
from radiolab import plot, protocols, widgets

DATA = "4001620CBC0E431800020C08023606"
packet = protocols.parse_service_data("FCD2", DATA)
for m in packet.measurements:
    print(f"{m.name:<18} {m.value:g} {m.unit}")

# %% [it]
# ## La grammatica
#
# Il primo byte dice versione e opzioni. Poi si ripete sempre lo stesso schema: **un byte che dice
# che cosa segue**, e il valore. La lunghezza non è scritta: la conosce chi conosce il tipo.
#
# | Tipo | Che cosa | Byte | Unità |
# |---|---|---|---|
# | `01` | batteria | 1 | 1 % |
# | `0C` | tensione | 2 | 0,001 V |
# | `43` | corrente | 2 | 0,001 A |
# | `02` | temperatura | 2, con segno | 0,01 °C |
#
# Il byte meno significativo viene prima. Così `BC 0E` è
#
# $$\text{0x0E} \cdot 256 + \text{0xBC} = 3772 \;\Rightarrow\; 3{,}772 \text{ V}$$
#
# Un lettore completo sta in poche righe. Aggiungi un tipo alla tabella se ne incontri uno nuovo.
# %% [en]
# ## The grammar
#
# The first byte tells version and options. Then the same scheme repeats: **a byte that says what
# follows**, and the value. The length is not written: whoever knows the type knows it.
#
# | Type | What | Bytes | Unit |
# |---|---|---|---|
# | `01` | battery | 1 | 1 % |
# | `0C` | voltage | 2 | 0.001 V |
# | `43` | current | 2 | 0.001 A |
# | `02` | temperature | 2, signed | 0.01 °C |
#
# The least significant byte comes first. So `BC 0E` is
#
# $$\text{0x0E} \cdot 256 + \text{0xBC} = 3772 \;\Rightarrow\; 3.772 \text{ V}$$
#
# A complete reader takes a few lines. Add a type to the table when you meet a new one.

# %%
TYPES = {
    0x01: ("«batteria|battery»", 1, False, 1, "%"),
    0x0C: ("«tensione|voltage»", 2, False, 0.001, "V"),
    0x43: ("«corrente|current»", 2, False, 0.001, "A"),
    0x02: ("«temperatura|temperature»", 2, True, 0.01, "°C"),
}

def read(data):
    raw = bytes.fromhex(data)
    print(f"{raw[0]:02X}  «versione|version» {raw[0] >> 5}, «cifrato|encrypted» {raw[0] & 1}")
    i = 1
    while i < len(raw):
        if raw[i] not in TYPES:
            print(f"{raw[i]:02X}  «tipo sconosciuto: da qui in poi non si può leggere|unknown type: nothing can be read from here on»")
            return
        name, size, signed, unit, symbol = TYPES[raw[i]]
        body = raw[i + 1:i + 1 + size]
        print(f"{raw[i]:02X} {body.hex(' ').upper():<6} {name} {int.from_bytes(body, 'little', signed=signed) * unit:.5g} {symbol}")
        i += 1 + size

read(DATA)

# %% [it]
# La temperatura compare **due volte**, e nessuna delle due va buttata: la prima è della batteria, la
# seconda del circuito di carica. Il pacchetto non lo dice; conta l'ordine, che un buon lettore conserva.
#
# ## Un byte alla volta
#
# Scegli un byte e cambialo. Alcuni spostano un valore di poco, altri di 256 volte tanto; se tocchi un
# byte di tipo, tutto ciò che segue cambia significato. È il prezzo di un formato senza lunghezze.
# %% [en]
# Temperature appears **twice**, and neither may be thrown away: the first is the battery, the second
# the charging circuit. The packet does not say so; the order matters, and a good reader keeps it.
#
# ## One byte at a time
#
# Choose a byte and change it. Some move a value a little, others 256 times as much; touch a type byte
# and everything after it changes meaning. It is the price of a format without lengths.

# %%
@widgets.interact(
    position=widgets.Slider(0, 14, value=11, label="«Posizione|Position»"),
    value=widgets.Slider(0, 255, value=8, label="«Valore|Value»"),
)
def alter(position, value):
    raw = bytearray.fromhex(DATA)
    print(f"«byte|byte» {position}: {raw[position]:02X} → {value:02X}\n")
    raw[position] = value
    read(raw.hex())

# %% [it]
# ## Quanta informazione c'è in un annuncio?
#
# Un annuncio porta al massimo 31 byte, e ogni struttura ne spende due per lunghezza e tipo. Ecco come
# si divide lo spazio in questo caso: i dati utili sono meno di quanto sembri.
# %% [en]
# ## How much information fits in an advertisement?
#
# An advertisement carries at most 31 bytes, and every structure spends two on length and type. This is
# how the space is divided here: the useful data are less than they seem.

# %%
useful = 1 + 2 + 2 + 2 + 2
parts = {
    "«flag|flags»": 3,
    "«testa|header»": 4,          # «lunghezza, tipo, servizio|length, type, service»
    "«tipi|types»": 15 - useful,   # «versione, e un byte per ogni tipo|version, and a byte for each type»
    "«valori|values»": useful,
    "«liberi|free»": 31 - 3 - 4 - 15,
}
plot.bar(list(parts), list(parts.values()), title="«I 31 byte dell'annuncio|The 31 bytes of the advertisement»", ylabel="«byte|bytes»")

# %% [it]
# ## Limiti, e un pacchetto tuo
#
# Il pacchetto non ha firma né conferma: chiunque può trasmetterne uno identico, e nessuno sa se è
# stato ricevuto. BTHome prevede una versione cifrata, riconoscibile dal bit che qui vale 0. I valori
# sono **dichiarati** da chi trasmette: il telefono ha misurato solo la potenza ricevuta.
#
# Con il BLE Beacon del Flipper acceso, `REAL = True` legge i suoi pacchetti dal vivo.
# %% [en]
# ## Limits, and a packet of yours
#
# The packet has no signature and no confirmation: anyone can transmit an identical one, and nobody
# knows whether it was received. BTHome has an encrypted version, recognised by the bit that is 0 here.
# The values are **declared** by the transmitter: the phone measured only the received power.
#
# With the BLE Beacon app of the Flipper running, `REAL = True` reads its packets live.

# %%
REAL = False

if REAL:
    from radiolab import ble
    last = None
    for p in ble.stream(duration=10):
        found = p.parse()
        if found.measurements and p.data != last:
            last = p.data
            print(p.name or p.address, p.rssi, "dBm", ", ".join(f"{m.name} {m.value:g} {m.unit}" for m in found.measurements))
else:
    print("«Metti REAL = True per ascoltare|Set REAL = True to listen»")
