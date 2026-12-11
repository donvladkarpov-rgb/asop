#!/usr/bin/env python3
"""Сборка PowerPoint-версии презентации «Сияние Pro» (5 слайдов, тёмная тема)."""
import pathlib

from pptx import Presentation
from pptx.dml.color import RGBColor
from pptx.enum.shapes import MSO_SHAPE
from pptx.enum.text import PP_ALIGN, MSO_ANCHOR
from pptx.util import Emu, Inches, Pt

BASE = pathlib.Path(__file__).resolve().parent
A = BASE / "assets"
OUT = BASE / "siyanie-pro.pptx"

W, H = Inches(13.333), Inches(7.5)

BG = RGBColor(0x01, 0x02, 0x08)
TEXT = RGBColor(0xFF, 0xFF, 0xFF)
MUTED = RGBColor(0x9C, 0xD8, 0xFF)
DIM = RGBColor(0xA8, 0xB2, 0xC8)
PRIMARY = RGBColor(0x2F, 0x6B, 0xFF)
CYAN = RGBColor(0x22, 0xD3, 0xFF)
GREEN = RGBColor(0x10, 0xC9, 0x8A)
GREEN_LIGHT = RGBColor(0x8D, 0xFF, 0xD2)

FONT = "Segoe UI"
FONT_BOLD = "Segoe UI Semibold"


def set_bg(slide, path):
    pic = slide.shapes.add_picture(str(path), 0, 0, width=W, height=H)
    tree = slide.shapes._spTree
    tree.remove(pic._element)
    tree.insert(2, pic._element)
    return pic


def text(slide, x, y, w, h, s, size=16, color=TEXT, bold=False, font=FONT,
         align=PP_ALIGN.LEFT, spacing=None, anchor=MSO_ANCHOR.TOP):
    box = slide.shapes.add_textbox(x, y, w, h)
    tf = box.text_frame
    tf.word_wrap = True
    tf.margin_left = 0
    tf.margin_right = 0
    tf.margin_top = 0
    tf.margin_bottom = 0
    tf.vertical_anchor = anchor
    lines = s.split("\n")
    for i, line in enumerate(lines):
        p = tf.paragraphs[0] if i == 0 else tf.add_paragraph()
        p.alignment = align
        r = p.add_run()
        r.text = line
        r.font.size = Pt(size)
        r.font.bold = bold
        r.font.name = FONT_BOLD if bold else font
        r.font.color.rgb = color
        if spacing:
            p.line_spacing = spacing
    return box


def kicker(slide, x, y, s):
    text(slide, x, y, Inches(8), Inches(0.3), s.upper(), size=11, color=CYAN)


def accent_bar(slide, x, y, h=Inches(0.85)):
    bar = slide.shapes.add_shape(MSO_SHAPE.RECTANGLE, x, y, Inches(0.06), h)
    bar.fill.solid()
    bar.fill.fore_color.rgb = CYAN
    bar.line.fill.background()


def pill(slide, x, y, s, color=MUTED, border=True, size=10):
    w = Inches(0.26 + 0.098 * len(s))
    shape = slide.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE, x, y, w, Inches(0.36))
    shape.adjustments[0] = 0.5
    shape.fill.solid()
    shape.fill.fore_color.rgb = RGBColor(0x0B, 0x0D, 0x18)
    if border:
        shape.line.color.rgb = RGBColor(0x33, 0x44, 0x66)
        shape.line.width = Pt(0.75)
    else:
        shape.line.fill.background()
    tf = shape.text_frame
    tf.word_wrap = False
    tf.margin_left = Inches(0.06)
    tf.margin_right = Inches(0.06)
    tf.margin_top = 0
    tf.margin_bottom = 0
    p = tf.paragraphs[0]
    p.alignment = PP_ALIGN.CENTER
    r = p.add_run()
    r.text = s
    r.font.size = Pt(size)
    r.font.name = FONT
    r.font.color.rgb = color
    return shape


