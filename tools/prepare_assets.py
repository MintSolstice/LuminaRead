#!/usr/bin/env python3
"""Prepare and verify offline dictionary and font assets for LuminaRead.

Usage:
    python tools/prepare_assets.py --verify-dicts
    python tools/prepare_assets.py --download-fonts
    python tools/prepare_assets.py --verify-fonts
    python tools/prepare_assets.py --all
"""

from __future__ import annotations

import argparse
import gzip
import json
import os
import shutil
import sqlite3
import struct
import sys
import tempfile
import urllib.error
import urllib.request
import zipfile
from pathlib import Path
from typing import Dict, List, Optional, Set, Tuple

PROJECT_ROOT = Path(__file__).resolve().parent.parent
ASSETS_DIR = PROJECT_ROOT / "app" / "src" / "main" / "assets"
DICT_DIR = ASSETS_DIR / "dict"
FONTS_DIR = ASSETS_DIR / "fonts"
MANIFEST_PATH = FONTS_DIR / "fonts_manifest.json"

SRC_DICT_DIR = Path(os.environ["LUMINAREAD_DICT_SRC"]) if os.environ.get("LUMINAREAD_DICT_SRC") else None

DICT_CHECKS = {
    "ecdict.db.gz": ["dict", "zh_idx"],
    "hanzi_dict.db.gz": ["hanzi", "ci", "idiom"],
}

FONT_SPECS = [
    {
        "id": "lxgw_wenkai",
        "displayName": "霞鹜文楷",
        "subtitle": "温润手写楷风 · 轻松久读",
        "fileName": "lxgw_wenkai.ttf",
        "license": "SIL OFL 1.1",
        "category": "kaiti",
        "github_repo": "lxgw/LxgwWenKai-Lite",
        "asset_candidates": ["LXGWWenKaiLite-Regular.ttf"],
        "direct_urls": [
            "https://github.com/lxgw/LxgwWenKai-Lite/releases/latest/download/LXGWWenKaiLite-Regular.ttf",
        ],
    },
    {
        "id": "noto_serif_sc",
        "displayName": "思源宋体",
        "subtitle": "经典出版纸书 · 文学长篇",
        "fileName": "noto_serif_sc.otf",
        "license": "SIL OFL 1.1",
        "category": "serif",
        "github_repo": None,
        "asset_candidates": [],
        "direct_urls": [
            "https://raw.githubusercontent.com/notofonts/noto-cjk/main/Serif/SubsetOTF/SC/NotoSerifSC-Regular.otf",
            "https://github.com/notofonts/noto-cjk/raw/main/Serif/SubsetOTF/SC/NotoSerifSC-Regular.otf",
            "https://cdn.jsdelivr.net/gh/notofonts/noto-cjk@main/Serif/SubsetOTF/SC/NotoSerifSC-Regular.otf",
        ],
    },
    {
        "id": "noto_sans_sc",
        "displayName": "思源黑体",
        "subtitle": "现代极简无衬线 · 清爽锐利",
        "fileName": "noto_sans_sc.otf",
        "license": "SIL OFL 1.1",
        "category": "sans",
        "github_repo": None,
        "asset_candidates": [],
        "direct_urls": [
            "https://raw.githubusercontent.com/notofonts/noto-cjk/main/Sans/SubsetOTF/SC/NotoSansSC-Regular.otf",
            "https://github.com/notofonts/noto-cjk/raw/main/Sans/SubsetOTF/SC/NotoSansSC-Regular.otf",
            "https://cdn.jsdelivr.net/gh/notofonts/noto-cjk@main/Sans/SubsetOTF/SC/NotoSansSC-Regular.otf",
        ],
    },
    {
        "id": "chill_round",
        "displayName": "寒蝉全圆体",
        "subtitle": "柔和治愈圆体 · 轻快护眼",
        "fileName": "chill_round.ttf",
        "license": "SIL OFL 1.1",
        "category": "rounded",
        "github_repo": "Warren2060/ChillRound",
        "asset_candidates": ["ChillRoundM.ttf", "ChillRoundM_v1.805.zip"],
        "direct_urls": [
            "https://github.com/Warren2060/ChillRound/releases/download/v1.805/ChillRoundM_v1.805.zip",
        ],
        "fallback": {
            "id": "zcool_qingke",
            "displayName": "站酷庆科黄油体",
            "subtitle": "圆润几何现代风 · 清爽俏皮",
            "fileName": "zcool_qingke.ttf",
            "license": "SIL OFL 1.1",
            "category": "rounded",
            "direct_urls": [
                "https://raw.githubusercontent.com/google/fonts/main/ofl/zcoolqingkehuangyou/ZCOOLQingKeHuangYou-Regular.ttf",
                "https://cdn.jsdelivr.net/gh/google/fonts@main/ofl/zcoolqingkehuangyou/ZCOOLQingKeHuangYou-Regular.ttf",
            ],
        },
    },
    {
        "id": "lxgw_marker_gothic",
        "displayName": "霞鹜漫黑",
        "subtitle": "灵动手绘漫黑 · 轻漫随笔",
        "fileName": "lxgw_marker_gothic.ttf",
        "license": "SIL OFL 1.1",
        "category": "marker",
        "github_repo": "lxgw/LxgwMarkerGothic",
        "asset_candidates": ["LXGWMarkerGothic-Regular.ttf", "LxgwMarkerGothic-v1.016.zip"],
        "direct_urls": [
            "https://github.com/lxgw/LxgwMarkerGothic/releases/download/v1.016/LxgwMarkerGothic-v1.016.zip",
        ],
        "fallback": {
            "id": "yozai_regular",
            "displayName": "悠哉字体",
            "subtitle": "活泼手写体 · 轻松日记随笔",
            "fileName": "yozai_regular.ttf",
            "license": "SIL OFL 1.1",
            "category": "marker",
            "github_repo": "lxgw/yozai-font",
            "asset_candidates": ["Yozai-Regular.ttf"],
            "direct_urls": [
                "https://github.com/lxgw/yozai-font/releases/download/v0.868/Yozai-Regular.ttf",
            ],
        },
    },
]

