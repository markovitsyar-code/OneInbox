import math, random
from PIL import Image, ImageDraw, ImageFilter, ImageFont
W, H = 1280, 720
import os
FD = os.path.join(os.path.dirname(os.path.abspath(__file__)), "fonts") + "/"
def font(name, size): return ImageFont.truetype(FD + name.split("/")[-1], size)
def F_HE(size, style=b"Bold"):
    f = ImageFont.truetype(FD + "OpenSans[wdth,wght].ttf", size); f.set_variation_by_name(style); return f
F_ANTON = lambda s: font("anton/Anton-Regular.ttf", s)
F_BOLD = lambda s: font("firasans/FiraSans-Bold.ttf", s)
F_SEMI = lambda s: font("firasans/FiraSans-SemiBold.ttf", s)
F_REG = lambda s: font("firasans/FiraSans-Regular.ttf", s)

CHARS = {
 "Claude":  dict(kind="human", skin=(236,196,160), hair=(92,60,40), hairstyle="short", top=(201,100,66), top2=(170,78,50), glasses=True),
 "ChatGPT": dict(kind="human", skin=(205,155,115), hair=(30,28,30), hairstyle="messy", top=(16,163,127), top2=(10,120,95), hood=True),
 "Gemini":  dict(kind="human", skin=(240,205,180), hair=(40,30,60), hairstyle="long", top=(79,125,243), top2=(150,95,230)),
 "Copilot": dict(kind="human", skin=(225,180,150), hair=(150,70,40), hairstyle="bob", top=(120,60,170), top2=(240,240,245), blazer=True),
 "Actions": dict(kind="robot"),
 "SmartScreen": dict(kind="human", skin=(230,185,150), hair=(70,60,55), hairstyle="cap", top=(40,70,130), top2=(30,50,95), mustache=True),
}

S = 2  # supersample

