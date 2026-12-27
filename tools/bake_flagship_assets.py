#!/usr/bin/env python3
"""Offline baker for LuminaRead flagship pre-bundled assets (v3.2.23+):
1. High-resolution seamless paper textures (768x768 WebP, light/dark x 4 paper types)
2. Seamless natural wood bookshelf plank textures (512x128 WebP, light/dark)
3. Physical thin-film interference 1D spectral LUT (256x2 PNG, row 0=light, row 1=dark)
4. OpenCC phrase-level Simplified<->Traditional dictionaries (Apache-2.0 BYVoid/OpenCC)

All texture assets are 100% deterministically synthesized offline (zero copyright risk).
OpenCC dictionaries are downloaded from upstream BYVoid/OpenCC (Apache-2.0).
"""

from __future__ import annotations

import argparse
import gzip
import math
import os
import struct
import sys
import urllib.request
from pathlib import Path
from typing import Dict, List, Tuple

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

PROJECT_ROOT = Path(__file__).resolve().parent.parent
ASSETS_DIR = PROJECT_ROOT / "app" / "src" / "main" / "assets"
TEXTURES_DIR = ASSETS_DIR / "textures"
OPENCC_DIR = ASSETS_DIR / "opencc"

OPENCC_BASE_URLS = [
    "https://raw.githubusercontent.com/BYVoid/OpenCC/master/data/dictionary/",
    "https://gh-proxy.org/https://raw.githubusercontent.com/BYVoid/OpenCC/master/data/dictionary/",
    "https://cdn.jsdelivr.net/gh/BYVoid/OpenCC@master/data/dictionary/",
]


def _smoothstep(t: np.ndarray) -> np.ndarray:
    return t * t * (3.0 - 2.0 * t)


def seamless_value_noise(size: int, period: int, rng: np.random.Generator) -> np.ndarray:
    """Periodic 2D bicubic-like smooth value noise guaranteed 100% tileable at [0, size)."""
    grid = rng.uniform(-1.0, 1.0, (period, period)).astype(np.float32)
    coords = np.linspace(0.0, float(period), size, endpoint=False, dtype=np.float32)
    x0 = np.floor(coords).astype(np.int32) % period
    x1 = (x0 + 1) % period
    tx = _smoothstep(coords - np.floor(coords))

    # Broadcast 2D interpolation
    v00 = grid[np.ix_(x0, x0)]
    v10 = grid[np.ix_(x0, x1)]
    v01 = grid[np.ix_(x1, x0)]
    v11 = grid[np.ix_(x1, x1)]

    tx2 = tx[None, :]
    ty2 = tx[:, None]
    nx0 = v00 + (v10 - v00) * tx2
    nx1 = v01 + (v11 - v01) * tx2
    return nx0 + (nx1 - nx0) * ty2


def seamless_anisotropic_noise(
    h: int, w: int, period_y: int, period_x: int, rng: np.random.Generator
) -> np.ndarray:
    grid = rng.uniform(-1.0, 1.0, (period_y, period_x)).astype(np.float32)
    cy = np.linspace(0.0, float(period_y), h, endpoint=False, dtype=np.float32)
    cx = np.linspace(0.0, float(period_x), w, endpoint=False, dtype=np.float32)
    y0 = np.floor(cy).astype(np.int32) % period_y
    y1 = (y0 + 1) % period_y
    x0 = np.floor(cx).astype(np.int32) % period_x
    x1 = (x0 + 1) % period_x
    ty = _smoothstep(cy - np.floor(cy))[:, None]
    tx = _smoothstep(cx - np.floor(cx))[None, :]

    v00 = grid[np.ix_(y0, x0)]
    v10 = grid[np.ix_(y0, x1)]
    v01 = grid[np.ix_(y1, x0)]
    v11 = grid[np.ix_(y1, x1)]
    nx0 = v00 + (v10 - v00) * tx
    nx1 = v01 + (v11 - v01) * tx
    return nx0 + (nx1 - nx0) * ty