def bullet(slide, x, y, w, num, title, sub, ok=False, size=14):
    dot = slide.shapes.add_shape(MSO_SHAPE.OVAL, x, y + Inches(0.02), Inches(0.34), Inches(0.34))
    dot.fill.solid()
    dot.fill.fore_color.rgb = GREEN if ok else PRIMARY
    dot.line.fill.background()
    tf = dot.text_frame
    tf.margin_left = 0
    tf.margin_right = 0
    tf.margin_top = 0
    tf.margin_bottom = 0
    p = tf.paragraphs[0]
    p.alignment = PP_ALIGN.CENTER
    r = p.add_run()
    r.text = num
    r.font.size = Pt(11)
    r.font.bold = True
    r.font.name = FONT_BOLD
    r.font.color.rgb = RGBColor(0x04, 0x14, 0x0E) if ok else TEXT

    text(slide, x + Inches(0.5), y, w - Inches(0.5), Inches(0.3), title, size=size, bold=True)
    text(slide, x + Inches(0.5), y + Inches(0.3), w - Inches(0.5), Inches(0.5), sub,
         size=size - 2.5, color=DIM, spacing=1.0)


def picture(slide, name, x, y, w):
    pic = slide.shapes.add_picture(str(A / name), x, y, width=w)
    shadow = pic.line
    shadow.color.rgb = RGBColor(0x22, 0x2A, 0x3A)
    shadow.width = Pt(0.75)
    return pic


def caption(slide, x, y, w, head, sub):
    text(slide, x, y, w, Inches(0.24), head, size=10.5, bold=True, align=PP_ALIGN.CENTER)
    text(slide, x, y + Inches(0.22), w, Inches(0.4), sub, size=9.5, color=DIM,
         align=PP_ALIGN.CENTER)


