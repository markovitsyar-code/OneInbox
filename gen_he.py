"""Hebrew voices for the episode: Phonikud (diacritics + phonemes) and Piper Hebrew voices, then Praat for each character's voice."""
import os, sys
import numpy as np, soundfile as sf, parselmouth
from parselmouth.praat import call
from scipy.signal import resample_poly
from phonikud_onnx import Phonikud
from phonikud import phonemize
from piper_onnx import Piper
from lines import SCRIPT
from he_speech import HE_SPEECH

M = os.environ.get("MODELS", "models")
ph = Phonikud(f"{M}/phonikud-1.0.int8.onnx")
P = {n: Piper(f"{M}/{n}.onnx", f"{M}/model.config.json") for n in ["model", "shaul", "michael"]}

# who: (voice model, speed (length scale), Praat "Change gender" (formant ratio, pitch median, pitch range) or None)
V = {
    "Claude":      ("michael", 1.00, None),
    "ChatGPT":     ("shaul",   0.92, (1.04, 135, 1.25)),
    "Gemini":      ("model",   0.98, (1.20, 215, 1.25)),
    "Copilot":     ("michael", 1.00, (1.17, 235, 1.05)),
    "Actions":     ("shaul",   1.12, (0.93, 82, 0.12)),
    "SmartScreen": ("model",   1.10, (0.96, 92, 0.75)),
}
SR = 24000

def synth(text, who):
    model, ls, g = V[who]
    phon = phonemize(ph.add_diacritics(text))
    a, sr = P[model].create(phon, is_phonemes=True, length_scale=1.12 * ls, noise_scale=0.64, noise_w=0.9)
    a = np.asarray(a, dtype=np.float64)
    a = a / (np.abs(a).max() + 1e-9) * 0.9
    if g:
        snd = parselmouth.Sound(a, sampling_frequency=sr)
        snd = call(snd, "Change gender", 75, 500, g[0], g[1], g[2], 1.0)
        a = snd.values[0]
        a = a / (np.abs(a).max() + 1e-9) * 0.9
    if sr != SR:
        from math import gcd
        k = gcd(SR, sr); a = resample_poly(a, SR // k, sr // k)
    return a

for i, l in enumerate(SCRIPT):
    if l[0] in ("card", "door", "buzz", "buzz2"): continue
    who = l[0]
    text = HE_SPEECH[i]
    if who == "ALL":
        parts = [synth(text, w) for w in ["Claude", "ChatGPT", "Gemini", "Copilot"]]
        n = max(len(p) for p in parts) + 2400
        a = np.zeros(n)
        for j, p in enumerate(parts):
            o = j * 500; a[o:o + len(p)] += p[: n - o]
        a = a / (np.abs(a).max() + 1e-9) * 0.9
    else:
        a = synth(text, who)
    sf.write(f"l{i:02d}.wav", a.astype(np.float32), SR)
    print(i, who, round(len(a) / SR, 2), flush=True)
