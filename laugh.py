import numpy as np
from scipy.signal import lfilter, butter, fftconvolve
SR = 24000
def reson(x, f, bw):
    r = np.exp(-np.pi * bw / SR); th = 2 * np.pi * f / SR
    return lfilter([1 - r], [1, -2 * r * np.cos(th), r * r], x)
def voice(rng, female):
    f0 = rng.uniform(190, 290) if female else rng.uniform(95, 165)
    F1 = rng.uniform(620, 880); F2 = rng.uniform(1050, 1750); F3 = rng.uniform(2300, 2900)
    nsyl = rng.integers(3, 9); rate = rng.uniform(4.2, 6.0)
    dur = nsyl / rate + 0.4; n = int(SR * dur)
    t = np.arange(n) / SR
    env = np.zeros(n); asp = np.zeros(n); pitch = np.full(n, f0)
    for k in range(nsyl):
        st = k / rate + rng.normal(0, 0.012); L = rng.uniform(0.09, 0.15)
        a = (1 - 0.09 * k) * rng.uniform(0.7, 1.0)
        i0 = max(0, int(st * SR)); i1 = min(n, int((st + L) * SR))
        if i1 <= i0: continue
        seg = np.arange(i1 - i0) / (i1 - i0)
        env[i0:i1] += a * np.sin(np.pi * seg) ** 0.7
        ia = max(0, i0 - int(0.035 * SR))
        asp[ia:i0] += a * 0.35 * np.linspace(0, 1, i0 - ia)
        pitch[i0:i1] = f0 * (1.12 - 0.05 * k) * (1 + 0.08 * np.sin(np.pi * seg))
    pitch *= 1 + 0.02 * rng.standard_normal(n).cumsum() / np.sqrt(np.arange(1, n + 1))
    ph = np.cumsum(pitch / SR)
    src = (ph % 1.0) ** 3  # glottal-ish pulse
    src = np.diff(src, prepend=0) * -1
    src = src * env + rng.standard_normal(n) * (asp * 0.6 + env * 0.06)
    y = reson(src, F1, 90) + 0.6 * reson(src, F2, 120) + 0.25 * reson(src, F3, 180)
    return y / (np.abs(y).max() + 1e-9)
def crowd(seconds=2.2, people=45, seed=1, size=1.0):
    rng = np.random.default_rng(seed)
    n = int(SR * (seconds + 1.2)); out = np.zeros(n)
    for p in range(int(people * size)):
        v = voice(rng, rng.random() < 0.5)
        st = int(SR * min(seconds * 0.6, rng.exponential(0.18)))
        g = rng.uniform(0.3, 1.0)
        out[st:st + len(v)] += g * v[:n - st]
    t = np.arange(n) / SR
    out *= np.clip(t / 0.08, 0, 1) * np.exp(-np.clip(t - seconds * 0.45, 0, None) / (seconds * 0.4))
    ir_t = np.arange(int(SR * 0.9)) / SR
    ir = np.random.default_rng(9).standard_normal(len(ir_t)) * np.exp(-ir_t / 0.22); ir[0] = 4
    out = fftconvolve(out, ir)[:n]
    b, a = butter(2, [120, 5500], btype="band", fs=SR); out = lfilter(b, a, out)
    return out / (np.abs(out).max() + 1e-9)
if __name__ == "__main__":
    import soundfile as sf
    x = crowd(); sf.write("laugh_test.wav", x * 0.8, SR); print(len(x) / SR)
