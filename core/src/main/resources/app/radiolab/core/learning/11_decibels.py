# %% [it]
# # Decibel, dBm e potenza
#
# Lo scanner mostra −40 dBm per un beacon sul tavolo e −90 dBm per uno in fondo alla casa. Sembra poco
# più del doppio. In realtà il primo arriva **centomila volte** più potente. Il telefono riceve entrambi
# senza fatica, e nessuna scala normale starebbe su uno schermo.
# %% [en]
# # Decibels, dBm and power
#
# The scanner shows −40 dBm for a beacon on the table and −90 dBm for one at the far end of the house. It
# looks like little more than twice. In fact the first arrives **a hundred thousand times** as powerful.
# The phone receives both easily, and no ordinary scale would fit on a screen.

# %%
import numpy as np
from radiolab import plot, stats, widgets

for dbm in (-40, -90):
    print(dbm, "dBm =", f"{stats.dbm_to_mw(dbm):.1e} mW")
print("«rapporto|ratio»", round(stats.dbm_to_mw(-40) / stats.dbm_to_mw(-90)))

# %% [it]
# ## Una sola idea
#
# I decibel contano **moltiplicazioni**. Dieci decibel sono un fattore dieci, tre decibel circa un
# raddoppio.
#
# $$L_{dB} = 10 \log_{10}\frac{P}{P_0}$$
#
# Quando $P_0$ è un milliwatt si scrive **dBm**, e il numero diventa una potenza vera. I dB da soli sono
# un rapporto, senza unità. Muovi il cursore e osserva come cresce la potenza.
# %% [en]
# ## A single idea
#
# Decibels count **multiplications**. Ten decibels are a factor of ten, three decibels about a doubling.
#
# $$L_{dB} = 10 \log_{10}\frac{P}{P_0}$$
#
# When $P_0$ is one milliwatt it is written **dBm**, and the number becomes a real power. dB alone is a
# ratio, with no unit. Move the slider and see how the power grows.

# %%
def human(mw):
    for size, name in ((1, "mW"), (1e-3, "µW"), (1e-6, "nW"), (1e-9, "pW"), (1e-12, "fW")):
        if mw >= size:
            return f"{mw / size:.3g} {name}"
    return f"{mw / 1e-15:.3g} aW"

@widgets.interact(dbm=widgets.Slider(-120, 30, value=-60, unit="dBm"), change=widgets.Slider(-30, 30, value=3, unit="dB", label="«Variazione|Change»"))
def scale(dbm, change):
    print(f"{dbm:g} dBm = {human(stats.dbm_to_mw(dbm))}")
    print(f"{change:+g} dB = × {10 ** (change / 10):.4g} → {dbm + change:g} dBm = {human(stats.dbm_to_mw(dbm + change))}")
    x = np.linspace(-120, 30, 400)
    logarithmic, linear = views = plot.tabs("«Scala logaritmica|Logarithmic scale»", "«Scala lineare|Linear scale»", title="«Da dBm a milliwatt|From dBm to milliwatts»")
    with views:
        for f in views:
            f.line(x, stats.dbm_to_mw(x))
            f.scatter([dbm, dbm + change], stats.dbm_to_mw(np.array([dbm, dbm + change])), size=5)
            f.xlabel, f.ylabel = "dBm", "mW"
        logarithmic.log = True

# %% [it]
# Nella scala lineare quasi tutto è schiacciato sullo zero: ciò che un ricevitore distingue benissimo lì
# è invisibile.
#
# ## Il vantaggio: si somma invece di moltiplicare
#
# Un segnale attraversa antenne, aria e muri, e ogni tappa lo moltiplica. In decibel basta **sommare**.
# Questo si chiama bilancio di collegamento.
#
# $$P_{rx} = P_{tx} + G_{tx} - L_{percorso} - L_{muri} + G_{rx}$$
#
# Nello spazio libero la perdita è $20\log_{10}(4\pi d f / c)$.
# %% [en]
# On the linear scale nearly everything is squashed to zero: what a receiver tells apart very well is
# invisible there.
#
# ## The advantage: adding instead of multiplying
#
# A signal crosses antennas, air and walls, and each stage multiplies it. In decibels it is enough to
# **add**. This is called a link budget.
#
# $$P_{rx} = P_{tx} + G_{tx} - L_{path} - L_{walls} + G_{rx}$$
#
# In free space the loss is $20\log_{10}(4\pi d f / c)$.