def shade_signed_rgba(
    field: np.ndarray,
    max_alpha: float,
    is_dark: bool,
    light_rgb: Tuple[int, int, int],
    dark_rgb: Tuple[int, int, int],
) -> np.ndarray:
    """Convert signed height/albedo field [-1..1] into premul-friendly straight RGBA."""
    clamped = np.clip(field, -1.0, 1.0)
    mag = np.abs(clamped)
    h, w = clamped.shape
    rgba = np.zeros((h, w, 4), dtype=np.uint8)

    pos = clamped >= 0.0
    neg = ~pos

    alpha = np.where(mag < 0.025, 0.0, mag * max_alpha)
    if not is_dark:
        alpha = np.where(pos, alpha * 0.86, alpha)
    alpha_u8 = np.clip(alpha, 0.0, 255.0).astype(np.uint8)

    r = np.where(pos, light_rgb[0], 10 if is_dark else dark_rgb[0]).astype(np.uint8)
    g = np.where(pos, light_rgb[1], 10 if is_dark else dark_rgb[1]).astype(np.uint8)
    b = np.where(pos, light_rgb[2], 14 if is_dark else dark_rgb[2]).astype(np.uint8)

    rgba[..., 0] = r
    rgba[..., 1] = g
    rgba[..., 2] = b
    rgba[..., 3] = alpha_u8
    return rgba


def _draw_seamless_fibers(
    img: Image.Image,
    count: int,
    length_range: Tuple[float, float],
    width_range: Tuple[float, float],
    is_dark: bool,
    rng: np.random.Generator,
    warm_dark_rgb: Tuple[int, int, int],
    warm_light_rgb: Tuple[int, int, int],
    alpha_range: Tuple[int, int],
) -> Image.Image:
    """Draw supersampled anti-aliased curved botanical fibers wrapped seamlessly."""
    size = img.size[0]
    scale = 2
    hi = size * scale
    overlay = Image.new("RGBA", (hi, hi), (0, 0, 0, 0))
    draw = ImageDraw.Draw(overlay)

    for i in range(count):
        x0 = float(rng.uniform(0, size))
        y0 = float(rng.uniform(0, size))
        length = float(rng.uniform(*length_range))
        angle = float(rng.uniform(0, 2.0 * math.pi))
        bend = float(rng.uniform(-0.32, 0.32) * length)
        w = max(1, int(round(float(rng.uniform(*width_range)) * scale)))
        is_bright = (i % 3 == 0)
        a = int(rng.integers(alpha_range[0], alpha_range[1]))
        rgb = warm_light_rgb if is_bright else warm_dark_rgb
        color = (rgb[0], rgb[1], rgb[2], a)

        # Sample 7 points along quadratic Bezier curve
        x2 = x0 + math.cos(angle) * length
        y2 = y0 + math.sin(angle) * length
        cx = (x0 + x2) * 0.5 - math.sin(angle) * bend
        cy = (y0 + y2) * 0.5 + math.cos(angle) * bend
        pts = []
        for k in range(8):
            t = k / 7.0
            mt = 1.0 - t
            px = mt * mt * x0 + 2 * mt * t * cx + t * t * x2
            py = mt * mt * y0 + 2 * mt * t * cy + t * t * y2
            pts.append((px, py))

        for ox in (-size, 0, size):
            for oy in (-size, 0, size):
                shifted = [((px + ox) * scale, (py + oy) * scale) for px, py in pts]
                xs = [p[0] for p in shifted]
                ys = [p[1] for p in shifted]
                if max(xs) < -4 or min(xs) > hi + 4 or max(ys) < -4 or min(ys) > hi + 4:
                    continue
                draw.line(shifted, fill=color, width=w, joint="curve")

    overlay_down = overlay.resize((size, size), Image.Resampling.LANCZOS)
    return Image.alpha_composite(img, overlay_down)


