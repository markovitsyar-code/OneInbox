import numpy as np, soundfile as sf
SR = 24000
rng = np.random.default_rng(7)

def ks(freq, dur, sr=SR, decay=0.996, bright=0.5):
    n = int(sr * dur); N = max(2, int(sr / freq))
    buf = rng.uniform(-1, 1, N)
    out = np.zeros(n)
    for i in range(n):
        out[i] = buf[i % N]
        buf[i % N] = decay * (bright * buf[i % N] + (1 - bright) * buf[(i + 1) % N])
    return out

def note(m):
    return 440 * 2 ** ((m - 69) / 12)

def strum(chord, dur, down=True, vol=0.25):
    out = np.zeros(int(SR * dur))
    ns = chord if down else chord[::-1]
    for j, m in enumerate(ns):
        s = ks(note(m), dur - j * 0.012, decay=0.995)
        o = int(j * 0.012 * SR)
        out[o:o + len(s)] += s * vol
    return out

def bass(m, dur, vol=0.35):
    s = ks(note(m), dur, decay=0.998, bright=0.3)
    return s * vol

G = [55, 59, 62, 67, 71]; D = [50, 57, 62, 66, 69]; Em = [52, 59, 64, 67, 71]; C = [48, 55, 60, 64, 67]
def jingle(seq, beat=60 / 150):
    total = len(seq) * beat * 2 + 1.5
    out = np.zeros(int(SR * total))
    t = 0
    for ch, b in seq:
        for k, dn in enumerate([True, False]):
            s = strum(ch, beat * 2 + 1.0, dn, 0.22 if dn else 0.15)
            o = int((t + k * beat) * SR); out[o:o + len(s)] += s[:len(out) - o]
        bs = bass(b, beat * 2)
        o = int(t * SR); out[o:o + len(bs)] += bs[:len(out) - o]
        t += beat * 2
    fade = np.linspace(1, 0, int(SR * 1.2))
    out[-len(fade):] *= fade
    return out

def theme():
    return jingle([(G, 43), (D, 38), (Em, 40), (C, 36), (G, 43), (D, 38), (C, 36), (G, 43)])

def sting():
    return jingle([(C, 36), (D, 38), (G, 43)])

def chime():
    t = np.arange(int(SR * 1.4)) / SR
    a = np.sin(2 * np.pi * 1318 * t) * np.exp(-t * 4)
    b = np.sin(2 * np.pi * 988 * t) * np.exp(-(t - 0.25).clip(0) * 4) * (t > 0.25)
    return 0.25 * (a + b)

def buzz():
    t = np.arange(int(SR * 1.3)) / SR
    gate = ((t % 0.45) < 0.3).astype(float)
    s = np.sign(np.sin(2 * np.pi * 150 * t)) * 0.5 + np.sin(2 * np.pi * 75 * t)
    return 0.12 * s * gate

def ambience(dur):
    n = int(SR * dur)
    w = rng.normal(0, 1, n)
    # brown-ish noise
    b = np.cumsum(w); b -= np.convolve(b, np.ones(2400) / 2400, mode="same"); b /= np.abs(b).max() + 1e-9
    amb = b * 0.02
    # murmur: band-limited noise with slow modulation
    mod = 0.5 + 0.5 * np.sin(2 * np.pi * 0.23 * np.arange(n) / SR) * np.sin(2 * np.pi * 0.07 * np.arange(n) / SR)
    m = np.convolve(w, np.hanning(60) / 30, mode="same") * 0.012 * mod
    amb += m
    # cup clinks
    for _ in range(int(dur / 6)):
        p = rng.integers(0, n - SR)
        t = np.arange(int(SR * 0.4)) / SR
        f = rng.uniform(2500, 3800)
        amb[p:p + len(t)] += 0.05 * np.sin(2 * np.pi * f * t) * np.exp(-t * 18)
    return amb
