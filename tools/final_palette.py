import colorsys

HUES = [("teal", 168), ("sky", 205), ("indigo", 232), ("violet", 262),
        ("rose", 338), ("coral", 12), ("amber", 36), ("graphite", 200)]

def rgb(h, s, l):
    r, g, b = colorsys.hls_to_rgb(h / 360.0, l / 100.0, s / 100.0)
    return (round(r * 255), round(g * 255), round(b * 255))

def hx(c):
    return "#%02X%02X%02X" % c

def lum(c):
    def f(x):
        x = x / 255.0
        return x / 12.92 if x <= 0.03928 else ((x + 0.055) / 1.055) ** 2.4
    return 0.2126 * f(c[0]) + 0.7152 * f(c[1]) + 0.0722 * f(c[2])

def contrast(a, b):
    x, y = lum(a), lum(b)
    hi, lo = max(x, y), min(x, y)
    return (hi + 0.05) / (lo + 0.05)

WHITE = (255, 255, 255)
INK = (8, 17, 15)
out = []
for name, h in HUES:
    gph = name == "graphite"
    sm = 14 if gph else 45
    mainL = 49 if name == "teal" else (51 if name == "amber" else 53)
    L = rgb(h, sm, mainL)
    LD = rgb(h, 18 if gph else 50, 40)
    LS = rgb(h, 8 if gph else 28, 95)
    D = rgb(h, sm + 5, 70)
    DD = rgb(h, sm, 60)
    DS = rgb(h, 10 if gph else 24, 18)
    for tag, val in (("light_%s", L), ("light_%s_dark", LD), ("light_%s_soft", LS),
                     ("dark_%s", D), ("dark_%s_dark", DD), ("dark_%s_soft", DS)):
        out.append('    <color name="%s">%s</color>' % (tag % name, hx(val)))
    print("%-8s white-on-main %.2f  ink-on-dark %.2f  dark-on-soft %.2f" % (
        name, contrast(L, WHITE), contrast(D, INK), contrast(LD, LS)))

print("\n---- paste ----")
print("\n".join(out))
