"""어라운드뷰의 내 차 사진(초록 배경) → site/drive3d/cars/<차종>_hq_top.webp
python3 tools/drive3d/cut_top.py <원본.png> <차종> [지울 자리 x0,y0,x1,y1 ...]   지울 자리 = 엠블럼 · 글자(위아래 색으로 메운다)
거울을 뺀 차체 폭 비율을 찍는다 → view.js HQT"""
import sys
import numpy as np
from PIL import Image
from scipy import ndimage as N

src, name, *boxes = sys.argv[1:]
a = np.asarray(Image.open(src).convert("RGB")).astype(float) / 255
for b in boxes:
    x0, y0, x1, y1 = map(int, b.split(","))
    t = np.linspace(0, 1, y1 - y0)[:, None, None]
    top, bot = a[y0 - 3:y0, x0:x1].mean(0), a[y1:y1 + 3, x0:x1].mean(0)
    a[y0:y1, x0:x1] = top[None] * (1 - t) + bot[None] * t
r, g, b = a[..., 0], a[..., 1], a[..., 2]
over = g - np.maximum(r, b)                       # 초록이 남는 만큼
bg = N.gaussian_filter(np.where(over > 0.2, over, 0), 60) / np.maximum(N.gaussian_filter((over > 0.2).astype(float), 60), 1e-3)
al = np.clip(1 - over / np.maximum(bg * 0.8, 0.05), 0, 1)
al = np.where((g < 0.32) & (over > 0.05), np.minimum(al, np.clip(1 - over / 0.12, 0, 1)), al)
lab, n = N.label(al > 0.5)
main = N.binary_fill_holes(lab == 1 + np.argmax(N.sum(al > 0.5, lab, range(1, n + 1))))
inner = N.binary_erosion(main, iterations=4)
al = np.where(inner, 1, np.where(N.binary_dilation(main, iterations=2), al, 0))
rgb = a.copy(); rgb[..., 1] = np.minimum(g, np.maximum(r, b) + 0.004)   # 초록 물 빼기
ys, xs = np.where(al > 0.4); y0, y1, x0, x1 = ys.min(), ys.max() + 1, xs.min(), xs.max() + 1
w = (al > 0.5).sum(1)[y0:y1]; body = np.median(w[int(len(w) * .45):int(len(w) * .8)])
im = Image.fromarray((np.dstack([rgb, al])[y0:y1, x0:x1] * 255).round().astype("uint8"), "RGBA")
print(name, im.size, "폭 비율", round(body / (x1 - x0), 3), "가운데", round((xs.min() + xs.max()) / 2 - np.median(xs), 1))
im.resize((round(im.width * 1000 / im.height), 1000), Image.LANCZOS).save(f"site/drive3d/cars/{name}_hq_top.webp", quality=92, method=6)