MIRROR_PREFIXES = [
    "",
    "https://ghfast.top/",
    "https://gh-proxy.com/",
]

VALID_MAGICS = {
    b"\x00\x01\x00\x00": "TTF (0x00010000)",
    b"OTTO": "OTF/CFF (OTTO)",
    b"true": "TTF (true)",
    b"ttcf": "TTC (ttcf)",
}

# Representative Simplified Chinese characters + novel punctuation + ASCII
TEST_SC_CHARS = (
    "的一是在不了有和人这中大为上个国我以要他时来用们生到作地于出就分对成会可主发年动同工也能下过子说"
    "产种面而方后多定行学法所民得经十三之进着等部度家电力里如水化高自二理起小物现实加量都两体制机当"
    "使点从业本去把性好应开它合还因由其些然前外天政四日那社义事平形相全表间样与关各重新线内数正心反"
    "你明看原又么利比或但质气第向道命此变条只没结解问意建月公无系军很情者最立代想已通并提直题党程展"
    "五果料象员革位入常文总次品式活设及管特件长求老头基资边流路级少图山统接知较将组见计别她手角期根"
    "论运农指几九区强放决西被干做必战先回则任取完据处理世光门即保治北造百规热领七海口东导器压志金增"
    "争济阶油思术极交受联什认六共权收证改清己美再采转更单风切打白教速花带安场身车例真务具万每目至达"
    "走积示议声报斗类八离华名确才科张信马节话米整空元况今集温传土许步群广石记需段研界拉林律叫且究观"
    "越织装影算低持音众书布复容儿须际商非验连断深难近矿千周委素技备半办青省列习响约支般史感劳便团往"
    "酸历市克何除消构府称太准精值号率族维划选标写存候毛亲快效斯院查江型眼王按格养易置派层片始却专状"
    "育厂京识适属圆包火住调满县局照参红细引听该铁价严"
    "龙凤剑雪梅竹兰菊云霞雾露霜风雷电雨山川湖海江河溪泉林涛松柏杨柳琴棋书画诗词歌赋"
    "阅读小说章节书页墨纸夜灯窗茶梦忆旅影风华归途拾光"
)
TEST_PUNCT = "，。！？；：“”‘’—…《》（）·、【】"
TEST_ASCII = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz"


def build_opener() -> urllib.request.OpenerDirector:
    proxies = urllib.request.getproxies()
    print(f"[net] Detected system proxies: {proxies}")
    proxy_handler = urllib.request.ProxyHandler(proxies)
    return urllib.request.build_opener(proxy_handler)


def copy_dicts_if_needed() -> None:
    if SRC_DICT_DIR is None:
        return
    DICT_DIR.mkdir(parents=True, exist_ok=True)
    for filename in DICT_CHECKS:
        dst = DICT_DIR / filename
        src = SRC_DICT_DIR / filename
        if not dst.exists() and src.exists():
            print(f"[dict] Copying {src} -> {dst}")
            shutil.copy2(src, dst)


