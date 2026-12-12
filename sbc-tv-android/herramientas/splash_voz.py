"""Pantalla de apertura de SBC TV Voz: Boxi en modo inclusión.

Arma las dos imágenes (horizontal 1600x900 y vertical 1080x1920) con la mascota de siempre, un distintivo
de accesibilidad en el pecho, ondas de sonido junto a la oreja y el texto de la app. Se guardan en
app/src/voz/res/drawable-nodpi/ con los mismos nombres de la apertura de SBC TV, así solo SBC TV Voz las usa.

Uso:  python3 herramientas/splash_voz.py
"""
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter, ImageFont

RAIZ = Path(__file__).resolve().parent.parent
MASCOTA = RAIZ / "app/src/main/res/drawable-nodpi/mascota.webp"
SALIDA = RAIZ / "app/src/voz/res/drawable-nodpi"
FUENTES = Path("/usr/share/fonts/truetype/google-fonts")

AZUL = (53, 182, 255)
AZUL_OSCURO = (21, 101, 216)
BLANCO = (255, 255, 255)


def fuente(nombre: str, tam: int) -> ImageFont.FreeTypeFont:
    return ImageFont.truetype(str(FUENTES / nombre), tam)


def fondo(w: int, h: int) -> Image.Image:
    """Degradado azul noche con destellos de luz (dibujados chicos y ampliados: más liviano)."""
    chico = Image.new("RGB", (w // 4, h // 4))
    d = ImageDraw.Draw(chico)
    for y in range(h // 4):
        t = y / (h // 4)
        d.line([(0, y), (w // 4, y)], fill=(int(4 + 8 * t), int(10 + 30 * t), int(30 + 80 * t)))
    luz = Image.new("RGBA", chico.size, (0, 0, 0, 0))
    dl = ImageDraw.Draw(luz)
    cw, ch = chico.size
    for i, (a, b, ancho) in enumerate([((-0.1, 0.25), (1.1, -0.05), 3), ((-0.1, 0.95), (1.1, 0.55), 2), ((0.3, 1.1), (1.1, 0.75), 2)]):
        dl.line([(a[0] * cw, a[1] * ch), (b[0] * cw, b[1] * ch)], fill=AZUL + (170,), width=ancho)
    luz = luz.filter(ImageFilter.GaussianBlur(3))
    chico = Image.alpha_composite(chico.convert("RGBA"), luz)
    # Halo detrás de Boxi y del texto.
    halo = Image.new("RGBA", chico.size, (0, 0, 0, 0))
    ImageDraw.Draw(halo).ellipse([cw * 0.05, ch * 0.15, cw * 0.55, ch * 0.95], fill=(30, 120, 255, 70))
    chico = Image.alpha_composite(chico, halo.filter(ImageFilter.GaussianBlur(25)))
    return chico.resize((w, h), Image.BICUBIC)


def accesibilidad(diam: int) -> Image.Image:
    """Distintivo de accesibilidad universal (figura con brazos abiertos en un círculo), con brillo."""
    s = 4  # se dibuja grande y se reduce: bordes suaves
    D = diam * s
    im = Image.new("RGBA", (D, D), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    d.ellipse([0, 0, D - 1, D - 1], fill=AZUL_OSCURO + (255,))
    d.ellipse([D * 0.04, D * 0.04, D * 0.96, D * 0.96], fill=(10, 40, 110, 255), outline=BLANCO, width=int(D * 0.05))
    c = D / 2
    g = int(D * 0.065)  # grosor de las líneas
    d.ellipse([c - D * 0.07, D * 0.17, c + D * 0.07, D * 0.31], fill=BLANCO)  # cabeza
    d.line([(D * 0.25, D * 0.40), (D * 0.75, D * 0.40)], fill=BLANCO, width=g)  # brazos
    d.line([(c, D * 0.38), (c, D * 0.58)], fill=BLANCO, width=g)  # cuerpo
    d.line([(c, D * 0.56), (D * 0.36, D * 0.80)], fill=BLANCO, width=g)  # piernas
    d.line([(c, D * 0.56), (D * 0.64, D * 0.80)], fill=BLANCO, width=g)
    im = im.resize((diam, diam), Image.LANCZOS)
    brillo = Image.new("RGBA", (int(diam * 1.6), int(diam * 1.6)), (0, 0, 0, 0))
    m = int(diam * 0.3)
    ImageDraw.Draw(brillo).ellipse([m, m, m + diam, m + diam], fill=AZUL + (200,))
    brillo = brillo.filter(ImageFilter.GaussianBlur(diam * 0.12))
    brillo.alpha_composite(im, (m, m))
    return brillo


def ondas(tam: int) -> Image.Image:
    """Tres arcos de sonido (Boxi escucha)."""
    s = 4
    T = tam * s
    im = Image.new("RGBA", (T, T), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    for i, r in enumerate((0.3, 0.6, 0.9)):
        caja = [T * (0.5 - r) - T * 0.5, T * (0.5 - r), T * (0.5 + r) - T * 0.5, T * (0.5 + r)]
        d.arc(caja, -40, 40, fill=AZUL + (255 - i * 60,), width=int(T * 0.07))
    im = im.resize((tam, tam), Image.LANCZOS)
    brillo = im.filter(ImageFilter.GaussianBlur(tam * 0.06))
    return Image.alpha_composite(brillo, im)


def pastilla(texto: str, f: ImageFont.FreeTypeFont, relleno, borde, color=BLANCO) -> Image.Image:
    x0, y0, x1, y1 = f.getbbox(texto)
    pw, ph = int(f.size * 0.9), int(f.size * 0.45)
    w, h = x1 - x0 + pw * 2, y1 - y0 + ph * 2
    s = 3
    im = Image.new("RGBA", (w * s, h * s), (0, 0, 0, 0))
    ImageDraw.Draw(im).rounded_rectangle([0, 0, w * s - 1, h * s - 1], radius=h * s // 2, fill=relleno, outline=borde, width=3 * s)
    im = im.resize((w, h), Image.LANCZOS)
    ImageDraw.Draw(im).text((pw - x0, ph - y0), texto, font=f, fill=color)
    return im


def boxi(alto: int) -> tuple[Image.Image, float]:
    m = Image.open(MASCOTA).convert("RGBA")
    k = alto / m.height
    return m.resize((int(m.width * k), alto), Image.LANCZOS), k


def decorar_boxi(lienzo: Image.Image, x: int, y: int, alto: int):
    """Boxi con el distintivo de accesibilidad en el pecho (sobre la credencial) y ondas junto a la oreja."""
    b, k = boxi(alto)
    sombra = Image.new("RGBA", lienzo.size, (0, 0, 0, 0))
    sombra.alpha_composite(b, (x, y))
    sombra = sombra.filter(ImageFilter.GaussianBlur(alto * 0.03))
    lienzo.alpha_composite(Image.eval(sombra, lambda v: v // 2))
    lienzo.alpha_composite(b, (x, y))
    # Credencial del pecho en la mascota original: centro ~ (250, 410), oreja derecha ~ (400, 180).
    dist = accesibilidad(int(115 * k))
    lienzo.alpha_composite(dist, (int(x + 250 * k - dist.width / 2), int(y + 410 * k - dist.height / 2)))
    o = ondas(int(130 * k))
    lienzo.alpha_composite(o, (int(x + 440 * k), int(y + 175 * k - o.height / 2)))


def horizontal():
    w, h = 1600, 900
    im = fondo(w, h).convert("RGBA")
    decorar_boxi(im, 40, 50, 830)
    d = ImageDraw.Draw(im)
    x = 720
    pill = pastilla("MODO INCLUSIÓN", fuente("Poppins-Bold.ttf", 34), (21, 101, 216, 235), AZUL + (255,))
    im.alpha_composite(pill, (x, 190))
    t1 = fuente("Poppins-Bold.ttf", 128)
    d.text((x, 285), "SBC TV", font=t1, fill=BLANCO)
    ancho = d.textlength("SBC TV ", font=t1)
    d.text((x + ancho, 285), "Voz", font=t1, fill=AZUL)
    f2 = fuente("Poppins-Medium.ttf", 40)
    d.text((x + 4, 470), "Para personas no videntes", font=f2, fill=(220, 235, 255))
    d.text((x + 4, 520), "o con baja visión", font=f2, fill=(220, 235, 255))
    d.text((x + 4, 590), "Todo se escucha y se maneja con la voz.", font=fuente("Poppins-Regular.ttf", 30), fill=(160, 190, 230))
    aviso = pastilla("Versión en desarrollo · ayúdanos a mejorarla", fuente("Poppins-Medium.ttf", 28),
                     (255, 255, 255, 28), (255, 255, 255, 120))
    im.alpha_composite(aviso, (x, 690))
    return im.convert("RGB")


def vertical():
    w, h = 1080, 1920
    im = fondo(w, h).convert("RGBA")
    # El celular recorta los costados (pantallas más alargadas): todo queda entre x≈120 y x≈960.
    decorar_boxi(im, 160, 170, 1000)
    d = ImageDraw.Draw(im)

    def centrado(y, texto, f, color):
        d.text(((w - d.textlength(texto, font=f)) / 2, y), texto, font=f, fill=color)

    pill = pastilla("MODO INCLUSIÓN", fuente("Poppins-Bold.ttf", 40), (21, 101, 216, 235), AZUL + (255,))
    im.alpha_composite(pill, ((w - pill.width) // 2, 1220))
    t1 = fuente("Poppins-Bold.ttf", 122)
    a1, a2 = d.textlength("SBC TV ", font=t1), d.textlength("Voz", font=t1)
    x = (w - a1 - a2) / 2
    d.text((x, 1310), "SBC TV", font=t1, fill=BLANCO)
    d.text((x + a1, 1310), "Voz", font=t1, fill=AZUL)
    f2 = fuente("Poppins-Medium.ttf", 44)
    centrado(1520, "Para personas no videntes", f2, (220, 235, 255))
    centrado(1580, "o con baja visión", f2, (220, 235, 255))
    aviso = pastilla("Versión en desarrollo · ayúdanos a mejorarla", fuente("Poppins-Medium.ttf", 28),
                     (255, 255, 255, 28), (255, 255, 255, 120))
    im.alpha_composite(aviso, ((w - aviso.width) // 2, 1700))
    return im.convert("RGB")


if __name__ == "__main__":
    SALIDA.mkdir(parents=True, exist_ok=True)
    horizontal().save(SALIDA / "splash_arte.webp", quality=86, method=6)
    vertical().save(SALIDA / "splash_vertical.webp", quality=86, method=6)
    print("Listo:", SALIDA)