def bake_paper_textures() -> None:
    TEXTURES_DIR.mkdir(parents=True, exist_ok=True)
    size = 768
    y_idx = np.arange(size, dtype=np.float32)[:, None]
    x_idx = np.arange(size, dtype=np.float32)[None, :]
    two_pi = 2.0 * math.pi

    specs = [
        ("rice_paper", 101),
        ("cotton", 202),
        ("newsprint", 303),
        ("linen", 404),
    ]

    for name, seed_base in specs:
        for is_dark in (False, True):
            suffix = "dark" if is_dark else "light"
            rng = np.random.default_rng(seed_base + (997 if is_dark else 17))

            if name == "rice_paper":
                # 手工宣纸：细腻云浆多倍频 + 竹帘横纹 + 真实微弧植物纤维
                cloud = (
                    seamless_value_noise(size, 6, rng) * 0.42
                    + seamless_value_noise(size, 18, rng) * 0.25
                    + seamless_value_noise(size, 48, rng) * 0.16
                    + seamless_value_noise(size, 128, rng) * 0.08
                )
                # 768 / 12 = 64 exact laid lines, plus gentle chain lines horizontally
                laid = np.sin(y_idx * (two_pi * 64.0 / size)) * 0.24
                laid_wave = np.sin(y_idx * (two_pi * 12.0 / size)) * 0.09
                chain = np.exp(-((np.sin(x_idx * (math.pi * 12.0 / size))) ** 2) * 32.0) * 0.08
                field = (cloud + laid + laid_wave - chain) * 1.05
                rgba = shade_signed_rgba(
                    field,
                    max_alpha=82.0 if is_dark else 108.0,
                    is_dark=is_dark,
                    light_rgb=(255, 250, 236),
                    dark_rgb=(132, 108, 76),
                )
                img = Image.fromarray(rgba, mode="RGBA")
                img = _draw_seamless_fibers(
                    img,
                    count=420,
                    length_range=(18.0, 52.0),
                    width_range=(0.55, 1.25),
                    is_dark=is_dark,
                    rng=rng,
                    warm_dark_rgb=(156, 138, 112) if is_dark else (112, 88, 56),
                    warm_light_rgb=(242, 234, 218) if is_dark else (255, 252, 244),
                    alpha_range=(22, 54) if is_dark else (30, 68),
                )

            elif name == "cotton":
                # 进口重磅水彩/道林棉纸：立体柔绒浅凹纸齿 + 轻微斜光浮雕感
                h_map = (
                    seamless_value_noise(size, 8, rng) * 0.20
                    + seamless_value_noise(size, 36, rng) * 0.34
                    + seamless_value_noise(size, 96, rng) * 0.28
                    + seamless_value_noise(size, 192, rng) * 0.14
                )
                # 柔光斜向法线浮雕（左上 45° 漫反射）增强棉绒真实手感
                dx = np.roll(h_map, -1, axis=1) - np.roll(h_map, 1, axis=1)
                dy = np.roll(h_map, -1, axis=0) - np.roll(h_map, 1, axis=0)
                emboss = (dx * 0.7 + dy * 0.7) * 1.45
                field = (h_map * 1.12 + emboss * 0.55)
                rgba = shade_signed_rgba(
                    field,
                    max_alpha=86.0 if is_dark else 112.0,
                    is_dark=is_dark,
                    light_rgb=(255, 254, 248),
                    dark_rgb=(118, 108, 94),
                )
                img = Image.fromarray(rgba, mode="RGBA")

            elif name == "newsprint":
                # 复古轻型书纸/新闻纸：机械木浆细颗粒 + 温润岁月微斑 + 短木浆微丝
                base = (
                    seamless_value_noise(size, 10, rng) * 0.22
                    + seamless_value_noise(size, 64, rng) * 0.26
                    + seamless_value_noise(size, 192, rng) * 0.30
                    + rng.uniform(-0.34, 0.34, (size, size)).astype(np.float32)
                )
                field = base * 1.25
                rgba = shade_signed_rgba(
                    field,
                    max_alpha=88.0 if is_dark else 118.0,
                    is_dark=is_dark,
                    light_rgb=(248, 241, 224),
                    dark_rgb=(92, 82, 68),
                )
                img = Image.fromarray(rgba, mode="RGBA")
                img = _draw_seamless_fibers(
                    img,
                    count=480,
                    length_range=(3.5, 9.5),
                    width_range=(0.55, 1.05),
                    is_dark=is_dark,
                    rng=rng,
                    warm_dark_rgb=(194, 186, 170) if is_dark else (84, 74, 58),
                    warm_light_rgb=(228, 220, 204) if is_dark else (130, 118, 98),
                    alpha_range=(22, 48) if is_dark else (30, 60),
                )

            else:  # linen
                # 精装细亚麻织纹：真实经纬交叉编织立体浮雕 + 织线扭结自然感
                # 768 / 12 = 64 完整编织单元
                freq = two_pi * 64.0 / size
                warp = np.sin(x_idx * freq)
                weft = np.sin(y_idx * freq)
                weave = np.cos(x_idx * freq * 0.5) * np.cos(y_idx * freq * 0.5)
                thread_jitter = seamless_value_noise(size, 16, rng) * 0.16 + seamless_value_noise(size, 96, rng) * 0.12
                field = (warp * 0.34 + weft * 0.34 + weave * 0.44) * 1.15 + thread_jitter
                rgba = shade_signed_rgba(
                    field,
                    max_alpha=90.0 if is_dark else 120.0,
                    is_dark=is_dark,
                    light_rgb=(255, 253, 246),
                    dark_rgb=(108, 94, 76),
                )
                img = Image.fromarray(rgba, mode="RGBA")

            out_path = TEXTURES_DIR / f"paper_{name}_{suffix}.webp"
            img.save(out_path, format="WEBP", quality=86, method=6)
            print(f"[tex] Baked {out_path.name}: {out_path.stat().st_size / 1024:.1f} KB")