def verify_dicts() -> bool:
    DICT_DIR.mkdir(parents=True, exist_ok=True)
    ok = True
    print("=== Verifying Offline SQLite Dictionaries ===")
    for filename, expected_tables in DICT_CHECKS.items():
        gz_path = DICT_DIR / filename
        if not gz_path.exists():
            print(f"[ERROR] Missing {gz_path}")
            ok = False
            continue
        gz_size = gz_path.stat().st_size
        with tempfile.NamedTemporaryFile(suffix=".db", delete=False) as tmp:
            tmp_path = Path(tmp.name)
        try:
            with gzip.open(gz_path, "rb") as f_in, open(tmp_path, "wb") as f_out:
                shutil.copyfileobj(f_in, f_out, length=1024 * 1024)
            db_size = tmp_path.stat().st_size
            conn = sqlite3.connect(str(tmp_path))
            try:
                cur = conn.cursor()
                cur.execute(
                    "SELECT name FROM sqlite_master WHERE type='table' ORDER BY name"
                )
                tables = [r[0] for r in cur.fetchall()]
                counts: Dict[str, int] = {}
                for tbl in expected_tables:
                    if tbl in tables:
                        cur.execute(f'SELECT COUNT(*) FROM "{tbl}"')
                        counts[tbl] = cur.fetchone()[0]
                    else:
                        counts[tbl] = -1
                        ok = False
                # quick integrity check
                cur.execute("PRAGMA quick_check")
                qc = cur.fetchone()[0]
                if qc != "ok":
                    ok = False
                print(
                    f"[OK] {filename}: gz={gz_size:,} B ({gz_size / 1048576:.2f} MB) "
                    f"-> db={db_size:,} B ({db_size / 1048576:.2f} MB), "
                    f"quick_check={qc}, all_tables={tables}"
                )
                print(f"     core row counts: {counts}")
            finally:
                conn.close()
        except Exception as exc:
            print(f"[ERROR] Failed verifying {filename}: {exc}")
            ok = False
        finally:
            if tmp_path.exists():
                tmp_path.unlink()
    return ok


def expand_candidate_urls(spec: dict, opener: urllib.request.OpenerDirector) -> List[str]:
    urls: List[str] = []
    # 1. Try direct URLs first (and mirrored GitHub URLs)
    for raw_url in spec.get("direct_urls", []):
        if "github.com" in raw_url or "raw.githubusercontent.com" in raw_url:
            for prefix in MIRROR_PREFIXES:
                if prefix and raw_url.startswith("https://raw.githubusercontent.com/"):
                    urls.append(prefix + raw_url)
                elif prefix and raw_url.startswith("https://github.com/"):
                    urls.append(prefix + raw_url)
                elif not prefix:
                    urls.append(raw_url)
        else:
            urls.append(raw_url)

    # 2. If a GitHub repo is specified, also query releases API dynamically (includes prereleases)
    repo = spec.get("github_repo")
    candidates = [c.lower() for c in spec.get("asset_candidates", [])]
    if repo and candidates:
        for api_url in (
            f"https://api.github.com/repos/{repo}/releases/latest",
            f"https://api.github.com/repos/{repo}/releases?per_page=5",
        ):
            try:
                req = urllib.request.Request(
                    api_url,
                    headers={"User-Agent": "LuminaRead-AssetPrep/1.0", "Accept": "application/vnd.github+json"},
                )
                with opener.open(req, timeout=20) as resp:
                    payload = json.loads(resp.read().decode("utf-8"))
                    releases = [payload] if isinstance(payload, dict) else payload
                    for rel in releases:
                        for asset in rel.get("assets", []):
                            name = asset.get("name", "")
                            dl_url = asset.get("browser_download_url", "")
                            if name.lower() in candidates and dl_url:
                                for prefix in MIRROR_PREFIXES:
                                    candidate = prefix + dl_url
                                    if candidate not in urls:
                                        urls.append(candidate)
                    if any(u.endswith(".ttf") or u.endswith(".otf") or u.endswith(".zip") for u in urls):
                        break
            except Exception as exc:
                print(f"[warn] GitHub API lookup failed for {api_url}: {exc}")

    # Deduplicate preserving order
    seen = set()
    deduped = []
    for u in urls:
        if u not in seen:
            seen.add(u)
            deduped.append(u)
    return deduped


