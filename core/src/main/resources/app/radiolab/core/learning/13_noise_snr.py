# %% [it]
# # Rumore e rapporto segnale-rumore
#
# Nello *Frequency Analyzer* del Flipper la barra non va mai a zero, neanche se nessuno trasmette. Quel
# fondo non è un difetto: è il rumore, e c'è in ogni ricevitore. Un telecomando lontano non diventa
# illeggibile perché è debole, ma perché diventa **debole quanto il rumore**.
# %% [en]
# # Noise and signal-to-noise ratio
#
# In the *Frequency Analyzer* of the Flipper the bar never goes to zero, even if nobody transmits. That
# background is not a fault: it is noise, and every receiver has it. A distant remote control does not
# become unreadable because it is weak, but because it becomes **as weak as the noise**.

# %%
import numpy as np
from radiolab import dsp, plot, signals, stats, widgets

@widgets.interact(snr=widgets.Slider(-20, 30, value=5, unit="dB", label="SNR"))
def bury(snr):
    tone = signals.sine(50, duration=0.4, sample_rate=5000)
    noisy = signals.awgn(tone, snr, seed=1)
    a, b = views = plot.tabs("«Tempo|Time»", "«Frequenza|Frequency»", title="«Un tono nel rumore|A tone in noise»")
    with views:
        a.line(noisy.time, noisy.samples, label="«ricevuto|received»")
        a.line(tone.time, tone.samples, label="«segnale|signal»")
        a.xlabel = "s"
        s = dsp.spectrum(noisy)
        b.line(s.frequencies, s.values)
        b.xlabel, b.ylabel, b.ylim = "Hz", "dB", (-70, 10)
    print(f"«il segnale è|the signal is» {10 ** (snr / 10):.3g} «volte la potenza del rumore|times the power of the noise»")

# %% [it]
# A −10 dB nel tempo non si vede più nulla, ma nella scheda «Frequenza» la riga a 50 Hz è ancora lì. Il
# rumore è sparso su tutte le frequenze, il segnale su una sola: guardando una banda stretta si lascia
# fuori quasi tutto il rumore.
#
# ## Quanto rumore c'è
#
# Il calore agita gli elettroni, e la potenza che ne risulta dipende solo da temperatura e banda:
#
# $$N = k_B\, T\, B \;\Rightarrow\; N_{dBm} = -174 + 10\log_{10} B + NF$$
#
# $NF$ è quanto il ricevitore peggiora le cose. Per ricevere bene serve un certo rapporto segnale-rumore
# $SNR_{min}$: sommandolo si ottiene la **sensibilità**.
# %% [en]
# At −10 dB nothing can be seen in time any more, but in the "Frequency" tab the line at 50 Hz is still
# there. Noise is spread over all frequencies, the signal over one: looking at a narrow band leaves nearly
# all the noise out.
#
# ## How much noise there is
#
# Heat shakes electrons, and the resulting power depends only on temperature and bandwidth:
#
# $$N = k_B\, T\, B \;\Rightarrow\; N_{dBm} = -174 + 10\log_{10} B + NF$$
#
# $NF$ is how much the receiver makes things worse. Good reception needs a certain signal-to-noise ratio
# $SNR_{min}$: adding it gives the **sensitivity**.

# %%
@widgets.interact(
    bandwidth=widgets.Dropdown({"«1 MHz (Bluetooth LE)|1 MHz (Bluetooth LE)»": 1e6, "«650 kHz (Flipper AM650)|650 kHz (Flipper AM650)»": 650e3, "«270 kHz (Flipper AM270)|270 kHz (Flipper AM270)»": 270e3, "10 kHz": 1e4}, label="«Banda|Bandwidth»"),
    figure=widgets.Slider(0, 15, value=8, unit="dB", label="NF"),
    needed=widgets.Slider(0, 20, value=12, unit="dB", label="SNR min"),
)
def floor(bandwidth, figure, needed):
    thermal = 10 * np.log10(1.380649e-23 * 290 * bandwidth * 1000)
    print(f"«rumore termico|thermal noise» {thermal:.0f} dBm")
    print(f"«fondo del ricevitore|floor of the receiver» {thermal + figure:.0f} dBm")
    print(f"«sensibilità|sensitivity» {thermal + figure + needed:.0f} dBm")