def build():
    prs = Presentation()
    prs.slide_width = W
    prs.slide_height = H
    blank = prs.slide_layouts[6]
    bg_img = A / "slide-bg.png"

    # ---------- 1. Титул ----------
    s = prs.slides.add_slide(blank)
    set_bg(s, bg_img)

    brand = s.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE, Inches(5.35), Inches(1.55),
                               Inches(2.6), Inches(0.4))
    brand.adjustments[0] = 0.5
    brand.fill.solid()
    brand.fill.fore_color.rgb = RGBColor(0x0B, 0x0D, 0x18)
    brand.line.color.rgb = RGBColor(0x2A, 0x3A, 0x55)
    tf = brand.text_frame
    tf.margin_left = 0
    tf.margin_right = 0
    tf.margin_top = 0
    tf.margin_bottom = 0
    p = tf.paragraphs[0]
    p.alignment = PP_ALIGN.CENTER
    r = p.add_run()
    r.text = "АСОП · FEITIAN F20"
    r.font.size = Pt(10.5)
    r.font.name = FONT
    r.font.color.rgb = MUTED

    text(s, Inches(1.2), Inches(2.15), Inches(10.93), Inches(1.2), "Сияние Pro",
         size=54, bold=True, align=PP_ALIGN.CENTER)
    text(s, Inches(2.2), Inches(3.45), Inches(8.93), Inches(1.4),
         "Новый интерфейс терминала: оплата проезда, открытие и закрытие маршрута.\n"
         "Тёмная тема, «стеклянные» поверхности, световые анимации —\n"
         "и та же офлайн-логика под капотом.",
         size=16, color=DIM, align=PP_ALIGN.CENTER, spacing=1.2)

    # ---------- 2. Оплата ----------
    s = prs.slides.add_slide(blank)
    set_bg(s, bg_img)
    kicker(s, Inches(0.75), Inches(0.62), "01 · Оплата")
    text(s, Inches(0.75), Inches(0.9), Inches(8.6), Inches(0.7),
         "Восемь состояний — один экран", size=30, bold=True)
    text(s, Inches(0.75), Inches(1.5), Inches(8.4), Inches(0.7),
         "Карта, телефон, льгота, остаток поездок, отказ. Цвет и эмблема меняются мгновенно — "
         "водителю не нужно читать текст, чтобы понять результат.",
         size=13, color=DIM, spacing=1.15)

    x = Inches(0.75)
    for label, col in (("NFC", CYAN), ("Оплачено", GREEN_LIGHT), ("Льгота", GREEN_LIGHT),
                       ("Нет поездок", DIM)):
        pill(s, x, Inches(2.12), label, color=col)
        x += Inches(0.26 + 0.098 * len(label) + 0.14)

    img_h_in = 3.55
    img_w = Inches(img_h_in / 1.7778)
    gap = Inches(0.3)
    total = 4 * img_w + 3 * gap
    x0 = (W - total) / 2
    y = Inches(2.72)
    items = [
        ("pass01.png", "Ожидание", "Приложите карту или телефон"),
        ("pass02.png", "Оплата…", "62 ₽, не убирайте карту"),
        ("pass04.png", "Оплачено", "бесплатный проезд / льгота"),
        ("pass03.png", "Остаток", "осталось поездок: 83"),
    ]
    for i, (name, head, sub) in enumerate(items):
        px = x0 + i * (img_w + gap)
        picture(s, name, px, y, img_w)
        caption(s, px, y + Inches(img_h_in + 0.1), img_w, head, sub)

    # ---------- 3. Открытие маршрута ----------
    s = prs.slides.add_slide(blank)
    set_bg(s, bg_img)
    kicker(s, Inches(0.75), Inches(0.62), "02 · Водитель")
    text(s, Inches(0.75), Inches(0.9), Inches(5.6), Inches(0.7),
         "Открытие маршрута", size=30, bold=True)
    text(s, Inches(0.75), Inches(1.6), Inches(4.9), Inches(1.5),
         "Один tap картой — и водитель проходит путь от «приложите карту» до старта.\n"
         "Параметры выбираются нижними листами, лишнего не спрашиваем.",
         size=13, color=DIM, spacing=1.15)
    bullet(s, Inches(0.75), Inches(3.25), Inches(5.0), "1", "Карта водителя",
           "или администратора перевозчика")
    bullet(s, Inches(0.75), Inches(4.15), Inches(5.0), "2", "Маршрут → направление → транспорт",
           "каскад, только действующие")
    bullet(s, Inches(0.75), Inches(5.05), Inches(5.0), "3", "«Всё верно?»",
           "ФИО, маршрут, ТС, TID — и «Начать маршрут»", ok=True)

    x = Inches(0.75)
    for label, col in (("карта = авторизация", DIM), ("нижние листы", DIM),
                       ("старт в один tap", GREEN_LIGHT)):
        pill(s, x, Inches(6.15), label, color=col)
        x += Inches(0.16 + 0.085 * len(label) + 0.12)

    x0 = Inches(5.85)
    gap = Inches(0.18)
    img_w = (W - x0 - Inches(0.55) - 2 * gap) / 3
    y = Inches(1.15)
    for i, name in enumerate(("drv01.png", "drv02.png", "drv03.png")):
        picture(s, name, x0 + i * (img_w + gap), y, img_w)
    text(s, Inches(5.85), Inches(5.55), Inches(7.0), Inches(0.4),
         "Кадры из макета: в приложении слово «рейс» заменено на «маршрут».",
         size=9.5, color=DIM)

    # ---------- 4. Закрытие маршрута ----------
    s = prs.slides.add_slide(blank)
    set_bg(s, bg_img)
    kicker(s, Inches(0.75), Inches(0.62), "03 · Закрытие")
    text(s, Inches(0.75), Inches(0.9), Inches(5.8), Inches(0.7),
         "Закрытие маршрута", size=30, bold=True)
    text(s, Inches(0.75), Inches(1.6), Inches(5.15), Inches(1.3),
         "В режиме маршрута водитель прикладывает карту — и сразу попадает на итоги: "
         "время в пути, число проходов, разбивка оплат. Тот же tap подтверждает закрытие.",
         size=13, color=DIM, spacing=1.15)

    metric_w = Inches(1.62)
    for i, (v, l) in enumerate((("7", "проходов за маршрут"),
                                ("124 ₽", "оплачено картой"),
                                ("1", "льготная поездка"))):
        mx = Inches(0.75) + i * (metric_w + Inches(0.18))
        card = s.shapes.add_shape(MSO_SHAPE.ROUNDED_RECTANGLE, mx, Inches(3.0),
                                  metric_w, Inches(1.28))
        card.fill.solid()
        card.fill.fore_color.rgb = RGBColor(0x0B, 0x0D, 0x18)
        card.line.color.rgb = RGBColor(0x25, 0x2E, 0x42)
        card.adjustments[0] = 0.18
        tf = card.text_frame
        tf.margin_left = Inches(0.14)
        tf.margin_top = Inches(0.12)
        p = tf.paragraphs[0]
        r = p.add_run()
        r.text = v
        r.font.size = Pt(22)
        r.font.bold = True
        r.font.name = FONT_BOLD
        r.font.color.rgb = TEXT
        p2 = tf.add_paragraph()
        r2 = p2.add_run()
        r2.text = l
        r2.font.size = Pt(9)
        r2.font.name = FONT
        r2.font.color.rgb = DIM

    bullet(s, Inches(0.75), Inches(4.6), Inches(5.2), "1", "Карта водителя в режиме маршрута",
           "сразу открывает «Закрыть маршрут?»")
    bullet(s, Inches(0.75), Inches(5.45), Inches(5.2), "2", "Маршрут закрыт",
           "зелёный экран, возврат на главный", ok=True)

    img_h_in = 4.9
    img_w = Inches(img_h_in / 1.7778)
    gap = Inches(0.22)
    x0 = Inches(6.15)
    y = Inches(0.95)
    picture(s, "real_close_route_deck.png", x0, y, img_w)
    picture(s, "close02.png", x0 + img_w + gap, y, img_w)
    text(s, Inches(6.1), Inches(6.15), Inches(6.5), Inches(0.4),
         "Кадры из макета: в приложении слово «рейс» заменено на «маршрут».",
         size=9.5, color=DIM)

    # ---------- 5. Что под капотом ----------
    s = prs.slides.add_slide(blank)
    set_bg(s, bg_img)
    kicker(s, Inches(0.75), Inches(0.62), "04 · Что под капотом")
    text(s, Inches(0.75), Inches(0.9), Inches(5.9), Inches(0.7),
         "Дизайн-система и офлайн-логика", size=26, bold=True)

    bullet(s, Inches(0.75), Inches(1.85), Inches(5.0), "A", "Токены из макета",
           "палитра и тайминги сняты из SVG: авроры и свечение — 2 с linear, "
           "кольцо 720°, орбиты ∓90°, pop-in 0.84 → 1 с overshoot.")
    bullet(s, Inches(0.75), Inches(3.1), Inches(5.0), "B", "Без blur — честные градиенты",
           "Android 10 на F20 не умеет RenderEffect: стекло и сияние собраны "
           "слоями градиентов и тайловым зерном.")
    bullet(s, Inches(0.75), Inches(4.35), Inches(5.0), "C", "Офлайн не теряет данные",
           "события и сессии в Room, seq в DataStore, WorkManager поднимает "
           "очередь после перезагрузки.", ok=True)

    movie = s.shapes.add_movie(str(A / "siyanie-demo.mp4"), Inches(6.15), Inches(1.45),
                               Inches(6.35), Inches(3.57),
                               poster_frame_image=str(A / "video-poster.png"),
                               mime_type="video/mp4")
    text(s, Inches(6.15), Inches(5.12), Inches(6.3), Inches(0.4),
         "Демо-ролик (22 с): оплата → открытие маршрута → закрытие.",
         size=10, color=DIM)

    x = Inches(6.15)
    for label, col in (("Kotlin · Compose", MUTED), ("mTLS", MUTED), ("Room + DataStore", MUTED)):
        pill(s, x, Inches(5.6), label, color=col, size=9)
        x += Inches(0.26 + 0.098 * len(label) + 0.14)
    pill(s, Inches(6.15), Inches(6.08), "готово к пилоту", color=GREEN_LIGHT, size=9)

    prs.save(OUT)
    print("saved:", OUT, OUT.stat().st_size // 1024, "KB")


if __name__ == "__main__":
    build()
