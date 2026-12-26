"""Error rate of three modulations: Monte Carlo simulation and theory."""

from radiolab import dsp, files, plot

bits = 200_000
levels = range(0, 11, 2)

rows = []
for modulation in ("BPSK", "OOK", "FSK"):
    points = [dsp.ber_simulate(modulation, db, bits=bits, seed=db) for db in levels]
    plot.ber(points, title=modulation)
    rows += [(modulation, p) for p in points]
    print(f"{modulation}: at 6 dB {points[3].ber:.2e}, theory {points[3].theory:.2e}")

# An interval that misses the theory is expected once in twenty: it is not necessarily a mistake.
outside = sum(not p.low <= p.theory <= p.high for _, p in rows)
print(f"Intervals that miss the theory: {outside} out of {len(rows)}")

name = files.save_csv(
    files.result("ber.csv"),
    modulation=[m for m, _ in rows], ebn0_db=[p.ebn0_db for _, p in rows],
    errors=[p.errors for _, p in rows], bits=[p.bits for _, p in rows], theory=[p.theory for _, p in rows],
)
print("Saved in", name)