def bake_wood_plank_textures() -> None:
    """Bake 512x128 seamless horizontal wood plank textures (light oak & dark walnut)."""
    TEXTURES_DIR.mkdir(parents=True, exist_ok=True)
    w, h = 512, 128
    y = np.linspace(0.0, 1.0, h, endpoint=False, dtype=np.float32)[:, None]
    x = np.linspace(0.0, 1.0, w, endpoint=False, dtype=np.float32)[None, :]

    for is_dark in (False, True):
        rng = np.random.default_rng(707 if is_dark else 606)
        warp = (
            seamless_anisotropic_noise(h, w, 4, 4, rng) * 0.24
            + seamless_anisotropic_noise(h, w, 12, 6, rng) * 0.10
        )
        # Annual ring grain flowing horizontally with natural organic waviness
        ring_phase = (y * 14.0 + warp * 2.2) * (2.0 * math.pi)
        rings = np.sin(ring_phase) * 0.5 + 0.5
        rings = np.power(rings, 0.72)
        # Fine longitudinal wood pores / fibers
        pores = seamless_anisotropic_noise(h, w, 64, 10, rng) * 0.22 + seamless_anisotropic_noise(h, w, 96, 32, rng) * 0.10
        tone = np.clip(rings * 0.68 + 0.32 + pores * 0.45, 0.0, 1.0)

        # Subtle vertical bevel shading along plank depth
        bevel = 1.06 - 0.14 * y
        tone = np.clip(tone * bevel, 0.0, 1.0)

        if is_dark:
            # 北美黑胡桃实木（深棕暖调）
            low = np.array([46, 33, 25], dtype=np.float32)
            high = np.array([104, 77, 59], dtype=np.float32)
        else:
            # 温润北美白橡/蜂蜜浅木
            low = np.array([186, 146, 106], dtype=np.float32)
            high = np.array([242, 222, 194], dtype=np.float32)

        rgb = low[None, None, :] + (high - low)[None, None, :] * tone[..., None]
        # Subtle silk pore highlights
        pore_dark = np.clip(-pores - 0.14, 0.0, 1.0)[..., None]
        rgb = np.clip(rgb - pore_dark * (26.0 if is_dark else 34.0), 0.0, 255.0).astype(np.uint8)

        img = Image.fromarray(rgb, mode="RGB")
        suffix = "dark" if is_dark else "light"
        out_path = TEXTURES_DIR / f"wood_plank_{suffix}.webp"
        img.save(out_path, format="WEBP", quality=90, method=6)
        print(f"[tex] Baked {out_path.name}: {out_path.stat().st_size / 1024:.1f} KB")


