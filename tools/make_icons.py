"""把生成好的整张图标归一到「主体 60% + 严格居中」，再输出 Android 各密度图标。

用法：把源图放在工程根 icon_src.png，然后 `python tools/make_icons.py`。
输出：
  res/mipmap-*/ic_launcher.png、ic_launcher_round.png          普通与圆形图标
  res/mipmap-xxxhdpi/ic_launcher_foreground.png / _background  自适应图标分层
  icon_preview.png                                              512px 预览
"""

import os

from PIL import Image, ImageChops, ImageDraw, ImageFilter

BASE = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(BASE, "icon_src.png")
RES = os.path.join(BASE, "app", "src", "main", "res")

DENSITIES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}

# 主体（含两侧信号弧）占画布的宽度比例。
# 自适应图标可见区只有 72/108，留到 60% 才不会在圆角裁切时切到边缘。
RATIO = 0.62
NORM_SIZE = 1024


def whiteness_mask(img):
    """只认接近纯白的像素，用来定位图形主体（青绿背景、浅青水波都不算）。"""
    r, g, b = img.convert("RGB").split()
    thr = lambda p: 255 if p > 235 else 0
    m = ImageChops.multiply(r.point(thr), g.point(thr))
    return ImageChops.multiply(m, b.point(thr))


def pad_edge(img, left, top, right, bottom):
    """向外延展边缘像素，让渐变自然接续，避免出现纯色补丁。"""
    w, h = img.size
    out = Image.new("RGB", (w + left + right, h + top + bottom))
    out.paste(img, (left, top))
    if left > 0:
        out.paste(img.crop((0, 0, 1, h)).resize((left, h), Image.LANCZOS), (0, top))
    if right > 0:
        out.paste(
            img.crop((w - 1, 0, w, h)).resize((right, h), Image.LANCZOS), (left + w, top)
        )
    full_w = w + left + right
    if top > 0:
        out.paste(
            out.crop((0, top, full_w, top + 1)).resize((full_w, top), Image.LANCZOS), (0, 0)
        )
    if bottom > 0:
        out.paste(
            out.crop((0, top + h - 1, full_w, top + h)).resize((full_w, bottom), Image.LANCZOS),
            (0, top + h),
        )
    return out


def normalize(img, size=NORM_SIZE, ratio=RATIO):
    """按白色主体的实际位置裁成正方形，使主体居中且占画布 ratio。"""
    mask = whiteness_mask(img)
    bbox = mask.getbbox()
    if bbox is None:  # 极端情况：没检测到白色，退化为整图
        return img.resize((size, size), Image.LANCZOS)

    cx = (bbox[0] + bbox[2]) // 2
    cy = (bbox[1] + bbox[3]) // 2
    side = int(max(bbox[2] - bbox[0], bbox[3] - bbox[1]) / ratio)
    half = side // 2

    left = max(0, half - cx)
    top = max(0, half - cy)
    right = max(0, cx + half - img.width)
    bottom = max(0, cy + half - img.height)

    padded = pad_edge(img.convert("RGB"), left, top, right, bottom)
    box = (
        left + cx - half,
        top + cy - half,
        left + cx - half + side,
        top + cy - half + side,
    )
    return padded.crop(box).resize((size, size), Image.LANCZOS)


def rounded_mask(size, radius_ratio=0.225):
    ss = 4
    mask = Image.new("L", (size * ss, size * ss), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        [0, 0, size * ss - 1, size * ss - 1],
        radius=int(size * ss * radius_ratio),
        fill=255,
    )
    return mask.resize((size, size), Image.LANCZOS)


def circle_mask(size):
    ss = 4
    mask = Image.new("L", (size * ss, size * ss), 0)
    ImageDraw.Draw(mask).ellipse([0, 0, size * ss - 1, size * ss - 1], fill=255)
    return mask.resize((size, size), Image.LANCZOS)


def with_mask(img, size, mask):
    resized = img.resize((size, size), Image.LANCZOS).convert("RGBA")
    out = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    out.paste(resized, (0, 0), mask)
    return out


def corner_color(img):
    """取四角平均色，做自适应图标的背景填充。"""
    w, h = img.size
    sample = 12
    pts = [(0, 0), (w - sample, 0), (0, h - sample), (w - sample, h - sample)]
    pixels = [img.getpixel((x + sample // 2, y + sample // 2)) for x, y in pts]
    avg = tuple(sum(p[i] for p in pixels) // len(pixels) for i in range(3))
    return avg + (255,)


def main():
    src = Image.open(SRC)
    norm = normalize(src)

    for dens, px in DENSITIES.items():
        out_dir = os.path.join(RES, "mipmap-" + dens)
        os.makedirs(out_dir, exist_ok=True)
        with_mask(norm, px, rounded_mask(px)).save(
            os.path.join(out_dir, "ic_launcher.png")
        )
        with_mask(norm, px, circle_mask(px)).save(
            os.path.join(out_dir, "ic_launcher_round.png")
        )

    # 自适应图标：前景铺满归一图，背景取角落色，裁切后仍连贯
    fg_size = 432
    fg_dir = os.path.join(RES, "mipmap-xxxhdpi")
    os.makedirs(fg_dir, exist_ok=True)
    norm.resize((fg_size, fg_size), Image.LANCZOS).save(
        os.path.join(fg_dir, "ic_launcher_foreground.png")
    )
    bg = Image.new("RGB", (fg_size, fg_size), corner_color(norm)[:3])
    bg = bg.filter(ImageFilter.GaussianBlur(6))
    bg.save(os.path.join(fg_dir, "ic_launcher_background.png"))

    with_mask(norm, 512, rounded_mask(512)).save(os.path.join(BASE, "icon_preview.png"))
    print("done", norm.size)


if __name__ == "__main__":
    main()