def char_sprite(name, scale, st):
    """st: mouth 0..1, emo, blink, look -1..1, laugh(bool), led"""
    c = CHARS[name]
    u = scale * S
    w, h = int(340 * u), int(560 * u)
    im = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    ox, oy = w / 2, 150 * u
    def P(x, y): return (ox + x * u, oy + y * u)
    def E(x0, y0, x1, y1, **k): d.ellipse([*P(x0, y0), *P(x1, y1)], **k)
    def R(x0, y0, x1, y1, r, **k): d.rounded_rectangle([*P(x0, y0), *P(x1, y1)], radius=r * u, **k)
    def L(pts, **k): d.line([P(*p) for p in pts], width=max(1, int(k.pop("wid", 3) * u)), joint="curve", **k)
    def POLY(pts, **k): d.polygon([P(*p) for p in pts], **k)
    emo = st.get("emo", "flat"); m = st.get("mouth", 0.0); look = st.get("look", 0.0)
    laugh = st.get("laugh", False)
    if laugh: emo = "laugh"
    out = (40, 30, 30)
    if c["kind"] == "robot":
        # body
        R(-95, 95, 95, 330, 22, fill=(120, 128, 140), outline=(70, 75, 85), width=int(4 * u))
        d.text(P(0, 125), "אקשנס", font=F_HE(int(30 * u), b"Condensed ExtraBold"), fill=(235, 240, 250), anchor="mm", direction="rtl", stroke_width=int(2 * u), stroke_fill=(60, 65, 75))
        R(-150, 110, -98, 250, 20, fill=(105, 112, 125)); R(98, 110, 150, 250, 20, fill=(105, 112, 125))
        # neck
        R(-25, 70, 25, 100, 6, fill=(90, 95, 105))
        # head
        R(-85, -75, 85, 80, 26, fill=(150, 158, 170), outline=(70, 75, 85), width=int(4 * u))
        L([(0, -75), (0, -110)], fill=(70, 75, 85), wid=5)
        E(-12, -128, 12, -104, fill=st.get("led", (80, 220, 110)))
        R(-68, -55, 68, 62, 14, fill=(25, 32, 40))
        # eyes
        lx = look * 8
        if st.get("blink"):
            L([(-42 + lx, -15), (-18 + lx, -15)], fill=(90, 220, 255), wid=5); L([(18 + lx, -15), (42 + lx, -15)], fill=(90, 220, 255), wid=5)
        else:
            R(-44 + lx, -30, -16 + lx, -2, 4, fill=(90, 220, 255)); R(16 + lx, -30, 44 + lx, -2, 4, fill=(90, 220, 255))
        # waveform mouth
        n = 11
        for i in range(n):
            x = -45 + i * 9
            amp = (2 + m * 16 * (0.4 + 0.6 * abs(math.sin(i * 1.7 + st.get("t", 0) * 20)))) if m > 0.05 else 1.5
            L([(x, 30 - amp), (x, 30 + amp)], fill=(90, 220, 255), wid=4)
        return im
    skin = c["skin"]
    # torso
    top, top2 = c["top"], c["top2"]
    POLY([(-70, 85), (70, 85), (125, 160), (135, 400), (-135, 400), (-125, 160)], fill=top)
    if c.get("blazer"):
        POLY([(-30, 85), (30, 85), (0, 200)], fill=top2)
        L([(-30, 85), (0, 200), (30, 85)], fill=(90, 40, 130), wid=4)
    elif c.get("hood"):
        POLY([(-75, 80), (75, 80), (55, 120), (-55, 120)], fill=top2)
        L([(-15, 120), (-18, 190)], fill=(230, 230, 230), wid=3); L([(15, 120), (18, 190)], fill=(230, 230, 230), wid=3)
    elif name == "SmartScreen":
        POLY([(-25, 85), (25, 85), (0, 140)], fill=(235, 235, 240))
        POLY([(-6, 95), (6, 95), (9, 160), (0, 172), (-9, 160)], fill=(30, 30, 40))
        # badge shield
        POLY([(55, 150), (85, 150), (85, 175), (70, 192), (55, 175)], fill=(230, 190, 40))
    elif name == "Gemini":
        # gradient-ish stripe
        POLY([(-125, 230), (130, 190), (135, 240), (-128, 280)], fill=top2)
    else:
        E(-38, 70, 38, 110, fill=top2)
    # arms hint
    L([(-118, 170), (-112, 330)], fill=tuple(max(0, v - 25) for v in top), wid=5)
    L([(118, 170), (112, 330)], fill=tuple(max(0, v - 25) for v in top), wid=5)
    # neck
    R(-24, 50, 24, 95, 10, fill=tuple(int(v * 0.9) for v in skin))
    hs = c["hairstyle"]; hair = c["hair"]
    if hs == "long":
        R(-82, -55, 82, 170, 50, fill=hair)
    if hs == "bob":
        R(-80, -50, 80, 70, 40, fill=hair)
    # ears
    E(-80, -10, -56, 26, fill=skin); E(56, -10, 80, 26, fill=skin)
    # head
    E(-68, -78, 68, 82, fill=skin)
    # hair top
    if hs == "short":
        d.chord([*P(-70, -84), *P(70, 40)], 180, 360, fill=hair)
        POLY([(-70, -22), (-55, -50), (-40, -20)], fill=hair)
    elif hs == "messy":
        d.chord([*P(-70, -86), *P(70, 36)], 180, 360, fill=hair)
        for x in range(-60, 61, 20):
            POLY([(x - 14, -55), (x + 6, -100 + abs(x) * 0.3), (x + 14, -55)], fill=hair)
    elif hs == "long":
        d.chord([*P(-72, -86), *P(72, 30)], 180, 360, fill=hair)
        POLY([(-10, -80), (60, -60), (68, -10), (30, -45)], fill=hair)
    elif hs == "bob":
        d.chord([*P(-74, -88), *P(74, 40)], 180, 360, fill=hair)
        R(-74, -40, -50, 60, 12, fill=hair); R(50, -40, 74, 60, 12, fill=hair)
        POLY([(-60, -40), (60, -40), (60, -25), (-60, -25)], fill=hair)
    elif hs == "cap":
        d.chord([*P(-72, -90), *P(72, 20)], 180, 360, fill=(30, 50, 95))
        R(-80, -38, 80, -26, 6, fill=(20, 35, 70))
        POLY([(-14, -78), (14, -78), (14, -60), (0, -50), (-14, -60)], fill=(230, 190, 40))
    # brows
    by = {"shock": -48, "laugh": -44, "happy": -42, "smirk": -38, "smug": -34, "flat": -38, "tired": -34, "guilty": -40}[emo]
    tilt = {"shock": 0, "laugh": -3, "happy": -2, "smirk": 0, "smug": 5, "flat": 0, "tired": -6, "guilty": -9}[emo]
    bc = tuple(int(v * 0.8) for v in hair) if hs != "cap" else (70, 60, 55)
    lraise = -8 if emo in ("smirk", "smug") else 0
    L([(-46, by + tilt), (-18, by - tilt)], fill=bc, wid=7)
    L([(18, by - tilt + lraise), (46, by + tilt + lraise)], fill=bc, wid=7)
    # eyes
    lx = look * 6
    lid = {"tired": 0.5, "smug": 0.55, "guilty": 0.8, "shock": 1.25}.get(emo, 1.0)
    for ex in (-32, 32):
        if st.get("blink") or (emo == "laugh" and m < 0.15):
            d.arc([*P(ex - 13, -24), *P(ex + 13, 0)], 200, 340, fill=out, width=int(4 * u))
        else:
            rh = 11 * lid
            E(ex - 13, -14 - rh, ex + 13, -14 + rh + 2, fill=(255, 255, 255), outline=out, width=int(2 * u))
            pr = 6 if emo != "shock" else 5
            E(ex - pr + lx, -14 - pr + 1, ex + pr + lx, -14 + pr + 1, fill=(45, 35, 30))
            if lid < 0.9:
                d.chord([*P(ex - 14, -27), *P(ex + 14, -1)], 180, 360, fill=skin)
                L([(ex - 13, -14 - rh + 1), (ex + 13, -14 - rh + 1)], fill=out, wid=2)
    if c.get("glasses"):
        for ex in (-32, 32):
            d.ellipse([*P(ex - 20, -32), *P(ex + 20, 4)], outline=(50, 45, 45), width=int(3 * u))
        L([(-12, -16), (12, -16)], fill=(50, 45, 45), wid=3)
    # nose
    L([(0, -6), (-6, 14), (4, 16)], fill=tuple(int(v * 0.8) for v in skin), wid=3)
    # cheeks when laughing/happy
    if emo in ("laugh", "happy"):
        E(-55, 10, -35, 24, fill=(240, 150, 140)); E(35, 10, 55, 24, fill=(240, 150, 140))
    if c.get("mustache"):
        POLY([(-24, 26), (0, 22), (24, 26), (18, 33), (0, 29), (-18, 33)], fill=(70, 60, 55))
    # mouth
    smile = {"laugh": 10, "happy": 8, "smirk": 4, "smug": 4, "flat": 0, "tired": -3, "guilty": -5, "shock": -1}[emo]
    asym = 6 if emo in ("smirk", "smug") else 0
    my = 40
    mw = 22 if emo != "shock" else 16
    if emo == "laugh" and m < 0.15: m = 0.55
    if emo == "shock" and m < 0.15: m = 0.35
    if m > 0.08:
        oh = 4 + m * 26
        pts_top = [(-mw, my - smile * 0.3 - asym), (0, my + smile * 0.3), (mw, my - smile * 0.3 + asym * 0)]
        pts = [(-mw, my - smile * 0.3 - asym)]
        for i in range(1, 10):
            a = i / 10
            x = -mw + 2 * mw * a
            y = my + smile * 0.3 * math.sin(math.pi * a) - asym * (1 - a)
            pts.append((x, y))
        pts.append((mw, my - smile * 0.3))
        for i in range(9, 0, -1):
            a = i / 10
            x = -mw + 2 * mw * a
            y = my + oh * math.sin(math.pi * a) + smile * 0.3 * math.sin(math.pi * a) - asym * (1 - a)
            pts.append((x, y))
        POLY(pts, fill=(110, 35, 40), outline=out)
        if oh > 12:
            E(-mw * 0.45, my + oh * 0.55, mw * 0.45, my + oh + 2, fill=(215, 95, 100))
        # teeth
        L([(-mw * 0.7, my + 2 - asym * 0.5), (mw * 0.7, my + 2)], fill=(250, 250, 250), wid=3)
    else:
        pts = []
        for i in range(11):
            a = i / 10
            x = -mw + 2 * mw * a
            y = my - smile * 0.9 * math.sin(math.pi * a) * -1 - asym * (1 - a) * 1.2
            pts.append((x, y))
        L(pts, fill=out, wid=4)
    # name on the shirt
    label = {"Claude": "קלוד", "ChatGPT": "צ'אט GPT", "Gemini": "ג'מיני", "Copilot": "קופיילוט", "SmartScreen": "סמארטסקרין"}[name]
    d.text(P(0, 128), label, font=F_HE(int(26 * u), b"Condensed ExtraBold"), fill=(255, 255, 255), anchor="mm", direction="rtl", stroke_width=int(2 * u), stroke_fill=tuple(int(v * 0.55) for v in top))
    return im

