import colorsys

HUES = {
    "teal": 168, "sky": 205, "indigo": 232, "violet": 262,
    "rose": 338, "coral": 12, "amber": 36, "graphite": 200,
}

def hx(h, s, l):
    r, g, b = colorsys.hls_to_rgb(h / 360.0, l / 100.0, s / 100.0)
    return (round(r * 255), round(g * 255), round(b * 255))

def lum(rgb):
    def f(c):
        c = c / 255.0
        return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4
    r, g, b = rgb
    return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b)

def contrast(a, b):
    la, lb = lum(a), lum(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)

WHITE = (255, 255, 255)
for name, h in HUES.items():
    sm = 14 if name == "graphite" else 44
    for L in (52, 48, 45):
        c = hx(h, sm, L)
        print("%-8s L=%d  %s  contrast-on-white=%.2f" % (name, L,
              "#%02X%02X%02X" % c, contrast(c, WHITE)))
    print()