def bake_thin_film_lut() -> None:
    """Bake 256x2 physical thin-film optical interference spectral LUT PNG.
    Row 0 = light mode deepened gemstone coating (deep ice-blue -> iris-violet -> pearl -> amber-gold).
    Row 1 = dark mode luminous crystal coating.
    """
    TEXTURES_DIR.mkdir(parents=True, exist_ok=True)
    width = 256
    u = np.linspace(0.0, 1.0, width, dtype=np.float32)

    def eval_curve(stops: List[Tuple[float, Tuple[int, int, int]]]) -> np.ndarray:
        row = np.zeros((width, 4), dtype=np.uint8)
        xs = np.array([s[0] for s in stops], dtype=np.float32)
        rs = np.array([s[1][0] for s in stops], dtype=np.float32)
        gs = np.array([s[1][1] for s in stops], dtype=np.float32)
        bs = np.array([s[1][2] for s in stops], dtype=np.float32)
        # Smooth cubic-like cosine interpolation between spectral knots
        r = np.interp(u, xs, rs)
        g = np.interp(u, xs, gs)
        b = np.interp(u, xs, bs)
        # Add subtle Airy thin-film harmonic ripple for real lens coating sheen
        airy = 0.045 * np.sin(u * 2.0 * math.pi * 2.5 - 0.6)
        row[:, 0] = np.clip(r * (1.0 + airy), 0, 255).astype(np.uint8)
        row[:, 1] = np.clip(g * (1.0 + airy * 0.6), 0, 255).astype(np.uint8)
        row[:, 2] = np.clip(b * (1.0 - airy * 0.5), 0, 255).astype(np.uint8)
        row[:, 3] = 255
        return row

    light_stops = [
        (0.00, (24, 114, 245)),   # 深冰晴蓝
        (0.24, (36, 127, 255)),   # 澄澈冰蓝
        (0.46, (110, 84, 240)),   # 深鸢尾蓝紫
        (0.62, (168, 120, 242)),  # 琉璃浅紫过渡
        (0.80, (228, 129, 46)),   # 琥珀琉璃金
        (1.00, (214, 112, 38)),   # 深暖琥珀
    ]
    dark_stops = [
        (0.00, (86, 184, 255)),
        (0.26, (112, 200, 255)),
        (0.48, (176, 148, 255)),
        (0.64, (220, 198, 255)),
        (0.82, (255, 192, 132)),
        (1.00, (255, 174, 108)),
    ]

    arr = np.zeros((2, width, 4), dtype=np.uint8)
    arr[0] = eval_curve(light_stops)
    arr[1] = eval_curve(dark_stops)
    out_path = TEXTURES_DIR / "optical_thin_film_lut.png"
    Image.fromarray(arr, mode="RGBA").save(out_path, format="PNG", optimize=True)
    print(f"[lut] Baked {out_path.name}: {out_path.stat().st_size} B")


