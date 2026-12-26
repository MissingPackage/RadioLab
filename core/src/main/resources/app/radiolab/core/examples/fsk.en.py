"""An FSK message crosses a noisy channel and is read back. Everything is computed by the phone."""

from radiolab import dsp, plot, signals

bits = "01100010"
snr_db = 0

# %% Transmission
signal = signals.fsk(bits=bits, sample_rate=100_000, bit_rate=1000, deviation=2000)
noisy = signals.awgn(signal, snr_db=snr_db, seed=1)

plot.waveform(noisy, title=f"Baseband with noise, SNR {snr_db} dB")
plot.spectrum(noisy, title="Spectrum: two frequencies, one per bit value")
plot.spectrogram(noisy, nfft=64, title="Spectrogram: the bits can be read by eye")

# %% Reception
# Instantaneous frequency is the simplest way, but noise disturbs it a lot.
plot.line(dsp.instantaneous_frequency(dsp.lowpass(noisy, 4000)), title="Instantaneous frequency after the filter", ylabel="Frequency (Hz)")

# The matched filter compares the energy at the two frequencies over the whole bit.
received = dsp.demodulate(noisy)
print("Sent:    ", bits)
print("Received:", "".join(map(str, received.bits)))
print("Errors:  ", received.errors)

# Try: lower snr_db until errors appear. How much is gained over a single sample?
print("With a single sample per bit, the errors are", dsp.demodulate(noisy, matched=False).errors)
