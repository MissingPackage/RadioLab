"""Tasso d'errore di tre modulazioni: simulazione Monte Carlo e teoria."""

from radiolab import dsp, files, plot

bits = 200_000
levels = range(0, 11, 2)

rows = []
for modulation in ("BPSK", "OOK", "FSK"):
    points = [dsp.ber_simulate(modulation, db, bits=bits, seed=db) for db in levels]
    plot.ber(points, title=modulation)
    rows += [(modulation, p) for p in points]
    print(f"{modulation}: a 6 dB {points[3].ber:.2e}, teoria {points[3].theory:.2e}")

# Un intervallo che non contiene la teoria è atteso una volta su venti, non è per forza un errore.
outside = sum(not p.low <= p.theory <= p.high for _, p in rows)
print(f"Intervalli che mancano la teoria: {outside} su {len(rows)}")

name = files.save_csv(
    files.result("ber.csv"),
    modulation=[m for m, _ in rows], ebn0_db=[p.ebn0_db for _, p in rows],
    errors=[p.errors for _, p in rows], bits=[p.bits for _, p in rows], theory=[p.theory for _, p in rows],
)
print("Salvato in", name)
