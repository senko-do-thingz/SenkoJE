#!/usr/bin/env python3
"""
Tập lệnh tái tạo có thể lặp lại để trích xuất dữ liệu đường dẫn nét viết SVG (KanjiVG, CC BY-SA 3.0)
cho toàn bộ các bộ thủ Khang Hy và biến thể vị trí còn thiếu khỏi tệp kanji_strokes.json,
lưu vào src/main/resources/kanji/radical_strokes.json (hệ tọa độ chuẩn 109x109).
"""

from __future__ import annotations

import argparse
import gzip
import json
import re
import sys
import tempfile
import urllib.request
import xml.etree.ElementTree as ET
from pathlib import Path
from typing import Dict, List

KANJIVG_URL = "https://github.com/KanjiVG/kanjivg/releases/download/r20260714/kanjivg-20260714.xml.gz"
MOVE_TO_RE = re.compile(r"^[Mm]\s*-?\d+(?:\.\d+)?[\s,]+-?\d+(?:\.\d+)?")


def download_if_missing(url: str, destination: Path) -> Path:
    """Tải tệp lưu trữ KanjiVG chính thức nếu chưa tồn tại trong thư mục đệm cục bộ."""
    if destination.exists() and destination.stat().st_size > 0:
        return destination
    destination.parent.mkdir(parents=True, exist_ok=True)
    request = urllib.request.Request(url, headers={"User-Agent": "SenkoJE-RadicalStrokesBuilder/1.0"})
    with urllib.request.urlopen(request, timeout=60) as response:
        destination.write_bytes(response.read())
    return destination


def extract_kanjivg_paths(kanjivg_gz: Path, wanted_glyphs: set[str]) -> Dict[str, List[str]]:
    """Trích xuất danh sách đường dẫn SVG theo đúng thứ tự nét từ tệp XML nén KanjiVG."""
    extracted: Dict[str, List[str]] = {}
    with gzip.open(kanjivg_gz, "rb") as stream:
        for _, elem in ET.iterparse(stream, events=("end",)):
            if elem.tag == "kanji":
                kid = elem.get("id", "")
                if kid.startswith("kvg:kanji_"):
                    hex_code = kid.split("_", 1)[1]
                    try:
                        glyph = chr(int(hex_code, 16))
                    except ValueError:
                        glyph = ""
                    if glyph in wanted_glyphs:
                        paths = [p.get("d", "").strip() for p in elem.iter("path") if p.get("d")]
                        if paths:
                            for idx, path_d in enumerate(paths, start=1):
                                if not MOVE_TO_RE.match(path_d):
                                    raise ValueError(
                                        f"Invalid SVG path start for {glyph!r} stroke #{idx}: {path_d!r}"
                                    )
                            extracted[glyph] = paths
                elem.clear()
    return extracted


def main() -> int:
    parser = argparse.ArgumentParser(
        description="Extract official KanjiVG SVG stroke paths for Kangxi radicals and positional variants."
    )
    parser.add_argument(
        "--repo-root",
        type=Path,
        default=Path(__file__).resolve().parent.parent,
        help="Path to the SenkoJE repository root.",
    )
    parser.add_argument(
        "--cache-dir",
        type=Path,
        default=Path(tempfile.gettempdir()) / "senkoje-kanjivg-cache",
        help="Local cache directory for downloaded KanjiVG archive.",
    )
    parser.add_argument(
        "--kanjivg",
        type=Path,
        default=None,
        help="Optional local path to kanjivg-*.xml.gz.",
    )
    parser.add_argument(
        "--dry-run",
        action="store_true",
        help="Run extraction and print stats without writing radical_strokes.json.",
    )
    args = parser.parse_args()

    radicals_path = args.repo_root / "src" / "main" / "resources" / "kanji" / "kangxi_radicals.json"
    kanji_strokes_path = args.repo_root / "src" / "main" / "resources" / "kanji" / "kanji_strokes.json"
    output_path = args.repo_root / "src" / "main" / "resources" / "kanji" / "radical_strokes.json"

    radicals: List[dict] = json.loads(radicals_path.read_text(encoding="utf-8"))
    existing_kanji_strokes: Dict[str, List[str]] = json.loads(kanji_strokes_path.read_text(encoding="utf-8"))

    wanted_glyphs: set[str] = set()
    for radical in radicals:
        wanted_glyphs.add(radical["symbol"])
        for variant in radical.get("variants", []):
            wanted_glyphs.add(variant)

    # Chỉ trích xuất các ký tự chưa có sẵn trong kanji_strokes.json để tránh trùng lặp dữ liệu
    missing_from_kanji_strokes = {g for g in wanted_glyphs if g not in existing_kanji_strokes}
    kanjivg_path = args.kanjivg or download_if_missing(KANJIVG_URL, args.cache_dir / "kanjivg-20260714.xml.gz")
    extracted = extract_kanjivg_paths(kanjivg_path, missing_from_kanji_strokes)

    ordered = {glyph: extracted[glyph] for glyph in sorted(extracted.keys(), key=ord)}
    payload = json.dumps(ordered, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    gz_size = len(gzip.compress(payload, compresslevel=9))

    if not args.dry_run:
        output_path.write_bytes(payload)

    combined = dict(existing_kanji_strokes)
    combined.update(ordered)

    direct_count = 0
    variant_fallbacks: List[str] = []
    still_missing: List[str] = []
    for radical in radicals:
        sym = radical["symbol"]
        if sym in combined:
            direct_count += 1
        else:
            found_var = next((v for v in radical.get("variants", []) if v in combined), None)
            if found_var is not None:
                variant_fallbacks.append(f"#{radical['number']} {sym} -> {found_var}")
            else:
                still_missing.append(f"#{radical['number']} {sym}")

    print("=== Radical Strokes Extraction Summary ===")
    print(f"  entries_added_to_radical_strokes_json: {len(ordered)}")
    print(f"  radicals_direct_coverage: {direct_count} / {len(radicals)}")
    print(f"  radicals_variant_fallback: {len(variant_fallbacks)} ({', '.join(variant_fallbacks)})")
    print(f"  radicals_total_coverage: {direct_count + len(variant_fallbacks)} / {len(radicals)}")
    print(f"  radicals_still_missing: {len(still_missing)}")
    print(f"  radical_strokes_json_raw_bytes: {len(payload)}")
    print(f"  radical_strokes_json_gzip_bytes: {gz_size}")

    if still_missing:
        print(f"ERROR: Missing stroke coverage for: {still_missing}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
