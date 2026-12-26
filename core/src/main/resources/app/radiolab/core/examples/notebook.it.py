# %% [markdown]
# # Uno sguardo a una sinusoide
#
# Un notebook alterna **testo**, *formule* e **codice**. Tocca ▶ accanto a una cella per eseguirla,
# oppure «Esegui tutto» in alto. Le variabili restano in memoria da una cella all'altra.
#
# $$x(t) = A \, \sin(2\pi f t + \varphi)$$

# %%
import numpy as np
from radiolab import plot, widgets

fs = 1000                       # campioni al secondo
t = np.arange(0, 1, 1 / fs)
print(len(t), "campioni")

# %% [markdown]
# ## Muovi i cursori
#
# A ogni movimento la funzione qui sotto riparte con i nuovi valori: in alto il segnale, in basso il
# suo spettro. Il picco sta alla frequenza $f$ e la sua altezza è l'ampiezza $A$; la fase $\varphi$ sposta
# la curva nel tempo ma non cambia lo spettro.

# %%
@widgets.interact(
    frequenza=widgets.Slider(1, 100, value=12, unit="Hz"),
    ampiezza=(0, 2),
    fase=widgets.Slider(-180, 180, value=0, unit="°"),
)
def mostra(frequenza, ampiezza, fase):
    x = ampiezza * np.sin(2 * np.pi * frequenza * t + np.radians(fase))
    plot.line(t[:300], x[:300], title="Segnale", xlabel="Tempo (s)", ylabel="Ampiezza", ylim=(-2.1, 2.1))
    spettro = np.abs(np.fft.rfft(x)) * 2 / len(x)
    f = np.fft.rfftfreq(len(x), 1 / fs)
    plot.line(f[:150], spettro[:150], title="Spettro", xlabel="Frequenza (Hz)", ylabel="Ampiezza", ylim=(0, 2.1))

# %% [markdown]
# ## Una tabella
#
# L'ultima riga di una cella si vede anche senza `print`. Qui il valore efficace, che per una
# sinusoide vale $A/\sqrt{2}$.

# %%
import pandas as pd

ampiezze = np.array([0.5, 1.0, 1.5, 2.0])
misurato = [np.sqrt(np.mean((a * np.sin(2 * np.pi * 5 * t)) ** 2)) for a in ampiezze]
pd.DataFrame({"ampiezza": ampiezze, "efficace": misurato, "teoria": ampiezze / np.sqrt(2)})