def download_file(url: str, dst: Path, opener: urllib.request.OpenerDirector) -> Tuple[bool, str]:
    is_zip = url.lower().split("?")[0].endswith(".zip")
    tmp = dst.with_suffix(".zip.part" if is_zip else dst.suffix + ".part")
    try:
        req = urllib.request.Request(
            url,
            headers={
                "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) LuminaRead-AssetPrep/1.0"
            },
        )
        with opener.open(req, timeout=90) as resp:
            status = getattr(resp, "status", 200)
            if status >= 400:
                return False, f"HTTP {status}"
            total = 0
            first_chunk = resp.read(65536)
            if not first_chunk or len(first_chunk) < 4:
                return False, "Empty response"
            magic = first_chunk[:4]
            if is_zip:
                if magic[:2] != b"PK":
                    preview = first_chunk[:120].decode("utf-8", errors="replace").replace("\n", " ")
                    return False, f"Invalid zip magic {magic!r} (preview: {preview!r})"
            elif magic not in VALID_MAGICS:
                preview = first_chunk[:120].decode("utf-8", errors="replace").replace("\n", " ")
                return False, f"Invalid font magic {magic!r} (preview: {preview!r})"
            with open(tmp, "wb") as f:
                f.write(first_chunk)
                total += len(first_chunk)
                while True:
                    chunk = resp.read(1024 * 256)
                    if not chunk:
                        break
                    f.write(chunk)
                    total += len(chunk)
        if is_zip:
            with zipfile.ZipFile(tmp, "r") as zf:
                font_members = [
                    m for m in zf.namelist()
                    if m.lower().endswith((".ttf", ".otf")) and "__macosx" not in m.lower()
                ]
                if not font_members:
                    tmp.unlink(missing_ok=True)
                    return False, f"No TTF/OTF inside zip: {zf.namelist()}"
                preferred = [m for m in font_members if "regular" in m.lower()] or font_members
                target_member = preferred[0]
                extracted_bytes = zf.read(target_member)
            tmp.unlink(missing_ok=True)
            if len(extracted_bytes) < 2 * 1024 * 1024 or extracted_bytes[:4] not in VALID_MAGICS:
                return False, f"Invalid extracted font {target_member} ({len(extracted_bytes):,} B)"
            dst.write_bytes(extracted_bytes)
            total = len(extracted_bytes)
            return True, f"{total:,} B ({total / 1048576:.2f} MB) [from zip: {target_member}]"
        if total < 2 * 1024 * 1024:
            tmp.unlink(missing_ok=True)
            return False, f"File too small ({total:,} B < 2 MB)"
        tmp.replace(dst)
        return True, f"{total:,} B ({total / 1048576:.2f} MB)"
    except Exception as exc:
        tmp.unlink(missing_ok=True)
        return False, str(exc)


