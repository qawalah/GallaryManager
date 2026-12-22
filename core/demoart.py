"""The pictures in the sample library: drawn, and each one of something.

The sample used to be coloured gradients with a file name across the bottom.
Every feature read them correctly and nobody could tell one from another - so
"did the filter leave the right photos?" was a question the sample could not
answer, and that is the question somebody learning the app is asking.

So each picture is of a thing with a name: a lighthouse, a camel, a bicycle. The
name is written under it with the frame number, because two lighthouses are
still two different photos.

Drawn rather than bundled. Real photographs would be somebody's, with a licence
to carry and megabytes to ship; these are a few lines each, the same on every
machine, and nobody's face is in them.

Everything random comes from a generator seeded with the picture's own name, so
building twice gives the same bytes. The duplicate check relies on that.
"""

from __future__ import annotations

import math
import random

W, H = 960, 640
GROUND = 430            # where the horizon sits in most of them
STRIP = 44              # the caption band along the bottom

# (top of the sky, bottom of the sky, how much light is on everything else)
LIGHT = {
    "day": ((74, 144, 217), (196, 226, 245), 1.0),
    "morning": ((122, 170, 214), (252, 222, 186), 0.95),
    "dusk": ((62, 52, 112), (246, 142, 88), 0.72),
    "night": ((8, 12, 34), (32, 42, 82), 0.42),
    "grey": ((138, 150, 162), (208, 214, 220), 0.82),
}