# %% [it]
# Dimezzare la banda toglie 3 dB di rumore, ma il filtro deve restare largo quanto il segnale e gli errori
# dei quarzi. È il motivo per cui il Flipper offre più di un preset.
#
# ## Decidere: c'è un segnale o no?
#
# Un ricevitore confronta la potenza con una soglia. Bassa, e il rumore da solo fa scattare falsi
# allarmi. Alta, e i segnali deboli sfuggono. Non esiste una soglia giusta: esiste uno scambio, la
# **curva ROC**.
# %% [en]
# Halving the bandwidth removes 3 dB of noise, but the filter must stay as wide as the signal and the
# errors of the crystals. It is why the Flipper offers more than one preset.
#
# ## Deciding: is there a signal or not?
#
# A receiver compares power with a threshold. Too low, and noise alone triggers false alarms. Too high, and
# weak signals escape. There is no right threshold: there is a trade-off, the **ROC curve**.

# %%
@widgets.interact(
    snr=widgets.Slider(-10, 10, value=-2, unit="dB", label="SNR"),
    samples=widgets.Slider(1, 100, value=10, label="«Campioni mediati|Samples averaged»"),
    threshold=widgets.Slider(0.5, 4, value=1.6, label="«Soglia (× rumore)|Threshold (× noise)»"),
)
def detect(snr, samples, threshold):
    rng = np.random.default_rng(6)
    def energy(amplitude):
        z = amplitude + (rng.normal(size=(4000, samples)) + 1j * rng.normal(size=(4000, samples))) / np.sqrt(2)
        return np.mean(np.abs(z) ** 2, axis=1)
    noise, signal = energy(0), energy(10 ** (snr / 20))
    curve = stats.roc(noise, signal)
    print(f"«falsi allarmi|false alarms» {np.mean(noise > threshold):.1%}, «segnali trovati|signals found» {np.mean(signal > threshold):.1%}, «area|area» {curve.auc:.3f}")
    a, b = views = plot.tabs("«Potenze|Powers»", "ROC", title="«Rumore o segnale?|Noise or signal?»")
    with views:
        edges = np.linspace(0, max(4, signal.max()), 121)
        for name, x in (("«solo rumore|noise only»", noise), ("«segnale e rumore|signal and noise»", signal)):
            a.step(edges[:-1], np.histogram(x, edges, density=True)[0], label=name)
        a.vline(threshold, label="«soglia|threshold»")
        a.xlabel = "«Potenza media (× rumore)|Mean power (× noise)»"
        b.line(curve.false_alarm, curve.detection)
        b.scatter([np.mean(noise > threshold)], [np.mean(signal > threshold)], size=5)
        b.xlabel, b.ylabel = "«Falsi allarmi|False alarms»", "«Segnali trovati|Signals found»"

# %% [it]
# Aumenta i campioni mediati: le due campane si restringono e si separano, e la curva sale verso l'angolo
# in alto a sinistra. Il tempo compra sensibilità. Con $N$ campioni le fluttuazioni del rumore calano di
# $\sqrt{N}$.
#
# ## Limiti
#
# Il rumore vero a 433 MHz e a 2,4 GHz è in buona parte fatto dagli **altri**: Wi-Fi, forni, alimentatori.
# Arriva a raffiche e non è gaussiano, quindi la formula del calore è un minimo teorico. E l'RSSI misura
# segnale **più** rumore: vicino al fondo non dice quanto è forte il segnale.
#
# **Con il Flipper**: l'esempio «Python guida il Flipper» e il notebook 20 registrano il fondo radio nella
# tua stanza. Prova con e senza un caricatore acceso accanto.
# %% [en]
# Raise the averaged samples: the two bells narrow and separate, and the curve rises towards the top left
# corner. Time buys sensitivity. With $N$ samples the fluctuations of noise fall by $\sqrt{N}$.
#
# ## Limits
#
# Real noise at 433 MHz and 2.4 GHz is largely made by **others**: Wi-Fi, ovens, power supplies. It comes
# in bursts and is not Gaussian, so the formula of heat is a theoretical minimum. And RSSI measures signal
# **plus** noise: near the floor it does not tell how strong the signal is.
#
# **With the Flipper**: the example "Python guides the Flipper" and notebook 20 record the radio background
# in your room. Try with and without a charger running nearby.