def bake_backdrop_sky_grain() -> None:
    """Offline bake 512x512 seamless sky-grain paper backdrop textures (light/dark WebP) to replace runtime CPU loops."""
    TEXTURES_DIR.mkdir(parents=True, exist_ok=True)
    size = 512
    for is_dark in (False, True):
        suffix = "dark" if is_dark else "light"
        rng = np.random.default_rng(7711 if is_dark else 3317)
        fine = rng.uniform(0.0, 1.0, (size, size)).astype(np.float32)
        soft = seamless_value_noise(size, 24, rng) * 0.14 + seamless_value_noise(size, 64, rng) * 0.10
        grain = np.clip((fine - 0.48) * 1.92 + soft, 0.0, 1.0)
        alpha = np.where(grain > 0.04, 12.0 + grain * (36.0 if is_dark else 40.0), 0.0)
        rgba = np.zeros((size, size, 4), dtype=np.uint8)
        if is_dark:
            rgba[..., 0] = 244
            rgba[..., 1] = 248
            rgba[..., 2] = 255
        else:
            rgba[..., 0] = 43
            rgba[..., 1] = 36
            rgba[..., 2] = 29
        rgba[..., 3] = np.clip(alpha, 0.0, 56.0).astype(np.uint8)
        img = Image.fromarray(rgba, mode="RGBA")
        img = _draw_seamless_fibers(
            img,
            count=260,
            length_range=(10.0, 32.0),
            width_range=(0.55, 1.05),
            is_dark=is_dark,
            rng=rng,
            warm_dark_rgb=(218, 228, 244) if is_dark else (72, 58, 44),
            warm_light_rgb=(242, 248, 255) if is_dark else (106, 92, 74),
            alpha_range=(16, 30) if is_dark else (18, 34),
        )
        out_path = TEXTURES_DIR / f"backdrop_sky_grain_{suffix}.webp"
        img.save(out_path, format="WEBP", quality=90, method=6)
        print(f"[sky_grain] Baked {out_path.name}: {out_path.stat().st_size / 1024:.1f} KB")


def compile_opencc_bins_from_existing_gz() -> None:
    """Compile existing opencc/*.tsv.gz into zero-decompress compact binary .bin dictionaries."""
    OPENCC_DIR.mkdir(parents=True, exist_ok=True)
    for stem in ("st_phrases", "ts_phrases"):
        gz_path = OPENCC_DIR / f"{stem}.tsv.gz"
        if not gz_path.is_file():
            continue
        entries: List[Tuple[str, str]] = []
        max_key_len = 1
        with gzip.open(gz_path, "rt", encoding="utf-8") as f:
            for line in f:
                line = line.rstrip("\r\n")
                tab = line.find("\t")
                if tab <= 0 or tab >= len(line) - 1:
                    continue
                k = line[:tab]
                v = line[tab + 1 :]
                entries.append((k, v))
                if len(k) > max_key_len:
                    max_key_len = len(k)
        out_path = OPENCC_DIR / f"{stem}.bin"
        buf = bytearray()
        buf.extend(b"LOCC")
        buf.extend(struct.pack(">HIH", 1, len(entries), max_key_len))
        for k, v in entries:
            kb = k.encode("utf-8")
            vb = v.encode("utf-8")
            if len(kb) > 65535 or len(vb) > 65535:
                continue
            buf.extend(struct.pack(">HH", len(kb), len(vb)))
            buf.extend(kb)
            buf.extend(vb)
        out_path.write_bytes(buf)
        print(f"[opencc-bin] Compiled {out_path.name}: {len(entries):,} entries, {len(buf) / 1024:.1f} KB")


def _download_text(rel_name: str, opener: urllib.request.OpenerDirector) -> str:
    last_err = None
    for base in OPENCC_BASE_URLS:
        url = base + rel_name
        try:
            req = urllib.request.Request(
                url,
                headers={"User-Agent": "LuminaRead-AssetBaker/1.0"},
            )
            with opener.open(req, timeout=25) as resp:
                data = resp.read().decode("utf-8")
                if len(data) > 500:
                    print(f"[opencc] Downloaded {rel_name} ({len(data):,} chars) from {base}")
                    return data
        except Exception as exc:
            last_err = exc
    raise RuntimeError(f"Failed downloading OpenCC {rel_name}: {last_err}")


