"""Genera res/drawable/bandera_xx.xml (banderas simplificadas en vector).

Uso:  python3 herramientas/generar_banderas.py app/src/main/res/drawable
"""
import math, os, sys
OUT = sys.argv[1]
W, H = 30, 20

def rect(x, y, w, h, c): return (f"M{x:g},{y:g}h{w:g}v{h:g}h{-w:g}z", c)
def poly(pts, c): return ("M" + "L".join(f"{x:.2f},{y:.2f}" for x, y in pts) + "Z", c)
def circ(cx, cy, r, c): return (f"M{cx-r:.2f},{cy:.2f}a{r:.2f},{r:.2f} 0 1,0 {2*r:.2f},0a{r:.2f},{r:.2f} 0 1,0 {-2*r:.2f},0z", c)
def star(cx, cy, r, c, rot=-90):
    pts = []
    for i in range(10):
        rr = r if i % 2 == 0 else r * 0.4
        a = math.radians(rot + i * 36)
        pts.append((cx + rr * math.cos(a), cy + rr * math.sin(a)))
    return poly(pts, c)
def hstripes(cols, weights=None):
    weights = weights or [1] * len(cols); t = sum(weights); y = 0; out = []
    for c, w in zip(cols, weights):
        h = H * w / t; out.append(rect(0, y, W, h + 0.01, c)); y += h
    return out
def vstripes(cols, weights=None):
    weights = weights or [1] * len(cols); t = sum(weights); x = 0; out = []
    for c, w in zip(cols, weights):
        ww = W * w / t; out.append(rect(x, 0, ww + 0.01, H, c)); x += ww
    return out

WH = "#FFFFFF"
F = {}
F["cl"] = [rect(0, 0, W, H, WH), rect(0, 10, W, 10, "#D52B1E"), rect(0, 0, 10, 10, "#0039A6"), star(5, 5, 3, WH)]
F["ar"] = hstripes(["#74ACDF", WH, "#74ACDF"]) + [circ(15, 10, 2.2, "#F6B40E")]
F["mx"] = vstripes(["#006847", WH, "#CE1126"]) + [circ(15, 10, 2.2, "#8C5A2B")]
F["pe"] = vstripes(["#D91023", WH, "#D91023"])
F["co"] = hstripes(["#FCD116", "#003893", "#CE1126"], [2, 1, 1])
F["ec"] = hstripes(["#FFDD00", "#034EA2", "#ED1C24"], [2, 1, 1]) + [circ(15, 10, 2.4, "#8C5A2B")]
F["es"] = hstripes(["#AA151B", "#F1BF00", "#AA151B"], [1, 2, 1]) + [rect(6, 8, 3, 4, "#AA151B")]
us = []
for i in range(13): us.append(rect(0, i * H / 13, W, H / 13 + 0.01, "#B22234" if i % 2 == 0 else WH))
us.append(rect(0, 0, 12, H * 7 / 13, "#3C3B6E"))
for r in range(4):
    for k in range(5): us.append(circ(1.4 + k * 2.3, 1.4 + r * 2.5, 0.45, WH))
F["us"] = us
ve = hstripes(["#FFCC00", "#00247D", "#CF142B"])
for i in range(8):
    a = math.radians(200 + i * 20); ve.append(star(15 + 4.2 * math.cos(a), 12.2 + 4.2 * math.sin(a), 0.8, WH))
F["ve"] = ve
F["py"] = hstripes(["#D52B1E", WH, "#0038A8"]) + [circ(15, 10, 2, "#FFD100"), circ(15, 10, 1.3, WH)]
uy = []
for i in range(9): uy.append(rect(0, i * H / 9, W, H / 9 + 0.01, WH if i % 2 == 0 else "#0038A8"))
uy += [rect(0, 0, 11, H * 5 / 9, WH), circ(5.5, 5.5, 3, "#FCD116")]
F["uy"] = uy
F["bo"] = hstripes(["#D52B1E", "#F9E300", "#007934"])
F["br"] = [rect(0, 0, W, H, "#009C3B"), poly([(15, 2.5), (27, 10), (15, 17.5), (3, 10)], "#FFDF00"), circ(15, 10, 4.3, "#002776")]
F["cr"] = hstripes(["#002B7F", WH, "#CE1126", WH, "#002B7F"], [1, 1, 2, 1, 1])
F["do"] = [rect(0, 0, W, H, WH), rect(0, 0, 13, 8.5, "#002D62"), rect(17, 11.5, 13, 8.5, "#002D62"),
           rect(17, 0, 13, 8.5, "#CE1126"), rect(0, 11.5, 13, 8.5, "#CE1126")]
