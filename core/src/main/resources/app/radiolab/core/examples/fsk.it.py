"""Un messaggio in FSK attraversa un canale rumoroso e viene riletto. Tutto è calcolato dal telefono."""

from radiolab import dsp, plot, signals

bits = "01100010"
snr_db = 0

# %% Trasmissione
signal = signals.fsk(bits=bits, sample_rate=100_000, bit_rate=1000, deviation=2000)
noisy = signals.awgn(signal, snr_db=snr_db, seed=1)

plot.waveform(noisy, title=f"Banda base con rumore, SNR {snr_db} dB")
plot.spectrum(noisy, title="Spettro: due frequenze, una per bit")
plot.spectrogram(noisy, nfft=64, title="Spettrogramma: i bit si leggono a occhio")

# %% Ricezione
# La frequenza istantanea è la strada più semplice, ma il rumore la disturba molto.
plot.line(dsp.instantaneous_frequency(dsp.lowpass(noisy, 4000)), title="Frequenza istantanea dopo il filtro", ylabel="Frequenza (Hz)")

# Il filtro adattato confronta l'energia alle due frequenze lungo tutto il bit.
received = dsp.demodulate(noisy)
print("Trasmessi:", bits)
print("Ricevuti: ", "".join(map(str, received.bits)))
print("Errori:   ", received.errors)

# Prova: scendi con snr_db finché compaiono errori. Quanto si guadagna rispetto al singolo campione?
print("Con un solo campione per bit, gli errori sono", dsp.demodulate(noisy, matched=False).errors)
