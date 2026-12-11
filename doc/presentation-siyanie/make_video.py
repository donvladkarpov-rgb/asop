#!/usr/bin/env python3
"""Сборка промо-видео «Сияние Pro» из кадров дизайна и скриншотов F20."""
import os
import pathlib
import subprocess
import math
from PIL import Image, ImageDraw, ImageFont, ImageFilter
import imageio_ffmpeg

OUT_DIR = str(pathlib.Path(__file__).resolve().parent)
ASSETS = os.path.join(OUT_DIR, "assets")
W, H, FPS = 1280, 720, 30

FONT_BOLD = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
FONT_REG = "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf"

BG = (1, 2, 8)
BLUE = (47, 107, 255)
CYAN = (34, 211, 255)
GREEN = (16, 201, 138)
WHITE = (255, 255, 255)
MUTED = (156, 216, 255)


def font(path, size):
    return ImageFont.truetype(path, size)


def load(name):
    return Image.open(os.path.join(ASSETS, name)).convert("RGB")


def make_background():
    """Тёмный градиент + сияние сверху + световые кольца + зерно."""
    base = Image.new("RGB", (W, H), BG)
    d = ImageDraw.Draw(base)
    for y in range(H):
        k = y / H
        c = (
            int(BG[0] + (5 - BG[0]) * k),
            int(BG[1] + (12 - BG[1]) * k),
            int(BG[2] + (34 - BG[2]) * k),
        )
        d.line([(0, y), (W, y)], fill=c)

    glow = Image.new("RGB", (W, H), (0, 0, 0))
    gd = ImageDraw.Draw(glow)
    gd.ellipse([W * 0.12, -H * 0.95, W * 0.88, H * 0.62], fill=(24, 66, 165))
    gd.ellipse([W * 0.02, -H * 0.65, W * 0.48, H * 0.40], fill=(12, 88, 145))
    gd.ellipse([W * 0.55, -H * 0.40, W * 1.05, H * 0.30], fill=(70, 40, 150))
    glow = glow.filter(ImageFilter.GaussianBlur(130))
    base = Image.blend(base, glow, 0.62)

    # световые кольца
    rings = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    rd = ImageDraw.Draw(rings)
    cx, cy = W * 0.5, H * 0.02
    for r, a in ((300, 20), (460, 15), (640, 11), (840, 7)):
        rd.ellipse([cx - r, cy - r, cx + r, cy + r], outline=(255, 255, 255, a), width=2)
    base = Image.alpha_composite(base.convert("RGBA"), rings)

    # зерно: полупрозрачный белый шум поверх
    noise = Image.effect_noise((W, H), 26).convert("L")
    alpha = noise.point(lambda v: int(abs(v - 128) * 0.10))
    grain = Image.new("RGBA", (W, H), (255, 255, 255, 0))
    grain.putalpha(alpha)
    base = Image.alpha_composite(base, grain)
    return base.convert("RGB")


BACKGROUND = make_background()


def fit_height(img, h):
    w = int(img.width * h / img.height)
    return img.resize((w, h), Image.LANCZOS)