F["gt"] = vstripes(["#4997D0", WH, "#4997D0"]) + [circ(15, 10, 2, "#6AA84F")]
F["hn"] = hstripes(["#0073CF", WH, "#0073CF"]) + [star(15, 10, 1.2, "#0073CF"), star(10, 8, 1.2, "#0073CF"),
          star(20, 8, 1.2, "#0073CF"), star(10, 12, 1.2, "#0073CF"), star(20, 12, 1.2, "#0073CF")]
F["sv"] = hstripes(["#0F47AF", WH, "#0F47AF"]) + [circ(15, 10, 1.8, "#C8A951")]
F["ni"] = hstripes(["#0067C6", WH, "#0067C6"]) + [poly([(15, 7.8), (17.2, 11.6), (12.8, 11.6)], "#3A9D23")]
F["pa"] = [rect(0, 0, W, H, WH), rect(15, 0, 15, 10, "#DA121A"), rect(0, 10, 15, 10, "#072357"),
           star(7.5, 5, 2.6, "#072357"), star(22.5, 15, 2.6, "#DA121A")]
pr = []
for i in range(5): pr.append(rect(0, i * 4, W, 4.01, "#ED0000" if i % 2 == 0 else WH))
pr += [poly([(0, 0), (13, 10), (0, 20)], "#0050F0"), star(4.5, 10, 2.6, WH)]
F["pr"] = pr
cu = []
for i in range(5): cu.append(rect(0, i * 4, W, 4.01, "#002A8F" if i % 2 == 0 else WH))
cu += [poly([(0, 0), (13, 10), (0, 20)], "#CB1515"), star(4.5, 10, 2.6, WH)]
F["cu"] = cu
F["pt"] = vstripes(["#006600", "#FF0000"], [2, 3]) + [circ(12, 10, 3.2, "#FFE900"), circ(12, 10, 2, "#FF0000")]
F["ca"] = vstripes(["#D52B1E", WH, "#D52B1E"], [1, 2, 1]) + [poly([(15, 4.5), (17.5, 9), (20, 8.5), (17, 13.5), (15.6, 13.5), (15.6, 16), (14.4, 16), (14.4, 13.5), (13, 13.5), (10, 8.5), (12.5, 9)], "#D52B1E")]
F["gb"] = [rect(0, 0, W, H, "#012169"), poly([(0, 0), (3, 0), (30, 18), (30, 20), (27, 20), (0, 2)], WH),
           poly([(30, 0), (27, 0), (0, 18), (0, 20), (3, 20), (30, 2)], WH), rect(12, 0, 6, 20, WH), rect(0, 7, 30, 6, WH),
           rect(13.2, 0, 3.6, 20, "#C8102E"), rect(0, 8.2, 30, 3.6, "#C8102E")]
F["it"] = vstripes(["#009246", WH, "#CE2B37"])
F["fr"] = vstripes(["#0055A4", WH, "#EF4135"])
F["de"] = hstripes(["#000000", "#DD0000", "#FFCE00"])

os.makedirs(OUT, exist_ok=True)
for code, capas in F.items():
    paths = "\n".join(f'        <path android:fillColor="{c}" android:pathData="{d}" />' for d, c in capas)
    xml = f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Bandera simplificada ({code.upper()}): generada por herramientas, se muestra junto a Boxi. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="30dp"
    android:height="20dp"
    android:viewportWidth="30"
    android:viewportHeight="20">
    <group>
        <clip-path android:pathData="M2,0h26a2,2 0 0,1 2,2v16a2,2 0 0,1 -2,2h-26a2,2 0 0,1 -2,-2v-16a2,2 0 0,1 2,-2z" />
{paths}
        <!-- brillo metálico -->
        <path android:fillColor="#33FFFFFF" android:pathData="M0,0h30v6c-10,2 -20,2 -30,0z" />
    </group>
</vector>
'''
    open(os.path.join(OUT, f"bandera_{code}.xml"), "w").write(xml)
print(len(F), "banderas")
