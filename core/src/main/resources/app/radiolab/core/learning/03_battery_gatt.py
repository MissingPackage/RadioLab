# %% [it]
# # Leggere la batteria attraverso GATT
#
# Quando colleghi delle cuffie, il telefono mostra la loro carica. Nessuno ha scritto un programma per
# ogni marca di cuffie: tutte mettono lo stesso numero nello stesso posto. Quel posto fa parte di
# GATT, il modo in cui un dispositivo Bluetooth LE espone i suoi dati.
#
# La carica è **un solo byte**, da 0 a 100.
# %% [en]
# # Reading the battery through GATT
#
# When you connect earphones, the phone shows their charge. Nobody wrote a program for each brand:
# they all put the same number in the same place. That place is part of GATT, the way a Bluetooth LE
# device exposes its data.
#
# The charge is **a single byte**, from 0 to 100.

# %%
value = bytes([87])             # «ciò che arriva dal dispositivo|what the device sends»
print(value.hex(), "→", value[0], "%")

# %% [it]
# ## La mappa
#
# Un dispositivo collegato è una tabella. Le righe si chiamano **caratteristiche**, e quelle che vanno
# insieme formano un **servizio**. Ciascuna ha un identificatore e dice che cosa permette: leggere,
# scrivere, ricevere notifiche.
#
# | Identificatore | Che cos'è |
# |---|---|
# | `180F` | servizio della batteria |
# | `2A19` | livello di carica, in percento |
# | `180A` | informazioni sul dispositivo |
# | `2A29` | nome del produttore |
#
# Gli identificatori completi hanno 128 bit. Quelli dello standard si abbreviano a 16, perché il
# resto è sempre uguale.
# %% [en]
# ## The map
#
# A connected device is a table. The rows are called **characteristics**, and those that belong
# together form a **service**. Each has an identifier and says what it allows: reading, writing,
# receiving notifications.
#
# | Identifier | What it is |
# |---|---|
# | `180F` | battery service |
# | `2A19` | charge level, in percent |
# | `180A` | information about the device |
# | `2A29` | name of the manufacturer |
#
# Complete identifiers have 128 bits. Those of the standard are shortened to 16, because the rest is
# always the same.

# %%
def complete(short):
    return f"{int(short, 16):08x}-0000-1000-8000-00805f9b34fb"

for short in ("180F", "2A19"):
    print(short, "=", complete(short))

# %% [it]
# ## Con un dispositivo vero
#
# Metti `REAL = True`. L'app ti fa scegliere, e se il dispositivo non è fra i tuoi chiede conferma prima
# di collegarsi: usa solo dispositivi tuoi. Leggere non cambia nulla dall'altra parte.
# %% [en]
# ## With a real device
#
# Set `REAL = True`. The app lets you choose, and asks before connecting if the device is not one of
# yours: use only devices you own. Reading changes nothing on the other side.

# %%
REAL = False

from radiolab import ble, plot, widgets
import numpy as np

level = 87
if REAL:
    with ble.connect(ble.select()) as device:
        for c in device.characteristics:
            print(c)
        level = device.read(service="180F", characteristic="2A19")[0]
        print()
        print("«batteria|battery»", level, "%")
        print("«pacchetto più grande|largest packet»", device.mtu, "«byte|bytes»")
else:
    print("«Valore di esempio|Example value»:", level, "%")

# %% [it]
# ## Che cosa vuol dire 87 %?
#
# Nessuno misura direttamente la carica rimasta. Molti dispositivi misurano la **tensione** e la
# traducono con una curva. Quella di una cella al litio è quasi piatta nel mezzo: lì pochi millivolt
# di errore spostano la percentuale di molto.
#
# Muovi l'errore di misura e guarda quanto si allarga l'intervallo delle cariche compatibili. È una
# curva **indicativa**, non quella della tua batteria.
# %% [en]
# ## What does 87 % mean?
#
# Nobody measures the remaining charge directly. Many devices measure the **voltage** and translate it
# with a curve. For a lithium cell it is almost flat in the middle: there, a few millivolts of error
# shift the percentage by a lot.
#
# Move the measurement error and see how the range of compatible charges widens. This is an
# **indicative** curve, not the one of your battery.

# %%
charge = np.array([0, 5, 10, 20, 30, 40, 50, 60, 70, 80, 90, 100])
volt = np.array([3.30, 3.60, 3.68, 3.74, 3.77, 3.80, 3.84, 3.90, 3.98, 4.06, 4.13, 4.20])

@widgets.interact(
    percent=widgets.Slider(1, 99, value=level, unit="%", label="«Carica|Charge»"),
    error=widgets.Slider(0, 60, value=20, unit="mV", label="«Errore di misura|Measurement error»"),
)
def meaning(percent, error):
    v = np.interp(percent, charge, volt)
    low, high = np.interp([v - error / 1000, v + error / 1000], volt, charge)
    print(f"{v:.3f} V ± {error} mV → «fra|between» {low:.0f} % «e|and» {high:.0f} %")
    with plot.figure(title="«Tensione e carica (indicativa)|Voltage and charge (indicative)»", xlabel="«Carica (%)|Charge (%)»", ylabel="«Tensione (V)|Voltage (V)»") as f:
        f.line(charge, volt)
        f.band([low, high], [3.3, 3.3], [4.2, 4.2], label="«compatibile|compatible»")
        f.scatter([percent], [v], size=5)

# %% [it]
# ## Limiti
#
# * La curva dipende da temperatura, età e corrente: sotto carico la tensione scende e la percentuale sembra più bassa.
# * Dispositivi migliori contano anche la corrente che entra ed esce. GATT non dice quale metodo è stato usato: il numero è **dichiarato** dal dispositivo, non misurato da te.
# * Molti dispositivi leggono la batteria di rado: due letture uguali non provano che non sia cambiata.
#
# Il Flipper mostra anche i numeri dietro la percentuale. Con il tuo: `flipper.connect().battery()`
# restituisce tensione, corrente e temperatura.
# %% [en]
# ## Limits
#
# * The curve depends on temperature, age and current: under load the voltage drops and the percentage looks lower.
# * Better devices also count the current that goes in and out. GATT does not say which method was used: the number is **declared** by the device, not measured by you.
# * Many devices read the battery rarely: two equal readings do not prove that it has not changed.
#
# The Flipper also shows the numbers behind the percentage. With yours, `flipper.connect().battery()`
# returns voltage, current and temperature.