def parse_sfnt_cmap(font_path: Path) -> Tuple[str, Set[int]]:
    """Pure-Python SFNT parser returning (magic_label, mapped_codepoints)."""
    data = font_path.read_bytes()
    if len(data) < 12:
        raise ValueError("File smaller than SFNT header")
    magic = data[:4]
    if magic not in VALID_MAGICS:
        raise ValueError(f"Unknown SFNT magic: {magic!r}")
    magic_label = VALID_MAGICS[magic]

    sfnt_offset = 0
    if magic == b"ttcf":
        if len(data) < 16:
            raise ValueError("Truncated TTC header")
        sfnt_offset = struct.unpack_from(">I", data, 12)[0]
        magic = data[sfnt_offset : sfnt_offset + 4]

    num_tables = struct.unpack_from(">H", data, sfnt_offset + 4)[0]
    cmap_offset = None
    cmap_length = None
    for i in range(num_tables):
        entry_off = sfnt_offset + 12 + i * 16
        tag = data[entry_off : entry_off + 4]
        offset = struct.unpack_from(">I", data, entry_off + 8)[0]
        length = struct.unpack_from(">I", data, entry_off + 12)[0]
        if tag == b"cmap":
            cmap_offset = offset
            cmap_length = length
            break

    if cmap_offset is None or cmap_length is None:
        raise ValueError("Missing 'cmap' table")
    if cmap_offset + cmap_length > len(data):
        raise ValueError("Truncated 'cmap' table")

    num_subtables = struct.unpack_from(">H", data, cmap_offset + 2)[0]
    codepoints: Set[int] = set()
    for i in range(num_subtables):
        rec_off = cmap_offset + 4 + i * 8
        platform_id, encoding_id, sub_rel = struct.unpack_from(">HHI", data, rec_off)
        sub_off = cmap_offset + sub_rel
        if sub_off + 2 > len(data):
            continue
        fmt = struct.unpack_from(">H", data, sub_off)[0]
        # Prefer Unicode / Windows Unicode encodings
        if platform_id not in (0, 3):
            continue
        if platform_id == 3 and encoding_id not in (1, 10):
            continue

        if fmt == 4:
            sub_len, _, seg_count_x2 = struct.unpack_from(">HHH", data, sub_off + 2)
            seg_count = seg_count_x2 // 2
            end_codes_off = sub_off + 14
            start_codes_off = end_codes_off + seg_count * 2 + 2
            id_delta_off = start_codes_off + seg_count * 2
            id_range_off = id_delta_off + seg_count * 2
            for s in range(seg_count):
                end_c = struct.unpack_from(">H", data, end_codes_off + s * 2)[0]
                start_c = struct.unpack_from(">H", data, start_codes_off + s * 2)[0]
                if start_c == 0xFFFF and end_c == 0xFFFF:
                    continue
                delta = struct.unpack_from(">h", data, id_delta_off + s * 2)[0]
                range_pos = id_range_off + s * 2
                range_val = struct.unpack_from(">H", data, range_pos)[0]
                if range_val == 0:
                    for c in range(start_c, end_c + 1):
                        if ((c + delta) & 0xFFFF) != 0:
                            codepoints.add(c)
                else:
                    for c in range(start_c, end_c + 1):
                        glyph_off = range_pos + range_val + (c - start_c) * 2
                        if glyph_off + 2 <= len(data):
                            gid = struct.unpack_from(">H", data, glyph_off)[0]
                            if gid != 0 and ((gid + delta) & 0xFFFF) != 0:
                                codepoints.add(c)
        elif fmt == 12:
            if sub_off + 16 > len(data):
                continue
            num_groups = struct.unpack_from(">I", data, sub_off + 12)[0]
            grp_off = sub_off + 16
            for g in range(num_groups):
                if grp_off + 12 > len(data):
                    break
                start_c, end_c, start_gid = struct.unpack_from(">III", data, grp_off)
                grp_off += 12
                if start_gid == 0 and start_c == end_c:
                    continue
                # Guard against bogus gigantic ranges
                if end_c - start_c > 0x30000:
                    continue
                for c in range(start_c, end_c + 1):
                    if c > 0x10FFFF:
                        break
                    codepoints.add(c)

    return magic_label, codepoints


def verify_single_font(path: Path) -> dict:
    size_bytes = path.stat().st_size
    magic_label, codepoints = parse_sfnt_cmap(path)
    cjk_unified = sum(1 for cp in codepoints if 0x4E00 <= cp <= 0x9FFF)
    missing_sc = [ch for ch in sorted(set(TEST_SC_CHARS)) if ord(ch) not in codepoints]
    missing_punct = [ch for ch in sorted(set(TEST_PUNCT)) if ord(ch) not in codepoints]
    missing_ascii = [ch for ch in sorted(set(TEST_ASCII)) if ord(ch) not in codepoints]
    return {
        "fileName": path.name,
        "sizeBytes": size_bytes,
        "sizeMB": round(size_bytes / 1048576, 2),
        "magic": magic_label,
        "totalCodepoints": len(codepoints),
        "cjkUnifiedCount": cjk_unified,
        "missingScCount": len(missing_sc),
        "missingScSample": "".join(missing_sc[:20]),
        "missingPunct": "".join(missing_punct),
        "missingAscii": "".join(missing_ascii),
        "valid": (
            size_bytes >= 2 * 1024 * 1024
            and cjk_unified >= 6000
            and len(missing_sc) == 0
            and len(missing_ascii) == 0
        ),
    }


