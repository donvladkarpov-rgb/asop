# Сияние Pro — преза + видео

Короткая презентация (5 слайдов) по новому интерфейсу терминала: **оплата проезда,
открытие маршрута, закрытие маршрута**. Тёмная тема, видео-обложка, кадры из макета
и реальные экраны Feitian F20.

## Как открыть

```bash
# PowerPoint — для правок и отправки одним файлом
xdg-open doc/presentation-siyanie/siyanie-pro.pptx

# интерактивная версия (видео, стрелки, свайпы)
xdg-open doc/presentation-siyanie/index.html

# PDF для печати
xdg-open doc/presentation-siyanie/siyanie-pro.pdf
```

Навигация в HTML: `←` `→`, пробел, клик по правой/левой половине экрана, свайп.
Внизу — точки-индикаторы и полоса прогресса. Внешних зависимостей (CDN) нет:
всё локальное, открывается без интернета.

## Слайды

1. **Титул** — видео-фон `assets/siyanie-loop.mp4` (12 с, бесшовный: свечение + вращающиеся кольца).
2. **Оплата** — 4 кадра: ожидание, «Оплата… 62 ₽», «Оплачено / льгота», «Осталось поездок».
3. **Открытие маршрута** — карта водителя → параметры → «Всё верно?» → «Начать маршрут».
4. **Закрытие маршрута** — «Закрыть маршрут?» с итогами (7 проходов, 124 ₽, 1 льготная) → «Маршрут закрыт».
5. **Что под капотом** — тайминги из SVG, градиенты вместо blur (Android 10), офлайн-очередь;
   справа — встроенный демо-ролик (22 с).

## Файлы

```
index.html                  — интерактивная преза (без внешних CDN)
siyanie-pro.pptx            — PowerPoint, 5 слайдов 16:9, видео встроено (клик — играть)
siyanie-pro.pdf             — 5 страниц 16:9, для печати
make_video.py               — сборка демо-ролика (Pillow + ffmpeg из imageio-ffmpeg)
make_loop.py                — сборка бесшовного фона для обложки
make_pptx.py                — сборка PowerPoint (python-pptx)
assets/
  siyanie-demo.mp4          — демо-ролик 22 с, 1280×720, H.264
  siyanie-loop.mp4          — фон обложки 12 с (без текста)
  poster.jpg                — кадр-постер демо-ролика
  video-poster.png          — постер-заглушка с кнопкой play (PPTX/HTML)
  slide-bg.png              — фон 16:9 для слайдов PPTX
  pass01..08.png            — кадры «Пассажир» из макета «Сияние Pro»
  drv01..08.png             — кадры «Водитель · открытие маршрута»
  close01/02.png            — кадры «Закрытие рейса»
  real_*.png                — скриншоты F20 (сырые)
  real_*_deck.png           — те же без статус-бара и служебной плашки ROM
  board_components.png      — компонентный борд (фоны/эмблемы)
  preview/slide1..5.png     — превью слайдов (для быстрого просмотра)
```

## Как пересобрать

```bash
python3 -m venv .venv && .venv/bin/pip install pillow imageio-ffmpeg
.venv/bin/python doc/presentation-siyanie/make_video.py   # демо-ролик
.venv/bin/python doc/presentation-siyanie/make_loop.py    # фон обложки
```

PPTX:

```bash
.venv/bin/pip install python-pptx
.venv/bin/python doc/presentation-siyanie/make_pptx.py
```

PDF (HTML-версия) пересобирается через Chromium (Playwright):

```bash
.venv/bin/python -m playwright install chromium
# отрендерить index.html в PDF 1280×720 (print-стили внутри index.html)
```

## Источники

- Макет: `frontend/design/terminal/Сияние Pro/` (SVG-борды + анимированные SVG с CSS-таймингами).
- Реальные экраны: Feitian F20 (720×1280), приложение `ru.asop.terminal`.
- Демо-цифры на кадре закрытия — из реального прогона на терминале
  (7 проходов, 124 ₽ картой, 1 льготная, 16 минут в пути).
