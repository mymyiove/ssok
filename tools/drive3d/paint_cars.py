"""흰 내 차 사진에 색을 입힌다(PM 2026-12-28 차 색 고르기). 밝고 색이 없는 면(도장)만 물들이고 유리 · 휠 · 번호판은 그대로 둔다.
쓰는 법: python3 tools/drive3d/paint_cars.py   → site/drive3d/cars/<차>_{hq_side,hq_top,pv_own}_<색>.webp"""
import numpy as np
from concurrent.futures import ProcessPoolExecutor
from PIL import Image
from scipy import ndimage as N
D = "site/drive3d/cars/"
COL = {"black": (26, 28, 31), "blue": (28, 62, 112), "red": (128, 22, 28)}
def job(a):
    car, v, name = a; im = Image.open(f"{D}{car}_{v}.webp").convert("RGBA"); p = np.asarray(im).astype(np.float32) / 255; rgb = p[..., :3]
    mx = rgb.max(-1); mn = rgb.min(-1); sat = (mx - mn) / np.maximum(mx, 1e-3); m = np.clip((mx - .36) / .22, 0, 1) * np.clip((.30 - sat) / .12, 0, 1)
    if v != "pv_own":   # 큰 사진은 작은 조각(휠 살 · 번호판 · 글자)을 뺀다
        lab, n = N.label(m > .5); idx = range(1, n + 1); ar = N.sum(m > .5, lab, idx); cy = np.array([c[0] for c in N.center_of_mass(m > .5, lab, idx)]) / m.shape[0]
        keep = np.isin(lab, 1 + np.where((ar > .0045 * m.size) | (cy < (.6 if v == "hq_side" else .93)))[0]); m = m * N.binary_dilation(keep, iterations=3)
    m = N.gaussian_filter(m, .7)[..., None]; L = rgb.mean(-1)[..., None]; t = np.array(COL[name], np.float32) / 255
    o = t * np.clip(L / .90, 0, 1.12) ** 1.25 + np.clip((L - .90) / .10, 0, 1) * .16; out = rgb * (1 - m) + np.clip(o, 0, 1) * m
    Image.fromarray((np.dstack([out, p[..., 3]]) * 255).round().astype("uint8"), "RGBA").save(f"{D}{car}_{v}_{name}.webp", quality=70 if v == "pv_own" else 90, alpha_quality=80, method=4)
if __name__ == "__main__":
    with ProcessPoolExecutor(3) as ex: list(ex.map(job, [(c, v, n) for c in ("avante", "grandeur", "tucson") for v in ("hq_side", "hq_top", "pv_own") for n in COL]))