def _parse_opencc_tsv(text: str) -> Dict[str, str]:
    mapping: Dict[str, str] = {}
    for line in text.splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        parts = line.split("\t")
        if len(parts) < 2:
            continue
        key = parts[0]
        # OpenCC lists candidates separated by space; first candidate is primary standard form
        val = parts[1].split(" ")[0].strip()
        if key and val and key != val:
            mapping[key] = val
    return mapping


def _write_gz_tsv(path: Path, mapping: Dict[str, str]) -> None:
    lines = [f"{k}\t{v}\n" for k, v in sorted(mapping.items())]
    payload = "".join(lines).encode("utf-8")
    with gzip.open(path, "wb", compresslevel=9) as f:
        f.write(payload)
    print(
        f"[opencc] Wrote {path.name}: {len(mapping):,} entries, "
        f"{path.stat().st_size / 1024:.1f} KB gz ({len(payload) / 1024:.1f} KB raw)"
    )


def bake_opencc_dicts() -> None:
    OPENCC_DIR.mkdir(parents=True, exist_ok=True)
    proxies = urllib.request.getproxies()
    opener = urllib.request.build_opener(urllib.request.ProxyHandler(proxies))

    st_chars = _parse_opencc_tsv(_download_text("STCharacters.txt", opener))
    st_phrases = _parse_opencc_tsv(_download_text("STPhrases.txt", opener))
    ts_chars = _parse_opencc_tsv(_download_text("TSCharacters.txt", opener))
    ts_phrases = _parse_opencc_tsv(_download_text("TSPhrases.txt", opener))
    tw_variants = _parse_opencc_tsv(_download_text("TWVariants.txt", opener))
    hk_variants = _parse_opencc_tsv(_download_text("HKVariants.txt", opener))

    # Build unified S->T dictionary (phrases override characters; normalize common TW/HK idioms cleanly)
    st_merged: Dict[str, str] = {}
    st_merged.update(st_chars)
    st_merged.update(st_phrases)

    # Build unified T->S dictionary (also map TW/HK variant chars to simplified equivalents)
    ts_merged: Dict[str, str] = {}
    # Fold TWVariants & HKVariants into T->S so regional traditional texts convert cleanly
    for variant_map in (tw_variants, hk_variants):
        for std_t, var_t in variant_map.items():
            # var_t -> std_t -> simplified
            simp = ts_chars.get(std_t, std_t)
            if var_t and simp and var_t != simp and var_t not in ts_chars:
                ts_merged[var_t] = simp
    ts_merged.update(ts_chars)
    ts_merged.update(ts_phrases)

    # Ensure identity guard phrases for classic ambiguity cases (e.g., 皇后 stays 皇后 in S->T)
    for guard in ("皇后", "太后", "母后", "王后", "天后", "后宫", "后妃"):
        st_merged[guard] = guard

    _write_gz_tsv(OPENCC_DIR / "st_phrases.tsv.gz", st_merged)
    _write_gz_tsv(OPENCC_DIR / "ts_phrases.tsv.gz", ts_merged)


def main() -> int:
    parser = argparse.ArgumentParser(description="Bake LuminaRead offline flagship assets.")
    parser.add_argument("--textures", action="store_true")
    parser.add_argument("--opencc", action="store_true")
    parser.add_argument("--v330", action="store_true")
    parser.add_argument("--all", action="store_true")
    args = parser.parse_args()
    if args.v330:
        bake_backdrop_sky_grain()
        compile_opencc_bins_from_existing_gz()
        return 0
    run_all = args.all or (not args.textures and not args.opencc)
    if run_all or args.textures:
        bake_paper_textures()
        bake_wood_plank_textures()
        bake_thin_film_lut()
        bake_backdrop_sky_grain()
    if run_all or args.opencc:
        bake_opencc_dicts()
        compile_opencc_bins_from_existing_gz()
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
