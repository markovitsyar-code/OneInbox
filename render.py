import numpy as np, soundfile as sf, subprocess, os, sys, random, math
from PIL import Image, ImageDraw, ImageFilter
from draw import *
from lines import SCRIPT
import audio as A
from laugh import crowd
from PIL import ImageFont
FPS = 30; SR = A.SR
random.seed(4)

SEATS = {"Copilot": (235, 1.0), "ChatGPT": (475, 1.0), "Claude": (625, 1.0), "Gemini": (775, 1.0), "Actions": (1025, 0.95)}
SEAT_Y = 380
CAST = ["Copilot", "ChatGPT", "Claude", "Gemini", "Actions"]
REACT = {4, 9, 12, 14, 19, 25, 27, 32, 34, 37, 39, 40}
CHUCKLE = {6, 16, 17, 23, 30, 38}
BIG = {27, 32, 39, 40}

# ---------- build timeline ----------
shots = []  # dict(kind, dur, ...)
audio_events = []  # (t, array)
t = 0.0
th = A.theme()
shots.append(dict(kind="title", dur=5.2)); audio_events.append((0.0, th * 0.9)); t += 5.2
night = True; smart_in = False; scene_first = False
def env_of(a):
    hop = SR // FPS
    n = int(math.ceil(len(a) / hop))
    e = np.array([np.sqrt(np.mean(a[i * hop:(i + 1) * hop] ** 2)) if len(a[i * hop:(i + 1) * hop]) else 0 for i in range(n)])
    p = np.percentile(e, 90) + 1e-6
    e = np.clip(e / p, 0, 1)
    e = np.convolve(e, [0.25, 0.5, 0.25], mode="same")
    return e
for i, l in enumerate(SCRIPT):
    k = l[0]
    if k == "card":
        night = "3:41" in l[1]
        st = A.sting()
        shots.append(dict(kind="ext", dur=3.0, night=night, text=l[1])); audio_events.append((t, st * 0.8)); t += 3.0
        scene_first = True; continue
    if k == "door":
        shots.append(dict(kind="door", dur=2.6, night=night)); audio_events.append((t + 0.2, A.chime())); t += 2.6
        smart_in = True; continue
    if k in ("buzz", "buzz2"):
        note = l[1] if k == "buzz2" else "עכשיו תעשה סרטון. בסגנון סיטקום."
        dd = 2.0 if k == "buzz" else 3.0
        shots.append(dict(kind="buzz", dur=dd, night=night, smart=smart_in, note=note)); audio_events.append((t + 0.1, A.buzz())); t += dd; continue
    who, text, emo, sp = l
    a, sr = sf.read(f"l{i:02d}.wav")
    dur = len(a) / sr + 0.35
    wide = who == "ALL" or scene_first or (who == "SmartScreen" and text.startswith("Windows")) or who == "Actions"
    shots.append(dict(kind="wide" if wide else "close", dur=dur, who=who, text=text, emo=emo, env=env_of(a), night=night, smart=smart_in, idx=i))
    audio_events.append((t + 0.1, a)); t += dur
    scene_first = False
    if i in REACT:
        big = i in BIG
        audio_events.append((t - 0.15, crowd(2.8 if big else 2.0, 55 if big else 40, seed=i) * (0.42 if big else 0.34)))
        d2 = 2.3 if big else 1.8
        shots.append(dict(kind="react", dur=d2, night=night, smart=smart_in, who=who)); t += d2
    elif i in CHUCKLE:
        audio_events.append((t - 0.2, crowd(1.3, 18, seed=i) * 0.2))
        shots[-1]["dur"] += 0.6; t += 0.6
shots.append(dict(kind="end", dur=5.5)); audio_events.append((t, A.theme() * 0.9)); t += 5.5
TOTAL = t
print("total", TOTAL, len(shots))

# ---------- audio mix ----------
mix = np.zeros(int(SR * (TOTAL + 1)))
for st, a in audio_events:
    o = int(st * SR); mix[o:o + len(a)] += a[:len(mix) - o]