class Sketch:
    """One picture being drawn: the canvas, the light on it, and its dice."""

    def __init__(self, seed: str, light: str):
        from PIL import Image, ImageDraw
        self.dice = random.Random(seed)
        self.light = light if light in LIGHT else "day"
        top, low, self.lit = LIGHT[self.light]
        # One pixel wide and stretched: a gradient drawn a pixel at a time in
        # Python is most of the cost of a picture.
        ramp = Image.new("RGB", (1, 64))
        for y in range(64):
            t = y / 63
            ramp.putpixel((0, y), tuple(int(a + (b - a) * t)
                                        for a, b in zip(top, low)))
        self.im = ramp.resize((W, H), Image.BILINEAR)
        self.d = ImageDraw.Draw(self.im)
        self.dx = self.dice.randint(-110, 110)      # where it stands this time
        self.k = self.dice.uniform(0.82, 1.14)      # and how near it is
        if self.light == "night":
            for _ in range(90):
                x, y = self.dice.randrange(W), self.dice.randrange(GROUND)
                self.d.point((x, y), fill=(230, 230, 210))
        self.sun = (self.dice.randint(80, W - 80), self.dice.randint(60, 170))

    def c(self, *rgb):
        """A colour under this light."""
        return tuple(min(255, int(v * self.lit)) for v in rgb)

    def at(self, x, y, foot=GROUND):
        """A point on the subject, which stands at `foot` and scales from there."""
        return (W / 2 + self.dx + x * self.k, foot + y * self.k)

    def poly(self, points, fill, foot=GROUND):
        self.d.polygon([self.at(x, y, foot) for x, y in points], fill=fill)

    def box(self, x0, y0, x1, y1, fill, foot=GROUND):
        self.d.rectangle([self.at(x0, y0, foot), self.at(x1, y1, foot)], fill=fill)

    def oval(self, x0, y0, x1, y1, fill=None, foot=GROUND, line=None, wide=1):
        self.d.ellipse([self.at(x0, y0, foot), self.at(x1, y1, foot)],
                       fill=fill, outline=line, width=max(1, int(wide * self.k)))

    def line(self, points, fill, wide=4, foot=GROUND):
        self.d.line([self.at(x, y, foot) for x, y in points], fill=fill,
                    width=max(1, int(wide * self.k)), joint="curve")

    def arc(self, x0, y0, x1, y1, a, b, fill, wide=4, foot=GROUND):
        self.d.arc([self.at(x0, y0, foot), self.at(x1, y1, foot)], a, b,
                   fill=fill, width=max(1, int(wide * self.k)))

    def land(self, rgb, y=GROUND):
        self.d.rectangle((0, y, W, H), fill=self.c(*rgb))

    def disc(self):
        """The sun, or the moon at night."""
        x, y = self.sun
        if self.light == "grey":
            return
        fill = {"night": (236, 236, 214), "dusk": (255, 190, 110)}.get(
            self.light, (255, 244, 190))
        self.d.ellipse((x - 34, y - 34, x + 34, y + 34), fill=fill)

    def sea(self, y=GROUND):
        self.land((36, 104, 150), y)
        for _ in range(46):
            x, at = self.dice.randrange(W), self.dice.randrange(y + 8, H)
            n = self.dice.randint(18, 70)
            self.d.line((x, at, x + n, at), fill=self.c(120, 178, 206), width=2)

    def hills(self, rgb, y=GROUND, tall=90):
        for i in range(5):
            x = -120 + i * 260 + self.dice.randint(-50, 50)
            h = self.dice.randint(tall // 2, tall)
            self.d.ellipse((x - 220, y - h, x + 220, y + h), fill=self.c(*rgb))

    def windows(self, x0, y0, x1, y1, dark):
        glow = (255, 214, 120) if self.light in ("night", "dusk") else dark
        for x in range(int(x0) + 8, int(x1) - 8, 18):
            for y in range(int(y0) + 10, int(y1) - 10, 22):
                if self.dice.random() < 0.72:
                    self.box(x, y, x + 8, y + 11, glow)


# ------------------------------------------------------------------ the things

def lighthouse(s):
    s.disc(); s.sea()
    s.oval(-190, -30, 190, 80, s.c(92, 84, 76))
    s.poly([(-42, 0), (42, 0), (28, -250), (-28, -250)], s.c(245, 242, 236))
    for i in (0, 2):
        y = -40 - i * 50
        s.poly([(-39 + i * 2, y), (39 - i * 2, y), (35 - i * 2, y - 50),
                (-35 + i * 2, y - 50)], s.c(206, 44, 40))
    s.box(-36, -262, 36, -250, s.c(50, 50, 56))
    s.box(-20, -300, 20, -262, (255, 232, 140))
    s.poly([(-28, -300), (28, -300), (0, -330)], s.c(206, 44, 40))


def camel(s):
    s.disc(); s.land((214, 170, 104)); s.hills((226, 184, 120), tall=70)
    tan = s.c(150, 96, 44)
    s.land((206, 160, 94), GROUND + 20)
    for x in (-96, -70, 62, 88):
        s.box(x, -90, x + 14, 40, tan)
    s.oval(-120, -170, 120, -70, tan)
    s.oval(-52, -222, 36, -110, tan)
    s.line([(104, -120), (158, -136), (178, -230)], tan, 24)
    s.oval(158, -262, 236, -218, tan)
    s.line([(-116, -130), (-140, -70)], tan, 7)


def dhow(s):
    s.disc(); s.sea()
    wood = s.c(112, 68, 36)
    s.poly([(-170, -40), (190, -66), (140, 26), (-120, 26)], wood)
    s.line([(0, -40), (0, -300)], wood, 9)
    s.poly([(-104, -84), (120, -300), (96, -62)], s.c(246, 238, 218))
    s.line([(-104, -84), (120, -300)], wood, 6)


def skyline(s):
    s.disc()
    foot = GROUND
    s.sea(foot)
    x = -430
    tones = [(70, 92, 120), (92, 112, 134), (56, 74, 104), (112, 126, 142)]
    while x < 420:
        w, h = s.dice.randint(48, 84), s.dice.randint(110, 330)
        s.box(x, -h, x + w, 0, s.c(*s.dice.choice(tones)))
        s.windows(x, -h, x + w, 0, s.c(176, 200, 218))
        if s.dice.random() < 0.4:
            s.poly([(x, -h), (x + w, -h), (x + w / 2, -h - 60)], s.c(82, 100, 126))
        x += w + s.dice.randint(2, 14)


def mosque(s):
    s.disc(); s.land((200, 178, 140))
    stone, trim = s.c(240, 230, 208), s.c(190, 156, 86)
    s.box(-170, -130, 170, 0, stone)
    s.oval(-96, -230, 96, -60, s.c(62, 142, 132))
    s.box(-110, -132, 110, -112, trim)
    s.line([(0, -230), (0, -262)], trim, 5)
    s.arc(-13, -286, 13, -260, 50, 310, trim, 5)
    for x in (-232, 206):
        s.box(x, -280, x + 28, 0, stone)
        s.box(x - 8, -216, x + 36, -204, trim)
        s.poly([(x - 2, -280), (x + 30, -280), (x + 14, -326)], s.c(62, 142, 132))
    for x in (-130, -30, 70):
        s.oval(x, -88, x + 60, -30, s.c(94, 74, 58))
        s.box(x, -58, x + 60, 0, s.c(94, 74, 58))


def arches(s):
    s.d.rectangle((0, 0, W, H), fill=s.c(206, 140, 92))
    s.land((176, 150, 124), 520)
    x = -s.dice.randint(0, 120)
    while x < W:
        s.d.ellipse((x + 24, 110, x + 216, 330), fill=s.c(70, 128, 176))
        s.d.rectangle((x + 40, 220, x + 200, 520), fill=s.c(70, 128, 176))
        s.d.arc((x + 14, 100, x + 226, 340), 180, 360, fill=s.c(246, 222, 178), width=16)
        s.d.rectangle((x + 12, 220, x + 40, 520), fill=s.c(246, 222, 178))
        s.d.rectangle((x + 200, 220, x + 228, 520), fill=s.c(246, 222, 178))
        x += 240


def castle(s):
    s.disc(); s.hills((94, 142, 78)); s.land((86, 132, 70))
    stone = s.c(150, 146, 140)
    s.box(-170, -150, 170, 0, stone)
    for x in range(-170, 170, 40):
        s.box(x, -170, x + 22, -150, stone)
    for x in (-214, 146):
        s.box(x, -230, x + 68, 0, s.c(132, 128, 124))
        s.poly([(x - 10, -230), (x + 78, -230), (x + 34, -312)], s.c(146, 48, 52))
    s.oval(-34, -96, 34, -30, s.c(52, 40, 34))
    s.box(-34, -62, 34, 0, s.c(52, 40, 34))


def beach(s):
    s.disc(); s.sea(330); s.land((238, 214, 160), 470)
    s.line([(-40, 90), (-10, -60), (40, -190)], s.c(116, 78, 46), 18)
    for a in range(0, 360, 45):
        t = math.radians(a)
        s.line([(40, -190), (40 + 70 * math.cos(t), -216 + 40 * math.sin(t)),
                (40 + 128 * math.cos(t), -176 + 62 * math.sin(t))],
               s.c(48, 132, 62), 15)
    s.poly([(150, 30), (330, 30), (240, -60)], s.c(226, 60, 66))
    s.line([(240, -60), (240, 100)], s.c(240, 240, 240), 5)


def mountain(s):
    s.disc()
    for x, h in ((-250, 220), (240, 250), (0, 330)):
        s.poly([(x - 230, 0), (x + 230, 0), (x, -h)], s.c(96, 104, 124))
        s.poly([(x - 62, -h * 0.73), (x - 18, -h * 0.68), (x + 16, -h * 0.76),
                (x + 60, -h * 0.74), (x, -h)], s.c(248, 250, 252))
    s.land((52, 112, 136))


def balloon(s):
    s.disc(); s.hills((122, 158, 84)); s.land((110, 146, 74))
    hue = s.dice.choice([((226, 58, 54), (250, 204, 64)),
                         ((44, 92, 190), (244, 244, 244)),
                         ((130, 60, 160), (250, 150, 60)),
                         ((30, 150, 130), (250, 226, 110))])
    up = -60
    s.oval(-120, -330 + up, 120, -90 + up, s.c(*hue[0]))
    s.oval(-74, -330 + up, 74, -90 + up, s.c(*hue[1]))
    s.oval(-30, -330 + up, 30, -90 + up, s.c(*hue[0]))
    s.line([(-58, -106 + up), (-22, -30 + up)], s.c(60, 50, 40), 3)
    s.line([(58, -106 + up), (22, -30 + up)], s.c(60, 50, 40), 3)
    s.box(-26, -30 + up, 26, 8 + up, s.c(130, 84, 44))


def sunflowers(s):
    s.disc(); s.land((74, 128, 54), 380)
    for _ in range(17):
        x, y = s.dice.randrange(20, W - 20), s.dice.randrange(330, 560)
        r = 14 + (y - 330) // 6
        s.d.line((x, y, x, H), fill=s.c(52, 104, 40), width=6)
        for a in range(0, 360, 30):
            t = math.radians(a)
            px, py = x + r * math.cos(t), y + r * math.sin(t)
            q = r * 0.42
            s.d.ellipse((px - q, py - q, px + q, py + q), fill=s.c(250, 196, 32))
        s.d.ellipse((x - r * .62, y - r * .62, x + r * .62, y + r * .62),
                    fill=s.c(86, 52, 28))


def forest(s):
    s.disc(); s.land((60, 96, 52), 400)
    for _ in range(26):
        x, y = s.dice.randrange(W), s.dice.randrange(400, 580)
        h = 120 + (y - 400)
        g = s.dice.randint(70, 118)
        s.d.rectangle((x - 6, y - 10, x + 6, y + 14), fill=s.c(84, 58, 38))
        for i in range(3):
            w = 58 - i * 14
            top = y - h * (0.5 + i * 0.25)
            s.d.polygon([(x - w, y - i * h * .24), (x + w, y - i * h * .24), (x, top)],
                        fill=s.c(28, g, 52))


def snowcabin(s):
    s.hills((226, 234, 242), tall=130); s.land((240, 244, 250))
    s.box(-110, -100, 110, 0, s.c(126, 78, 46))
    s.poly([(-144, -96), (144, -96), (0, -196)], s.c(250, 252, 255))
    s.box(-22, -66, 22, 0, s.c(74, 44, 28))
    for x in (-84, 46):
        s.box(x, -72, x + 38, -36, (255, 220, 120))
    s.box(58, -196, 82, -130, s.c(110, 60, 50))
    for _ in range(150):
        x, y = s.dice.randrange(W), s.dice.randrange(H)
        s.d.ellipse((x, y, x + 5, y + 5), fill=(250, 252, 255))


def bridge(s):
    s.disc(); s.sea()
    red = s.c(196, 66, 44)
    s.d.rectangle((0, GROUND - 74, W, GROUND - 58), fill=red)
    for x in (270 + s.dx // 2, 690 + s.dx // 2):
        s.d.rectangle((x - 13, 130, x + 13, GROUND + 26), fill=red)
    a, b = 270 + s.dx // 2, 690 + s.dx // 2
    for x0, x1 in ((a - 420, a), (a, b), (b, b + 420)):
        pts = []
        for i in range(21):
            t = i / 20
            y = 140 + (1 - (2 * t - 1) ** 2) * 205
            pts.append((x0 + (x1 - x0) * t, y))
            if i % 2:
                s.d.line((pts[-1][0], y, pts[-1][0], GROUND - 70), fill=red, width=2)
        s.d.line(pts, fill=red, width=6)


def ferriswheel(s):
    s.disc(); s.land((90, 96, 104))
    steel = s.c(226, 230, 236)
    s.line([(0, -190), (-90, 0)], steel, 11)
    s.line([(0, -190), (90, 0)], steel, 11)
    s.oval(-150, -340, 150, -40, line=steel, wide=8)
    turn = s.dice.randint(0, 35)
    paint = [(226, 58, 54), (250, 190, 50), (52, 140, 210), (70, 170, 90)]
    for i, a in enumerate(range(0, 360, 36)):
        t = math.radians(a + turn)
        x, y = 150 * math.cos(t), -190 + 150 * math.sin(t)
        s.line([(0, -190), (x, y)], steel, 3)
        s.oval(x - 19, y - 16, x + 19, y + 22, s.c(*paint[i % 4]))


def train(s):
    s.disc(); s.hills((110, 150, 90)); s.land((128, 122, 104))
    s.d.rectangle((0, GROUND + 22, W, GROUND + 30), fill=s.c(70, 66, 62))
    body = s.c(*s.dice.choice([(200, 40, 44), (34, 92, 160), (32, 122, 82)]))
    for x in (-330, -110):
        s.box(x, -110, x + 206, 0, body)
        for w in range(4):
            s.box(x + 16 + w * 46, -88, x + 48 + w * 46, -48, s.c(206, 230, 244))
    s.poly([(110, 0), (110, -110), (220, -110), (310, 0)], body)
    s.poly([(196, -92), (222, -92), (262, -46), (196, -46)], s.c(206, 230, 244))
    for x in range(-316, 280, 74):
        s.oval(x, -14, x + 36, 22, s.c(40, 40, 44))


def bicycle(s):
    s.d.rectangle((0, 0, W, H), fill=s.c(222, 196, 160))
    s.land((150, 134, 118), GROUND + 34)
    paint = s.c(*s.dice.choice([(214, 48, 52), (30, 110, 170), (34, 140, 96),
                                (232, 150, 30)]))
    for x in (-140, 140):
        s.oval(x - 88, -146, x + 88, 30, line=s.c(38, 38, 42), wide=9)
        for a in range(0, 180, 30):
            t = math.radians(a)
            s.line([(x - 84 * math.cos(t), -58 - 84 * math.sin(t)),
                    (x + 84 * math.cos(t), -58 + 84 * math.sin(t))],
                   s.c(150, 150, 154), 1)
    s.line([(-140, -58), (-60, -190), (100, -190), (0, -58), (-140, -58)], paint, 11)
    s.line([(-60, -190), (0, -58)], paint, 11)
    s.line([(140, -58), (92, -226), (124, -244)], paint, 11)
    s.line([(-92, -212), (-34, -212)], s.c(40, 34, 32), 15)


def coffee(s):
    s.d.rectangle((0, 0, W, H), fill=s.c(142, 92, 56))
    for y in range(0, H, 80):
        s.d.line((0, y, W, y + 14), fill=s.c(118, 74, 44), width=5)
    s.oval(-210, -270, 210, 130, s.c(244, 242, 238))
    s.oval(-150, -212, 150, 72, s.c(226, 222, 216))
    s.oval(120, -130, 216, -20, line=s.c(226, 222, 216), wide=20)
    s.oval(-128, -192, 128, 52, s.c(92, 54, 30))
    s.oval(-54, -122, 4, -64, s.c(236, 206, 164))
    s.oval(-4, -122, 54, -64, s.c(236, 206, 164))
    s.poly([(-52, -82), (52, -82), (0, -14)], s.c(236, 206, 164))


def cake(s):
    s.d.rectangle((0, 0, W, H), fill=s.c(120, 164, 190))
    s.land((236, 226, 212), GROUND)
    s.box(-150, -80, 150, 12, s.c(240, 160, 180))
    s.box(-110, -156, 110, -80, s.c(252, 240, 226))
    for x in range(-150, 150, 30):
        s.oval(x, -94, x + 30, -58, s.c(255, 250, 246))
    n = s.dice.randint(3, 7)
    for i in range(n):
        x = -84 + i * (168 / max(1, n - 1))
        s.box(x - 4, -208, x + 4, -156, s.c(70, 130, 200))
        s.oval(x - 8, -234, x + 8, -206, (255, 206, 70))


def cat(s):
    s.d.rectangle((0, 0, W, H), fill=s.c(168, 196, 178))
    s.land((128, 96, 78), GROUND + 40)
    fur = s.c(*s.dice.choice([(232, 146, 62), (74, 74, 80), (214, 204, 190),
                              (150, 128, 108)]))
    s.oval(-116, -150, 116, 80, fur)
    s.poly([(-92, -250), (-84, -352), (-14, -300)], fur)
    s.poly([(92, -250), (84, -352), (14, -300)], fur)
    s.oval(-100, -330, 100, -140, fur)
    s.arc(70, -110, 230, 70, 270, 110, fur, 24)
    for x in (-44, 44):
        s.oval(x - 19, -264, x + 19, -222, (184, 220, 92))
        s.oval(x - 6, -262, x + 6, -224, (18, 18, 20))
    s.poly([(-11, -210), (11, -210), (0, -196)], s.c(232, 120, 130))
    for y in (-200, -188):
        s.line([(-26, y), (-116, y - 14)], s.c(250, 250, 250), 3)
        s.line([(26, y), (116, y - 14)], s.c(250, 250, 250), 3)


def dog(s):
    s.disc(); s.land((106, 160, 84))
    fur = s.c(*s.dice.choice([(168, 112, 62), (230, 210, 170), (64, 56, 52)]))
    dark = s.c(60, 40, 30)
    for x in (-110, -78, 56, 88):
        s.box(x, -70, x + 20, 26, fur)
    s.oval(-128, -140, 122, -34, fur)
    s.line([(-118, -100), (-172, -176)], fur, 15)
    s.oval(76, -226, 190, -112, fur)
    s.oval(150, -180, 226, -128, fur)
    s.oval(208, -172, 230, -152, dark)
    s.oval(78, -222, 116, -128, dark)
    s.oval(142, -200, 156, -186, (16, 16, 18))


def bird(s):
    s.disc(); s.hills((130, 170, 120))
    s.d.line((0, 440, W, 408), fill=s.c(92, 64, 42), width=17)
    body = s.c(*s.dice.choice([(212, 52, 48), (44, 116, 200), (240, 184, 40)]))
    s.poly([(-90, -90), (-206, -44), (-190, -84), (-84, -130)], body)
    s.oval(-116, -186, 86, -30, body)
    s.oval(26, -242, 130, -138, body)
    s.poly([(126, -204), (180, -186), (124, -172)], s.c(240, 160, 40))
    s.oval(84, -212, 100, -196, (14, 14, 16))
    s.oval(-90, -156, 20, -76, s.c(40, 44, 60))
    for x in (-20, 10):
        s.line([(x, -34), (x, 0)], s.c(90, 70, 40), 5)


def fish(s):
    s.d.rectangle((0, 0, W, H), fill=s.c(22, 96, 138))
    for _ in range(9):
        x = s.dice.randrange(W)
        s.d.line((x, H, x + 12, H - 130, x - 8, H - 210), fill=s.c(40, 140, 96), width=11)
    body = s.c(*s.dice.choice([(250, 130, 40), (246, 208, 60), (222, 78, 120)]))
    s.poly([(-110, -110), (-216, -186), (-216, -34)], body)
    s.oval(-150, -206, 150, -14, body)
    for x in (-40, 34):
        s.box(x, -196, x + 22, -24, s.c(250, 250, 250))
    s.oval(92, -140, 114, -118, (14, 14, 16))
    for i in range(4):
        s.oval(176 + i * 14, -170 - i * 44, 196 + i * 14, -150 - i * 44,
               line=s.c(200, 232, 244), wide=3)


def moon(s):
    s.d.rectangle((0, 0, W, H), fill=(6, 8, 18))
    for _ in range(220):
        s.d.point((s.dice.randrange(W), s.dice.randrange(H)), fill=(214, 214, 224))
    s.oval(-190, -320, 190, 60, (222, 218, 202))
    for _ in range(13):
        a, r = s.dice.uniform(0, 6.28), s.dice.uniform(0, 140)
        x, y, q = r * math.cos(a), -130 + r * math.sin(a), s.dice.randint(10, 32)
        s.oval(x - q, y - q, x + q, y + q, (186, 182, 168))


def rainbow(s):
    s.hills((96, 156, 92)); s.land((82, 142, 76))
    for i, rgb in enumerate([(220, 50, 50), (244, 140, 40), (250, 220, 60),
                             (70, 170, 80), (50, 110, 210), (120, 60, 170)]):
        r = 330 - i * 21
        s.arc(-r, -r, r, r, 180, 360, s.c(*rgb), 22)
    s.land((82, 142, 76), GROUND + 10)


def car(s):
    s.disc(); s.hills((206, 176, 126)); s.land((84, 84, 90))
    s.d.line((0, 540, W, 540), fill=s.c(240, 220, 120), width=7)
    paint = s.c(*s.dice.choice([(206, 40, 44), (38, 104, 178), (244, 196, 50),
                                (236, 236, 236)]))
    s.poly([(-110, -90), (-66, -156), (70, -156), (126, -90)], paint)
    s.poly([(-88, -94), (-56, -142), (-4, -142), (-4, -94)], s.c(190, 220, 236))
    s.poly([(8, -94), (8, -142), (62, -142), (100, -94)], s.c(190, 220, 236))
    s.box(-196, -92, 200, -14, paint)
    for x in (-116, 118):
        s.oval(x - 38, -52, x + 38, 24, s.c(30, 30, 34))
        s.oval(x - 16, -30, x + 16, 2, s.c(190, 190, 196))


def football(s):
    s.land((70, 150, 70), 300)
    for i in range(0, W, 160):
        s.d.polygon([(i, 300), (i + 80, 300), (i + 60, H), (i - 40, H)],
                    fill=s.c(82, 166, 80))
    white = s.c(250, 250, 250)
    s.d.line([(250, 330), (250, 130), (710, 130), (710, 330)], fill=white, width=11)
    for x in range(270, 710, 26):
        s.d.line((x, 136, x, 330), fill=s.c(206, 216, 210), width=1)
    s.oval(-52, -20, 52, 84, white)
    for a in range(0, 360, 72):
        t = math.radians(a - 90)
        x, y = 36 * math.cos(t), 32 + 36 * math.sin(t)
        s.oval(x - 11, y - 11, x + 11, y + 11, (24, 24, 28))
    s.oval(-13, 19, 13, 45, (24, 24, 28))


def tent(s):
    s.disc(); s.hills((74, 116, 78)); s.land((70, 108, 62))
    s.poly([(-180, 20), (120, 20), (-30, -180)], s.c(240, 140, 44))
    s.poly([(120, 20), (190, 0), (-30, -180)], s.c(196, 104, 30))
    s.poly([(-74, 20), (14, 20), (-30, -110)], s.c(60, 40, 30))
    s.poly([(220, 30), (270, 30), (246, -48)], (255, 170, 50))
    s.poly([(234, 30), (258, 30), (246, -14)], (255, 230, 120))


# Three people, always dressed the same, so a name put on one is checkable by
# looking. Drawings of nobody in particular, on purpose.
WHO = {
    "Sara": ((226, 74, 96), (86, 48, 30), True),
    "Omar": ((44, 110, 178), (34, 26, 22), False),
    "Lina": ((250, 190, 60), (32, 24, 28), True),
}


def _person(s, name, x):
    shirt, hair, long = WHO[name]
    skin = s.c(224, 172, 132)
    s.oval(x - 98, -84, x + 98, 170, s.c(*shirt))
    if long:
        s.oval(x - 76, -270, x + 76, -36, s.c(*hair))
    s.box(x - 20, -112, x + 20, -62, skin)
    s.oval(x - 58, -244, x + 58, -96, skin)
    s.d.chord([s.at(x - 62, -256), s.at(x + 62, -138)], 180, 360, fill=s.c(*hair))
    for e in (-22, 22):
        s.oval(x + e - 6, -180, x + e + 6, -168, (24, 20, 20))
    s.arc(x - 24, -164, x + 24, -128, 20, 160, s.c(150, 50, 50), 5)


def portrait(s, who=("Sara",)):
    s.hills((128, 166, 116)); s.land((116, 152, 102), 470)
    s.k = min(s.k, 0.95)
    gap = 210
    first = -gap * (len(who) - 1) / 2
    for i, name in enumerate(who):
        _person(s, name, first + i * gap)


SCENES = {f.__name__: f for f in (
    lighthouse, camel, dhow, skyline, mosque, arches, castle, beach, mountain,
    balloon, sunflowers, forest, snowcabin, bridge, ferriswheel, train, bicycle,
    coffee, cake, cat, dog, bird, fish, moon, rainbow, car, football, tent)}

# What each is called, under the picture and in its tag.
NAMES = {"ferriswheel": "Ferris wheel", "snowcabin": "Snow cabin",
         "arches": "Courtyard arches", "balloon": "Hot air balloon"}


def name_of(subject: str) -> str:
    """"lighthouse" -> "Lighthouse", "Sara+Omar" -> "Sara and Omar"."""
    if subject not in SCENES:
        return " and ".join(subject.split("+"))
    return NAMES.get(subject, subject.capitalize())


def draw(subject: str, seed: str, caption: str = "", light: str = "day",
         blur: float = 0.0, expose: float = 0.0, stops: float = 0.0):
    """One picture. `subject` is a scene, or names from WHO joined with "+".

    `expose` washes it out (towards 1) or buries it (towards -1), which is what
    Check exposure looks for. `stops` brightens it the way a bracket does.
    """
    from PIL import Image, ImageDraw, ImageFilter, ImageFont
    s = Sketch(seed, light)
    if subject in SCENES:
        SCENES[subject](s)
    else:
        portrait(s, tuple(subject.split("+")))
    im = s.im
    if stops:
        gain = 2 ** (stops * 0.7)
        im = im.point([min(255, int(v * gain)) for v in range(256)] * 3)
    if expose:
        way = (255, 255, 255) if expose > 0 else (0, 0, 0)
        im = Image.blend(im, Image.new("RGB", im.size, way), min(0.99, abs(expose)))
    if caption:
        d = ImageDraw.Draw(im)
        d.rectangle((0, H - STRIP, W, H), fill=(14, 14, 18))
        try:
            font = ImageFont.load_default(24)
        except TypeError:                 # Pillow before 10.1 has one size
            font = ImageFont.load_default()
        # Pillow's own font is Latin only on some builds; a name it cannot draw
        # is still the file's name, so this must not stop the build.
        try:
            d.text((16, H - STRIP + 8), caption, fill=(236, 236, 240), font=font)
        except UnicodeError:
            pass
    # Last, caption and all: a blurry photo is blurry everywhere, and a sharp
    # strip along the bottom would be the one edge the blur check measures.
    if blur:
        im = im.filter(ImageFilter.GaussianBlur(blur))
    return im