def download_and_manifest_fonts() -> bool:
    FONTS_DIR.mkdir(parents=True, exist_ok=True)
    opener = build_opener()
    manifest = []
    failures = 0

    print("=== Downloading & Verifying 5 OFL Chinese Fonts ===")
    for spec in FONT_SPECS:
        candidates = [spec]
        if "fallback" in spec:
            candidates.append(spec["fallback"])

        chosen = None
        for cand in candidates:
            dst = FONTS_DIR / cand["fileName"]
            if dst.exists() and dst.stat().st_size >= 2 * 1024 * 1024:
                try:
                    info = verify_single_font(dst)
                    if info["valid"]:
                        print(f"[CACHE] {cand['displayName']} ({dst.name}) already valid: {info['sizeMB']} MB, CJK={info['cjkUnifiedCount']}")
                        chosen = (cand, info)
                        break
                    else:
                        print(f"[WARN] Cached {dst.name} failed validation: {info}")
                except Exception as exc:
                    print(f"[WARN] Cached {dst.name} corrupted: {exc}")

            urls = expand_candidate_urls(cand, opener)
            for url in urls:
                print(f"[GET] {cand['displayName']} <- {url}")
                ok, msg = download_file(url, dst, opener)
                if ok:
                    try:
                        info = verify_single_font(dst)
                        if info["valid"]:
                            print(
                                f"[OK] {cand['displayName']} ({dst.name}): {msg}, "
                                f"magic={info['magic']}, CJK={info['cjkUnifiedCount']}, "
                                f"total={info['totalCodepoints']}, missingPunct='{info['missingPunct']}'"
                            )
                            chosen = (cand, info)
                            break
                        else:
                            print(f"[REJECT] {dst.name} failed CJK check: {info}")
                            dst.unlink(missing_ok=True)
                    except Exception as exc:
                        print(f"[REJECT] {dst.name} parse error: {exc}")
                        dst.unlink(missing_ok=True)
                else:
                    print(f"[FAIL] {url} -> {msg}")
            if chosen:
                break

        if not chosen:
            print(f"[ERROR] Failed to obtain font slot: {spec['displayName']}")
            failures += 1
            continue

        cand, info = chosen
        manifest.append(
            {
                "id": cand["id"],
                "displayName": cand["displayName"],
                "subtitle": cand["subtitle"],
                "fileName": cand["fileName"],
                "sizeBytes": info["sizeBytes"],
                "license": cand["license"],
                "category": cand["category"],
            }
        )

    MANIFEST_PATH.write_text(
        json.dumps(manifest, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )
    print(f"[manifest] Wrote {MANIFEST_PATH} with {len(manifest)} entries")
    return failures == 0 and len(manifest) == 5


def verify_fonts_from_manifest() -> bool:
    if not MANIFEST_PATH.exists():
        print(f"[ERROR] Missing {MANIFEST_PATH}")
        return False
    manifest = json.loads(MANIFEST_PATH.read_text(encoding="utf-8"))
    ok = len(manifest) == 5
    print("=== Verifying Fonts Manifest & Files ===")
    total_fonts = 0
    for item in manifest:
        path = FONTS_DIR / item["fileName"]
        if not path.exists():
            print(f"[ERROR] Missing font file: {path}")
            ok = False
            continue
        info = verify_single_font(path)
        total_fonts += info["sizeBytes"]
        status = "OK" if info["valid"] and item["sizeBytes"] == info["sizeBytes"] else "FAIL"
        if status != "OK":
            ok = False
        print(
            f"[{status}] {item['id']} | {item['displayName']} | {item['category']} | "
            f"{info['sizeMB']:.2f} MB ({info['sizeBytes']:,} B) | {info['magic']} | "
            f"CJK={info['cjkUnifiedCount']} | missingSC={info['missingScCount']} | "
            f"missingPunct='{info['missingPunct']}' | {item['license']}"
        )
    print(f"Total fonts size: {total_fonts:,} B ({total_fonts / 1048576:.2f} MB)")

    total_dicts = sum(p.stat().st_size for p in DICT_DIR.glob("*.gz"))
    total_all = total_fonts + total_dicts
    print(f"Total dicts size: {total_dicts:,} B ({total_dicts / 1048576:.2f} MB)")
    print(f"Total offline assets (dicts + fonts): {total_all:,} B ({total_all / 1048576:.2f} MB)")
    return ok


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--verify-dicts", action="store_true")
    parser.add_argument("--download-fonts", action="store_true")
    parser.add_argument("--verify-fonts", action="store_true")
    parser.add_argument("--all", action="store_true")
    args = parser.parse_args()

    if not any([args.verify_dicts, args.download_fonts, args.verify_fonts, args.all]):
        args.all = True

    ok = True
    if args.verify_dicts or args.all:
        copy_dicts_if_needed()
        ok = verify_dicts() and ok
    if args.download_fonts or args.all:
        ok = download_and_manifest_fonts() and ok
    if args.verify_fonts or args.all:
        ok = verify_fonts_from_manifest() and ok
    return 0 if ok else 1


if __name__ == "__main__":
    sys.exit(main())
