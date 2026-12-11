#!/usr/bin/env python3
"""Короткий бесшовный фон для обложки: свечение + световые кольца, без текста."""
import math
import os
import pathlib
import subprocess

from PIL import Image, ImageDraw
import imageio_ffmpeg

import make_video as mv

OUT = pathlib.Path(__file__).resolve().parent / "assets" / "siyanie-loop.mp4"
W, H, FPS, DUR = mv.W, mv.H, 30, 12


def frame(t):
    img = mv.BACKGROUND.convert("RGBA").copy()
    d = ImageDraw.Draw(img, "RGBA")
    cx, cy = W * 0.5, H * 0.02

    # дышащее свечение
    pulse = 0.5 + 0.5 * math.sin(t * 2 * math.pi / 6)
    glow = Image.new("RGB", (W, H), (0, 0, 0))
    gd = ImageDraw.Draw(glow)
    r = int(W * (0.42 + 0.05 * pulse))
    gd.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(20, 70, 160))
    gd.ellipse([W * 0.05, -H * 0.5, W * 0.45, H * 0.28], fill=(10, 90, 140))
    glow = glow.filter(mv.ImageFilter.GaussianBlur(150))
    img = Image.blend(img.convert("RGB"), glow, 0.30 + 0.12 * pulse).convert("RGBA")

    # вращающиеся пунктирные кольца
    rings = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    rd = ImageDraw.Draw(rings)
    for radius, speed, alpha in ((330, 1.0, 40), (520, -0.7, 30), (760, 0.45, 22)):
        a0 = t * speed * 30
        n = 84
        for k in range(n):
            if k % 3:
                continue
            ang = math.radians(a0 + k * 360 / n)
            x1 = cx + radius * math.cos(ang)
            y1 = cy + radius * math.sin(ang)
            x2 = cx + radius * math.cos(ang + 0.035)
            y2 = cy + radius * math.sin(ang + 0.035)
            rd.line([(x1, y1), (x2, y2)], fill=(255, 255, 255, alpha), width=2)
    img = Image.alpha_composite(img, rings)

    # тонкая «орбита» со спутником
    ang = t * 2 * math.pi / 9
    sx = cx + 520 * math.cos(ang)
    sy = cy + 520 * math.sin(ang)
    d.ellipse([sx - 5, sy - 5, sx + 5, sy + 5], fill=(34, 211, 255, 220))
    return img.convert("RGB")


def main():
    ffmpeg = imageio_ffmpeg.get_ffmpeg_exe()
    cmd = [ffmpeg, "-y", "-loglevel", "error", "-f", "rawvideo", "-pix_fmt", "rgb24",
           "-s", f"{W}x{H}", "-r", str(FPS), "-i", "-", "-an", "-c:v", "libx264",
           "-preset", "medium", "-crf", "21", "-pix_fmt", "yuv420p",
           "-movflags", "+faststart", str(OUT)]
    p = subprocess.Popen(cmd, stdin=subprocess.PIPE)
    for i in range(DUR * FPS):
        p.stdin.write(frame(i / FPS).tobytes())
    p.stdin.close()
    p.wait()
    print("loop:", OUT, OUT.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    main()