amb = A.ambience(TOTAL + 1)
mix[int(5.2 * SR):] += amb[:len(mix) - int(5.2 * SR)]
mix = mix / max(1, np.abs(mix).max() / 0.95)
sf.write("mix.wav", mix[:int(SR * TOTAL)], SR)

# ---------- visuals ----------
BG = {True: interior(True), False: interior(False)}
CB = couch_back(); CF = couch_front()
EXT = {True: exterior(True), False: exterior(False)}
BLUR = {k: v.resize((int(W * 1.5), int(H * 1.5)), Image.LANCZOS).filter(ImageFilter.GaussianBlur(9)) for k, v in BG.items()}
SUB_F = F_SEMI(32)

blink_t = {c: random.uniform(0, 3) for c in CHARS}
def blinking(name, gt):
    ph = (gt + blink_t[name]) % 3.7
    return ph < 0.12

def subtitle(fr, text, who):
    d = ImageDraw.Draw(fr)
    words = text.split(); lines = []; cur = ""
    for w_ in words:
        t2 = (cur + " " + w_).strip()
        if d.textlength(t2, font=SUB_HE, direction="rtl") <= 1050: cur = t2
        else: lines.append(cur); cur = w_
    if cur: lines.append(cur)
    y = H - 42 - 46 * (len(lines) - 1)
    for ln in lines:
        d.text((W // 2, y), ln, font=SUB_HE, fill=(255, 255, 255), stroke_width=4, stroke_fill=(0, 0, 0), anchor="mm", direction="rtl"); y += 46
    return
    d = ImageDraw.Draw(fr)
    text = text.replace("A P K", "APK")
    lines = wrap(text, SUB_F, 1000, d)
    y = H - 40 - 42 * (len(lines) - 1)
    for ln in lines:
        outline_text(d, (W // 2, y), ln, SUB_F, sw=4); y += 42

def wide_frame(sh, lt, gt, speaker=None, mouth=0.0, emo="flat", laugh_all=False, smart_x=None, look_override=None, phone=False, note=""):
    fr = BG[sh["night"]].copy()
    fr.alpha_composite(CB)
    spx = SEATS[speaker][0] if speaker in SEATS else (1165 if speaker == "SmartScreen" else None)
    for c in CAST:
        x, sc = SEATS[c]
        st = dict(blink=blinking(c, gt), t=gt)
        if speaker == c or (speaker == "ALL" and c != "Actions"):
            st.update(mouth=mouth, emo=emo)
        else:
            st.update(emo="flat")
            if laugh_all and c != "Actions": st["laugh"] = True
            if laugh_all and c == "Actions": st["emo"] = "flat"
        if look_override is not None: st["look"] = look_override
        elif spx is not None and speaker != c: st["look"] = max(-1, min(1, (spx - x) / 300))
        bob = 0
        if st.get("laugh"): bob = 4 * math.sin(gt * 30 + x)
        elif st.get("mouth", 0) > 0.1: bob = 2 * math.sin(gt * 9)
        paste_char(fr, c, x, SEAT_Y + bob, 0.72 * sc, st, body=260)
    fr.alpha_composite(CF)
    if smart_x is not None:
        st = dict(blink=blinking("SmartScreen", gt), t=gt, look=-0.6 if speaker != "SmartScreen" else 0)
        if speaker == "SmartScreen": st.update(mouth=mouth, emo="flat")
        paste_char(fr, "SmartScreen", smart_x, 375, 0.9, st)
    if phone:
        d = ImageDraw.Draw(fr)
        jx = 3 * math.sin(gt * 70) if (lt % 0.45) < 0.3 else 0
        d.rounded_rectangle([600 + jx, 560, 680 + jx, 596], radius=6, fill=(20, 20, 25))
        if lt > 0.2:
            nf = F_HE(24, b"Regular"); wdt = max(330, int(d.textlength(note, font=nf, direction="rtl")) + 40)
            d.rounded_rectangle([640 - wdt // 2, 458, 640 + wdt // 2, 544], radius=14, fill=(255, 255, 255), outline=(200, 200, 200))
            d.text((620 + wdt // 2, 470), "יריב  ·  עכשיו", font=F_HE(20), fill=(0, 128, 105), anchor="ra", direction="rtl")
            d.text((620 + wdt // 2, 502), note, font=nf, fill=(30, 30, 30), anchor="ra", direction="rtl")
    return fr

def close_frame(sh, lt, gt, mouth):
    who = sh["who"]
    bg = BLUR[sh["night"]]
    x = SEATS.get(who, (1165, 1))[0]
    ox = int(max(0, min(bg.width - W, x * 1.5 - W / 2))); oy = int(0.32 * H)
    fr = bg.crop((ox, oy, ox + W, oy + H)).copy()
    # soft couch color behind
    d = ImageDraw.Draw(fr)
    if who != "SmartScreen":
        col = (46, 110, 104) if who in ("ChatGPT", "Claude", "Gemini") else (150, 120, 60)
        d.rounded_rectangle([200, 420, 1080, 760], radius=80, fill=col)
    push = 1 + 0.03 * (lt / max(sh["dur"], 0.1))
    bob = 3 * math.sin(gt * 8) if mouth > 0.1 else 0
    look = 0.15 * math.sin(gt * 0.7)
    paste_char(fr, who, W / 2, 250 + bob, 1.75 * push, dict(mouth=mouth, emo=sh["emo"], blink=blinking(who, gt), t=gt, look=look))
    if who == "SmartScreen":
        # fake security dialog prop
        pass
    return fr

def title_frame(lt, end=False):
    fr = Image.new("RGBA", (W, H), (16, 14, 22, 255)); d = ImageDraw.Draw(fr)
    glow = Image.new("RGBA", (W, H), (0, 0, 0, 0)); g = ImageDraw.Draw(glow)
    a = min(1, lt / 0.8)
    flick = 1 if (int(lt * 12) % 17) else 0.6
    big = F_HE(140, b"ExtraBold")
    title = "סוכנים בלבד"
    g.text((W // 2, 300), title, font=big, fill=(255, 80, 160, int(200 * a * flick)), anchor="mm", direction="rtl")
    fr.alpha_composite(glow.filter(ImageFilter.GaussianBlur(18)))
    d.text((W // 2, 300), title, font=big, fill=(255, int(170 + 60 * flick), 220, int(255 * a)), anchor="mm", direction="rtl")
    if not end:
        b = max(0, min(1, (lt - 1.2) / 0.6))
        d.text((W // 2, 430), "פרק 1  ·  משמרת לילה", font=F_HE(44), fill=(120, 230, 210, int(255 * b)), anchor="mm", direction="rtl")
        c2 = max(0, min(1, (lt - 2.4) / 0.6))
        d.text((W // 2, 500), "בכיכובם של  קלוד  ·  צ'אט GPT  ·  ג'מיני  ·  קופיילוט  ·  גיטהאב אקשנס", font=F_HE(28, b"Regular"), fill=(220, 220, 230, int(255 * c2)), anchor="mm", direction="rtl")
        d.text((W // 2, 545), "ולראשונה על המסך: סמארטסקרין של Windows בתפקיד עצמו", font=F_HE(24, b"Regular"), fill=(180, 180, 190, int(255 * c2)), anchor="mm", direction="rtl")
    else:
        b = max(0, min(1, (lt - 0.8) / 0.6))
        d.text((W // 2, 440), "יחזרו אחרי הבילד הבא.", font=F_HE(48), fill=(120, 230, 210, int(255 * b)), anchor="mm", direction="rtl")
        c2 = max(0, min(1, (lt - 2.0) / 0.6))
        dots = "." * (int(lt * 3) % 4)
        d.text((W // 2, 520), f"בילד #44 · רץ{dots}", font=F_HE(30, b"Regular"), fill=(220, 220, 230, int(255 * c2)), anchor="mm", direction="rtl")
        d.text((W // 2, 680), "אף אדם אמיתי לא נצלה מעבר למה שביקש בעצמו.", font=F_HE(20, b"Regular"), fill=(130, 130, 140, int(255 * c2)), anchor="mm", direction="rtl")
    return fr

def ext_frame(sh, lt):
    base = EXT[sh["night"]]
    z = 1 + 0.06 * lt / sh["dur"]
    im = base.resize((int(W * z), int(H * z)), Image.BILINEAR)
    ox = (im.width - W) // 2; oy = (im.height - H) // 2
    fr = im.crop((ox, oy, ox + W, oy + H)).copy()
    d = ImageDraw.Draw(fr)
    a = min(1, lt / 0.4)
    tw = d.textlength(sh["text"], font=F_HE(36), direction="rtl")
    d.rounded_rectangle([W - 80 - tw, 40, W - 40, 104], radius=10, fill=(0, 0, 0, int(160 * a)))
    d.text((W - 60, 72), sh["text"], font=F_HE(36), fill=(255, 255, 255, int(255 * a)), anchor="rm", direction="rtl")
    return fr

def render(fr_iter, path, n):
    tmp = path + ".tmp.mp4"
    p = subprocess.Popen(["ffmpeg", "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
                          "-c:v", "libx264", "-preset", "veryfast", "-crf", "20", "-pix_fmt", "yuv420p", tmp], stdin=subprocess.PIPE)
    for fr in fr_iter:
        p.stdin.write(fr.convert("RGB").tobytes())
    p.stdin.close(); assert p.wait() == 0; os.rename(tmp, path)

def frames_for(sh, t0):
    n = int(round((t0 + sh["dur"]) * FPS)) - int(round(t0 * FPS))
    for f in range(n):
        lt = f / FPS; gt = t0 + lt
        k = sh["kind"]
        if k == "title": fr = title_frame(lt)
        elif k == "end": fr = title_frame(lt, end=True)
        elif k == "ext": fr = ext_frame(sh, lt)
        elif k == "door":
            x = 60 + (1165 - 60) * min(1, lt / 2.0)
            fr = wide_frame(sh, lt, gt, look_override=-1 if lt < 1.0 else 1, smart_x=x)
        elif k == "buzz":
            fr = wide_frame(sh, lt, gt, look_override=0, smart_x=1165 if sh["smart"] else None, phone=True, note=sh["note"])
        elif k == "react":
            fr = wide_frame(sh, lt, gt, laugh_all=True, smart_x=1165 if sh["smart"] else None)
            if sh["who"] == "SmartScreen" or sh.get("smart"): pass
        else:
            fi = int((lt - 0.1) * FPS); env = sh["env"]
            m = float(env[fi]) if 0 <= fi < len(env) else 0.0
            if k == "wide":
                fr = wide_frame(sh, lt, gt, speaker=sh["who"], mouth=m, emo=sh["emo"], smart_x=1165 if sh["smart"] else None)
            else:
                fr = close_frame(sh, lt, gt, m)
            pass
        yield fr

if __name__ == "__main__":
    os.makedirs("shots", exist_ok=True)
    only = sys.argv[1:]  # preview mode: shot index:time
    if only:
        t0 = 0; starts = []
        for sh in shots: starts.append(t0); t0 += sh["dur"]
        for spec in only:
            i, tt = spec.split(":"); i = int(i); tt = float(tt)
            g = frames_for(dict(shots[i], dur=tt + 1 / FPS), starts[i])
            last = None
            for fr in g: last = fr
            last.convert("RGB").save(f"prev_{i}.png")
        sys.exit()
    t0 = 0; files = []
    for i, sh in enumerate(shots):
        path = f"shots/s{i:03d}.mp4"
        render(frames_for(sh, t0), path, 0); files.append(path); t0 += sh["dur"]
    with open("list.txt", "w") as f:
        for p in files: f.write(f"file '{p}'\n")
    subprocess.run(["ffmpeg", "-y", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", "list.txt", "-i", "mix.wav", "-map", "0:v", "-map", "1:a",
                    "-c:v", "copy", "-c:a", "aac", "-b:a", "192k", "-shortest", os.environ.get("OUT", "out.mp4")], check=True)
    print("done")