def paste_char(frame, name, cx, cy, scale, st, body=None):
    sp = char_sprite(name, scale, st)
    sp = sp.resize((sp.width // S, sp.height // S), Image.LANCZOS)
    if body: sp = sp.crop((0, 0, sp.width, int((150 + body) * scale)))
    x = int(cx - sp.width / 2); y = int(cy - 150 * scale)
    frame.alpha_composite(sp, (x, y))

# ---------- backgrounds ----------
def interior(night=True):
    im = Image.new("RGBA", (W * S, H * S), (0, 0, 0, 255)); d = ImageDraw.Draw(im)
    s = S
    # wall
    d.rectangle([0, 0, W * s, 470 * s], fill=(122, 66, 52))
    for row in range(0, 470, 22):
        off = 0 if (row // 22) % 2 == 0 else 30
        for x in range(-60 + off, W, 60):
            d.rectangle([x * s + 2, row * s + 2, (x + 58) * s, (row + 20) * s], fill=(138 + (x * 7 + row) % 14, 74, 58))
    # windows
    for wx in (330, 750):
        d.rectangle([wx * s, 50 * s, (wx + 230) * s, 250 * s], fill=(40, 30, 25))
        sky = (18, 24, 55) if night else (150, 200, 240)
        d.rectangle([(wx + 10) * s, 60 * s, (wx + 220) * s, 240 * s], fill=sky)
        # skyline
        rnd = random.Random(wx)
        x = wx + 10
        while x < wx + 220:
            bw = rnd.randint(18, 40); bh = rnd.randint(60, 150)
            col = (30, 34, 60) if night else (120, 140, 170)
            d.rectangle([x * s, (240 - bh) * s, min(x + bw, wx + 220) * s, 240 * s], fill=col)
            if night:
                for yy in range(240 - bh + 8, 236, 14):
                    for xx in range(x + 4, min(x + bw, wx + 218) - 4, 9):
                        if rnd.random() < 0.35:
                            d.rectangle([xx * s, yy * s, (xx + 4) * s, (yy + 6) * s], fill=(255, 220, 120))
            x += bw + 2
        d.rectangle([(wx + 113) * s, 60 * s, (wx + 117) * s, 240 * s], fill=(40, 30, 25))
        d.rectangle([(wx + 10) * s, 148 * s, (wx + 220) * s, 152 * s], fill=(40, 30, 25))
    # sign
    d.rounded_rectangle([590 * s, 270 * s, 1000 * s, 330 * s], radius=10 * s, fill=(30, 26, 24))
    d.text((795 * s, 300 * s), "CENTRAL PORK", font=F_ANTON(34 * s), fill=(255, 196, 90), anchor="mm")
    # counter left
    d.rectangle([0, 300 * s, 250 * s, 520 * s], fill=(80, 50, 35))
    d.rectangle([0, 290 * s, 260 * s, 305 * s], fill=(55, 35, 25))
    d.rounded_rectangle([60 * s, 215 * s, 160 * s, 290 * s], radius=8 * s, fill=(170, 170, 180))
    d.rectangle([80 * s, 230 * s, 140 * s, 250 * s], fill=(60, 60, 70))
    # shelves
    for i, col in enumerate([(220, 90, 70), (240, 200, 90), (90, 160, 200), (230, 230, 230), (130, 200, 120)]):
        d.rounded_rectangle([(20 + i * 42) * s, 120 * s, (52 + i * 42) * s, 160 * s], radius=6 * s, fill=col)
    d.rectangle([10 * s, 160 * s, 240 * s, 168 * s], fill=(70, 45, 30))
    # floor
    d.rectangle([0, 470 * s, W * s, H * s], fill=(150, 105, 70))
    for x in range(0, W, 80):
        d.line([x * s, 470 * s, (x - 120) * s, H * s], fill=(135, 92, 60), width=2 * s)
    # pendant lamps
    for lx in (470, 800):
        d.line([lx * s, 0, lx * s, 40 * s], fill=(30, 30, 30), width=3 * s)
        d.chord([(lx - 30) * s, 30 * s, (lx + 30) * s, 80 * s], 180, 360, fill=(40, 90, 80))
        d.ellipse([(lx - 8) * s, 50 * s, (lx + 8) * s, 62 * s], fill=(255, 230, 160))
    # rug
    d.ellipse([300 * s, 560 * s, 1000 * s, 700 * s], fill=(110, 60, 90))
    im = im.resize((W, H), Image.LANCZOS)
    glow = Image.new("RGBA", (W, H), (255, 200, 120, 0)); g = ImageDraw.Draw(glow)
    for lx in (470, 800):
        g.ellipse([lx - 220, 0, lx + 220, 360], fill=(255, 210, 140, 40))
    glow = glow.filter(ImageFilter.GaussianBlur(60))
    im.alpha_composite(glow)
    return im

def couch_back():
    im = Image.new("RGBA", (W * S, H * S), (0, 0, 0, 0)); d = ImageDraw.Draw(im); s = S
    d.rounded_rectangle([350 * s, 330 * s, 900 * s, 560 * s], radius=40 * s, fill=(46, 110, 104))
    # armchairs backs
    d.rounded_rectangle([140 * s, 340 * s, 330 * s, 560 * s], radius=40 * s, fill=(150, 120, 60))
    d.rounded_rectangle([930 * s, 340 * s, 1120 * s, 560 * s], radius=40 * s, fill=(150, 120, 60))
    return im.resize((W, H), Image.LANCZOS)

def couch_front():
    im = Image.new("RGBA", (W * S, H * S), (0, 0, 0, 0)); d = ImageDraw.Draw(im); s = S
    d.rounded_rectangle([330 * s, 500 * s, 920 * s, 610 * s], radius=26 * s, fill=(38, 96, 90))
    d.rounded_rectangle([318 * s, 450 * s, 372 * s, 615 * s], radius=22 * s, fill=(34, 88, 82))
    d.rounded_rectangle([878 * s, 450 * s, 932 * s, 615 * s], radius=22 * s, fill=(34, 88, 82))
    for ax in (130, 920):
        d.rounded_rectangle([ax * s, 505 * s, (ax + 210) * s, 610 * s], radius=26 * s, fill=(135, 105, 50))
        d.rounded_rectangle([(ax - 8) * s, 460 * s, (ax + 38) * s, 615 * s], radius=20 * s, fill=(125, 95, 45))
        d.rounded_rectangle([(ax + 172) * s, 460 * s, (ax + 218) * s, 615 * s], radius=20 * s, fill=(125, 95, 45))
    # coffee table
    d.rounded_rectangle([420 * s, 590 * s, 860 * s, 625 * s], radius=10 * s, fill=(95, 60, 40))
    d.rectangle([440 * s, 625 * s, 455 * s, 700 * s], fill=(80, 50, 32)); d.rectangle([825 * s, 625 * s, 840 * s, 700 * s], fill=(80, 50, 32))
    for mx, col in ((500, (240, 240, 235)), (640, (220, 90, 70)), (770, (90, 160, 200))):
        d.rounded_rectangle([mx * s, 555 * s, (mx + 34) * s, 592 * s], radius=6 * s, fill=col)
        d.arc([(mx + 26) * s, 562 * s, (mx + 46) * s, 582 * s], 270, 90, fill=col, width=4 * s)
    return im.resize((W, H), Image.LANCZOS)

def exterior(night=True):
    im = Image.new("RGBA", (W * S, H * S), (0, 0, 0, 255)); d = ImageDraw.Draw(im); s = S
    sky = (14, 18, 45) if night else (160, 205, 240)
    d.rectangle([0, 0, W * s, H * s], fill=sky)
    rnd = random.Random(3)
    if night:
        for _ in range(80):
            x, y = rnd.randint(0, W), rnd.randint(0, 200)
            d.ellipse([x * s, y * s, (x + 2) * s, (y + 2) * s], fill=(255, 255, 230))
        d.ellipse([1080 * s, 50 * s, 1150 * s, 120 * s], fill=(245, 240, 210))
    else:
        d.ellipse([1060 * s, 40 * s, 1160 * s, 140 * s], fill=(255, 230, 140))
    # side buildings
    for x0, x1, top, col in ((0, 260, 60, (90, 80, 90)), (1020, 1280, 100, (100, 90, 85))):
        d.rectangle([x0 * s, top * s, x1 * s, 620 * s], fill=col)
        for yy in range(top + 30, 560, 70):
            for xx in range(x0 + 30, x1 - 40, 70):
                lit = rnd.random() < (0.3 if night else 0)
                d.rectangle([xx * s, yy * s, (xx + 36) * s, (yy + 44) * s], fill=(255, 215, 120) if lit else (50, 55, 70) if night else (170, 200, 225))
    # main building
    d.rectangle([260 * s, 40 * s, 1020 * s, 620 * s], fill=(150, 70, 55))
    for row in range(40, 620, 18):
        d.line([260 * s, row * s, 1020 * s, row * s], fill=(130, 60, 48), width=s)
    for yy in (80, 200):
        for xx in range(320, 980, 140):
            d.rectangle([xx * s, yy * s, (xx + 80) * s, (yy + 90) * s], fill=(255, 215, 130) if night and (xx + yy) % 3 else (60, 60, 80) if night else (180, 210, 230))
            d.rectangle([(xx - 6) * s, (yy + 90) * s, (xx + 86) * s, (yy + 98) * s], fill=(230, 220, 200))
    # awning
    d.polygon([(300 * s, 330 * s), (980 * s, 330 * s), (1010 * s, 400 * s), (270 * s, 400 * s)], fill=(30, 100, 90))
    for i in range(0, 740, 46):
        d.polygon([((270 + i) * s, 400 * s), ((293 + i) * s, 420 * s), ((316 + i) * s, 400 * s)], fill=(30, 100, 90))
    d.text((640 * s, 366 * s), "CENTRAL PORK", font=F_ANTON(46 * s), fill=(255, 230, 170), anchor="mm")
    # shop window + door
    d.rectangle([310 * s, 425 * s, 820 * s, 600 * s], fill=(255, 200, 120))
    d.rectangle([310 * s, 425 * s, 820 * s, 600 * s], outline=(40, 30, 25), width=8 * s)
    d.rectangle([850 * s, 425 * s, 970 * s, 610 * s], fill=(60, 40, 30))
    d.rectangle([870 * s, 445 * s, 950 * s, 540 * s], fill=(255, 200, 120))
    # silhouettes in window
    for x, c in ((420, (16, 163, 127)), (530, (201, 100, 66)), (640, (79, 125, 243)), (740, (120, 60, 170))):
        d.ellipse([(x - 22) * s, 470 * s, (x + 22) * s, 515 * s], fill=(90, 60, 50))
        d.rounded_rectangle([(x - 36) * s, 515 * s, (x + 36) * s, 600 * s], radius=18 * s, fill=c)
    # sidewalk & street
    d.rectangle([0, 610 * s, W * s, 660 * s], fill=(150, 150, 150))
    d.rectangle([0, 660 * s, W * s, H * s], fill=(55, 55, 60))
    for x in range(0, W, 120):
        d.rectangle([x * s, 688 * s, (x + 60) * s, 694 * s], fill=(230, 210, 120))
    # lamp
    d.rectangle([1180 * s, 380 * s, 1190 * s, 640 * s], fill=(30, 30, 35))
    d.ellipse([1160 * s, 360 * s, 1210 * s, 395 * s], fill=(255, 235, 170) if night else (80, 80, 90))
    im = im.resize((W, H), Image.LANCZOS)
    if night:
        glow = Image.new("RGBA", (W, H), (0, 0, 0, 0)); g = ImageDraw.Draw(glow)
        g.ellipse([250, 380, 900, 700], fill=(255, 190, 110, 70)); g.ellipse([1100, 300, 1270, 470], fill=(255, 230, 160, 80))
        im.alpha_composite(glow.filter(ImageFilter.GaussianBlur(50)))
    return im

def outline_text(d, xy, text, f, fill=(255, 255, 255), stroke=(0, 0, 0), sw=3, anchor="mm"):
    d.text(xy, text, font=f, fill=fill, stroke_width=sw, stroke_fill=stroke, anchor=anchor)

def wrap(text, f, maxw, d):
    words = text.split(); lines = []; cur = ""
    for w_ in words:
        t = (cur + " " + w_).strip()
        if d.textlength(t, font=f) <= maxw: cur = t
        else: lines.append(cur); cur = w_
    if cur: lines.append(cur)
    return lines
