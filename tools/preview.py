import colorsys
from PIL import Image, ImageDraw

HUES = [("teal", 168), ("sky", 205), ("indigo", 232), ("violet", 262),
        ("rose", 338), ("coral", 12), ("amber", 36), ("graphite", 200)]

def rgb(h, s, l):
    r, g, b = colorsys.hls_to_rgb(h / 360.0, l / 100.0, s / 100.0)
    return (round(r * 255), round(g * 255), round(b * 255))

W, H = 760, 620
img = Image.new("RGB", (W, H), (238, 242, 241))
d = ImageDraw.Draw(img)
y = 30
d.text((30, 8), "XinDu soft palette (light main / dark / soft)", fill=(20, 40, 36))
for name, h in HUES:
    graphite = name == "graphite"
    sm = 14 if graphite else 45
    mainL = 49 if name == "teal" else (51 if name == "amber" else 53)
    main = rgb(h, sm, mainL)
    dark = rgb(h, sm + 5, 70)
    soft = rgb(h, 8 if graphite else 28, 95)
    # 三个色块
    d.rounded_rectangle([30, y, 200, y + 60], radius=14, fill=main)
    d.text((46, y + 22), name + " main", fill=(255, 255, 255))
    d.rounded_rectangle([220, y, 390, y + 60], radius=14, fill=dark)
    d.text((236, y + 22), "dark", fill=(20, 30, 28))
    d.rounded_rectangle([410, y, 580, y + 60], radius=14, fill=soft,
                        outline=(210, 220, 216))
    d.text((426, y + 22), "soft", fill=(80, 100, 95))
    y += 72
img.save(r"C:\Users\dahn\Doubao\chats\2026-11-17\new-chat\BarkRelay\tools\palette_preview.png")
print("saved")