# %%
@widgets.interact(
    power=widgets.Slider(-40, 20, value=0, unit="dBm", label="«Trasmesso|Transmitted»"),
    distance=widgets.Slider(1, 100, value=10, unit="m", label="«Distanza|Distance»"),
    band=widgets.Dropdown({"«2,4 GHz|2.4 GHz»": 2.44e9, "433 MHz": 433.92e6}, label="«Banda|Band»"),
    walls=widgets.Slider(0, 5, value=1, step=1, label="«Muri da 8 dB|Walls of 8 dB»"),
    antennas=widgets.Slider(-20, 6, value=-4, unit="dB", label="«Antenne insieme|Antennas together»"),
)
def budget(power, distance, band, walls, antennas):
    path = 20 * np.log10(4 * np.pi * distance * band / 299_792_458)
    levels = np.cumsum([power, antennas, -path, -8 * walls])
    print(f"«perdita nello spazio libero|free space loss» {path:.0f} dB, «ricevuto|received» {levels[-1]:.0f} dBm, {levels[-1] + 95:.0f} dB «sopra una sensibilità di −95 dBm|above a sensitivity of −95 dBm»")
    with plot.figure(title="«Bilancio di collegamento|Link budget»", ylabel="dBm", ylim=(-140, 25)) as f:
        f.scatter(range(4), levels, size=5)
        f.step(range(4), levels)
        f.hline(-95, label="«sensibilità|sensitivity»")
        f.xlabel = "«trasmettitore, antenne, aria, muri|transmitter, antennas, air, walls»"

# %% [it]
# ## Il tranello delle medie
#
# Due pacchetti arrivano a −40 e a −60 dBm. Qual è la potenza media? Non −50. La media delle **potenze**
# è dominata dal più forte. La media dei dBm è una media geometrica, ed è sempre più bassa o uguale.
# %% [en]
# ## The trap of means
#
# Two packets arrive at −40 and −60 dBm. What is the mean power? Not −50. The mean of the **powers** is
# dominated by the stronger one. The mean of the dBm values is a geometric mean, always lower or equal.

# %%
x = np.array([-40.0, -60.0])
print("«media dei dBm|mean of the dBm»:", x.mean())
print("«media delle potenze|mean of the powers»:", round(stats.mean_power_dbm(x), 2), "dBm")

@widgets.interact(sigma=widgets.Slider(0, 12, value=6, unit="dB", label="«Dispersione|Scatter»"))
def gap(sigma):
    values = np.random.default_rng(0).normal(-60, sigma, 50000)
    difference = stats.mean_power_dbm(values) - values.mean()
    print(f"«differenza|difference» {difference:.1f} dB, «formula|formula» (ln 10 / 20)·σ² = {np.log(10) / 20 * sigma ** 2:.1f} dB")

# %% [it]
# Quale usare? Per l'energia, quella delle potenze. Per confrontare condizioni o stimare l'attenuazione
# con la distanza, quella dei dBm: gli effetti sono fattori, e in dB diventano somme.
#
# ## Limiti
#
# * L'RSSI del telefono è arrotondato a 1 dB e può avere un errore fisso di diversi dB, diverso per ogni modello: **confronti** sullo stesso telefono sono affidabili, valori assoluti no.
# * −40 dBm trasmessi dal Flipper sono un livello nominale del chip, non ciò che esce dall'antenna.
# * Sulle ampiezze il fattore è 20 invece di 10, perché la potenza va con il quadrato.
# %% [en]
# Which one to use? For energy, that of the powers. To compare conditions or estimate the loss with
# distance, that of the dBm: effects are factors, and in dB they become sums.
#
# ## Limits
#
# * The RSSI of the phone is rounded to 1 dB and may carry a fixed error of several dB, different for each model: **comparisons** on the same phone are reliable, absolute values are not.
# * −40 dBm transmitted by the Flipper is a nominal level of the chip, not what leaves the antenna.
# * On amplitudes the factor is 20 instead of 10, because power goes with the square.
