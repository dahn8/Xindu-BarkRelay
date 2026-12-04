import colorsys

# 八个色系的目标色相（HSL 的 H）
HUES = {
    "teal": 168,      # 青绿
    "sky": 205,       # 天蓝
    "indigo": 232,    # 靛蓝
    "violet": 262,    # 紫罗兰
    "rose": 338,      # 玫红
    "coral": 12,      # 珊瑚
    "amber": 36,      # 琥珀
    "graphite": 200,  # 石墨（低饱和）
}

def hx(h, s, l):
    r, g, b = colorsys.hls_to_rgb(h / 360.0, l / 100.0, s / 100.0)
    return "#%02X%02X%02X" % (round(r * 255), round(g * 255), round(b * 255))

for name, h in HUES.items():
    if name == "graphite":
        s_main, s_dark, s_soft_l, s_soft_d = 14, 16, 8, 10
    else:
        s_main, s_dark, s_soft_l, s_soft_d = 44, 48, 32, 28
    light = hx(h, s_main, 52)          # 浅色模式主色
    light_dark = hx(h, s_dark, 42)     # 浅底上的深色（文字/图标）
    light_soft = hx(h, s_soft_l, 94)   # 浅色浅底
    dark = hx(h, s_main + 6, 68)       # 深色模式主色
    dark_dark = hx(h, s_main, 56)      # 深色模式对比色
    dark_soft = hx(h, s_soft_d, 17)    # 深色模式浅底
    print("%-8s L:%s dark:%s soft:%s | D:%s dd:%s ds:%s" % (
        name, light, light_dark, light_soft, dark, dark_dark, dark_soft))