def rounded(img, radius=26):
    mask = Image.new("L", img.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle([0, 0, img.width, img.height], radius=radius, fill=255)
    out = Image.new("RGBA", img.size, (0, 0, 0, 0))
    out.paste(img, (0, 0), mask)
    return out


def shadow(img, blur=24, alpha=140):
    pad = blur * 2
    canvas = Image.new("RGBA", (img.width + pad * 2, img.height + pad * 2), (0, 0, 0, 0))
    sh = Image.new("RGBA", img.size, (0, 0, 0, alpha))
    sh.putalpha(img.getchannel("A").point(lambda v: int(v * 0.55)))
    sh = sh.filter(ImageFilter.GaussianBlur(blur))
    canvas.alpha_composite(sh, (pad, pad))
    canvas.alpha_composite(img, (pad, pad))
    return canvas


def paste_center(canvas, img, cy, cx=None, alpha=1.0):
    x = (W - img.width) // 2 if cx is None else int(cx - img.width / 2)
    y = int(cy - img.height / 2)
    if alpha < 1.0:
        img = img.copy()
        a = img.getchannel("A").point(lambda v: int(v * alpha))
        img.putalpha(a)
    canvas.alpha_composite(img, (x, y))


def text(draw, xy, s, f, fill=WHITE, anchor="la"):
    draw.text(xy, s, font=f, fill=fill, anchor=anchor)


def caption(draw, title, subtitle, y=300):
    """Заголовок сцены слева от устройства."""
    draw.rectangle([56, y - 36, 62, y + 52], fill=CYAN)
    text(draw, (84, y - 34), title, font(FONT_BOLD, 40))
    # подзаголовок с переносом по словам в пределах 400px
    f = font(FONT_REG, 21)
    words, line, lines = subtitle.split(), "", []
    for w in words:
        probe = (line + " " + w).strip()
        if draw.textlength(probe, font=f) > 400 and line:
            lines.append(line); line = w
        else:
            line = probe
    if line:
        lines.append(line)
    for i, ln in enumerate(lines):
        text(draw, (84, y + 20 + i * 28), ln, f, MUTED)


def crop_device(img):
    """Убираем статус-бар и служебную плашку ROM из скриншота F20."""
    return img.crop((0, 44, img.width, img.height - 96))


def scene_intro(t, dur):
    img = BACKGROUND.copy().convert("RGBA")
    d = ImageDraw.Draw(img)
    ease = min(1.0, t / 0.6)
    rise = int((1 - ease) * 40)
    alpha = int(255 * ease)

    title = font(FONT_BOLD, 78)
    sub = font(FONT_REG, 30)
    small = font(FONT_BOLD, 20)

    text(d, (W // 2, 250 + rise), "Сияние Pro", title, (255, 255, 255, alpha), "mm")
    text(d, (W // 2, 330 + rise), "оплата · открытие маршрута · закрытие", sub, (156, 216, 255, alpha), "mm")
    text(d, (W // 2, 400 + rise), "АСОП · Feitian F20", small, (140, 170, 255, int(alpha * 0.8)), "mm")

    # линия-акцент
    lw = int(220 * ease)
    d.rounded_rectangle([W // 2 - lw // 2, 372, W // 2 + lw // 2, 375], radius=2, fill=(34, 211, 255, alpha))
    return img


def scene_frames(t, dur, frames, title, subtitle, accent=BLUE):
    img = BACKGROUND.copy().convert("RGBA")
    d = ImageDraw.Draw(img)

    seg = dur / len(frames)
    idx = min(len(frames) - 1, int(t / seg))
    local = t - idx * seg
    fade = 0.45

    def draw_frame(i, a, shift=0):
        if i < 0 or i >= len(frames):
            return
        ph = 600
        im = rounded(fit_height(load(frames[i]), ph))
        paste_center(img, shadow(im, 26, 120), H // 2 - 10 + shift,
                     cx=W * 0.68, alpha=a)

    if local > seg - fade and idx + 1 < len(frames):
        # «через затемнение»: старый кадр гаснет, новый проявляется — без двойной экспозиции
        p = (local - (seg - fade)) / fade
        if p < 0.5:
            draw_frame(idx, 1.0 - p * 2)
        else:
            draw_frame(idx + 1, (p - 0.5) * 2)
    else:
        draw_frame(idx, 1.0, shift=int(math.sin(local * 2) * 2))

    caption(d, title, subtitle)
    return img


def scene_real(t, dur, frames, title, subtitle):
    img = BACKGROUND.copy().convert("RGBA")
    d = ImageDraw.Draw(img)
    seg = dur / len(frames)
    idx = min(len(frames) - 1, int(t / seg))
    local = t - idx * seg

    def draw_frame(i, a):
        if i < 0 or i >= len(frames):
            return
        ph = 600
        im = rounded(fit_height(crop_device(load(frames[i])), ph), 34)
        paste_center(img, shadow(im, 30, 150), H // 2 - 8, cx=W * 0.68, alpha=a)

    if local > seg - 0.5 and idx + 1 < len(frames):
        p = (local - (seg - 0.5)) / 0.5
        if p < 0.5:
            draw_frame(idx, 1.0 - p * 2)
        else:
            draw_frame(idx + 1, (p - 0.5) * 2)
    else:
        draw_frame(idx, 1.0)

    caption(d, title, subtitle)
    return img


def scene_outro(t, dur):
    img = BACKGROUND.copy().convert("RGBA")
    d = ImageDraw.Draw(img)
    ease = min(1.0, t / 0.5)
    text(d, (W // 2, 260), "Готово к пилоту", font(FONT_BOLD, 64), (255, 255, 255, int(255 * ease)), "mm")
    text(d, (W // 2, 340), "офлайн-очередь · watermark · mTLS", font(FONT_REG, 28),
         (156, 216, 255, int(255 * ease)), "mm")
    text(d, (W // 2, 420), "ru.asop.terminal", font(FONT_REG, 22), (120, 150, 200, int(255 * ease)), "mm")
    return img


SCENES = [
    (3.5, scene_intro, {}),
    (6.0, scene_frames, dict(
        frames=["pass01.png", "pass02.png", "pass04.png", "pass03.png"],
        title="Оплата", subtitle="карта · QR чека · льгота · остаток поездок")),
    (5.0, scene_frames, dict(
        frames=["drv01.png", "drv02.png", "drv03.png"],
        title="Открытие маршрута", subtitle="карта водителя → параметры → «Всё верно?»")),
    (5.0, scene_real, dict(
        frames=["real_close_route.png", "close02.png"],
        title="Закрытие маршрута", subtitle="карта водителя → итоги смены → «Маршрут закрыт»")),
    (2.5, scene_outro, {}),
]


def main():
    total = sum(s[0] for s in SCENES)
    nframes = int(total * FPS)
    ffmpeg = imageio_ffmpeg.get_ffmpeg_exe()
    out = os.path.join(ASSETS, "siyanie-demo.mp4")
    cmd = [
        ffmpeg, "-y", "-loglevel", "error",
        "-f", "rawvideo", "-pix_fmt", "rgb24", "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-",
        "-an", "-c:v", "libx264", "-preset", "medium", "-crf", "20",
        "-pix_fmt", "yuv420p", "-movflags", "+faststart", out,
    ]
    proc = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    poster = None
    t = 0.0
    for fi in range(nframes):
        t = fi / FPS
        acc = 0.0
        frame = None
        for dur, fn, kw in SCENES:
            if t < acc + dur or (dur, fn) == SCENES[-1][:2]:
                frame = fn(t - acc, dur, **kw)
                break
            acc += dur
        if frame is None:
            frame = BACKGROUND.copy().convert("RGBA")
        if poster is None and t >= 4.2:
            poster = frame.convert("RGB")
        proc.stdin.write(frame.convert("RGB").tobytes())
    proc.stdin.close()
    proc.wait()
    print("video:", out, os.path.getsize(out) // 1024, "KB")
    if poster:
        poster.save(os.path.join(ASSETS, "poster.jpg"), quality=88)
        print("poster saved")


if __name__ == "__main__":
    main()
